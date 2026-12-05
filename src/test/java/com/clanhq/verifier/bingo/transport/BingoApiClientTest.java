package com.clanhq.verifier.bingo.transport;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import com.clanhq.verifier.service.ApiDestinationService;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class BingoApiClientTest
{
    @Test
    public void reportsPairingFailureWithTheServerReason() throws Exception
    {
        OkHttpClient http = new OkHttpClient.Builder().addInterceptor(chain ->
            new Response.Builder().request(chain.request())
                .protocol(Protocol.HTTP_1_1).code(401).message("Unauthorized")
                .body(ResponseBody.create(MediaType.parse("application/json"),
                    "{\"message\":\"Invalid installation token\"}"))
                .build()).build();
        ClanHQVerifierConfig config = new ClanHQVerifierConfig()
        {
            @Override public String apiBaseUrl() { return "https://example.com"; }
            @Override public String installationToken() { return "test-token"; }
        };
        try
        {
            BingoManifestResult result = new BingoApiClient(http, config,
                new ApiDestinationService()).fetchManifest().get(5, TimeUnit.SECONDS);
            assertFalse(result.getManifest().isPresent());
            assertEquals("Check this device's pairing in Overview. Invalid installation token",
                result.getMessage());
        }
        finally
        {
            http.dispatcher().executorService().shutdownNow();
            http.connectionPool().evictAll();
        }
    }

    @Test
    public void createsVersionedDropPayload()
    {
        BingoDrop drop = new BingoDrop(
            "summer-2026",
            "Mr Dimples",
            new BingoItem(4151, "Abyssal whip", 1, 5),
            2,
            "EVENT",
            "Chambers of Xeric",
            Instant.parse("2026-08-02T03:04:05Z"));

        JsonObject payload = BingoApiClient.payload(drop);

        assertEquals(1, payload.get("schema_version").getAsInt());
        assertEquals("summer-2026", payload.get("event_id").getAsString());
        assertEquals("Mr Dimples", payload.get("rsn").getAsString());
        assertEquals(4151, payload.get("item_id").getAsInt());
        assertEquals(2, payload.get("quantity").getAsInt());
        assertEquals("EVENT", payload.get("source_type").getAsString());
        assertEquals("Chambers of Xeric",
            payload.get("source_name").getAsString());
        assertEquals("2026-08-02T03:04:05Z",
            payload.get("occurred_at").getAsString());
    }
}
