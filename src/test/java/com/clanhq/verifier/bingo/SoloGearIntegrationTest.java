package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.ClanHQVerifierPlugin;
import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoGearRules;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.loot.ObservedDrop;
import com.clanhq.verifier.service.ApiDestinationService;
import com.clanhq.verifier.service.LocalPlayerSnapshotService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.IndexedObjectSet;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.WorldView;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.InteractingChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.game.ItemStack;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class SoloGearIntegrationTest
{
    private static final String RSN = "Mr Fixture";
    private static final String MANIFEST = "{\"schema_version\":1,\"event_id\":\"20\","
        + "\"name\":\"Solo Bingo\",\"starts_at\":\"2026-01-01T00:00:00Z\","
        + "\"ends_at\":\"2099-01-01T00:00:00Z\",\"participation\":{\"joined\":true},"
        + "\"solo_gear\":{\"rsn\":\"Mr Fixture\",\"allowed_item_ids\":[101,102],"
        + "\"locked_inventory_item_ids\":[999,4087]},"
        + "\"items\":[{\"item_id\":1,\"name\":\"Item\",\"minimum_quantity\":1,\"points\":1}]}";

    private static final String GEAR = MANIFEST
        .replace("[999,4087]", "[999,4087],\"unlockable_item_ids\":[4087]")
        .replace("\"items\":[", "\"items\":[{\"item_id\":4087,\"name\":\"Dragon platelegs\","
            + "\"minimum_quantity\":1,\"points\":1},");
    private Item[] worn;
    private Item[] carried = new Item[0];
    private int inventoryReads;
    private int equipmentReads;
    private final List<String> warnings = new CopyOnWriteArrayList<>();
    private List<NPC> visible = List.of();

    private static <T> T mock(Class<T> type, InvocationHandler handler)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private Client gameClient()
    {
        WorldView view = mock(WorldView.class, (proxy, method, args) ->
            mock(IndexedObjectSet.class, (set, action, params) -> visible.iterator()));
        Player player = mock(Player.class, (proxy, method, args) ->
        {
            if ("getWorldView".equals(method.getName())) { return view; }
            return "getName".equals(method.getName()) ? RSN : null;
        });
        ItemContainer equipment = mock(ItemContainer.class, (proxy, method, args) -> worn);
        ItemContainer inventory = mock(ItemContainer.class, (proxy, method, args) -> carried);
        return mock(Client.class, (proxy, method, args) ->
        {
            switch (method.getName())
            {
                case "getLocalPlayer": return player;
                case "getGameState": return GameState.LOGGED_IN;
                case "isResized": return false;
                case "getSkillExperience": return 1154;
                case "getVarbitValue": return 0;
                case "getWidget":
                case "getTopLevelWorldView": return null;
                case "addChatMessage":
                    assertEquals(ChatMessageType.GAMEMESSAGE, args[0]);
                    assertEquals(false, args[4]);
                    warnings.add((String) args[2]);
                    return null;
                case "getItemContainer":
                    if ((int) args[0] == InventoryID.INV)
                    {
                        inventoryReads++;
                        return carried == null ? null : inventory;
                    }
                    assertEquals(InventoryID.WORN, args[0]);
                    equipmentReads++;
                    return worn == null ? null : equipment;
                default: throw new AssertionError(method);
            }
        });
    }

    private static Field field(String name) throws ReflectiveOperationException
    {
        Field field = ClanHQVerifierPlugin.class.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static void chat(ClanHQVerifierPlugin plugin, ChatMessageType type, String message)
    {
        plugin.onChatMessage(new ChatMessage(null, type, "", message, "", 0));
    }

    private static void observe(BingoFeature feature, String source)
    {
        feature.onDrop(new ObservedDrop(RSN, "NPC", source, List.of(new ItemStack(1, 1)), Instant.now()));
        feature.sampleSolo(RSN);
    }

    private static void awaitIdle(OkHttpClient http) throws InterruptedException
    {
        CountDownLatch idle = new CountDownLatch(1);
        http.dispatcher().setIdleCallback(idle::countDown);
        if (http.dispatcher().runningCallsCount() > 0)
        {
            assertTrue(idle.await(5, TimeUnit.SECONDS));
        }
    }

    @Test
    public void onlyWitnessedGearIsPendingAndItExpiresEvenAfterADuplicate()
    {
        Instant now = Instant.now();
        BingoManifest active = BingoManifest.fromJson(GEAR);
        SoloEncounter fight = new SoloEncounter();
        SoloUnlocks unlocks = new SoloUnlocks();
        BingoGearRules rules = active.getGearRules();
        fight.bind("20", RSN, rules);
        for (String source : List.of("BANK", "TRADE", "PLAYER", "NPC"))
        {
            BingoDrop drop = new BingoDrop("20", RSN, active.findItem(4087).get(), 1, source,
                "Scurrius", now, List.of(101), List.of(101), 10);
            unlocks.begin(active, drop, now);
            assertEquals(!"NPC".equals(source), unlocks.lockedInInventory(4087, rules, fight));
        }
        assertTrue(unlocks.lockedInInventory(999, rules, fight));
        CompletableFuture<Boolean> held = unlocks.approval(fight, "Scurrius");
        assertFalse(held.isDone());
        assertFalse(unlocks.refreshDue(now.plusSeconds(9)));
        assertTrue(unlocks.refreshDue(now.plusSeconds(10)));
        assertFalse(unlocks.refreshDue(now.plusSeconds(11)));
        BingoDrop repeat = new BingoDrop("20", RSN, active.findItem(4087).get(), 1, "NPC",
            "Scurrius", now.plusSeconds(20), List.of(101), List.of(101), 10);
        unlocks.begin(active, repeat, now.plusSeconds(20));
        unlocks.reject(repeat);
        assertFalse(held.isDone());
        assertTrue(unlocks.refreshDue(now.plusSeconds(20)));
        unlocks.reconcile(active, now.plusSeconds(30), fight, new SoloXpSampler());
        assertFalse(unlocks.refreshDue(now.plusSeconds(30)));
        assertFalse(held.getNow(true));
        assertTrue(unlocks.lockedInInventory(4087, rules, fight));
        unlocks.begin(active, repeat, now.plusSeconds(31));
        unlocks.observeWorn(List.of(4087), fight);
        assertTrue(unlocks.holdXp());
        held = unlocks.approval(fight, "Scurrius");
        unlocks.clear();
        assertFalse(held.getNow(true));
        assertFalse(unlocks.localRules(rules).allows(4087));
    }

    @Test
    public void delayedChestKeepsOnlyItsOwnPendingGearAfterBanking()
    {
        Instant now = Instant.now();
        BingoManifest active = BingoManifest.fromJson(GEAR);
        BingoGearRules rules = active.getGearRules();
        SoloUnlocks unlocks = new SoloUnlocks();
        SoloXpSampler xp = new SoloXpSampler();
        SoloEncounter fight = new SoloEncounter();
        NPC obor = mock(NPC.class, (proxy, method, args) -> "Obor");
        fight.bind("20", RSN, rules);
        fight.observeInventory(true);
        for (int i = 0; i < 10; i++) { fight.observe(rules, RSN, List.of(101), true); }
        BingoDrop drop = new BingoDrop("20", RSN, active.findItem(4087).get(), 1, "NPC",
            "Guard", now, List.of(101), List.of(101), 10);
        unlocks.begin(active, drop, now);
        fight.engage(obor);
        assertFalse(unlocks.lockedInInventory(4087, rules, fight));
        fight.departed(obor);
        unlocks.reconcile(active, now.plusSeconds(7), fight, xp);
        for (int i = 0; i < 10; i++) { fight.observe(rules, RSN, List.of(101), true); }
        CompletableFuture<Boolean> chest = unlocks.approval(fight, "Obor's Chest");
        assertFalse(chest.isDone());
        assertTrue(unlocks.approval(fight, "Guard").getNow(false));
        unlocks.reject(drop);
        unlocks.reconcile(active, now.plusSeconds(8), fight, xp);
        assertFalse(chest.getNow(true));
        assertTrue(fight.disqualified("Obor (Chest)"));
        assertFalse(fight.blocked());
        fight.engage(obor);
        assertFalse(fight.disqualified("Obor (Chest)"));
    }

    @Test
    public void gearCanBePickedUpAndUsedWhileWaitingForThePersonalUnlock() throws Exception
    {
        exercisePendingDrop(true);
    }

    @Test
    public void rejectedUnlockBlocksDependentKillAndLootEvenAfterASwap() throws Exception
    {
        exercisePendingDrop(false);
    }

    private void exercisePendingDrop(boolean accept) throws Exception
    {
        ClanHQVerifierConfig config = new ClanHQVerifierConfig()
        {
            @Override public String apiBaseUrl() { return "https://example.com"; }
            @Override public String installationToken() { return "example-device"; }
            @Override public boolean bingoEnabled() { return true; }
            @Override public boolean bingoSoloEnabled() { return true; }
        };
        String unlocked = GEAR.replace("[101,102]", "[101,102,4087]")
            .replace("[999,4087]", "[999]").replace("[4087]", "[]");
        AtomicBoolean confirmed = new AtomicBoolean();
        List<JsonObject> posts = new CopyOnWriteArrayList<>();
        CountDownLatch reply = new CountDownLatch(1);
        CountDownLatch submitted = new CountDownLatch(1);
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
        {
            Request request = chain.request();
            int code = 200;
            if ("POST".equals(request.method()))
            {
                Buffer buffer = new Buffer();
                request.body().writeTo(buffer);
                JsonObject body = new JsonParser().parse(buffer.readUtf8()).getAsJsonObject();
                posts.add(body);
                if (body.has("item_id") && body.get("item_id").getAsInt() == 4087)
                {
                    submitted.countDown();
                    try { assertTrue(reply.await(5, TimeUnit.SECONDS)); }
                    catch (InterruptedException ex) { throw new java.io.IOException(ex); }
                    if (!accept) { code = 409; }
                }
            }
            String body = request.url().encodedPath().equals("/api/v1/bingo/manifest")
                ? (confirmed.get() ? unlocked : GEAR) : "{\"raids\":{}}";
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("Response")
                .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        Semaphore loaded = new Semaphore(0);
        SoloEncounter fight = new SoloEncounter();
        NPC rat = mock(NPC.class, (proxy, method, args) ->
        {
            if ("getName".equals(method.getName())) { return "Scurrius"; }
            if ("getCombatLevel".equals(method.getName())) { return 200; }
            if ("isDead".equals(method.getName())) { return false; }
            throw new AssertionError(method);
        });
        BingoFeature feature = new BingoFeature(new BingoApiClient(http, config, new ApiDestinationService()),
            null, () -> false, new LocalPlayerSnapshotService(gameClient(), null), null, null, null,
            () -> ClanHQVerifierConfig.BingoSubmitMode.AUTOMATIC, loaded::release, fight, false, paused -> {});
        feature.setAccount(RSN);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            worn = new Item[] {new Item(101, 1)};
            for (int i = 0; i < 10; i++) { feature.sampleSolo(RSN); }
            awaitIdle(http);
            assertEquals(1, posts.size());
            posts.clear();
            feature.soloCombat(RSN, rat);
            fight.departed(rat);
            carried = new Item[] {new Item(4087, 1)};
            feature.checkEquipment(RSN); // An auto-loot backpack update may arrive first.
            feature.onLoot(RSN, "NPC", "Scurrius", List.of(new ItemStack(4087, 1)));
            assertTrue(submitted.await(5, TimeUnit.SECONDS));
            feature.sampleSolo(RSN);
            assertNull(feature.gearWarning(RSN));
            feature.soloCombat(RSN, rat);
            carried = new Item[0];
            worn = new Item[] {new Item(4087, 1)};
            feature.sampleSolo(RSN);
            assertNull(feature.gearWarning(RSN));
            worn = new Item[] {new Item(101, 1)};
            feature.checkEquipment(RSN);
            fight.departed(rat);
            feature.soloChat(RSN, "Your Scurrius kill count is: 32.");
            observe(feature, "Scurrius");
            assertFalse(fight.blocked());
            assertTrue(warnings.isEmpty());
            assertEquals(1, posts.size());
            reply.countDown();
            awaitIdle(http);
            if (accept)
            {
                assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS)); // Receipt, but stale personal list.
                feature.sampleSolo(RSN);
                awaitIdle(http);
                assertEquals(1, posts.size());
                confirmed.set(true);
                SwingUtilities.invokeAndWait(feature::refreshManifest);
                assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
                feature.sampleSolo(RSN);
                awaitIdle(http);
                assertEquals(3, posts.size());
                assertEquals(1, posts.stream().filter(p -> p.has("count")).count());
                assertEquals(1, posts.stream().filter(p -> p.has("item_id") && p.get("item_id").getAsInt() == 1).count());
                for (JsonObject post : posts.subList(1, 3))
                {
                    assertEquals("[101,4087]", post.get("encounter_item_ids").toString());
                    assertFalse(post.has("inventory_item_ids"));
                }
                assertFalse(fight.blocked());
            }
            else
            {
                feature.sampleSolo(RSN);
                assertTrue(fight.blocked());
                assertTrue(fight.disqualified("Scurrius"));
                carried = new Item[] {new Item(4087, 1)};
                feature.checkEquipment(RSN);
                SoloGearWarning warning = feature.gearWarning(RSN);
                assertNotNull(warning);
                assertEquals(List.of("item 4087"), warning.inventory());
                assertEquals(1, warnings.size());
                assertTrue(warnings.get(0).contains("4087"));
                awaitIdle(http);
                assertEquals(1, posts.size());
            }
        }
        finally
        {
            reply.countDown();
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    public void woundedBossSeenOnColdStartCannotBecomeEligibleByWaitingAwayFromIt()
    {
        NPC wounded = mock(NPC.class, (proxy, method, args) ->
        {
            switch (method.getName())
            {
                case "getName": return "Scurrius";
                case "getCombatLevel": return 200;
                case "isDead": return false;
                case "getInteracting": return null;
                case "getHealthRatio": return 1;
                case "getHealthScale": return 30;
                default: throw new AssertionError(method);
            }
        });
        visible = List.of(wounded);
        Player player = gameClient().getLocalPlayer();
        SoloEncounter encounter = new SoloEncounter();
        BingoGearRules rules = BingoManifest.fromJson(MANIFEST).getGearRules();
        encounter.bind("20", RSN, rules);
        assertFalse(encounter.scanRecovery(null));
        for (int i = 0; i < 10; i++)
        {
            assertTrue(encounter.scanRecovery(player));
            encounter.observe(rules, RSN, List.of(101), true);
        }
        assertFalse(encounter.blocked()); // Nearby combat alone doesn't stall the player.
        encounter.engage(wounded);
        assertTrue(encounter.blocked());
        assertTrue(encounter.recovering());
        encounter.departed(wounded);
        assertTrue(encounter.disqualified("Scurrius"));
    }

    @Test
    public void unrestrictedSoloSendsOnlyOptedInProgressAndResetsOnPauseAndModeChanges() throws Exception
    {
        JsonObject data = new JsonParser().parse(MANIFEST).getAsJsonObject();
        data.addProperty("bingo_mode", "progression");
        data.getAsJsonObject("solo_gear").add("drip_bank",
            new JsonParser().parse("{\"version\":1,\"allowances\":{}}"));
        String progression = data.toString();
        data.remove("solo_gear");
        data.addProperty("bingo_mode", "standard");
        String standard = data.toString();
        data.addProperty("bingo_mode", "solo");
        data.addProperty("solo_rsn", RSN);
        String solo = data.toString();
        AtomicReference<String> manifest = new AtomicReference<>(solo);
        AtomicBoolean enabled = new AtomicBoolean();
        ClanHQVerifierConfig config = new ClanHQVerifierConfig()
        {
            @Override public String apiBaseUrl() { return "https://example.com"; }
            @Override public String installationToken() { return "example-device"; }
            @Override public boolean bingoEnabled() { return true; }
            @Override public boolean bingoSoloEnabled() { return enabled.get(); }
        };
        List<JsonObject> posts = new CopyOnWriteArrayList<>();
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
        {
            Request request = chain.request();
            if ("POST".equals(request.method()))
            {
                Buffer buffer = new Buffer();
                request.body().writeTo(buffer);
                posts.add(new JsonParser().parse(buffer.readUtf8()).getAsJsonObject());
            }
            String body = request.url().encodedPath().equals("/api/v1/bingo/manifest")
                ? manifest.get() : "{\"raids\":{}}";
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        Semaphore loaded = new Semaphore(0);
        BingoFeature feature = new BingoFeature(new BingoApiClient(http, config, new ApiDestinationService()),
            null, () -> false, new LocalPlayerSnapshotService(gameClient(), null), null, null, null,
            () -> ClanHQVerifierConfig.BingoSubmitMode.AUTOMATIC, loaded::release);
        feature.setAccount(RSN);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            observe(feature, "Sharing disabled");
            feature.soloChat(RSN, "Your Scurrius kill count is: 31.");
            feature.soloActivity(RSN, "pest_control_game", 1);
            enabled.set(true);
            assertTrue(feature.trackingSolo(RSN));
            assertTrue(feature.dripBank(RSN) == null);
            feature.onDrop(new ObservedDrop("Other", "NPC", "Guard", List.of(new ItemStack(1, 1)), Instant.now()));
            feature.sampleSolo("Other");
            feature.soloChat("Other", "Your Scurrius kill count is: 31.");
            feature.soloActivity("Other", "pest_control_game", 1);
            awaitIdle(http);
            assertTrue(posts.isEmpty());

            feature.checkEquipment(RSN);
            feature.soloCombat(RSN, mock(NPC.class, (proxy, method, args) -> { throw new AssertionError(method); }));
            observe(feature, "Guard");
            feature.soloChat(RSN, "Your Scurrius kill count is: 31.");
            feature.soloActivity(RSN, "pest_control_game", 1);
            awaitIdle(http);
            assertEquals(4, posts.size());
            assertTrue(posts.stream().anyMatch(body -> body.has("item_id")));
            assertTrue(posts.stream().anyMatch(body -> body.has("count") && body.get("count").getAsInt() == 31));
            assertTrue(posts.stream().anyMatch(body -> body.has("key") && "pest_control_game".equals(body.get("key").getAsString())));
            String session = posts.stream().filter(body -> body.has("xp")).findFirst().orElseThrow().get("session").getAsString();
            for (JsonObject body : posts)
            {
                assertEquals(RSN, body.get("rsn").getAsString());
                for (String field : List.of("equipped_item_ids", "encounter_item_ids", "clean_start_ticks",
                    "inventory_checked", "activity_context"))
                {
                    assertFalse(field, body.has(field));
                }
            }
            posts.clear();
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            observe(feature, "Paused");
            feature.soloChat(RSN, "Your Scurrius kill count is: 32.");
            awaitIdle(http);
            assertTrue(posts.isEmpty());
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            feature.sampleSolo(RSN);
            awaitIdle(http);
            assertEquals(1, posts.size());
            assertFalse(session.equals(posts.get(0).get("session").getAsString()));

            posts.clear();
            manifest.set(progression);
            SwingUtilities.invokeAndWait(feature::refreshManifest);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            assertTrue(feature.dripBank(RSN) != null);
            manifest.set(standard);
            SwingUtilities.invokeAndWait(feature::refreshManifest);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            assertFalse(feature.trackingSolo(RSN));
            observe(feature, "Standard drop");
            feature.soloActivity(RSN, "pest_control_game", 1);
            awaitIdle(http);
            assertEquals(1, posts.size());
            assertTrue(posts.get(0).has("item_id"));
            manifest.set(solo);
            SwingUtilities.invokeAndWait(feature::refreshManifest);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            feature.sampleSolo(RSN);
            awaitIdle(http);
            assertEquals(2, posts.size());
            assertTrue(posts.get(1).has("xp"));
            assertEquals(0, inventoryReads);
            assertEquals(0, equipmentReads);
            assertTrue(warnings.isEmpty());
        }
        finally
        {
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    public void deniedProgressCancelsQueuedReportsAndClearsGearAndBank() throws Exception
    {
        String progression = MANIFEST.replace("\"solo_gear\":{", "\"bingo_mode\":\"progression\","
            + "\"solo_gear\":{\"drip_bank\":{\"version\":1,\"allowances\":{}},");
        List<Request> posts = new CopyOnWriteArrayList<>();
        CountDownLatch requested = new CountDownLatch(1);
        CountDownLatch reply = new CountDownLatch(1);
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
        {
            Request request = chain.request();
            int code = 200;
            String body = "{\"raids\":{}}";
            if (request.url().encodedPath().endsWith("/manifest")) { body = progression; }
            if ("POST".equals(request.method()))
            {
                posts.add(request);
                requested.countDown();
                try { assertTrue(reply.await(5, TimeUnit.SECONDS)); }
                catch (InterruptedException error) { throw new java.io.IOException(error); }
                code = 403;
            }
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(code).message("Response")
                .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        Semaphore loaded = new Semaphore(0);
        BingoApiClient api = new BingoApiClient(http, soloConfig(new AtomicBoolean(true)), new ApiDestinationService());
        BingoFeature feature = new BingoFeature(api, null, () -> false,
            new LocalPlayerSnapshotService(gameClient(), null), null, null, null, () -> null, loaded::release);
        feature.setAccount(RSN);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            assertNotNull(feature.dripBank(RSN));
            worn = new Item[] {new Item(101, 1)};
            for (int i = 0; i < 10; i++) { feature.sampleSolo(RSN); }
            feature.soloActivity(RSN, "hunter_rumour", 1);
            assertTrue(requested.await(5, TimeUnit.SECONDS));
            feature.soloActivity(RSN, "pest_control_game", 1);
            worn = new Item[] {new Item(999, 1)};
            feature.checkEquipment(RSN);
            assertNotNull(feature.gearWarning(RSN));
            reply.countDown();
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            assertNull(feature.getManifest());
            assertNull(feature.getOverlayManifest());
            assertNull(feature.gearWarning(RSN));
            assertNull(feature.dripBank(RSN));
            int reads = equipmentReads;
            observe(feature, "After revocation");
            feature.soloActivity(RSN, "pest_control_game", 1);
            assertEquals(reads, equipmentReads);
            awaitIdle(http);
            assertEquals(1, posts.size());
        }
        finally
        {
            reply.countDown();
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    private static ClanHQVerifierConfig soloConfig(AtomicBoolean enabled)
    {
        return new ClanHQVerifierConfig()
        {
            @Override public String apiBaseUrl() { return "https://example.com"; }
            @Override public String installationToken() { return "example-device"; }
            @Override public boolean bingoEnabled() { return true; }
            @Override public boolean bingoSoloEnabled() { return enabled.get(); }
        };
    }

    private static OkHttpClient soloHttp(List<Request> posts)
    {
        return new OkHttpClient.Builder().addInterceptor(chain ->
        {
            Request request = chain.request();
            if ("POST".equals(request.method())) { posts.add(request); }
            String body = request.url().encodedPath().equals("/api/v1/bingo/manifest")
                ? MANIFEST : "{\"raids\":{}}";
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
    }

    @Test
    public void gearWarningListsCurrentBlockersInSlotOrderForTheActiveCharacterOnly() throws Exception
    {
        ClanHQVerifierConfig config = soloConfig(new AtomicBoolean(true));
        OkHttpClient http = soloHttp(new CopyOnWriteArrayList<>());
        Semaphore loaded = new Semaphore(0);
        BingoFeature feature = new BingoFeature(new BingoApiClient(http, config, new ApiDestinationService()),
            null, () -> false, new LocalPlayerSnapshotService(gameClient(), null), null, null, null,
            () -> ClanHQVerifierConfig.BingoSubmitMode.AUTOMATIC, loaded::release);
        feature.setAccount(RSN);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            worn = new Item[] {new Item(999, 1), new Item(101, 1), new Item(777, 1), new Item(999, 1)};
            carried = new Item[] {new Item(4087, 1), new Item(385, 1), new Item(999, 1), new Item(4087, 1)};
            feature.checkEquipment(RSN);
            SoloGearWarning warning = feature.gearWarning(RSN);
            assertNotNull(warning);
            assertEquals(List.of("item 999", "item 777"), warning.equipped());
            assertEquals(List.of("item 4087", "item 999"), warning.inventory());
            assertNull(feature.gearWarning("Other RSN"));

            worn = new Item[] {new Item(102, 1)};
            feature.checkEquipment(RSN);
            warning = feature.gearWarning(RSN);
            assertNotNull(warning);
            assertTrue(warning.equipped().isEmpty());
            assertEquals(List.of("item 4087", "item 999"), warning.inventory());

            carried = new Item[] {new Item(385, 1)};
            feature.checkEquipment(RSN);
            assertNull(feature.gearWarning(RSN));

            worn = new Item[] {new Item(999, 1)};
            feature.checkEquipment(RSN);
            warning = feature.gearWarning(RSN);
            assertNotNull(warning);
            assertEquals(List.of("item 999"), warning.equipped());
            assertTrue(warning.inventory().isEmpty());
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            assertNull(feature.gearWarning(RSN));
        }
        finally
        {
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    public void soloReportsUseGameEventsAndCombatHistoryWithDailyTasksOff() throws Exception
    {
        AtomicBoolean enabled = new AtomicBoolean();
        ClanHQVerifierConfig config = soloConfig(enabled);
        List<Request> posts = new CopyOnWriteArrayList<>();
        OkHttpClient http = soloHttp(posts);
        Semaphore loaded = new Semaphore(0);
        Client client = gameClient();
        ClanHQVerifierPlugin plugin = new ClanHQVerifierPlugin();
        field("client").set(plugin, client);
        field("config").set(plugin, config);
        SoloEncounter encounter = (SoloEncounter) field("soloEncounter").get(plugin);
        NPC rat = mock(NPC.class, (proxy, method, args) ->
        {
            if ("getName".equals(method.getName())) { return "Scurrius"; }
            if ("getCombatLevel".equals(method.getName())) { return 200; }
            if ("isDead".equals(method.getName())) { return false; }
            if ("getInteracting".equals(method.getName())) { return client.getLocalPlayer(); }
            if ("getHealthRatio".equals(method.getName())) { return -1; }
            throw new AssertionError(method);
        });
        AtomicBoolean paused = new AtomicBoolean(true);
        BingoFeature feature = new BingoFeature(new BingoApiClient(http, config, new ApiDestinationService()),
            null, () -> false, new LocalPlayerSnapshotService(client, null), null, null, null,
            () -> ClanHQVerifierConfig.BingoSubmitMode.AUTOMATIC, loaded::release, encounter, paused.get(), paused::set);
        field("bingoFeature").set(plugin, feature);
        feature.setAccount(RSN);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertTrue(feature.getManifest() != null);
            assertTrue(feature.getOverlayManifest() == null);
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            assertFalse(paused.get());
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertTrue(feature.getOverlayManifest() != null);
            worn = new Item[] {new Item(101, 1)};
            carried = new Item[] {new Item(4087, 1)};
            observe(feature, "Sharing disabled");
            feature.soloChat(RSN, "Your Scurrius kill count is: 31.");
            feature.soloActivity(RSN, "pest_control_game", 1);
            plugin.onItemContainerChanged(new ItemContainerChanged(InventoryID.INV, null));
            assertEquals(0, inventoryReads);
            assertTrue(warnings.isEmpty());
            enabled.set(true);
            assertTrue(feature.trackingSolo(RSN));
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            assertTrue(paused.get());
            assertFalse(feature.trackingSolo(RSN));
            SwingUtilities.invokeAndWait(feature::refreshManifest);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            assertTrue(feature.getOverlayManifest() == null);
            for (int i = 0; i < 12; i++) { plugin.onGameTick(null); }
            observe(feature, "Scurrius");
            feature.soloChat(RSN, "Your Scurrius kill count is: 31.");
            feature.soloActivity(RSN, "pest_control_game", 1);
            feature.checkEquipment(RSN);
            awaitIdle(http);
            assertTrue(posts.isEmpty());
            assertTrue(warnings.isEmpty());
            assertEquals(0, inventoryReads);
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            assertFalse(paused.get());
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            feature.checkEquipment("Other RSN");
            assertEquals(0, inventoryReads);
            carried = new Item[] {new Item(385, 1), new Item(556, 700), new Item(102, 3), new Item(-1, 0)};
            for (int i = 0; i < 10; i++) { plugin.onGameTick(null); }
            awaitIdle(http);
            assertTrue(warnings.isEmpty());
            assertTrue(inventoryReads >= 10);
            assertEquals(1, posts.size()); // Initial XP baseline after a clean start.
            posts.clear();
            worn = null;
            observe(feature, "Equipment unavailable");
            worn = new Item[] {new Item(101, 1), new Item(999, 1), new Item(102, 50)};
            plugin.onInteractingChanged(new InteractingChanged(rat, client.getLocalPlayer()));
            observe(feature, "Unearned gear");
            awaitIdle(http);
            assertTrue(posts.isEmpty());

            worn[1] = new Item(-1, 0);
            feature.checkEquipment(RSN);
            for (int i = 0; i < 100; i++) { plugin.onGameTick(null); }
            plugin.onActorDeath(new ActorDeath(rat));
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 32.");
            observe(feature, "Late Scurrius loot");
            feature.soloActivity(RSN, "pest_control_game", 1);
            awaitIdle(http);
            assertEquals(1, posts.size()); // Only a fresh XP baseline.
            for (int i = 0; i < 10; i++) { feature.sampleSolo(RSN); }
            feature.soloChat(RSN, "Your Scurrius kill count is: 32.");
            observe(feature, "Scurrius");
            observe(feature, "Guard");
            awaitIdle(http);
            assertEquals(2, posts.size());
            assertEquals(1, posts.stream()
                .filter(post -> post.url().encodedPath().equals("/api/v1/bingo/drops")).count());
            for (Request post : posts)
            {
                Buffer buffer = new Buffer();
                post.body().writeTo(buffer);
                JsonObject body = new JsonParser().parse(buffer.readUtf8()).getAsJsonObject();
                assertEquals("[101,102]", body.get("equipped_item_ids").toString());
                assertEquals(RSN, body.get("rsn").getAsString());
                assertFalse(body.has("inventory_item_ids"));
                assertFalse(body.has("locked_inventory_item_ids"));
                if (post.url().encodedPath().equals("/api/v1/bingo/drops"))
                {
                    assertTrue(body.get("inventory_checked").getAsBoolean());
                    assertEquals("Guard", body.get("source_name").getAsString());
                    assertEquals(10, body.get("clean_start_ticks").getAsInt());
                    assertEquals("[101,102]", body.get("encounter_item_ids").toString());
                    assertEquals(1, body.get("item_id").getAsInt());
                }
                else
                {
                    assertEquals("/api/v1/bingo/solo/progress", post.url().encodedPath());
                    assertFalse(body.has("inventory_checked"));
                    assertEquals(23, body.getAsJsonObject("xp").entrySet().size());
                }
            }
            worn = new Item[] {new Item(101, 1)};
            plugin.onInteractingChanged(new InteractingChanged(client.getLocalPlayer(), rat));
            worn = new Item[] {new Item(102, 1)};
            feature.checkEquipment(RSN);
            plugin.onActorDeath(new ActorDeath(rat));
            feature.soloChat("Wrong player", "Your Scurrius kill count is: 33.");
            chat(plugin, ChatMessageType.PUBLICCHAT, "Your Scurrius kill count is: 9000.");
            chat(plugin, ChatMessageType.CONSOLE, "Your Scurrius kill count is: 9001.");
            chat(plugin, ChatMessageType.CONSOLE, "You have completed 87 hard Treasure Trails.");
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 33.");
            chat(plugin, ChatMessageType.SPAM, "Your Scurrius kill count is: 33.");
            chat(plugin, ChatMessageType.SPAM, "Your subdued Wintertodt count is: 341.");
            VarbitChanged counter = new VarbitChanged();
            counter.setVarbitId(VarbitID.COLLECTION_MINIGAMES_PEST_COMPLETED);
            counter.setValue(1);
            plugin.onVarbitChanged(counter);
            plugin.onVarbitChanged(counter);
            counter.setVarbitId(VarbitID.HOSIDIUS_TITHE_SCORE);
            counter.setValue(37);
            plugin.onVarbitChanged(counter);
            chat(plugin, ChatMessageType.GAMEMESSAGE, "You have completed 87 hard Treasure Trails.");
            awaitIdle(http);
            assertEquals(7, posts.size());
            List<String> keys = List.of("scurrius", "wintertodt", "pest_control_game",
                "tithe_farm_fruit_deposited", "clue_scrolls_hard");
            for (int i = 0; i < keys.size(); i++)
            {
                Request request = posts.get(i + 2);
                assertEquals("/api/v1/bingo/solo/progress", request.url().encodedPath());
                Buffer buffer = new Buffer();
                request.body().writeTo(buffer);
                JsonObject body = new JsonParser().parse(buffer.readUtf8()).getAsJsonObject();
                assertEquals(keys.get(i), body.get("key").getAsString());
                assertEquals(10, body.get("clean_start_ticks").getAsInt());
                assertEquals(i == 0 ? "kc" : "activity", body.get("kind").getAsString());
                assertEquals(i == 0, body.has("inventory_checked"));
                if (i == 0) { assertTrue(body.get("inventory_checked").getAsBoolean()); }
                if (i == 0) { assertEquals(33, body.get("count").getAsInt()); }
                assertEquals(i == 3 ? 37 : 1, body.get("quantity").getAsInt());
                assertEquals("[102]", body.get("equipped_item_ids").toString());
                assertEquals("[101,102]", body.get("encounter_item_ids").toString());
                assertTrue(!body.toString().contains("count is"));
            }

            // No callbacks during the gap. The player removes the locked item
            // before turning sharing back on. The rat is already targeting them.
            posts.clear();
            enabled.set(false);
            SwingUtilities.invokeAndWait(feature::shutDown);
            worn = new Item[] {new Item(999, 1)};
            visible = List.of(rat);
            worn = new Item[] {new Item(101, 1)};
            enabled.set(true);
            loaded.drainPermits();
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 34.");
            observe(feature, "Scurrius");
            for (int i = 0; i < 100; i++) { plugin.onGameTick(null); }
            feature.soloActivity(RSN, "pest_control_game", 1);
            plugin.onActorDeath(new ActorDeath(rat));
            visible = List.of();
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 35.");
            observe(feature, "Scurrius");
            for (int i = 0; i < 8; i++) { plugin.onGameTick(null); }
            awaitIdle(http);
            assertTrue(posts.isEmpty());
            plugin.onGameTick(null);
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 35.");
            observe(feature, "Scurrius");
            awaitIdle(http);
            assertEquals(1, posts.size()); // Baseline only. No delayed KC or loot.
            plugin.onInteractingChanged(new InteractingChanged(client.getLocalPlayer(), rat));
            plugin.onActorDeath(new ActorDeath(rat));
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 36.");
            observe(feature, "Scurrius");
            awaitIdle(http);
            assertEquals(3, posts.size()); // The next clean fight can earn both.

            posts.clear();
            ItemContainerChanged inventory = new ItemContainerChanged(InventoryID.INV, null);
            InteractingChanged attack = new InteractingChanged(client.getLocalPlayer(), rat);
            Item[] supplies = carried;
            carried = new Item[] {new Item(385, 1), new Item(4087, 1)};
            plugin.onItemContainerChanged(inventory);
            assertEquals(1, warnings.size());
            assertTrue(warnings.get(0).startsWith("<col=720b12>ClanHQ Bingo:</col> "));
            assertTrue(warnings.get(0).contains("4087"));
            assertTrue(warnings.get(0).contains("kills won't count"));
            for (int i = 0; i < 20; i++) { plugin.onGameTick(null); }
            assertEquals(1, warnings.size());
            feature.soloActivity(RSN, "pest_control_game", 1);
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 37.");
            observe(feature, "Scurrius");
            awaitIdle(http);
            assertEquals(1, posts.size()); // Only the noncombat activity.
            posts.clear();

            // Banking before combat is sufficient. No wait or new XP baseline.
            carried = supplies;
            plugin.onItemContainerChanged(inventory);
            plugin.onInteractingChanged(attack);
            plugin.onActorDeath(new ActorDeath(rat));
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 38.");
            observe(feature, "Scurrius");
            awaitIdle(http);
            assertEquals(2, posts.size());
            posts.clear();

            // Even if the inventory callback was missed, engagement rechecks.
            carried = new Item[] {new Item(4087, 1)};
            plugin.onInteractingChanged(attack);
            assertEquals(2, warnings.size());
            assertTrue(warnings.get(1).contains("This fight won't count"));
            carried = supplies;
            plugin.onItemContainerChanged(inventory);
            for (int i = 0; i < 15; i++) { plugin.onGameTick(null); }
            plugin.onActorDeath(new ActorDeath(rat));
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 39.");
            observe(feature, "Scurrius");
            for (int i = 0; i < 10; i++) { plugin.onGameTick(null); }
            observe(feature, "Scurrius");
            awaitIdle(http);
            assertTrue(posts.isEmpty());

            // A missing inventory during combat counts as an unverifiable fight.
            plugin.onInteractingChanged(attack);
            carried = null;
            plugin.onItemContainerChanged(inventory);
            carried = supplies;
            plugin.onActorDeath(new ActorDeath(rat));
            chat(plugin, ChatMessageType.GAMEMESSAGE, "Your Scurrius kill count is: 40.");
            observe(feature, "Scurrius");
            awaitIdle(http);
            assertTrue(posts.isEmpty());
            assertEquals(2, warnings.size());
        }
        finally
        {
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }
}
