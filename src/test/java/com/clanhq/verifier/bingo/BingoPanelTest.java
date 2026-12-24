package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoActivity;
import com.clanhq.verifier.bingo.model.BingoCharacterCheckStatus;
import com.clanhq.verifier.bingo.model.BingoItem;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.DripBankRules;
import com.clanhq.verifier.bingo.service.BingoScreenshotService;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.service.ApiDestinationService;
import com.google.gson.JsonParser;
import java.awt.Component;
import java.awt.Container;
import java.awt.image.BufferedImage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import net.runelite.client.game.ItemStack;
import net.runelite.client.ui.DrawManager;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BingoPanelTest
{
    static final String MANUAL_EVENT = "{\"schema_version\":1,\"event_id\":\"20\","
        + "\"name\":\"Climbing the Ladder\",\"starts_at\":\"2026-12-05T00:00:00Z\","
        + "\"ends_at\":\"2026-12-12T00:00:00Z\",\"items\":[],\"tracking_enabled\":false,"
        + "\"site_url\":\"https://example.com/events/20\"}";

    private static final String ACTIVITY_MANIFEST = MANUAL_EVENT.replace("\"event_id\":\"20\"",
        "\"event_id\":\"private-board-key\",\"activity_event_id\":\"20\"");
    private static final String SOLO_MANIFEST = ACTIVITY_MANIFEST
        .replace("Climbing the Ladder", "Private challenge")
        .replace("2026-12-05", "2020-01-01").replace("2026-12-12", "2099-01-01")
        .replace("\"tracking_enabled\":false", "\"bingo_mode\":\"solo\",\"solo_rsn\":\"Sample RSN\","
            + "\"participation\":{\"joined\":true},\"event_password\":\"Private password\"")
        .replace("\"items\":[]", "\"items\":[{\"item_id\":1,\"name\":\"Private item\",\"minimum_quantity\":1,\"points\":1}]");
    private static final String DROP = "{\"kind\":\"drop\",\"item_name\":\"Hydra claw\","
        + "\"player_name\":\"Sample RSN\",\"team_name\":\"Red Foxes\",\"quantity\":2,"
        + "\"occurred_at\":\"2026-12-06T19:00:00Z\"}";
    private static final String BOARD = "{\"kind\":\"board\",\"item_name\":\"Crystal armour seed\","
        + "\"team_name\":\"Blue Owls\",\"ordinal\":3,\"occurred_at\":\"2026-12-06T18:00:00Z\"}";

    private static String activity(boolean boardAvailable, String... rows)
    {
        return "{\"event_id\":\"20\",\"recent_activity\":[" + String.join(",", rows)
            + "],\"board_available\":" + boardAvailable + "}";
    }

    @Test
    public void sharedCardsPreserveRepeatedDropsAndReplaceTheFeedOnRefresh() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> { });
            BingoActivity feed = BingoActivity.fromJson(activity(true, DROP, DROP, BOARD), "20");
            panel.showActivity(feed, name -> null);
            List<ActivityCard> cards = activityCards(panel);
            assertEquals(3, cards.size());
            for (ActivityCard drop : cards.subList(0, 2))
            {
                List<String> text = labels(drop);
                assertTrue(text.contains("Hydra claw ×2"));
                assertTrue(text.contains("Sample RSN\nRed Foxes"));
                assertTrue(text.contains("Drop"));
            }
            List<String> credit = labels(cards.get(2));
            assertTrue(credit.contains("Board credit #3"));
            assertTrue(credit.contains("Blue Owls"));
            assertFalse(credit.contains("Drop"));

            panel.showActivity(BingoActivity.fromJson(activity(true, BOARD), "20"), name -> null);
            assertEquals(1, activityCards(panel).size());
            assertFalse(labels(panel).contains("Hydra claw ×2"));
        });
    }

    private static List<ActivityCard> activityCards(Container container)
    {
        return components(container, ActivityCard.class);
    }

    private static DripBankRules bankRewards()
    {
        return DripBankRules.parse(new JsonParser().parse(
            "{\"version\":1,\"allowances\":{\"995\":139000},\"unlockable_ids\":[23971,23979],"
            + "\"rewards\":{\"23971\":\"Crystal helm\",\"23979\":\"Crystal legs\",\"23975\":\"Crystal body\"},"
            + "\"reasons\":{\"23971\":\"2/1 armour seeds\",\"23979\":\"2/2 armour seeds\","
            + "\"23975\":\"2/3 armour seeds\"}}").getAsJsonObject());
    }

    private static JButton button(Container panel, String label)
    {
        return components(panel, JButton.class).stream().filter(b -> label.equals(b.getText()))
            .findFirst().orElseThrow();
    }

    private static BingoManifest trackingManifest()
    {
        return new BingoManifest("summer", "Climb & Collect",
            Instant.EPOCH, Instant.parse("2099-01-01T00:00:00Z"), List.of(new BingoItem(1, "Item", 1, 1)),
            BingoCharacterCheckStatus.empty(), "Test Clan", true, "Blue");
    }

    @Test
    public void trackingControlOnlyAppearsDuringJoinedTrackableBingo() throws Exception
    {
        BingoManifest active = trackingManifest();
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            JButton toggle = button(panel, "Pause tracking");
            assertFalse(toggle.isVisible());
            panel.showManifest(active);
            assertTrue(toggle.isVisible());
            panel.updateTrackingControl(active, false, active.getStartsAt().minusSeconds(1));
            assertFalse(toggle.isVisible());
            panel.updateTrackingControl(active, false, active.getStartsAt());
            assertTrue(toggle.isVisible());
            panel.setTrackingPaused(true);
            assertTrue(button(panel, "Resume tracking").isVisible());
            panel.updateTrackingControl(active, false, active.getEndsAt());
            assertFalse(toggle.isVisible());
            panel.showManifest(new BingoManifest("other", "Other", active.getStartsAt(), active.getEndsAt(),
                List.of(new BingoItem(1, "Item", 1, 1))));
            assertFalse(toggle.isVisible());
            panel.showManifest(new BingoManifest("manual", "Manual", active.getStartsAt(), active.getEndsAt(),
                List.of(), BingoCharacterCheckStatus.empty(), "Test Clan", true, "Blue"));
            assertFalse(toggle.isVisible());
            panel.showManifest(active);
            assertTrue(toggle.isVisible());
            panel.showManifestError("No active Bingo", null);
            assertFalse(toggle.isVisible());
        });
    }

    @Test
    public void pauseAndResumeStayAvailableAcrossRefreshAndGearUpdates() throws Exception
    {
        BingoManifest manifest = trackingManifest();
        SwingUtilities.invokeAndWait(() ->
        {
            List<String> actions = new ArrayList<>();
            BingoPanel panel = new BingoPanel(() -> actions.add("refresh"), () -> actions.add("toggle"));
            panel.showManifest(manifest);
            button(panel, "Pause tracking").doClick(0);
            panel.setTrackingPaused(true);
            assertTrue(labels(panel).contains("Tracking: Paused"));
            assertFalse(labels(panel).contains("Tracking: Active"));
            button(panel, "Refresh").doClick(0);
            panel.setLoading();
            assertTrue(labels(panel).contains("Tracking: Paused"));
            assertTrue(button(panel, "Resume tracking").isEnabled());
            panel.showManifestError("Board offline", null);
            assertTrue(labels(panel).contains("Tracking: Paused"));
            assertTrue(labels(panel).stream().anyMatch(text -> text.contains("Board offline")));

            panel.showManifest(manifest);
            panel.showSoloStatus(manifest, "Tile credit paused", "Check your gear");
            panel.showActivity(BingoActivity.fromJson(activity(true, DROP), "20"), name -> null);
            List<String> paused = labels(panel);
            assertTrue(paused.containsAll(List.of("Tracking: Paused", "Team: Blue", "Hydra claw ×2")));
            assertTrue(paused.stream().anyMatch(text -> text.contains("tracking is paused")));
            assertFalse(paused.stream().anyMatch(text -> text.contains("Check your gear")
                || text.contains("Ready to track") || text.contains("Tracking: Active")));

            button(panel, "Resume tracking").doClick(0);
            assertEquals(List.of("toggle", "refresh", "toggle"), actions);
            panel.setTrackingPaused(false);
            panel.showManifest(manifest);
            assertTrue(button(panel, "Pause tracking").isEnabled());
            assertTrue(labels(panel).contains("Tracking: Active"));
        });
    }

    @Test
    public void pausingDiscardsBankConfirmationsAndHidesPlaytimeUntilResume() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            List<Integer> requested = new ArrayList<>();
            panel.showManifest(withPlaytime(), true);
            BingoPlaytimePanel section = components(panel, BingoPlaytimePanel.class).get(0);
            components(section, JToggleButton.class).get(0).doClick(0);
            panel.showBank(bankRewards(), requested::add);
            button(panel, "Unlock gear…").doClick(0);
            JButton pending = button(panel, "Confirm");

            panel.setTrackingPaused(true);
            pending.doClick(0);
            assertTrue(requested.isEmpty());
            assertFalse(section.isVisible());
            assertTrue(components(panel, JComboBox.class).isEmpty());
            panel.showManifest(withPlaytime(), true);
            panel.showBank(bankRewards(), requested::add);
            assertFalse(section.isVisible());
            assertFalse(labels(panel).stream().anyMatch(text -> text.contains("Sharing is on.")));
            assertTrue(components(panel, JComboBox.class).isEmpty());

            panel.setTrackingPaused(false);
            panel.showManifest(withPlaytime(), true);
            panel.showBank(bankRewards(), requested::add);
            assertTrue(section.isVisible());
            assertTrue(labels(panel).contains("Drip Bank · 2 ready"));
        });
    }

    @Test
    public void bankShowsProgressAndRequiresConfirmationForTheSelectedReward() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            List<Integer> requested = new ArrayList<>();
            panel.showBank(bankRewards(), requested::add);
            JComboBox<?> choices = components(panel, JComboBox.class).get(0);
            assertEquals(3, choices.getItemCount());
            assertTrue(labels(panel).contains("Drip Bank · 2 ready"));
            assertTrue(labels(panel).contains("139,000 eligible GP"));
            assertTrue(choices.getSelectedItem().toString().contains("Crystal helm"));
            choices.setSelectedIndex(2);
            assertTrue(labels(panel).stream().anyMatch(s -> s.contains("2/3 armour seeds")));
            JButton unlock = button(panel, "Unlock gear…");
            assertFalse(unlock.isEnabled());
            choices.setSelectedIndex(1);
            assertTrue(unlock.isEnabled());
            unlock.doClick(0);
            assertFalse(choices.isEnabled());
            assertTrue(labels(panel).stream().anyMatch(s -> s.contains("unlock Crystal legs")));
            assertTrue(labels(panel).stream().anyMatch(s -> s.contains("2/2 armour seeds")));
            button(panel, "Cancel").doClick(0);
            assertTrue(choices.isEnabled());
            assertTrue(requested.isEmpty());
            unlock.doClick(0);
            JButton confirm = button(panel, "Confirm");
            confirm.doClick(0);
            confirm.doClick(0);
            assertEquals(List.of(23979), requested);
            assertFalse(confirm.isEnabled());
        });
    }

    @Test
    public void bankDiscardsOpenConfirmationsOnUpdateOrLossOfEligibility() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            List<Integer> requested = new ArrayList<>();
            panel.showBank(bankRewards(), requested::add);
            button(panel, "Unlock gear…").doClick(0);
            JButton stale = button(panel, "Confirm");
            panel.showBank(bankRewards(), requested::add);
            stale.doClick(0);
            assertFalse(button(panel, "Confirm").isVisible());
            button(panel, "Unlock gear…").doClick(0);
            JButton pending = button(panel, "Confirm");
            panel.showBank(null, null);
            pending.doClick(0);
            assertTrue(requested.isEmpty());
            assertTrue(components(panel, JComboBox.class).isEmpty());
            panel.showBank(bankRewards(), requested::add);
            panel.showManifestError("Unavailable", null);
            assertTrue(components(panel, JComboBox.class).isEmpty());
            panel.showBank(bankRewards(), requested::add);
            panel.showManifest(BingoManifest.fromJson(MANUAL_EVENT));
            assertTrue(components(panel, JComboBox.class).isEmpty());
            panel.showBank(DripBankRules.parse(new JsonParser().parse(
                "{\"version\":2,\"allowances\":{},\"review_ids\":[995]}").getAsJsonObject()), requested::add);
            assertTrue(components(panel, JComboBox.class).isEmpty());
            assertTrue(labels(panel).contains("0 eligible GP"));
            assertTrue(labels(panel).contains("GP gain awaiting review"));
        });
    }

    private static <T> List<T> components(Container container, Class<T> type)
    {
        List<T> matches = new ArrayList<>();
        for (Component component : container.getComponents())
        {
            if (type.isInstance(component))
            {
                matches.add(type.cast(component));
            }
            else if (component instanceof Container)
            {
                matches.addAll(components((Container) component, type));
            }
        }
        return matches;
    }

    private static BingoManifest withPlaytime(String... rows)
    {
        return BingoManifest.fromJson(ACTIVITY_MANIFEST.replace("\"items\":[]",
            "\"items\":[],\"playtime\":{\"event_id\":\"20\",\"rsn\":\"Mr Dimples\","
                + "\"players\":[" + String.join(",", rows) + "]}"));
    }

    @Test
    public void playtimeExpandsInActiveTimeOrderAndClearsWhenUnavailable() throws Exception
    {
        String idle = "{\"rsn\":\"Idle player\",\"active_seconds\":10,\"idle_seconds\":400000,"
            + "\"total_seconds\":400010}";
        String active = "{\"rsn\":\"Mr Dimples\",\"active_seconds\":360061,\"idle_seconds\":62,"
            + "\"total_seconds\":360123}";
        BingoManifest shared = withPlaytime(idle, active, idle.replace("Idle player", "Alpha"),
            idle.replace("Idle player", "Beta"), idle.replace("Idle player", "WWWWWWWWWWWW"));
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            BingoPlaytimePanel section = components(panel, BingoPlaytimePanel.class).get(0);
            assertFalse(section.isVisible());
            panel.showManifest(shared);
            assertTrue(section.isVisible());
            JToggleButton toggle = components(section, JToggleButton.class).get(0);
            assertTrue(toggle.getText().contains("Playtime (5)"));
            assertFalse(labels(section).contains("Mr Dimples"));
            toggle.doClick(0);
            List<String> text = labels(section);
            assertTrue(text.stream().anyMatch(value -> value.contains("Share bingo playtime")));
            assertTrue(text.containsAll(List.of("Mr Dimples", "Play", "Idle", "Total",
                "100:01:01", "00:01:02", "100:02:03", "Idle player", "WWWWWWWWWWWW")));
            assertTrue(text.indexOf("Mr Dimples") < text.indexOf("Idle player"));
            assertEquals(1, components(section, JScrollPane.class).size());
            panel.showManifest(withPlaytime(), true);
            assertTrue(labels(section).stream().anyMatch(value -> value.contains("Sharing is on.")));
            assertTrue(labels(section).contains("No one has shared playtime yet."));
            assertFalse(labels(section).contains("Mr Dimples"));
            panel.showManifest(shared);
            toggle.doClick(0);
            assertFalse(labels(section).contains("Idle player"));
            toggle.doClick(0);
            panel.showManifestError("Unavailable", null);
            assertFalse(section.isVisible());
            assertFalse(labels(section).contains("Idle player"));
            panel.showManifest(shared);
            panel.showManifest(BingoManifest.fromJson(MANUAL_EVENT));
            assertFalse(section.isVisible());
            assertFalse(labels(section).contains("Mr Dimples"));
        });
    }

    @Test
    public void manualBingoShowsSharedActivityAndRejectsAnotherEventsFeed() throws Exception
    {
        try (ActivitySession session = new ActivitySession())
        {
            session.feed = activity(true, DROP, BOARD);
            String panel = session.render(session.feature::startUp);
            for (String label : List.of("Bingo Activity", "Hydra claw ×2", "Sample RSN",
                "Red Foxes", "Crystal armour seed", "Board credit #3", "Blue Owls"))
            {
                assertTrue(label + " missing from " + panel, panel.contains(label));
            }

            session.manifest = ACTIVITY_MANIFEST.replace("\"activity_event_id\":\"20\"",
                "\"activity_event_id\":\"21\"");
            String next = session.render(session.feature::refreshAll);
            assertTrue(next, next.contains("Bingo Activity is temporarily unavailable"));
            assertFalse(next, next.contains("Hydra claw"));
            assertFalse(next, next.contains("Blue Owls"));
            assertEquals(List.of("GET 20", "GET 21"), session.requests);
        }
    }

    @Test
    public void distinguishesEmptyAndUnavailableFeedsAndHandlesLegacyManifests() throws Exception
    {
        try (ActivitySession session = new ActivitySession())
        {
            session.feed = activity(true);
            String empty = session.render(session.feature::startUp);
            assertTrue(empty, empty.contains("No drops recorded for this bingo yet"));

            session.feed = activity(false, DROP);
            String partial = session.render(session.feature::refreshAll);
            assertTrue(partial, partial.contains("Board updates are temporarily unavailable"));
            assertTrue(partial, partial.contains("Sample RSN"));
            assertFalse(partial, partial.contains("No drops recorded"));

            session.status = 503;
            String failed = session.render(session.feature::refreshAll);
            assertTrue(failed, failed.contains("Bingo Activity is temporarily unavailable"));
            assertFalse(failed, failed.contains("No drops recorded"));

            session.manifest = MANUAL_EVENT.replace("\"event_id\":\"20\"", "\"event_id\":\"private-only\"");
            String legacy = session.render(session.feature::refreshAll);
            assertTrue(legacy, legacy.contains("Activity is unavailable for this bingo"));
            assertEquals(List.of("GET 20", "GET 20", "GET 20"), session.requests);
        }
    }

    @Test
    public void pauseDiscardsPendingScreenshotEvenAfterResume() throws Exception
    {
        DrawManager draws = new DrawManager();
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        BingoScreenshotService screenshots = new BingoScreenshotService(draws, executor, () -> "Sample RSN");
        try (ActivitySession session = new ActivitySession(screenshots))
        {
            session.manifest = MANUAL_EVENT.replace("\"tracking_enabled\":false", "\"tracking_enabled\":true")
                .replace("\"items\":[]", "\"items\":[{\"item_id\":1,\"name\":\"Item\",\"minimum_quantity\":1,\"points\":1}]");
            BingoFeature feature = session.feature;
            session.render(feature::startUp);
            List<ItemStack> loot = List.of(new ItemStack(1, 1));
            feature.onLoot("Sample RSN", "NPC", "Before break", loot);
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            feature.onLoot("Sample RSN", "NPC", "During break", loot);
            session.render(feature::toggleTracking);
            feature.onLoot("Sample RSN", "NPC", "After break", loot);
            // All pending frame callbacks fire only after tracking has resumed.
            draws.processDrawComplete(() -> new BufferedImage(400, 160, BufferedImage.TYPE_INT_RGB));
            executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
            CountDownLatch idle = new CountDownLatch(1);
            session.http.dispatcher().setIdleCallback(idle::countDown);
            if (session.http.dispatcher().runningCallsCount() > 0)
            {
                assertTrue(idle.await(5, TimeUnit.SECONDS));
            }
            assertEquals(List.of("After break"), session.submittedSources);
        }
        finally
        {
            executor.shutdownNow();
        }
    }

    @Test
    public void logoutAndOptOutDiscardPendingPrivateScreenshotsEvenAfterRejoining() throws Exception
    {
        DrawManager draws = new DrawManager();
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        BingoScreenshotService screenshots = new BingoScreenshotService(draws, executor, () -> "Sample RSN");
        try (ActivitySession session = new ActivitySession(screenshots))
        {
            session.manifest = SOLO_MANIFEST;
            session.feed = activity(true, DROP);
            session.sharing = true;
            BingoFeature feature = session.feature;
            assertFalse(session.render(feature::startUp).contains("Private"));
            assertTrue(session.requests.isEmpty());
            feature.setAccount("Sample RSN");
            session.render(feature::refreshManifest);
            List<ItemStack> loot = List.of(new ItemStack(1, 1));
            feature.onLoot("Sample RSN", "NPC", "Before break", loot);
            feature.setAccount(null);
            assertNull(feature.getOverlayManifest());
            assertEquals(Boolean.TRUE, session.manifestsLoaded.poll(5, TimeUnit.SECONDS));
            assertFalse(session.panelText().contains("Private"));
            feature.setAccount("Sample RSN");
            session.render(feature::refreshManifest);
            feature.onLoot("Sample RSN", "NPC", "During break", loot);
            session.sharing = false;
            feature.stopSolo();
            assertFalse(feature.trackingSolo("Sample RSN"));
            assertFalse(session.panelText().contains("Private item"));
            session.sharing = true;
            session.render(feature::refreshManifest);
            feature.onLoot("Sample RSN", "NPC", "After break", loot);
            draws.processDrawComplete(() -> new BufferedImage(400, 160, BufferedImage.TYPE_INT_RGB));
            executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
            session.panelText();
            assertEquals(List.of("After break"), session.submittedSources);
        }
        finally
        {
            executor.shutdownNow();
        }
    }

    @Test
    public void privateBoardRevocationClearsOverlayFeedAndManualDrops() throws Exception
    {
        try (ActivitySession session = new ActivitySession())
        {
            BingoFeature feature = session.feature;
            feature.setAccount("Sample_RSN");
            session.manifest = SOLO_MANIFEST;
            session.feed = activity(true, DROP);
            session.sharing = true;
            session.manual = true;
            session.render(feature::startUp);
            assertEquals("1", session.manifestCapability);
            assertNull(session.activityCapability);
            for (int code : List.of(401, 403, 404))
            {
                assertEquals("Private password", feature.getOverlayManifest().getEventPassword());
                feature.onLoot("Sample RSN", "NPC", "Guard", List.of(new ItemStack(1, 1)));
                String before = session.panelText();
                assertTrue(before, before.contains("Private item"));
                assertTrue(before, before.contains("Hydra claw"));
                session.manifestStatus = code;
                String cleared = session.render(() -> feature.refreshManifest(true));
                assertNull(feature.getOverlayManifest());
                assertNull(feature.getManifest());
                assertFalse(cleared, cleared.contains("Private"));
                assertFalse(cleared, cleared.contains("Hydra claw"));
                session.manifestStatus = 200;
                session.render(feature::refreshManifest);
            }
            session.manifest = SOLO_MANIFEST.replace("private-board-key", "second-board")
                .replace("Private challenge", "Second board");
            String changed = session.render(() -> feature.refreshManifest(true));
            assertTrue(changed, changed.contains("Second board"));
            assertFalse(changed, changed.contains("Hydra claw"));
            session.manifest = "{}";
            assertFalse(session.render(() -> feature.refreshManifest(true)).contains("Second board"));
            assertNull(feature.getOverlayManifest());
            session.manifest = SOLO_MANIFEST;
            session.render(feature::refreshManifest);
            assertFalse(session.render(() -> feature.setAccount("Other")).contains("Private"));
            assertNull(feature.getManifest());
            assertFalse(session.render(feature::refreshManifest).contains("Private"));
            feature.setAccount("Sample RSN");
            assertNull(feature.getOverlayManifest());
            session.render(feature::refreshManifest);
            assertNotNull(feature.getOverlayManifest());
            session.manifest = SOLO_MANIFEST.replace("\"joined\":true", "\"joined\":false");
            assertFalse(session.render(feature::refreshManifest).contains("Private"));
            assertNull(feature.getManifest());
            session.manifest = MANUAL_EVENT.replace("2026-12-12", "2099-01-01")
                .replace("\"items\":[]", "\"items\":[],\"bingo_mode\":\"solo\",\"participation\":{\"joined\":true}");
            assertFalse(session.render(feature::refreshManifest).contains("Climbing the Ladder"));
            assertNull(feature.getManifest());
        }
    }

    @Test
    public void temporaryFailureExpiresPrivateAccessButPreservesStandardBoard() throws Exception
    {
        try (ActivitySession session = new ActivitySession())
        {
            BingoFeature feature = session.feature;
            feature.setAccount("Sample RSN");
            session.manifest = SOLO_MANIFEST;
            session.feed = activity(true, DROP);
            session.render(feature::startUp);
            assertFalse(feature.trackingSolo("Sample RSN")); // No sharing consent.
            session.manifestStatus = 503;
            SwingUtilities.invokeAndWait(() -> feature.refreshManifest(true));
            assertTrue(session.panelText().contains("Private challenge"));
            Instant now = Instant.now();
            assertFalse(session.render(() -> feature.checkPrivateAccess(now.plusSeconds(61))).contains("Hydra claw"));
            assertNull(feature.getManifest());
            assertNull(feature.getOverlayManifest());
            session.manifestStatus = 200;
            session.manifest = MANUAL_EVENT.replace("2026-12-12", "2099-01-01");
            session.render(feature::refreshManifest);
            session.manifestStatus = 503;
            SwingUtilities.invokeAndWait(() -> feature.refreshManifest(true));
            assertTrue(session.panelText().contains("Climbing the Ladder"));
            SwingUtilities.invokeAndWait(() -> feature.checkPrivateAccess(now.plusSeconds(600)));
            assertNotNull(feature.getOverlayManifest());
        }
    }

    private static final class ActivitySession implements AutoCloseable
    {
        final List<String> requests = new CopyOnWriteArrayList<>();
        final List<String> submittedSources = new CopyOnWriteArrayList<>();
        final LinkedBlockingQueue<Boolean> manifestsLoaded = new LinkedBlockingQueue<>();
        final OkHttpClient http;
        final BingoFeature feature;
        volatile String manifest = ACTIVITY_MANIFEST;
        volatile String feed;
        volatile int status = 200;
        volatile int manifestStatus = 200;
        volatile boolean sharing;
        volatile boolean manual;
        volatile String manifestCapability;
        volatile String activityCapability;

        ActivitySession()
        {
            this(null);
        }

        ActivitySession(BingoScreenshotService screenshots)
        {
            ClanHQVerifierConfig config = new ClanHQVerifierConfig()
            {
                @Override public String apiBaseUrl() { return "https://example.com"; }
                @Override public String installationToken() { return "example-device"; }
                @Override public boolean bingoEnabled() { return true; }
                @Override public boolean bingoSoloEnabled() { return sharing; }
            };
            http = new OkHttpClient.Builder().addInterceptor(chain ->
            {
                String body;
                int code = 200;
                switch (chain.request().url().encodedPath())
                {
                    case "/api/v1/bingo/manifest":
                        manifestCapability = chain.request().header("X-ClanHQ-Individual-Bingo");
                        body = manifest;
                        code = manifestStatus;
                        break;
                    case "/api/v1/bingo/drops":
                        okio.Buffer data = new okio.Buffer();
                        chain.request().body().writeTo(data);
                        String payload = data.readUtf8();
                        for (String source : List.of("Before break", "During break", "After break"))
                        {
                            if (payload.contains(source)) { submittedSources.add(source); }
                        }
                        body = "{}";
                        break;
                    case "/api/v1/raid-progress": body = "{\"raids\":{}}"; break;
                    case "/api/v1/bingo/activity":
                        activityCapability = chain.request().header("X-ClanHQ-Individual-Bingo");
                        requests.add(chain.request().method() + " "
                            + chain.request().url().queryParameter("event_id"));
                        code = status;
                        body = feed;
                        break;
                    default: throw new java.io.IOException("Unexpected request path");
                }
                return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(code).message("Test response")
                    .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
            }).build();
            feature = new BingoFeature(new BingoApiClient(http, config, new ApiDestinationService()),
                screenshots, () -> screenshots != null, null, null, null, null,
                () -> manual ? ClanHQVerifierConfig.BingoSubmitMode.MANUAL_CONFIRM : ClanHQVerifierConfig.BingoSubmitMode.AUTOMATIC,
                () -> manifestsLoaded.add(true));
        }

        String render(Runnable load) throws Exception
        {
            SwingUtilities.invokeAndWait(load);
            assertEquals("Manifest did not load", Boolean.TRUE, manifestsLoaded.poll(5, TimeUnit.SECONDS));
            // The manifest callback schedules the activity request on the Swing thread.
            SwingUtilities.invokeAndWait(() -> {});
            return panelText();
        }

        String panelText() throws Exception
        {
            CountDownLatch idle = new CountDownLatch(1);
            http.dispatcher().setIdleCallback(idle::countDown);
            if (http.dispatcher().runningCallsCount() > 0)
            {
                assertTrue("Activity request did not finish", idle.await(5, TimeUnit.SECONDS));
            }
            AtomicReference<String> text = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> text.set(String.join("\n", labels(feature.getPanel()))));
            return text.get();
        }

        @Override
        public void close() throws Exception
        {
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    public void pairedPlayerLoadsManualEventWithoutCollectingCharacterOrDropEvidence() throws Exception
    {
        ClanHQVerifierConfig config = new ClanHQVerifierConfig()
        {
            @Override public String apiBaseUrl() { return "https://example.com"; }
            @Override public String installationToken() { return "example-device"; }
        };
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
        {
            String body = chain.request().url().encodedPath().equals("/api/v1/bingo/manifest")
                ? MANUAL_EVENT : "{\"raids\":{}}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK")
                .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        CountDownLatch loaded = new CountDownLatch(1);
        BingoFeature feature = new BingoFeature(new BingoApiClient(http, config,
            new ApiDestinationService()), null,
            () -> { throw new AssertionError("Unexpected screenshot request"); },
            null, null, null, null,
            () -> { throw new AssertionError("Unexpected drop submission"); }, loaded::countDown);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.await(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() ->
            {
                assertTrue(labels(feature.getPanel()).stream().anyMatch(text -> text.contains("Climbing the Ladder")));
                assertTrue(labels(feature.getPanel()).contains("Tracking: Inactive"));
                assertFalse(feature.getManifest().isTrackingEnabled());
                feature.onLoot("Player", "NPC", "Guard", List.of(new ItemStack(1, 1)));
                feature.submitCharacter();
                assertTrue(labels(feature.getPanel()).stream().anyMatch(text -> text.contains("require a Bingo board with tracking enabled")));
            });
        }
        finally
        {
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    public void showsWhatIsKnownBeforeAndAfterManifestLoads() throws Exception
    {
        BingoManifest manifest = trackingManifest();
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            assertTrue(labels(panel).contains("RSVP: Unknown"));
            panel.setLoading();
            assertFalse(labels(panel).contains("No active Bingo"));

            panel.showManifest(manifest);
            List<String> loaded = labels(panel);
            assertTrue(loaded.stream().anyMatch(text -> text.contains("Climb &amp; Collect")));
            assertTrue(loaded.contains("Joined"));
            assertTrue(loaded.contains("Team: Blue"));
            assertTrue(loaded.contains("Tracking: Active"));

            panel.showManifest(BingoManifest.fromJson(MANUAL_EVENT));
            List<String> manual = labels(panel);
            assertTrue(manual.stream().anyMatch(text -> text.contains("Climbing the Ladder")));
            assertTrue(manual.contains("RSVP: Unknown"));
            assertTrue(manual.contains("Team: Unknown"));
            assertTrue(manual.contains("Tracking: Inactive"));

            panel.showManifestError("Bingo is not enabled", null);
            List<String> failed = labels(panel);
            assertTrue(failed.contains("Bingo board unavailable"));
            assertTrue(failed.stream().anyMatch(text -> text.contains("Bingo is not enabled")));
            assertTrue(failed.contains("RSVP: Unknown"));
            assertTrue(failed.contains("Team: Unknown"));
            assertFalse(failed.contains("No active Bingo"));
            assertFalse(failed.contains("Team: Blue"));

            panel.showManifestError("No active Bingo is available", null);
            assertTrue(labels(panel).stream().anyMatch(text -> text.contains("No active Bingo is available")));
        });
    }

    private static List<String> labels(Container container)
    {
        List<String> texts = new ArrayList<>();
        for (Component component : container.getComponents())
        {
            if (component instanceof JLabel)
            {
                texts.add(((JLabel) component).getText());
            }
            else if (component instanceof JTextArea)
            {
                texts.add(((JTextArea) component).getText());
            }
            else if (component instanceof Container)
            {
                texts.addAll(labels((Container) component));
            }
        }
        return texts;
    }
}
