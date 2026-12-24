package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoGearRules;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.daily.ActivityTelemetryDetector;
import com.clanhq.verifier.service.LocalPlayerSnapshotService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.runelite.api.Client;
import net.runelite.api.NPC;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.game.ItemManager;

/** Client-thread gear checks. A carried switch alone never interrupts skill XP. */
final class SoloBingoTracker
{
    interface Status
    {
        void show(BingoManifest active, String label, String reason);
    }

    private static final String COMBAT_HOLD = "Kill, loot and activity credit resumes after 10 clean ticks out of combat.";
    private final BingoApiClient api;
    private final LocalPlayerSnapshotService snapshots;
    private final ItemManager items;
    private final Status status;
    final DripBankObserver bank;
    private boolean bankDirty;
    private Instant nextRefresh = Instant.MIN;
    private String context;
    private final SoloXpSampler xp = new SoloXpSampler();
    private final SoloUnlocks unlocks = new SoloUnlocks();
    private final SoloEncounter encounter;
    private final SoloActivities activities = new SoloActivities();
    private final Map<String, Long> counts = new HashMap<>();
    private final Set<String> activitiesThisTick = new HashSet<>();
    private static final class Report
    {
        final JsonObject body;
        final CompletableFuture<Boolean> approval;

        Report(JsonObject body, CompletableFuture<Boolean> approval)
        {
            this.body = body;
            this.approval = approval;
        }
    }

    private final ArrayDeque<Report> pending = new ArrayDeque<>();
    private boolean retrying;
    private CompletableFuture<Boolean> sending;
    private BingoManifest shown;
    private String label;
    private String message;
    private int lastBlocked;
    private volatile SoloGearWarning gearWarning;
    private String blockedName;
    private int lastCarried;
    private String carriedName;
    private Instant retryAt = Instant.MIN;

    SoloBingoTracker(BingoApiClient api, LocalPlayerSnapshotService snapshots, ItemManager items,
        SoloEncounter encounter, Status status)
    {
        this.api = api;
        this.snapshots = snapshots;
        this.items = items;
        this.encounter = encounter;
        this.status = status;
        this.bank = new DripBankObserver(snapshots == null ? null : snapshots.soloClient(), items);
    }

    synchronized void stop()
    {
        gearWarning = null;
        bank.reset();
        bankDirty = false;
        nextRefresh = Instant.MIN;
        context = null;
        encounter.stop();
        unlocks.clear();
        xp.reset();
        activities.reset();
        activitiesThisTick.clear();
        counts.clear();
        pending.clear();
        retrying = false;
        blockedName = null;
        carriedName = null;
        lastBlocked = 0;
        lastCarried = 0;
        retryAt = Instant.MIN;
        sending = null;
        api.cancelSolo();
        if (shown != null) { display(shown, "Waiting for the registered character."); }
        shown = null;
        label = null;
        message = null;
    }

    private void display(BingoManifest active, String reason)
    {
        display(active, reason == null ? "Tile credit active" : "Tile credit paused", reason);
    }

    private void display(BingoManifest active, String title, String reason)
    {
        if (shown != active || !Objects.equals(label, title) || !Objects.equals(message, reason))
        {
            shown = active;
            label = title;
            message = reason;
            status.show(active, title, reason);
        }
    }

    private String itemName(int id)
    {
        return items == null ? "item " + id : items.getItemComposition(id).getName();
    }

    SoloGearWarning gearWarning() { return gearWarning; }

