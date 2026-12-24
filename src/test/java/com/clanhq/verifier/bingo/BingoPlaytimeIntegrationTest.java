package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.service.ApiDestinationService;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BingoPlaytimeIntegrationTest
{
    @Test
    public void pairedPlayerSendsOnlyEligibleTimeAndRetriesTheSameBatch() throws Exception
    {
        AtomicBoolean enabled = new AtomicBoolean();
        ClanHQVerifierConfig config = new ClanHQVerifierConfig()
        {
            @Override public String apiBaseUrl() { return "https://example.com"; }
            @Override public String installationToken() { return "example-device"; }
            @Override public boolean bingoEnabled() { return true; }
            @Override public boolean bingoPlaytimeEnabled() { return enabled.get(); }
        };
        String manifest = BingoPanelTest.MANUAL_EVENT.replace("\"items\":[]",
            "\"participation\":{\"joined\":true},\"playtime\":{\"event_id\":\"5\","
                + "\"rsn\":\"My Player\",\"players\":[]},\"items\":[]");
        List<Request> uploads = new CopyOnWriteArrayList<>();
        Semaphore loaded = new Semaphore(0);
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
        {
            Request request = chain.request();
            String body = "{}";
            int status = 200;
            switch (request.url().encodedPath())
            {
                case "/api/v1/bingo/manifest": body = manifest; break;
                case "/api/v1/raid-progress": body = "{\"raids\":{}}"; break;
                case "/api/v1/bingo/playtime":
                    uploads.add(request);
                    status = uploads.size() == 1 ? 503 : 200;
                    break;
                default: throw new java.io.IOException("Unexpected request path");
            }
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(status).message("Test response")
                .body(ResponseBody.create(MediaType.parse("application/json"), body)).build();
        }).build();
        BingoFeature feature = new BingoFeature(new BingoApiClient(http, config, new ApiDestinationService()),
            null, () -> false, null, null, null, null, () -> null, loaded::release);
        try
        {
            SwingUtilities.invokeAndWait(feature::startUp);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            long start = Instant.parse("2026-12-05T00:00:00Z").toEpochMilli();
            String rsn = "My Player";
            feature.samplePlaytime(rsn, start, 0);
            feature.samplePlaytime(rsn, start + 1_000, 0);
            feature.stopPlaytime();
            enabled.set(true);
            feature.samplePlaytime(rsn, start - 2_000, 0);
            feature.samplePlaytime(rsn, start - 1_000, 0);
            for (int i = 0; i <= 30; i++)
            {
                feature.samplePlaytime(rsn, start + i * 1_000, i <= 20 ? 0 : 61_000);
            }
            feature.samplePlaytime(rsn, start + 31_000, 0);
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            feature.samplePlaytime(rsn, start + 32_000, 0);
            feature.samplePlaytime(rsn, start + 33_000, 0);
            feature.samplePlaytime("Other", start + 32_000, 0);
            feature.samplePlaytime("Other", start + 33_000, 0);
            feature.stopPlaytime();
            CountDownLatch idle = new CountDownLatch(1);
            http.dispatcher().setIdleCallback(idle::countDown);
            if (http.dispatcher().runningCallsCount() > 0)
            {
                assertTrue(idle.await(5, TimeUnit.SECONDS));
            }
            SwingUtilities.invokeAndWait(feature::toggleTracking);
            assertTrue(loaded.tryAcquire(5, TimeUnit.SECONDS));
            SwingUtilities.invokeAndWait(() -> {});
            feature.samplePlaytime(rsn, start + 34_000, 0);
            feature.samplePlaytime(rsn, start + 35_000, 0);
            enabled.set(false);
            feature.stopPlaytime();
            enabled.set(true);
            feature.stopPlaytime();
            assertEquals(3, uploads.size());
            for (int i = 0; i < uploads.size(); i++)
            {
                Request request = uploads.get(i);
                assertEquals("POST", request.method());
                assertEquals("Bearer example-device", request.header("Authorization"));
                Buffer buffer = new Buffer();
                request.body().writeTo(buffer);
                JsonObject actual = new JsonParser().parse(buffer.readUtf8()).getAsJsonObject();
                assertEquals(5, actual.entrySet().size());
                assertEquals("5", actual.get("event_id").getAsString());
                assertEquals(rsn, actual.get("rsn").getAsString());
                assertEquals(start / 1000 + (i < 2 ? 0 : 30), actual.get("started_at").getAsLong());
                assertEquals(i < 2 ? 20 : 1, actual.get("active_seconds").getAsInt());
                assertEquals(i < 2 ? 10 : 0, actual.get("idle_seconds").getAsInt());
            }
        }
        finally
        {
            SwingUtilities.invokeAndWait(feature::shutDown);
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }
}
