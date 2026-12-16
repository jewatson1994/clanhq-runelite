package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.RaidProgress;
import com.clanhq.verifier.bingo.model.BingoCharacterSubmission;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.bingo.transport.BingoTransportResult;
import com.clanhq.verifier.bingo.service.BingoScreenshotService;
import com.clanhq.verifier.service.LocalPlayerSnapshotService;
import com.clanhq.verifier.service.SubmissionConsentService;
import com.clanhq.verifier.feature.ClanHQFeature;
import com.clanhq.verifier.loot.ObservedDrop;
import java.awt.event.HierarchyEvent;
import java.time.Instant;
import java.util.Collection;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.util.AsyncBufferedImage;

public final class BingoFeature implements ClanHQFeature
{
    private final BingoApiClient apiClient;
    private final BingoPlaytimeTracker playtime;
    private int refreshTicks;
    private final BingoPanel panel;
    private final Timer activityTimer;
    private BingoManifest activityInFlight;
    private final BingoScreenshotService screenshotService;
    private final BooleanSupplier screenshotsEnabled;
    private final LocalPlayerSnapshotService snapshotService;
    private final ClientThread clientThread;
    private final SubmissionConsentService consentService;
    private final ItemManager itemManager;
    private final Supplier<ClanHQVerifierConfig.BingoSubmitMode> submitModeSupplier;
    private final Runnable overviewChanged;
    private final AtomicLong manifestRequest = new AtomicLong();
    private volatile BingoManifest manifest;
    private volatile RaidProgress raidProgress = RaidProgress.empty();
    private volatile boolean running;
    private volatile BingoCharacterSubmission pendingCharacterSubmission;

