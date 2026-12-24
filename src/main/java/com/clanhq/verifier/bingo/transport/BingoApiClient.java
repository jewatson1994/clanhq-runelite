package com.clanhq.verifier.bingo.transport;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoActivity;
import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoCharacterSubmission;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.RaidProgress;
import com.clanhq.verifier.service.ApiDestinationService;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

public final class BingoApiClient
{
    private static final MediaType JSON =
        MediaType.parse("application/json; charset=utf-8");
    private static final MediaType JPEG = MediaType.parse("image/jpeg");
    private static final MediaType PNG = MediaType.parse("image/png");
    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};
    private final OkHttpClient httpClient;
    private final ClanHQVerifierConfig config;
    private final ApiDestinationService destinationService;
    private final Deque<Request> playtimeQueue = new ArrayDeque<>();
    private Call playtimeCall;
    private final Set<Call> privateCalls = new HashSet<>();
    private Instant privateUntil;
    private Runnable accessDenied;

    public BingoApiClient(OkHttpClient httpClient,
        ClanHQVerifierConfig config,
        ApiDestinationService destinationService)
    {
        this.httpClient = httpClient;
        this.config = config;
        this.destinationService = destinationService;
    }

    public CompletableFuture<BingoManifestResult> fetchManifest()
    {
        CompletableFuture<BingoManifestResult> future =
            new CompletableFuture<>();
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null)
        {
            future.complete(new BingoManifestResult(null,
                "Check the ClanHQ API URL in settings and the pairing in Overview."));
            return future;
        }
        Request request = request(baseUrl + "/api/v1/bingo/manifest")
            .header("X-ClanHQ-Individual-Bingo", "1")
            .header("Cache-Control", "no-cache, no-store")
            .get()
            .build();
        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                future.complete(new BingoManifestResult(null,
                    "ClanHQ could not be reached.", null, true));
            }

            @Override
            public void onResponse(Call call, Response response)
                throws IOException
            {
                try (Response closeable = response)
                {
                    String body = response.body() == null
                        ? "" : response.body().string();
                    if (!response.isSuccessful())
                    {
                        String message = responseMessage(body, response.code());
                        if (response.code() == 401)
                        {
                            message = "Check this device's pairing in Overview. " + message;
                        }
                        future.complete(new BingoManifestResult(null, message,
                            responseSiteUrl(body), response.code() >= 500
                                || response.code() == 408 || response.code() == 429));
                        return;
                    }
                    future.complete(new BingoManifestResult(
                        BingoManifest.fromJson(body),
                        "Bingo board loaded."));
                }
                catch (IOException | RuntimeException exception)
                {
                    future.complete(new BingoManifestResult(null,
                        "ClanHQ returned an invalid Bingo board."));
                }
            }
        });
        return future;
    }

    public CompletableFuture<BingoActivity> fetchActivity(String publicEventId)
    {
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null)
        {
            return CompletableFuture.failedFuture(new IOException("ClanHQ is not paired."));
        }
        HttpUrl url = HttpUrl.get(baseUrl + "/api/v1/bingo/activity").newBuilder()
            .addQueryParameter("event_id", publicEventId).build();
        Request request = request(url.toString()).header("Cache-Control", "no-cache, no-store").get().build();
        CompletableFuture<BingoActivity> future = new CompletableFuture<>();
        enqueueBoardCall(httpClient.newCall(request), new Callback()
        {
            @Override
            public void onFailure(Call call, IOException error)
            {
                future.completeExceptionally(error);
            }

            @Override
            public void onResponse(Call call, Response response)
            {
                try (Response closeable = response)
                {
                    if (!response.isSuccessful() || response.body() == null)
                    {
                        throw new IOException("Bingo Activity is unavailable.");
                    }
                    future.complete(BingoActivity.fromJson(response.body().string(), publicEventId));
                }
                catch (IOException | RuntimeException error)
                {
                    future.completeExceptionally(error);
                }
            }
        });
        return future;
    }

    public CompletableFuture<BingoTransportResult> submit(BingoDrop drop)
    {
        return submit(drop, null);
    }

    public CompletableFuture<BingoTransportResult> submit(
        BingoDrop drop,
        byte[] screenshot)
    {
        CompletableFuture<BingoTransportResult> future =
            new CompletableFuture<>();
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null)
        {
            future.complete(new BingoTransportResult(false,
                "Configure the ClanHQ API URL and installation token first."));
            return future;
        }
        Request request = request(baseUrl + "/api/v1/bingo/drops")
            .post(dropBody(drop, screenshot))
            .build();
        enqueueBoardCall(httpClient.newCall(request), new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                future.complete(new BingoTransportResult(false,
                    "ClanHQ could not be reached."));
            }

            @Override
            public void onResponse(Call call, Response response)
                throws IOException
            {
                try (Response closeable = response)
                {
                    String body = response.body() == null
                        ? "" : response.body().string();
                    future.complete(new BingoTransportResult(
                        response.isSuccessful(),
                        responseMessage(body, response.code())));
                }
                catch (IOException | RuntimeException exception)
                {
                    future.complete(new BingoTransportResult(false,
                        "ClanHQ returned an invalid response."));
                }
            }
        });
        return future;
    }

    public CompletableFuture<BingoTransportResult> submitCharacter(
        BingoCharacterSubmission submission)
    {
        CompletableFuture<BingoTransportResult> future =
            new CompletableFuture<>();
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null)
        {
            future.complete(new BingoTransportResult(false,
                "Configure the ClanHQ API URL and installation token first."));
            return future;
        }
        Request request = request(baseUrl + "/api/v1/bingo/characters")
            .post(RequestBody.create(JSON,
                BingoCharacterPayloadFactory.create(submission).toString()))
            .build();
        enqueueBoardCall(httpClient.newCall(request), new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                future.complete(new BingoTransportResult(false,
                    "ClanHQ could not be reached."));
            }

            @Override
            public void onResponse(Call call, Response response)
                throws IOException
            {
                try (Response closeable = response)
                {
                    String body = response.body() == null
                        ? "" : response.body().string();
                    future.complete(new BingoTransportResult(
                        response.isSuccessful(),
                        responseMessage(body, response.code())));
                }
                catch (IOException | RuntimeException exception)
                {
                    future.complete(new BingoTransportResult(false,
                        "ClanHQ returned an invalid response."));
                }
            }
        });
        return future;
    }

    /**
     * Fetches the local player's permanent, clan-wide raid-unique
     * progress. Returns an empty result (not a failure) when Bingo is
     * disabled server-side, same as the manifest endpoint.
     */
    public CompletableFuture<RaidProgressResult> fetchRaidProgress()
    {
        CompletableFuture<RaidProgressResult> future =
            new CompletableFuture<>();
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null)
        {
            future.complete(new RaidProgressResult(null,
                "Configure the ClanHQ API URL and installation token first."));
            return future;
        }
        Request request = request(baseUrl + "/api/v1/raid-progress")
            .get()
            .build();
        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                future.complete(new RaidProgressResult(null,
                    "ClanHQ could not be reached."));
            }

            @Override
            public void onResponse(Call call, Response response)
                throws IOException
            {
                try (Response closeable = response)
                {
                    String body = response.body() == null
                        ? "" : response.body().string();
                    if (!response.isSuccessful())
                    {
                        future.complete(new RaidProgressResult(null,
                            responseMessage(body, response.code())));
                        return;
                    }
                    future.complete(new RaidProgressResult(
                        RaidProgress.fromJson(body), null));
                }
                catch (IOException | RuntimeException exception)
                {
                    future.complete(new RaidProgressResult(null,
                        "ClanHQ returned an invalid raid progress response."));
                }
            }
        });
        return future;
    }

    /**
     * Silently reports a raid-unique item drop in the background. This is
     * independent of the Bingo screenshot/manual-confirm submission flow
     * (see {@link #submit}) by design: it is a passive progress counter,
     * not something that pays out a prize, so there is no user-facing
     * confirmation step and failures are swallowed rather than surfaced -
     * the next successful {@link #fetchRaidProgress()} call will simply
     * reflect whatever did get recorded.
     */
    public CompletableFuture<Void> reportRaidDrop(int itemId)
    {
        CompletableFuture<Void> future = new CompletableFuture<>();
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null)
        {
            future.complete(null);
            return future;
        }
        JsonObject payload = new JsonObject();
        payload.addProperty("item_id", itemId);
        Request request = request(baseUrl + "/api/v1/raid-progress/drops")
            .post(RequestBody.create(JSON, payload.toString()))
            .build();
        httpClient.newCall(request).enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                // Best-effort: a future fetchRaidProgress() refresh (or
                // the next drop of the same item, since recording is
                // idempotent) will reconcile any drop we failed to report.
                future.complete(null);
            }

            @Override
            public void onResponse(Call call, Response response)
            {
                response.close();
                future.complete(null);
            }
        });
        return future;
    }

    public boolean isPlaytimeEnabled()
    {
        return config.bingoEnabled() && config.bingoPlaytimeEnabled();
    }

    public boolean isSoloEnabled()
    {
        return config.bingoEnabled() && config.bingoSoloEnabled();
    }

    public synchronized void allowPrivateBoard(Instant until, Runnable denied)
    {
        privateUntil = until;
        accessDenied = denied;
    }

    public synchronized boolean hasPrivateAccess(Instant now)
    {
        return privateUntil != null && now.isBefore(privateUntil);
    }

    public synchronized void clearPrivateBoard()
    {
        privateUntil = null;
        accessDenied = null;
        privateCalls.forEach(Call::cancel);
        privateCalls.clear();
    }

    // Track only this private board's calls. Raid progress and standard Bingo
    // are independent and must survive a change to the active board.
    private synchronized void enqueueBoardCall(Call request, Callback callback)
    {
        if (privateUntil == null)
        {
            request.enqueue(callback);
            return;
        }
        if (!hasPrivateAccess(Instant.now())) { request.cancel(); }
        privateCalls.add(request);
        request.enqueue(new Callback()
        {
            @Override
            public void onFailure(Call call, IOException error)
            {
                synchronized (BingoApiClient.this) { privateCalls.remove(call); }
                callback.onFailure(call, error);
            }

            @Override
            public void onResponse(Call call, Response response) throws IOException
            {
                synchronized (BingoApiClient.this)
                {
                    int code = response.code();
                    if (privateCalls.remove(call) && !call.isCanceled()
                        && (code == 401 || code == 403 || code == 404))
                    {
                        privateUntil = Instant.MIN;
                        accessDenied.run();
                    }
                }
                callback.onResponse(call, response);
            }
        });
    }

    public synchronized void cancelSolo()
    {
        // The activity feed and the separate playtime opt-in stay active.
        for (Call call : privateCalls)
        {
            if (call != playtimeCall && "POST".equals(call.request().method())) { call.cancel(); }
        }
    }

    /** Absolute XP batches must reach ClanHQ in sample order. */
    public synchronized CompletableFuture<Boolean> reportSoloProgress(JsonObject body)
    {
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null || !isSoloEnabled() || !hasPrivateAccess(Instant.now()))
        {
            return CompletableFuture.completedFuture(false);
        }
        Request request = request(baseUrl + "/api/v1/bingo/solo/progress")
            .post(RequestBody.create(JSON, body.toString())).build();
        CompletableFuture<Boolean> future = new CompletableFuture<>();
        enqueueBoardCall(httpClient.newCall(request), new Callback()
        {
            @Override
            public void onFailure(Call call, IOException exception)
            {
                future.completeExceptionally(exception);
            }

            @Override
            public void onResponse(Call call, Response response)
            {
                int code = response.code();
                response.close();
                if (code >= 500 || code == 429)
                {
                    future.completeExceptionally(new IOException("Solo progress temporarily unavailable"));
                }
                else { future.complete(code >= 200 && code < 300); }
            }
        });
        return future;
    }

    // Preserve chronological order across logout, world hops and transient errors.
    // Freeze the destination and credentials when each batch is created.
    public synchronized void reportPlaytime(String eventId, String rsn, long start,
        int activeSeconds, int idleSeconds)
    {
        String baseUrl = configuredBaseUrl();
        if (baseUrl == null || !isPlaytimeEnabled())
        {
            cancelPlaytime();
            return;
        }
        JsonObject body = new JsonObject();
        body.addProperty("event_id", eventId);
        body.addProperty("rsn", rsn);
        body.addProperty("started_at", start);
        body.addProperty("active_seconds", activeSeconds);
        body.addProperty("idle_seconds", idleSeconds);
        // Bound the in-memory backlog. ClanHQ accepts up to five minutes of late data.
        while (playtimeQueue.size() >= 10) { playtimeQueue.removeFirst(); }
        playtimeQueue.addLast(request(baseUrl + "/api/v1/bingo/playtime")
            .post(RequestBody.create(JSON, body.toString())).build());
        sendPlaytime(false);
    }

    public synchronized void cancelPlaytime()
    {
        playtimeQueue.clear();
        if (playtimeCall != null)
        {
            playtimeCall.cancel();
            playtimeCall = null;
        }
    }

    private void sendPlaytime(boolean retry)
    {
        if (playtimeCall != null || playtimeQueue.isEmpty()) { return; }
        if (!isPlaytimeEnabled())
        {
            cancelPlaytime();
            return;
        }
        Request batch = playtimeQueue.getFirst();
        playtimeCall = httpClient.newCall(batch);
        enqueueBoardCall(playtimeCall, new Callback()
        {
            @Override
            public void onFailure(Call call, IOException error)
            {
                finishPlaytime(call, batch, true, retry);
            }

            @Override
            public void onResponse(Call call, Response response)
            {
                boolean rateLimited = response.code() == 429;
                boolean temporary = response.code() >= 500 || response.code() == 408 || rateLimited;
                response.close();
                finishPlaytime(call, batch, temporary, retry || rateLimited);
            }
        });
    }

    private synchronized void finishPlaytime(Call call, Request batch, boolean temporary, boolean waitForNext)
    {
        if (call != playtimeCall) { return; }
        playtimeCall = null;
        if (temporary && playtimeQueue.peekFirst() == batch)
        {
            // After one retry wait until the next batch, without blocking game ticks.
            if (!waitForNext) { sendPlaytime(true); }
            return;
        }
        playtimeQueue.removeFirstOccurrence(batch);
        sendPlaytime(false);
    }

    private Request.Builder request(String url)
    {
        return new Request.Builder()
            .url(url)
            .header("Authorization", "Bearer "
                + config.installationToken().trim());
    }

    private String configuredBaseUrl()
    {
        String baseUrl = destinationService.normalize(config.apiBaseUrl());
        String token = config.installationToken() == null
            ? "" : config.installationToken().trim();
        return baseUrl == null || token.isEmpty()
            ? null : baseUrl;
    }

    static RequestBody dropBody(BingoDrop drop, byte[] screenshot)
    {
        RequestBody payload = RequestBody.create(JSON, payload(drop).toString());
        if (screenshot == null)
        {
            return payload;
        }
        boolean png = screenshot.length >= PNG_SIGNATURE.length
            && Arrays.equals(screenshot, 0, PNG_SIGNATURE.length, PNG_SIGNATURE, 0, PNG_SIGNATURE.length);
        return new MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("payload", null, payload)
            .addFormDataPart("screenshot", png ? "bingo-drop.png" : "bingo-drop.jpg",
                RequestBody.create(png ? PNG : JPEG, screenshot))
            .build();
    }

    static JsonObject payload(BingoDrop drop)
    {
        JsonObject value = new JsonObject();
        value.addProperty("schema_version", 1);
        value.addProperty("submission_id", drop.getSubmissionId());
        value.addProperty("event_id", drop.getEventId());
        value.addProperty("rsn", drop.getRsn());
        value.addProperty("item_id", drop.getItem().getItemId());
        value.addProperty("item_name", drop.getItem().getName());
        value.addProperty("quantity", drop.getQuantity());
        value.addProperty("source_type", drop.getSourceType());
        value.addProperty("source_name", drop.getSourceName());
        value.addProperty("occurred_at", drop.getOccurredAt().toString());
        if (drop.getEquippedItemIds() != null)
        {
            JsonArray worn = new JsonArray();
            drop.getEquippedItemIds().forEach(id -> worn.add(id));
            value.add("equipped_item_ids", worn);
        }
        if (drop.getEncounterItemIds() != null)
        {
            JsonArray encounter = new JsonArray();
            drop.getEncounterItemIds().forEach(encounter::add);
            value.add("encounter_item_ids", encounter);
            value.addProperty("clean_start_ticks", drop.getCleanStartTicks());
            value.addProperty("inventory_checked", true);
            if (drop.getActivityContext() != null)
            {
                value.addProperty("activity_context", drop.getActivityContext());
            }
        }
        return value;
    }

    private static String responseMessage(String body, int status)
    {
        try
        {
            JsonObject parsed = new JsonParser().parse(body).getAsJsonObject();
            if (parsed.has("message"))
            {
                return parsed.get("message").getAsString();
            }
        }
        catch (RuntimeException ignored)
        {
            // Fall through to a stable HTTP error.
        }
        return "ClanHQ returned HTTP " + status;
    }

    private static String responseSiteUrl(String body)
    {
        try
        {
            JsonObject parsed = new JsonParser().parse(body).getAsJsonObject();
            if (parsed.has("site_url") && parsed.get("site_url").isJsonPrimitive())
            {
                String value = parsed.get("site_url").getAsString().trim();
                return value.isEmpty() ? null : value;
            }
        }
        catch (RuntimeException ignored)
        {
            // The response may be a non-JSON network error.
        }
        return null;
    }
}