    private String checkInventory(BingoGearRules rules, String rsn, boolean tick, List<Integer> blockedWorn)
    {
        List<Integer> carried = snapshots.lockedInventoryItems(rsn,
            id -> unlocks.lockedInInventory(id, rules, encounter));
        encounter.observeInventory(carried != null && carried.isEmpty());

        // A backpack update can precede LootReceived. Defer displaying potential
        // unlocks until the next tick, without relaxing the encounter checks.
        List<Integer> visible = carried == null ? List.of() : carried;
        boolean defer = !tick && encounter.justFinishedClean();
        if (defer && !visible.isEmpty())
        {
            visible = new ArrayList<>(visible);
            visible.removeIf(id -> id != lastCarried && rules.canUnlock(id));
        }
        gearWarning = SoloGearWarning.update(gearWarning, blockedWorn, visible, this::itemName);
        if (carried == null) { return "Waiting for your inventory. Stay out of combat."; }
        if (carried.isEmpty())
        {
            lastCarried = 0;
            return null;
        }
        int locked = carried.get(0);
        boolean changed = lastCarried != locked;
        if (changed && defer && rules.canUnlock(locked))
        {
            return "Checking the last drop before your next fight.";
        }
        if (changed) { carriedName = itemName(locked); }
        String warning = "Locked gear in inventory: " + carriedName + ". "
            + (encounter.inCombat() ? "This fight won't count. Bank it before the next fight."
                : "Bank it before combat or kills won't count.");
        if (changed)
        {
            lastCarried = locked;
            snapshots.warnSoloPlayer(warning);
        }
        return warning;
    }

    synchronized List<Integer> check(BingoManifest active, String rsn, Instant now)
    {
        return read(active, rsn, now, false);
    }

    synchronized String context() { return context; }

    // Scope temporary gear to the current activity. Check the scene locally,
    // never send the player's location or a list of nearby NPCs.
    static String activityContext(Client client)
    {
        if (client == null) { return null; }
        if (client.getVarbitValue(VarbitID.PLAYER_IN_GAUNTLET) > 0)
        {
            return client.getVarbitValue(VarbitID.GAUNTLET_CORRUPTED) > 0
                ? "the_corrupted_gauntlet" : "the_gauntlet";
        }
        for (int group : BA_INTERFACES)
        {
            if (client.getWidget(group, 0) != null && !client.getWidget(group, 0).isHidden())
            {
                return "barbarian_assault_wave";
            }
        }
        if (client.getTopLevelWorldView() == null) { return null; }
        for (NPC npc : client.getTopLevelWorldView().npcs())
        {
            if (npc == null || npc.getName() == null) { continue; }
            switch (npc.getName())
            {
                case "Zalcano": return "zalcano";
                case "The Great Guardian":
                case "Great Guardian": return "guardians_of_the_rift";
                case "Verzik Vitur": return "theatre_of_blood";
                default: break;
            }
        }
        return null;
    }

    private static final int[] BA_INTERFACES = {
        InterfaceID.BARBASSAULT_OVER_ATT, InterfaceID.BARBASSAULT_OVER_COL,
        InterfaceID.BARBASSAULT_OVER_HEAL, InterfaceID.BARBASSAULT_OVER_DEF
    };

    private void addContext(JsonObject body)
    {
        if (context != null) { body.addProperty("activity_context", context); }
    }

    private String unavailable(BingoManifest active, String rsn, Instant now)
    {
        if (!api.isSoloEnabled())
        {
            return "Enable Share solo bingo progress in settings for tile credit.";
        }
        if (!active.isJoined() || !active.matchesSoloRsn(rsn))
        {
            return "Log in with the character registered for solo bingo.";
        }
        if (now.isBefore(active.getStartsAt()) || !now.isBefore(active.getEndsAt()))
        {
            return "Outside the solo bingo window.";
        }
        return null;
    }

