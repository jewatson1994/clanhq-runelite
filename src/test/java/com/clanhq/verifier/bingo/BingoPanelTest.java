package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoActivity;
import com.clanhq.verifier.bingo.model.BingoCharacterCheckStatus;
import com.clanhq.verifier.bingo.model.BingoItem;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.service.ApiDestinationService;
import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.JLabel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JToggleButton;
import javax.swing.SwingUtilities;
import net.runelite.client.game.ItemStack;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BingoPanelTest
{
    static final String MANUAL_EVENT = "{\"schema_version\":1,\"event_id\":\"20\","
        + "\"name\":\"Climbing the Ladder\",\"starts_at\":\"2026-12-05T00:00:00Z\","
        + "\"ends_at\":\"2026-12-12T00:00:00Z\",\"items\":[],\"tracking_enabled\":false,"
        + "\"site_url\":\"https://example.com/events/20\"}";

    private static final String ACTIVITY_MANIFEST = MANUAL_EVENT.replace("\"event_id\":\"20\"",
        "\"event_id\":\"private-board-key\",\"activity_event_id\":\"20\"");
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

    private static final class ActivitySession implements AutoCloseable
    {
        final List<String> requests = new CopyOnWriteArrayList<>();
        final LinkedBlockingQueue<Boolean> manifestsLoaded = new LinkedBlockingQueue<>();
        final OkHttpClient http;
        final BingoFeature feature;
        volatile String manifest = ACTIVITY_MANIFEST;
        volatile String feed;
        volatile int status = 200;

        ActivitySession()
        {
            ClanHQVerifierConfig config = new ClanHQVerifierConfig()
            {
                @Override public String apiBaseUrl() { return "https://example.com"; }
                @Override public String installationToken() { return "example-device"; }
            };
            http = new OkHttpClient.Builder().addInterceptor(chain ->
            {
                String body;
                int code = 200;
                switch (chain.request().url().encodedPath())
                {
                    case "/api/v1/bingo/manifest": body = manifest; break;
                    case "/api/v1/raid-progress": body = "{\"raids\":{}}"; break;
                    case "/api/v1/bingo/activity":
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
                null, () -> false, null, null, null, null, () -> null, () -> manifestsLoaded.add(true));
        }

        String render(Runnable load) throws Exception
        {
            SwingUtilities.invokeAndWait(load);
            assertEquals("Manifest did not load", Boolean.TRUE, manifestsLoaded.poll(5, TimeUnit.SECONDS));
            // The manifest callback schedules the activity request on the Swing thread.
            SwingUtilities.invokeAndWait(() -> {});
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
        BingoManifest manifest = new BingoManifest("summer", "Climb & Collect",
            Instant.EPOCH, Instant.EPOCH.plusSeconds(60), List.of(new BingoItem(1, "Item", 1, 1)),
            BingoCharacterCheckStatus.empty(), "Test Clan", true, "Blue");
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