    public BingoFeature(
        BingoApiClient apiClient,
        BingoScreenshotService screenshotService,
        BooleanSupplier screenshotsEnabled,
        LocalPlayerSnapshotService snapshotService,
        ClientThread clientThread,
        SubmissionConsentService consentService,
        ItemManager itemManager,
        Supplier<ClanHQVerifierConfig.BingoSubmitMode> submitModeSupplier,
        Runnable overviewChanged)
    {
        this.apiClient = apiClient;
        this.playtime = new BingoPlaytimeTracker(apiClient::reportPlaytime);
        this.screenshotService = screenshotService;
        this.screenshotsEnabled = screenshotsEnabled;
        this.snapshotService = snapshotService;
        this.clientThread = clientThread;
        this.consentService = consentService;
        this.itemManager = itemManager;
        this.submitModeSupplier = submitModeSupplier;
        this.overviewChanged = overviewChanged;
        this.panel = new BingoPanel(this::refreshAll);
        this.activityTimer = new Timer(30_000, event ->
        {
            // Pick up starts and roster changes even with the sidebar closed.
            if (++refreshTicks >= 4 && (apiClient.isPlaytimeEnabled()
                || (panel.isShowing() && manifest != null && manifest.getPlaytime() != null)))
            {
                refreshManifest(true);
            }
            else if (panel.isShowing())
            {
                refreshActivity();
            }
        });
        panel.addHierarchyListener(event ->
        {
            if ((event.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && panel.isShowing())
            {
                refreshActivity();
            }
        });
    }

    @Override
    public String getId()
    {
        return "bingo";
    }

    @Override
    public String getDisplayName()
    {
        return "Bingo";
    }

    @Override
    public String getNavigationIconResource()
    {
        return "/com/clanhq/verifier/icons/bingo.png";
    }

    @Override
    public String getDescription()
    {
        return "Automatically submit eligible RuneLite loot to ClanHQ.";
    }

    @Override
    public JComponent getPanel()
    {
        return panel;
    }

    @Override
    public void startUp()
    {
        running = true;
        activityTimer.start();
        refreshAll();
    }

    @Override
    public void shutDown()
    {
        running = false;
        activityTimer.stop();
        stopPlaytime();
        manifestRequest.incrementAndGet();
        manifest = null;
        raidProgress = RaidProgress.empty();
        pendingCharacterSubmission = null;
    }

    /**
     * Refreshes both the Bingo manifest and the raid-unique progress
     * display together - what the panel's "Refresh" button triggers.
     */
    public void refreshAll()
    {
        refreshManifest();
        refreshRaidProgress();
    }

    public void refreshManifest()
    {
        refreshManifest(false);
    }

    private void refreshManifest(boolean background)
    {
        refreshTicks = 0;
        long request = manifestRequest.incrementAndGet();
        if (!background) { panel.setLoading(); }
        apiClient.fetchManifest().thenAccept(result ->
            SwingUtilities.invokeLater(() ->
            {
                if (!running || request != manifestRequest.get())
                {
                    return;
                }
                result.getManifest().ifPresentOrElse(value ->
                {
                    if (!value.isTrackingEnabled() || manifest == null
                        || !manifest.getEventId().equals(value.getEventId()))
                    {
                        pendingCharacterSubmission = null;
                    }
                    manifest = value;
                    overviewChanged.run();
                    panel.showManifest(value, apiClient.isPlaytimeEnabled());
                    if (!background || panel.isShowing()) { refreshActivity(); }
                }, () ->
                {
                    // A brief outage during the timer refresh must not disable an active board.
                    if (background && result.isTemporaryFailure() && manifest != null
                        && Instant.now().isBefore(manifest.getEndsAt()))
                    {
                        return;
                    }
                    manifest = null;
                    pendingCharacterSubmission = null;
                    overviewChanged.run();
                    panel.showManifestError(result.getMessage(),
                        result.getSiteUrl().orElse(null));
                });
            }));
    }

    public synchronized void samplePlaytime(String rsn, long nowMillis, long idleMillis)
    {
        BingoManifest active = manifest;
        if (!running || !apiClient.isPlaytimeEnabled())
        {
            discardPlaytime();
            return;
        }
        if (active == null || !active.isJoined() || active.getPlaytime() == null
            || !active.getPlaytime().matchesRsn(rsn)
            || nowMillis < active.getStartsAt().toEpochMilli()
            || nowMillis >= active.getEndsAt().toEpochMilli())
        {
            stopPlaytime();
            return;
        }
        playtime.sample(active.getPlaytime().getEventId(), rsn, nowMillis, idleMillis);
    }

    public synchronized void stopPlaytime()
    {
        if (apiClient.isPlaytimeEnabled()) { playtime.stop(); }
        else { discardPlaytime(); }
    }

    public synchronized void discardPlaytime()
    {
        playtime.discard();
        apiClient.cancelPlaytime();
    }

    public synchronized void resetConnection()
    {
        manifestRequest.incrementAndGet();
        manifest = null;
        discardPlaytime();
    }

    private AsyncBufferedImage activityIcon(BingoManifest active, String name)
    {
        // Activity rows carry display names only. A board goal may cover several items.
        if (itemManager != null)
        {
            for (BingoItem item : active.getItems())
            {
                if (item.getName().equalsIgnoreCase(name))
                {
                    return itemManager.getImage(item.getItemId());
                }
            }
        }
        return null;
    }

    private void refreshActivity()
    {
        BingoManifest active = manifest;
        if (!running || active == null || active.getActivityEventId() == null || activityInFlight == active)
        {
            return;
        }
        activityInFlight = active;
        long request = manifestRequest.get();
        apiClient.fetchActivity(active.getActivityEventId()).whenComplete((feed, error) ->
            SwingUtilities.invokeLater(() ->
            {
                if (activityInFlight == active)
                {
                    activityInFlight = null;
                }
                if (running && manifest == active && request == manifestRequest.get())
                {
                    if (error == null)
                    {
                        panel.showActivity(feed, name -> activityIcon(active, name));
                    }
                    else
                    {
                        panel.showActivityMessage("Bingo Activity is temporarily unavailable.");
                    }
                }
            }));
    }

    /**
     * Refreshes the permanent, clan-wide raid-unique progress display
     * (e.g. "CoX - 3/12"). Independent of the active Bingo manifest/event:
     * it simply comes back empty when Bingo is disabled server-side, same
     * as the rest of this feature.
     */
    public void refreshRaidProgress()
    {
        apiClient.fetchRaidProgress().thenAccept(result ->
            SwingUtilities.invokeLater(() ->
            {
                if (!running)
                {
                    return;
                }
                raidProgress = result.getProgress().orElse(RaidProgress.empty());
                panel.showRaidProgress(raidProgress);
            }));
    }

    public void submitCharacter()
    {
        BingoManifest active = manifest;
        if (!running || active == null || !active.isTrackingEnabled())
        {
            panel.showCharacterSubmission(false,
                "Character submissions require a Bingo board with tracking enabled.");
            return;
        }
        if (!active.getCharacterCheck().canSubmit())
        {
            panel.showCharacterSubmission(false,
                "No additional character check is currently required.");
            return;
        }
        if (!consentService.confirm(
            panel, "Bingo " + active.getName()))
        {
            panel.showCharacterSubmissionCancelled();
            return;
        }
        panel.setCharacterSubmitting();
        BingoCharacterSubmission pending = pendingCharacterSubmission;
        if (pending != null)
        {
            deliverCharacter(pending);
            return;
        }
        clientThread.invokeLater(() ->
        {
            if (!canSubmitForEvent(active.getEventId()))
            {
                return;
            }
            try
            {
                BingoCharacterSubmission captured =
                    new BingoCharacterSubmission(
                        active.getEventId(),
                        snapshotService.captureCompleteItemsEvidence());
                pendingCharacterSubmission = captured;
                deliverCharacter(captured);
            }
            catch (RuntimeException exception)
            {
                SwingUtilities.invokeLater(() -> panel.showCharacterSubmission(
                    false, exception.getMessage()));
            }
        });
    }

    private void deliverCharacter(BingoCharacterSubmission submission)
    {
        if (!canSubmitForEvent(submission.getEventId()))
        {
            return;
        }
        apiClient.submitCharacter(submission).thenAccept(result ->
            SwingUtilities.invokeLater(() ->
            {
                if (!running)
                {
                    return;
                }
                if (result.isSuccessful())
                {
                    pendingCharacterSubmission = null;
                    panel.showCharacterSubmission(true, result.getMessage());
                    refreshManifest();
                }
                else
                {
                    panel.showCharacterSubmission(false, result.getMessage());
                }
            }));
    }

    public void onLoot(String rsn, String sourceType, String sourceName,
        Collection<ItemStack> items)
    {
        onDrop(new ObservedDrop(rsn, sourceType, sourceName, items,
            Instant.now()));
    }

    public BingoManifest getManifest()
    {
        return manifest;
    }

    public void onDrop(ObservedDrop observedDrop)
    {
        if (!running || observedDrop == null
            || observedDrop.getPlayer() == null
            || observedDrop.getPlayer().trim().isEmpty())
        {
            return;
        }
        // Raid-unique progress is a permanent, clan-wide tracker: it must
        // keep recognizing drops even when there is no active Bingo
        // manifest/event right now (e.g. between events), so it is
        // checked against the independently-fetched raidProgress catalog
        // rather than the (possibly null) active manifest below.
        RaidProgress tracked = raidProgress;
        for (ItemStack observed : observedDrop.getItems())
        {
            if (tracked.isTracked(observed.getId()))
            {
                apiClient.reportRaidDrop(observed.getId())
                    .thenRun(this::refreshRaidProgress);
            }
        }

        BingoManifest active = manifest;
        if (active == null || !active.isTrackingEnabled())
        {
            return;
        }
        for (ItemStack observed : observedDrop.getItems())
        {
            BingoItem item = active.findItem(observed.getId()).orElse(null);
            if (item == null || observed.getQuantity() < item.getMinimumQuantity())
            {
                continue;
            }

            BingoDrop bingoDrop = new BingoDrop(
                active.getEventId(),
                observedDrop.getPlayer(),
                item,
                observed.getQuantity(),
                observedDrop.getSourceType(),
                observedDrop.getSourceName() == null ? "Unknown loot source"
                    : observedDrop.getSourceName(),
                observedDrop.getObservedAt());

            boolean manual = submitModeSupplier.get()
                == ClanHQVerifierConfig.BingoSubmitMode.MANUAL_CONFIRM;
            Runnable onSend = manual ? () -> submitDrop(bingoDrop, active) : null;
            SwingUtilities.invokeLater(() ->
            {
                AsyncBufferedImage icon = itemManager == null
                    ? null : itemManager.getImage(item.getItemId());
                panel.addUserDrop(bingoDrop, icon, onSend);
            });
            if (!manual)
            {
                submitDrop(bingoDrop, active);
            }
        }
    }

    private void submitDrop(BingoDrop bingoDrop, BingoManifest active)
    {
        String unavailable = "Tracking is no longer active for this Bingo event.";
        if (!canSubmitForEvent(bingoDrop.getEventId()))
        {
            SwingUtilities.invokeLater(() ->
                panel.showUserActivityDelivery(bingoDrop, false, unavailable));
            return;
        }
        CompletableFuture<byte[]> screenshot =
            screenshotsEnabled.getAsBoolean()
                ? screenshotService.capture(bingoDrop, active.getName())
                    .handle((bytes, error) -> error == null ? bytes : null)
                : CompletableFuture.completedFuture(null);
        screenshot.thenCompose(bytes -> canSubmitForEvent(bingoDrop.getEventId())
            ? apiClient.submit(bingoDrop, bytes)
            : CompletableFuture.completedFuture(new BingoTransportResult(false, unavailable)))
            .exceptionally(error -> new BingoTransportResult(false, "Could not reach ClanHQ."))
            .thenAccept(result -> SwingUtilities.invokeLater(() ->
            {
                if (!running)
                {
                    return;
                }
                panel.showUserActivityDelivery(bingoDrop, result.isSuccessful(),
                    result.getMessage());
                if (result.isSuccessful() && manifest == active)
                {
                    refreshActivity();
                }
            }));
    }

    private boolean canSubmitForEvent(String eventId)
    {
        BingoManifest current = manifest;
        return running && current != null && current.isTrackingEnabled()
            && current.getEventId().equals(eventId);
    }
}
