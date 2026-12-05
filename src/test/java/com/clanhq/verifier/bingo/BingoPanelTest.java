package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import net.runelite.client.game.ItemStack;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BingoPanelTest
{
    static final String MANUAL_EVENT = "{\"schema_version\":1,\"event_id\":\"20\","
        + "\"name\":\"Climbing the Ladder\",\"starts_at\":\"2026-12-05T00:00:00Z\","
        + "\"ends_at\":\"2026-12-12T00:00:00Z\",\"items\":[],\"tracking_enabled\":false,"
        + "\"site_url\":\"https://example.com/events/20\"}";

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
            else if (component instanceof Container)
            {
                texts.addAll(labels((Container) component));
            }
        }
        return texts;
    }
}
