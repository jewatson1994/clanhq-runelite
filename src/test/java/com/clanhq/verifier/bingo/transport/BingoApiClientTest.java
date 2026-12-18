package com.clanhq.verifier.bingo.transport;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import com.clanhq.verifier.service.ApiDestinationService;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Protocol;
import okhttp3.Response;
import okhttp3.ResponseBody;
import okio.Buffer;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class BingoApiClientTest
{
    private final BingoDrop drop = new BingoDrop(
        "summer-2026",
        "Mr Dimples",
        new BingoItem(4151, "Abyssal whip", 1, 5),
        2,
        "EVENT",
        "Chambers of Xeric",
        Instant.parse("2026-08-02T03:04:05Z"));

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
    public void matchesScreenshotAttachmentToEncodedFormat() throws IOException
    {
        assertAttachment(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n', 0},
            "bingo-drop.png", "image/png");
        assertAttachment(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff},
            "bingo-drop.jpg", "image/jpeg");
        assertEquals("application/json; charset=utf-8",
            BingoApiClient.dropBody(drop, null).contentType().toString());
    }

    private void assertAttachment(byte[] screenshot, String filename, String mimeType) throws IOException
    {
        MultipartBody body = (MultipartBody) BingoApiClient.dropBody(drop, screenshot);
        assertEquals(2, body.size());
        assertEquals("form-data; name=\"payload\"", body.part(0).headers().get("Content-Disposition"));
        MultipartBody.Part attachment = body.part(1);
        assertEquals("form-data; name=\"screenshot\"; filename=\"" + filename + "\"",
            attachment.headers().get("Content-Disposition"));
        assertEquals(mimeType, attachment.body().contentType().toString());
        Buffer buffer = new Buffer();
        attachment.body().writeTo(buffer);
        assertArrayEquals(screenshot, buffer.readByteArray());
    }

    @Test
    public void createsVersionedDropPayload()
    {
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