    private List<Integer> read(BingoManifest active, String rsn, Instant now, boolean tick)
    {
        BingoGearRules server = active.getGearRules();
        String reason = unavailable(active, rsn, now);
        String inventoryWarning = null;
        List<Integer> worn = null;
        if (reason != null)
        {
            gearWarning = null;
            lastCarried = 0;
            unlocks.clear();
            encounter.stop();
        }
        else
        {
            context = server.bank() == null ? null : activityContext(snapshots.soloClient());
            server = server.inActivity(context);
            encounter.bind(active.getEventId(), rsn, server);
            unlocks.reconcile(active, now, encounter, xp);
            BingoGearRules rules = unlocks.localRules(server);
            worn = snapshots.equippedItemIds(rsn);
            List<Integer> blockedWorn = new ArrayList<>();
            if (worn != null)
            {
                for (int id : worn)
                {
                    if (!rules.allows(id)) { blockedWorn.add(id); }
                }
            }
            if (tick && encounter.recovering() && !encounter.scanRecovery(snapshots.soloPlayer()))
            {
                worn = null;
            }
            unlocks.observeWorn(worn, encounter);
            inventoryWarning = checkInventory(server, rsn, tick, blockedWorn);
            encounter.observe(rules, rsn, worn, tick);
            if (!rules.accepts(rsn, worn))
            {
                int blocked = worn == null || blockedWorn.isEmpty() ? 0 : blockedWorn.get(0);
                if (blocked == 0)
                {
                    reason = "Waiting for worn equipment.";
                }
                else
                {
                    if (blocked != lastBlocked)
                    {
                        blockedName = itemName(blocked);
                    }
                    reason = "Remove " + blockedName + ". This fight cannot earn credit.";
                }
                lastBlocked = blocked;
            }
            else if (encounter.recovering())
            {
                reason = "Starting solo tracking. Stay out of combat with allowed gear for "
                    + SoloEncounter.SETTLE_TICKS + " consecutive ticks.";
            }
        }
        if (reason != null)
        {
            xp.reset();
            display(active, reason);
            return null;
        }
        lastBlocked = 0;
        if (encounter.blocked()) { display(active, "XP only", inventoryWarning == null ? COMBAT_HOLD : inventoryWarning); }
        else if (inventoryWarning != null) { display(active, "Kills and loot paused", inventoryWarning); }
        else if (unlocks.pendingName() != null)
        {
            display(active, "Unlock pending", unlocks.pendingName()
                + ". Keep fighting. Credit using this gear waits for ClanHQ.");
        }
        else { display(active, now.isBefore(retryAt) ? "Progress sync failed. Retrying shortly." : null); }
        return worn;
    }

    synchronized void engage(BingoManifest active, String rsn, NPC opponent, Instant now)
    {
        encounter.bind(active.getEventId(), rsn, active.getGearRules());
        encounter.engage(opponent);
        check(active, rsn, now);
    }

    synchronized List<Integer> evidence(BingoManifest active, List<Integer> worn, String source)
    {
        if (encounter.disqualified(source) || !encounter.inventoryPermitsReward(source)) { return null; }
        return encounter.evidence(unlocks.localRules(active.getGearRules().inActivity(context)), worn);
    }

    synchronized CompletableFuture<Boolean> approval(String source) { return unlocks.approval(encounter, source); }

    synchronized void beginUnlock(BingoManifest active, BingoDrop drop)
    {
        if (api.isSoloEnabled()) { unlocks.begin(active, drop, Instant.now()); }
    }

    synchronized void rejectUnlock(BingoDrop drop) { unlocks.reject(drop); }

    synchronized boolean refreshDue(Instant now)
    {
        if (unlocks.refreshDue(now) || (bankDirty && !now.isBefore(nextRefresh)))
        {
            bankDirty = false;
            nextRefresh = now.plusSeconds(3);
            return true;
        }
        return false;
    }

    int cleanStartTicks() { return encounter.cleanStartTicks(); }

    synchronized void chat(BingoManifest active, String rsn, String raw, Instant now)
    {
        String key = SoloKillMessages.key(raw);
        if (key == null)
        {
            activities.chat(raw, (activity, quantity) ->
                report(active, rsn, "activity", activity, quantity, 0, null, now));
            return;
        }
        String mode = "tombs_of_amascut".equals(key) ? SoloKillMessages.mode(raw) : null;
        long count = SoloKillMessages.count(raw);
        String counter = key + "/" + mode;
        if (count <= counts.getOrDefault(counter, 0L)) { return; }
        // Consume the counter even if the fight is blocked. Never infer missed kills.
        counts.put(counter, count);
        report(active, rsn, "kc", key, 1, count, mode, now);
    }

