package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.BingoGearRules;
import com.clanhq.verifier.bingo.model.DripBankRules;
import com.clanhq.verifier.bingo.model.RaidProgress;
import com.clanhq.verifier.bingo.model.BingoCharacterSubmission;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.bingo.transport.BingoManifestResult;
import com.clanhq.verifier.bingo.transport.BingoTransportResult;
import com.clanhq.verifier.bingo.service.BingoScreenshotService;
import com.clanhq.verifier.service.LocalPlayerSnapshotService;
import com.clanhq.verifier.service.SubmissionConsentService;
import com.clanhq.verifier.feature.ClanHQFeature;
import com.clanhq.verifier.loot.ObservedDrop;
import java.awt.event.HierarchyEvent;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.util.AsyncBufferedImage;

public final class BingoFeature implements ClanHQFeature
{
    private static final int PRIVATE_ACCESS_SECONDS = 60;
    private static final String UNAVAILABLE = "Bingo board unavailable. Refresh to check access.";
    private final BingoApiClient apiClient;
    private final BingoPlaytimeTracker playtime;
    private final SoloBingoTracker solo;
    private int refreshTicks;
    private final BingoPanel panel;
    private final Timer activityTimer;
    private final Timer accessTimer;
    private String account;
    private Runnable soloStopped = () -> {};
    private BingoManifest activityInFlight;
    private final BingoScreenshotService screenshotService;
    private final BooleanSupplier screenshotsEnabled;
    private final LocalPlayerSnapshotService snapshotService;
    private final ClientThread clientThread;
    private final SubmissionConsentService consentService;
    private final ItemManager itemManager;
    private final Supplier<ClanHQVerifierConfig.BingoSubmitMode> submitModeSupplier;
    private final Runnable overviewChanged;
    private final Consumer<Boolean> pauseChanged;
    private final AtomicLong manifestRequest = new AtomicLong();
    private volatile BingoManifest manifest;
    private volatile DripBankRules displayedBank;
    private volatile RaidProgress raidProgress = RaidProgress.empty();
    private volatile boolean running;
    private volatile boolean trackingPaused;
    private volatile Instant resumedAt = Instant.MIN;
    private volatile long trackingSession;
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
        this(apiClient, screenshotService, screenshotsEnabled, snapshotService, clientThread,
            consentService, itemManager, submitModeSupplier, overviewChanged, new SoloEncounter(),
            false, paused -> {});
    }

    public BingoFeature(
        BingoApiClient apiClient,
        BingoScreenshotService screenshotService,
        BooleanSupplier screenshotsEnabled,
        LocalPlayerSnapshotService snapshotService,
        ClientThread clientThread,
        SubmissionConsentService consentService,
        ItemManager itemManager,
        Supplier<ClanHQVerifierConfig.BingoSubmitMode> submitModeSupplier,
        Runnable overviewChanged, SoloEncounter encounter, boolean trackingPaused, Consumer<Boolean> pauseChanged)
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
        this.trackingPaused = trackingPaused;
        this.pauseChanged = pauseChanged;
        this.panel = new BingoPanel(this::refreshAll, this::toggleTracking);
        panel.setTrackingPaused(trackingPaused);
        this.solo = new SoloBingoTracker(apiClient, snapshotService, itemManager, encounter,
            (active, label, reason) -> SwingUtilities.invokeLater(() ->
            {
                if (running && !this.trackingPaused && active == getManifest()) { panel.showSoloStatus(active, label, reason); }
            }));
        this.accessTimer = new Timer(0, event -> checkPrivateAccess(Instant.now()));
        accessTimer.setRepeats(false);
        this.activityTimer = new Timer(30_000, event ->
        {
            BingoManifest active = getManifest();
            panel.updateTrackingControl(active, apiClient.isPlaytimeEnabled(), Instant.now());
            // Pick up starts and roster changes even with the sidebar closed.
            if ((active != null && active.isSolo()) || (++refreshTicks >= 4 &&
                (apiClient.isPlaytimeEnabled() || apiClient.isSoloEnabled() || panel.isShowing())))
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
                panel.updateTrackingControl(getManifest(), apiClient.isPlaytimeEnabled(), Instant.now());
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
    public synchronized void shutDown()
    {
        running = false;
        activityTimer.stop();
        if (manifest == null || !manifest.isSolo()) { stopPlaytime(); }
        manifestRequest.incrementAndGet();
        setManifest(null);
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

    void refreshManifest(boolean background)
    {
        Instant requested = Instant.now();
        refreshTicks = 0;
        long request = manifestRequest.incrementAndGet();
        if (!background)
        {
            if (SwingUtilities.isEventDispatchThread()) { panel.setLoading(); }
            else
            {
                SwingUtilities.invokeLater(() ->
                {
                    if (running && request == manifestRequest.get()) { panel.setLoading(); }
                });
            }
        }
        apiClient.fetchManifest().thenAccept(result -> SwingUtilities.invokeLater(
            () -> manifestLoaded(result, request, requested, background)));
    }

    private synchronized void manifestLoaded(BingoManifestResult result, long request,
        Instant requested, boolean background)
    {
        if (!running || request != manifestRequest.get()) { return; }
        BingoManifest value = result.getManifest().orElse(null);
        if (value == null)
        {
            // Never extend private access on a temporary failure.
            if (background && result.isTemporaryFailure() && getManifest() != null
                && Instant.now().isBefore(manifest.getEndsAt())) { return; }
            if (manifest != null && manifest.isSolo())
            {
                hidePrivateBoard();
                return;
            }
            setManifest(null);
            overviewChanged.run();
            panel.showManifestError(result.getMessage(), result.getSiteUrl().orElse(null));
            return;
        }
        if (value.isSolo())
        {
            // Count from the request, so a delayed response cannot renew stale rules.
            Instant until = requested.plusSeconds(PRIVATE_ACCESS_SECONDS);
            if (value.getEndsAt().isBefore(until)) { until = value.getEndsAt(); }
            if (!value.isJoined() || !value.isTrackingEnabled() || !value.matchesSoloRsn(account)
                || !Instant.now().isBefore(until))
            {
                hidePrivateBoard();
                return;
            }
            setManifest(value);
            apiClient.allowPrivateBoard(until, () ->
            {
                // Ignore any manifest fetched before an activity or upload denial.
                manifestRequest.incrementAndGet();
                SwingUtilities.invokeLater(() -> checkPrivateAccess(Instant.now()));
            });
            accessTimer.setInitialDelay((int) Math.max(1, Duration.between(Instant.now(), until).toMillis() + 1));
            accessTimer.restart();
        }
        else { setManifest(value); }
        overviewChanged.run();
        panel.showManifest(value, apiClient.isPlaytimeEnabled());
        if (!background || panel.isShowing()) { refreshActivity(); }
    }

    public void setSoloStoppedListener(Runnable listener)
    {
        soloStopped = listener;
    }

    public synchronized void setAccount(String rsn)
    {
        account = rsn;
        if (manifest != null && manifest.isSolo() && !manifest.matchesSoloRsn(rsn))
        {
            hidePrivateBoard();
        }
    }

    synchronized void checkPrivateAccess(Instant now)
    {
        if (manifest != null && manifest.isSolo() && !apiClient.hasPrivateAccess(now))
        {
            hidePrivateBoard();
        }
    }

    private void hidePrivateBoard()
    {
        manifestRequest.incrementAndGet();
        setManifest(null);
        Runnable hide = () ->
        {
            if (manifest != null) { return; }
            overviewChanged.run();
            panel.showManifestError(UNAVAILABLE, null);
        };
        if (SwingUtilities.isEventDispatchThread()) { hide.run(); }
        else { SwingUtilities.invokeLater(hide); }
    }

    private synchronized void setManifest(BingoManifest next)
    {
        if (manifest != null && (!manifest.sameTrackingSession(next) || getManifest() == null))
        {
            // A pending manual send or screenshot cannot cross into another mode.
            resetTrackingSession();
            boolean wasPrivate = manifest.isSolo();
            manifest = null;
            stopSolo();
            if (wasPrivate)
            {
                accessTimer.stop();
                discardPlaytime();
                apiClient.clearPrivateBoard();
                activityInFlight = null;
                if (SwingUtilities.isEventDispatchThread()) { panel.clearBoardActivity(); }
                else { SwingUtilities.invokeLater(panel::clearBoardActivity); }
            }
        }
        manifest = next;
    }

    public synchronized void samplePlaytime(String rsn, long nowMillis, long idleMillis)
    {
        if (trackingPaused) { return; }
        BingoManifest active = getManifest();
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
        hidePrivateBoard();
        discardPlaytime();
    }

    private void resetTrackingSession()
    {
        // A screenshot and an opt-out can share a timestamp on the client clock.
        trackingSession++;
        resumedAt = Instant.now();
        pendingCharacterSubmission = null;
    }

    public synchronized void stopSolo()
    {
        if (manifest != null && manifest.isSolo() && !apiClient.isSoloEnabled())
        {
            // Re-enabling sharing must not submit observations from before opt-out.
            resetTrackingSession();
            SwingUtilities.invokeLater(panel::clearUserDrops);
        }
        solo.stop();
        updateBank(null);
        soloStopped.run();
    }

    // Only the Bingo tab controls this switch. The player's sharing preferences stay intact.
    synchronized void toggleTracking()
    {
        if (!running) { return; }
        if (trackingPaused)
        {
            // Wait for fresh rules and start new baselines. Never bridge a break with
            // an XP delta, a pending screenshot or a previously observed encounter.
            setManifest(null);
            resetTrackingSession();
            trackingPaused = false;
            panel.setTrackingPaused(false);
            refreshManifest();
        }
        else
        {
            trackingPaused = true;
            pendingCharacterSubmission = null;
            stopSolo();
            stopPlaytime();
            panel.setTrackingPaused(true);
        }
        pauseChanged.accept(trackingPaused);
    }

    public BingoManifest soloEvent(String rsn)
    {
        BingoManifest active = getManifest();
        if (!running || trackingPaused || active == null || !active.isTrackingEnabled() || !active.isJoined()
            || !active.matchesSoloRsn(rsn)
            || !apiClient.isSoloEnabled()) { return null; }
        Instant now = Instant.now();
        return !now.isBefore(active.getStartsAt()) && now.isBefore(active.getEndsAt()) ? active : null;
    }

    public SoloGearWarning gearWarning(String rsn)
    {
        SoloGearWarning warning = solo.gearWarning();
        if (warning == null) { return null; }
        BingoManifest active = soloEvent(rsn);
        return active == null || active.getGearRules() == null ? null : warning;
    }

    public Map<Integer, Integer> bankDebits(DripBankRules rules)
    {
        return solo.bank.debitsFor(rules);
    }

    public DripBankRules dripBank(String rsn)
    {
        BingoManifest active = soloEvent(rsn);
        return active == null || active.getGearRules() == null ? null : active.getGearRules().bank();
    }

    private void updateBank(DripBankRules bank)
    {
        if (displayedBank == bank) { return; }
        displayedBank = bank;
        SwingUtilities.invokeLater(() ->
        {
            if (displayedBank != bank) { return; }
            panel.showBank(bank, id -> clientThread.invokeLater(() ->
            {
                Player player = snapshotService.soloPlayer();
                String rsn = player == null ? null : player.getName();
                BingoManifest active = soloEvent(rsn);
                if (active != null && active.getGearRules() != null && bank != null && active.getGearRules().bank() == bank)
                {
                    solo.allocate(active, rsn, id, Instant.now());
                }
                else { updateBank(dripBank(rsn)); }
            }));
        });
    }

    public void onBankLoot(String rsn, LootReceived event)
    {
        if (dripBank(rsn) != null) { solo.bank.onLootReceived(event); }
    }

    public void onBankChat(String rsn, ChatMessage event)
    {
        if (dripBank(rsn) != null) { solo.bank.onChatMessage(event); }
    }

    public void onMenuOptionClicked(MenuOptionClicked event)
    {
        Player player = snapshotService.soloPlayer();
        if (player != null && dripBank(player.getName()) != null) { solo.bank.onMenuOptionClicked(event); }
    }

    public boolean trackingSolo(String rsn)
    {
        return soloEvent(rsn) != null;
    }

    public synchronized void soloCombat(String rsn, NPC opponent)
    {
        BingoManifest active = soloEvent(rsn);
        if (active != null && active.getGearRules() != null
            && opponent != null && opponent.getCombatLevel() > 0 && !opponent.isDead())
        {
            solo.engage(active, rsn, opponent, Instant.now());
        }
    }

    public synchronized void soloChat(String rsn, String raw)
    {
        BingoManifest active = soloEvent(rsn);
        if (active != null) { solo.chat(active, rsn, raw, Instant.now()); }
    }

    public synchronized void soloActivity(String rsn, String key, int quantity)
    {
        BingoManifest active = soloEvent(rsn);
        if (active != null) { solo.activity(active, rsn, key, quantity, Instant.now()); }
    }

    public synchronized void checkEquipment(String rsn)
    {
        BingoManifest active = getManifest();
        if (running && !trackingPaused && active != null && active.isTrackingEnabled() && active.getGearRules() != null)
        {
            solo.check(active, rsn, Instant.now());
        }
    }

    public synchronized void sampleSolo(String rsn)
    {
        updateBank(dripBank(rsn));
        BingoManifest active = getManifest();
        if (running && !trackingPaused && active != null && active.isTrackingEnabled() && active.isSolo())
        {
            Instant now = Instant.now();
            solo.tick(active, rsn, now);
            if (solo.refreshDue(now)) { refreshManifest(true); }
        }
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

    private synchronized void refreshActivity()
    {
        BingoManifest active = getManifest();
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
                if (running && getManifest() == active && request == manifestRequest.get())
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
        long session = trackingSession;
        BingoManifest active = getManifest();
        if (!running || trackingPaused || active == null || !active.isTrackingEnabled())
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
        if (session != trackingSession || !active.sameTrackingSession(getManifest())) { return; }
        panel.setCharacterSubmitting();
        BingoCharacterSubmission pending = pendingCharacterSubmission;
        if (pending != null)
        {
            deliverCharacter(pending);
            return;
        }
        clientThread.invokeLater(() ->
        {
            if (session != trackingSession || !active.sameTrackingSession(getManifest())
                || !canSubmitForEvent(active.getEventId()))
            {
                return;
            }
            try
            {
                BingoCharacterSubmission captured =
                    new BingoCharacterSubmission(
                        active.getEventId(),
                        snapshotService.captureCompleteItemsEvidence());
                synchronized (this)
                {
                    if (session != trackingSession || !active.sameTrackingSession(getManifest())) { return; }
                    pendingCharacterSubmission = captured;
                    deliverCharacter(captured);
                }
            }
            catch (RuntimeException exception)
            {
                SwingUtilities.invokeLater(() ->
                {
                    if (session == trackingSession) { panel.showCharacterSubmission(false, exception.getMessage()); }
                });
            }
        });
    }

    private synchronized void deliverCharacter(BingoCharacterSubmission submission)
    {
        if (!canSubmitForEvent(submission.getEventId()))
        {
            return;
        }
        apiClient.submitCharacter(submission).thenAccept(result ->
            SwingUtilities.invokeLater(() ->
            {
                if (pendingCharacterSubmission != submission || !canSubmitForEvent(submission.getEventId()))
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

    public synchronized BingoManifest getManifest()
    {
        if (manifest != null && manifest.isSolo() && !apiClient.hasPrivateAccess(Instant.now())) { return null; }
        return manifest;
    }

    public BingoManifest getOverlayManifest()
    {
        return trackingPaused ? null : getManifest();
    }

    public synchronized void onDrop(ObservedDrop observedDrop)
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

        BingoManifest active = getManifest();
        if (trackingPaused || active == null || !active.isTrackingEnabled()
            || observedDrop.getObservedAt().isBefore(resumedAt)
            || (active.isSolo() && (soloEvent(observedDrop.getPlayer()) == null
                || observedDrop.getObservedAt().isBefore(active.getStartsAt())
                || !observedDrop.getObservedAt().isBefore(active.getEndsAt()))))
        {
            return;
        }
        List<Integer> worn = null;
        List<Integer> encounter = null;
        int cleanStartTicks = 0;
        if (active.getGearRules() != null)
        {
            worn = solo.check(active, observedDrop.getPlayer(), observedDrop.getObservedAt());
            encounter = solo.evidence(active, worn, observedDrop.getSourceName());
            if (encounter == null) { return; }
            cleanStartTicks = solo.cleanStartTicks();
        }
        CompletableFuture<Boolean> approval = active.getGearRules() == null
            ? CompletableFuture.completedFuture(true) : solo.approval(observedDrop.getSourceName());
        for (ItemStack observed : observedDrop.getItems())
        {
            BingoItem item = active.findItem(observed.getId()).orElse(null);
            if (item == null && encounter != null && active.getGearRules().bank() != null
                && active.getGearRules().bank().loot(observed.getId()))
            {
                solo.equipment(active, observedDrop.getPlayer(), observed.getId(), observed.getQuantity(),
                    observedDrop.getSourceType(), worn, encounter, approval, observedDrop.getObservedAt());
            }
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
                observedDrop.getObservedAt(), worn, encounter, cleanStartTicks,
                encounter == null ? null : solo.context());

            boolean manual = submitModeSupplier.get()
                == ClanHQVerifierConfig.BingoSubmitMode.MANUAL_CONFIRM;
            AsyncBufferedImage icon = itemManager == null ? null : itemManager.getImage(item.getItemId());
            long session = trackingSession;
            Runnable onSend = manual ? () -> submitDrop(bingoDrop, active, icon, approval, session) : null;
            SwingUtilities.invokeLater(() ->
            {
                if (!active.isSolo() || (session == trackingSession && canPrepareDrop(getManifest(), bingoDrop)))
                {
                    panel.addUserDrop(bingoDrop, icon, onSend);
                }
            });
            if (!manual)
            {
                submitDrop(bingoDrop, active, icon, approval, session);
            }
        }
    }

    private synchronized void submitDrop(BingoDrop bingoDrop, BingoManifest active, AsyncBufferedImage icon,
        CompletableFuture<Boolean> approval, long session)
    {
        String unavailable = "Tracking is no longer active for this Bingo event.";
        String denied = "ClanHQ did not confirm a required gear unlock. This drop was not sent.";
        BingoManifest current = getManifest();
        if (session != trackingSession || !canPrepareDrop(current, bingoDrop) || (approval.isDone()
            && (!approval.getNow(false) || !canSubmitDrop(bingoDrop))))
        {
            SwingUtilities.invokeLater(() ->
                panel.showUserActivityDelivery(bingoDrop, false, approval.getNow(true) ? unavailable : denied));
            return;
        }
        if (current.getGearRules() != null) { solo.beginUnlock(current, bingoDrop); }
        // Capture the original frame immediately, but send nothing depending on
        // a pending item until the character's authoritative gear list allows it.
        CompletableFuture<byte[]> screenshot =
            screenshotsEnabled.getAsBoolean()
                ? screenshotService.capture(bingoDrop, active.getName(), active.getTeamName(), icon)
                    .handle((bytes, error) -> error == null ? bytes : null)
                : CompletableFuture.completedFuture(null);
        screenshot.thenCompose(bytes -> approval.thenCompose(approved ->
        {
            // Check the session and enqueue together so a pause cannot slip between them.
            synchronized (this)
            {
                return session == trackingSession && approved && canSubmitDrop(bingoDrop)
                    ? apiClient.submit(bingoDrop, bytes)
                    : CompletableFuture.completedFuture(new BingoTransportResult(false, approved ? unavailable : denied));
            }
        }))
            .exceptionally(error -> new BingoTransportResult(false, "Could not reach ClanHQ."))
            .thenApply(result ->
            {
                if (!result.isSuccessful() && active.getGearRules() != null) { solo.rejectUnlock(bingoDrop); }
                return result;
            })
            .thenAccept(result -> SwingUtilities.invokeLater(() ->
            {
                if (!running)
                {
                    return;
                }
                panel.showUserActivityDelivery(bingoDrop, result.isSuccessful(),
                    result.getMessage());
                if (session == trackingSession && result.isSuccessful() && bingoDrop.getEquippedItemIds() != null
                    && canSubmitDrop(bingoDrop))
                {
                    refreshManifest(true);
                }
                else if (result.isSuccessful() && getManifest() == active)
                {
                    refreshActivity();
                }
            }));
    }

    private boolean canPrepareDrop(BingoManifest current, BingoDrop drop)
    {
        if (!running || trackingPaused || current == null || !current.isTrackingEnabled()
            || drop.getOccurredAt().isBefore(resumedAt)
            || !current.getEventId().equals(drop.getEventId())) { return false; }
        if (current.isSolo() && soloEvent(drop.getRsn()) != current) { return false; }
        return current.getGearRules() == null ? drop.getEquippedItemIds() == null
            : drop.getEncounterItemIds() != null;
    }

    private boolean canSubmitDrop(BingoDrop drop)
    {
        BingoManifest current = getManifest();
        if (!canPrepareDrop(current, drop)) { return false; }
        if (current.getGearRules() == null) { return true; }
        BingoGearRules rules = current.getGearRules().inActivity(drop.getActivityContext());
        return drop.getEncounterItemIds().stream().allMatch(rules::allows)
            && rules.accepts(drop.getRsn(), drop.getEquippedItemIds());
    }

    private boolean canSubmitForEvent(String eventId)
    {
        BingoManifest current = getManifest();
        return running && !trackingPaused && current != null && current.isTrackingEnabled()
            && current.getEventId().equals(eventId);
    }
}