    synchronized void activity(BingoManifest active, String rsn, String key, int quantity, Instant now)
    {
        if (!ActivityTelemetryDetector.supportedActivities().contains(key)
            || "clue_scrolls_all".equals(key) || quantity <= 0) { return; }
        // Don't turn a delayed Collection Log refresh into a batch of wins.
        if (!"tithe_farm_fruit_deposited".equals(key))
        {
            if (!activitiesThisTick.add(key)) { return; }
            quantity = 1;
        }
        report(active, rsn, "activity", key, quantity, 0, null, now);
    }

    private static JsonArray ids(List<Integer> items)
    {
        JsonArray array = new JsonArray();
        items.forEach(array::add);
        return array;
    }

    private void report(BingoManifest active, String rsn, String kind, String key,
        int quantity, long count, String mode, Instant now)
    {
        JsonObject body = new JsonObject();
        body.addProperty("submission_id", UUID.randomUUID().toString());
        body.addProperty("event_id", active.getEventId());
        body.addProperty("rsn", rsn);
        body.addProperty("occurred_at", now.toString());
        body.addProperty("kind", kind);
        body.addProperty("key", key);
        body.addProperty("quantity", quantity);
        if (count > 0) { body.addProperty("count", count); }
        if (mode != null) { body.addProperty("mode", mode); }
        CompletableFuture<Boolean> approved;
        if (active.getGearRules() == null)
        {
            if (unavailable(active, rsn, now) != null) { return; }
            approved = CompletableFuture.completedFuture(true);
        }
        else
        {
            List<Integer> worn = check(active, rsn, now);
            boolean kill = "kc".equals(kind);
            List<Integer> history = kill ? evidence(active, worn, key)
                : encounter.evidence(unlocks.localRules(active.getGearRules().inActivity(context)), worn);
            if (history == null) { return; }
            if (key.equals(context) || ("theatre_of_blood".equals(context) && key.equals("theatre_of_blood_hard_mode")))
            {
                body.addProperty("activity_context", key);
            }
            body.add("equipped_item_ids", ids(worn));
            body.add("encounter_item_ids", ids(history));
            body.addProperty("clean_start_ticks", encounter.cleanStartTicks());
            if (kill) { body.addProperty("inventory_checked", true); }
            approved = approval(kill ? key : null);
        }
        if (pending.size() >= 128)
        {
            display(active, "Progress queue full. This completion could not be sent.");
            return;
        }
        pending.add(new Report(body, approved));
        sendNext(now);
    }

    private static JsonObject itemReport(String source, int id, int amount)
    {
        JsonObject report = new JsonObject();
        report.addProperty("source", source);
        JsonObject changes = new JsonObject();
        changes.addProperty(String.valueOf(id), amount);
        report.add("changes", changes);
        return report;
    }

    synchronized void allocate(BingoManifest active, String rsn, int id, Instant now)
    {
        List<Integer> worn = check(active, rsn, now);
        if (worn != null && active.getGearRules().bank().unlockable(id))
        {
            queueBank(active, rsn, worn, itemReport("allocate", id, 1), approval(null), now);
            sendNext(now);
        }
        else { bankDirty = true; }
    }

    synchronized void equipment(BingoManifest active, String rsn, int id, int amount, String source,
        List<Integer> worn, List<Integer> history, CompletableFuture<Boolean> approved, Instant now)
    {
        JsonObject report = itemReport("equipment", id, amount);
        report.addProperty("source_type", source);
        report.addProperty("inventory_checked", true);
        report.addProperty("clean_start_ticks", encounter.cleanStartTicks());
        report.add("encounter_item_ids", ids(history));
        queueBank(active, rsn, worn, report, approved, now);
        sendNext(now);
    }

    private void queueBank(BingoManifest active, String rsn, List<Integer> worn, JsonObject body,
        CompletableFuture<Boolean> approved, Instant now)
    {
        if (pending.size() >= 128)
        {
            xp.reset();
            display(active, "Progress queue full. Check Drip Bank with an organizer.");
            return;
        }
        body.addProperty("submission_id", UUID.randomUUID().toString());
        body.addProperty("event_id", active.getEventId());
        body.addProperty("rsn", rsn);
        body.addProperty("occurred_at", now.toString());
        body.addProperty("kind", "bank");
        body.add("equipped_item_ids", ids(worn));
        addContext(body);
        pending.add(new Report(body, approved));
    }

    synchronized void tick(BingoManifest active, String rsn, Instant now)
    {
        activitiesThisTick.clear();
        if (active.getGearRules() == null)
        {
            gearWarning = null;
            String reason = unavailable(active, rsn, now);
            if (reason != null)
            {
                xp.reset();
                display(active, reason);
                return;
            }
            display(active, now.isBefore(retryAt) ? "Progress sync failed. Retrying shortly." : null);
            sendNext(now);
            if (pending.isEmpty() && !now.isBefore(retryAt))
            {
                queueXp(xp.sample(active.getEventId(), rsn, snapshots.soloSkillTotals(), now), now);
            }
            return;
        }
        List<Integer> worn = read(active, rsn, now, true);
        if (!api.isSoloEnabled() || !active.isJoined() || !active.getGearRules().matches(rsn)
            || !now.isBefore(active.getEndsAt())) { bank.reset(); return; }
        if (worn == null || active.getGearRules().bank() == null) { bank.reset(); }
        else
        {
            for (JsonObject report : bank.tick(active.getGearRules().bank(), active.getEventId() + "/" + rsn))
            {
                queueBank(active, rsn, worn, report, approval(null), now);
            }
            if (bank.holdXp())
            {
                xp.reset();
                display(active, "XP paused", "Check your skilling tools and supplies in Drip Bank.");
            }
        }
        boolean waiting = pending.stream().anyMatch(r -> !r.body.has("source") || !r.approval.getNow(false));
        sendNext(now);
        if (waiting || worn == null || now.isBefore(retryAt) || unlocks.holdXp()
            || (active.getGearRules().bank() != null && bank.holdXp()) || pending.size() >= 128) { return; }
        queueXp(xp.sample(active.getEventId(), rsn, worn, snapshots.soloSkillTotals(), now), now);
    }

    private void queueXp(JsonObject batch, Instant now)
    {
        if (batch == null) { return; }
        addContext(batch);
        pending.add(new Report(batch, CompletableFuture.completedFuture(true)));
        sendNext(now);
    }

    // A completion can arrive while an XP request is in flight. Keep each immutable
    // observation and its original submission ID through one transient retry.
    private void sendNext(Instant now)
    {
        if (sending != null || pending.isEmpty() || now.isBefore(retryAt)) { return; }
        while (!pending.isEmpty() && pending.getFirst().approval.isDone()
            && !pending.getFirst().approval.getNow(false))
        {
            pending.removeFirst();
        }
        if (pending.isEmpty() || !pending.getFirst().approval.isDone()) { return; }
        CompletableFuture<Boolean> request = api.reportSoloProgress(pending.getFirst().body);
        sending = request;
        request.whenComplete((ok, failure) -> finish(request, Boolean.TRUE.equals(ok), failure != null));
    }

    private synchronized void finish(CompletableFuture<Boolean> request, boolean ok, boolean transientError)
    {
        if (sending != request) { return; }
        sending = null;
        if (transientError && !retrying)
        {
            retrying = true;
            retryAt = Instant.now().plusSeconds(3);
            return;
        }
        retrying = false;
        JsonObject sent = pending.removeFirst().body;
        boolean isBank = sent.has("source");
        if (isBank || (ok && sent.has("count") && sent.has("equipped_item_ids"))) { bankDirty = true; }
        if (!ok && (isBank || sent.has("xp")))
        {
            pending.removeIf(report -> report.body.has("xp"));
            xp.reset();
        }
        if (!ok && sent.has("xp"))
        {
            retryAt = Instant.now().plusSeconds(10);
        }
        sendNext(Instant.now());
    }
}
