package com.clanhq.verifier;

import com.clanhq.verifier.bingo.BingoFeature;
import com.clanhq.verifier.bingo.BingoPasswordOverlay;
import com.clanhq.verifier.bingo.DripBankOverlay;
import com.clanhq.verifier.bingo.SoloEncounter;
import com.clanhq.verifier.bingo.SoloGearOverlay;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.service.BingoScreenshotService;
import com.clanhq.verifier.bingo.transport.BingoApiClient;
import com.clanhq.verifier.character.CharacterSyncApiClient;
import com.clanhq.verifier.character.CharacterSyncFeature;
import com.clanhq.verifier.daily.DailyTasksFeature;
import com.clanhq.verifier.daily.ActivityTelemetryDetector;
import com.clanhq.verifier.daily.transport.DailyTasksApiClient;
import com.clanhq.verifier.event.EventFeature;
import com.clanhq.verifier.event.EventOverlay;
import com.clanhq.verifier.event.transport.EventApiClient;
import com.clanhq.verifier.feature.ClanHQFeature;
import com.clanhq.verifier.overview.IdentityApiClient;
import com.clanhq.verifier.overview.OverviewFeature;
import com.clanhq.verifier.service.ApiDestinationService;
import com.clanhq.verifier.service.LocalPlayerSnapshotService;
import com.clanhq.verifier.service.SubmissionConsentService;
import com.clanhq.verifier.loot.ObservedDrop;
import com.google.inject.Provides;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ScheduledExecutorService;
import javax.inject.Inject;
import javax.swing.SwingUtilities;
import net.runelite.api.Client;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Constants;
import net.runelite.api.GameState;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.Skill;
import net.runelite.api.coords.WorldPoint;
import net.runelite.api.events.ActorDeath;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.GameStateChanged;
import net.runelite.api.events.GameTick;
import net.runelite.api.events.InteractingChanged;
import net.runelite.api.events.ItemContainerChanged;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.events.PostMenuSort;
import net.runelite.api.events.NpcDespawned;
import net.runelite.api.ScriptID;
import net.runelite.api.events.ScriptCallbackEvent;
import net.runelite.api.events.ScriptPreFired;
import net.runelite.api.events.StatChanged;
import net.runelite.api.events.VarbitChanged;
import net.runelite.api.events.WidgetLoaded;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.config.ConfigManager;
import net.runelite.client.eventbus.Subscribe;
import net.runelite.client.events.ConfigChanged;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SkillIconManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.input.MouseManager;
import net.runelite.client.plugins.Plugin;
import net.runelite.client.plugins.PluginDescriptor;
import net.runelite.client.plugins.bank.BankSearch;
import net.runelite.client.plugins.loottracker.LootReceived;
import net.runelite.client.ui.ClientToolbar;
import net.runelite.client.ui.DrawManager;
import net.runelite.client.ui.NavigationButton;
import net.runelite.client.ui.overlay.OverlayManager;
import net.runelite.client.ui.overlay.infobox.InfoBoxManager;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;
import net.runelite.client.util.ImageUtil;
import net.runelite.client.util.Text;
import okhttp3.OkHttpClient;

@PluginDescriptor(
    name = "ClanHQ",
    description = "Clan tools for character sync, events, Bingo, and daily tasks",
    tags = {"clan", "events", "bingo", "daily", "verification"})
// RuneLite 1.13 rejects @PluginDependency on a plugin that exposes no
// injectable services - LootTrackerPlugin doesn't, and this plugin never
// injected it, only subscribed to its LootReceived event below. Other
// plugin-hub authors hit the exact "Plugin dependency LootTrackerPlugin
// does not expose any services" failure this same way and the confirmed
// fix was simply dropping the annotation; @Subscribe onLootReceived below
// still fires without it.
public final class ClanHQVerifierPlugin extends Plugin
{
    @Inject private ClientThread clientThread;
    @Inject private BankSearch bankSearch;
    @Inject private Client client;
    @Inject private OkHttpClient httpClient;
    @Inject private DrawManager drawManager;
    @Inject private ScheduledExecutorService executor;
    @Inject private ClientToolbar clientToolbar;
    @Inject private OverlayManager overlayManager;
    @Inject private MouseManager mouseManager;
    @Inject private TooltipManager tooltipManager;
    @Inject private LocalPlayerSnapshotService snapshotService;
    @Inject private ApiDestinationService apiDestinationService;
    @Inject private SkillIconManager skillIconManager;
    @Inject private ClanHQVerifierConfig config;
    @Inject private ConfigManager configManager;
    @Inject private ItemManager itemManager;
    @Inject private InfoBoxManager infoBoxManager;
    @Inject private SpriteManager spriteManager;

    private ClanHQPanel shellPanel;
    private volatile BingoFeature bingoFeature;
    private BingoPasswordOverlay bingoPasswordOverlay;
    private SoloGearOverlay soloGearOverlay;
    private volatile DripBankOverlay dripBankOverlay;
    private EventFeature eventFeature;
    private EventOverlay eventOverlay;
    private DailyTasksFeature dailyTasksFeature;
    private ActivityTelemetryDetector activityTelemetryDetector;
    // Client-thread state survives a panel rebuild and does not require Daily Tasks.
    private final SoloEncounter soloEncounter = new SoloEncounter();
    private ActivityTelemetryDetector soloTelemetry;
    private BingoFeature soloOwner;
    private BingoManifest soloBoard;
    private String soloRsn;
    private OverviewFeature overviewFeature;
    private volatile String loggedInRsn;
    private List<ClanHQFeature> features = Collections.emptyList();
    private NavigationButton navigationButton;

    @Provides
    ClanHQVerifierConfig provideConfig(ConfigManager manager)
    {
        return manager.getConfig(ClanHQVerifierConfig.class);
    }

    @Override
    protected void startUp()
    {
        rebuildFeatures();
    }

    @Override
    protected void shutDown()
    {
        disposeFeatures();
        loggedInRsn = null;
        shellPanel = null;
    }

    @Subscribe
    public void onConfigChanged(ConfigChanged event)
    {
        // These controls take effect locally and need no server refresh.
        if (!ClanHQVerifierConfig.GROUP.equals(event.getGroup())
            || "bingoOverlayOpacity".equals(event.getKey())
            || ClanHQVerifierConfig.BINGO_PAUSED.equals(event.getKey())
            || ClanHQVerifierConfig.BINGO_COMPACT.equals(event.getKey()))
        {
            return;
        }
        BingoFeature bingo = bingoFeature;
        boolean pairingChanged = "installationToken".equals(event.getKey())
            || "apiBaseUrl".equals(event.getKey());
        if (bingo != null && pairingChanged)
        {
            bingo.resetConnection();
        }
        if (bingo != null && (!config.bingoSoloEnabled() || !config.bingoEnabled()))
        {
            bingo.stopSolo();
        }
        DripBankOverlay bank = dripBankOverlay;
        if (bank != null && (pairingChanged || !config.bingoSoloEnabled() || !config.bingoEnabled()))
        {
            bank.resetView();
        }
        if (bingo != null && (!config.bingoPlaytimeEnabled() || !config.bingoEnabled()))
        {
            bingo.discardPlaytime();
        }
        if ("bingoEnabled".equals(event.getKey())
            || "eventsEnabled".equals(event.getKey())
            || "dailyTasksEnabled".equals(event.getKey())
            || "dailyTasksOverlay".equals(event.getKey())
            || "dailyTasksDisplayMode".equals(event.getKey())
            || "bingoPasswordOverlay".equals(event.getKey())
            || "eventsShowLeaderboard".equals(event.getKey())
            || "eventsShowMyRank".equals(event.getKey()))
        {
            SwingUtilities.invokeLater(this::rebuildFeatures);
            return;
        }
        SwingUtilities.invokeLater(() ->
        {
            if (overviewFeature != null) { overviewFeature.refresh(); }
            if (bingoFeature != null) { bingoFeature.refreshManifest(); }
            if (eventFeature != null) { eventFeature.refresh(); }
            if (dailyTasksFeature != null) { dailyTasksFeature.refresh(); }
        });
    }

    private void rebuildFeatures()
    {
        disposeFeatures();
        List<ClanHQFeature> enabled = new ArrayList<>();
        overviewFeature = new OverviewFeature(
            new IdentityApiClient(httpClient, config, apiDestinationService),
            config,
            configManager,
            () -> dailyTasksFeature == null ? null : dailyTasksFeature.getSnapshot(),
            () -> bingoFeature == null ? null : bingoFeature.getManifest(),
            () -> loggedInRsn);
        SubmissionConsentService submissionConsent =
            new SubmissionConsentService(config, apiDestinationService);
        enabled.add(overviewFeature);
        CharacterSyncFeature characterSyncFeature = new CharacterSyncFeature(
            new CharacterSyncApiClient(
                httpClient, config, apiDestinationService),
            snapshotService,
            clientThread,
            submissionConsent);
        enabled.add(characterSyncFeature);
        if (config.eventsEnabled())
        {
            eventFeature = new EventFeature(new EventApiClient(
                httpClient, config, apiDestinationService), this::currentRsn,
                config::eventsShowLeaderboard, config::eventsShowMyRank);
            enabled.add(eventFeature);
            if (config.eventsShowLeaderboard() || config.eventsShowMyRank())
            {
                eventOverlay = new EventOverlay(eventFeature::getCurrentEvents,
                    config::eventsShowLeaderboard, config::eventsShowMyRank);
                overlayManager.add(eventOverlay);
            }
        }
        if (config.bingoEnabled())
        {
            bingoFeature = new BingoFeature(
                new BingoApiClient(httpClient, config, apiDestinationService),
                new BingoScreenshotService(drawManager, executor, () -> loggedInRsn),
                config::bingoScreenshotsEnabled,
                snapshotService,
                clientThread,
                submissionConsent,
                itemManager,
                config::bingoSubmitMode,
                () -> { if (overviewFeature != null) overviewFeature.refreshSummary(); },
                soloEncounter,
                Boolean.parseBoolean(configManager.getConfiguration(
                    ClanHQVerifierConfig.GROUP, ClanHQVerifierConfig.BINGO_PAUSED)),
                this::saveBingoPause);
            bingoFeature.setAccount(loggedInRsn);
            bingoFeature.setSoloStoppedListener(this::resetSoloView);
            enabled.add(bingoFeature);
            dripBankOverlay = new DripBankOverlay(client, tooltipManager, clientThread::invokeLater,
                bankSearch::layoutBank, () ->
            {
                BingoFeature bingo = bingoFeature;
                return bingo != null && config.bingoEnabled() && config.bingoSoloEnabled()
                    ? bingo.dripBank(currentRsn()) : null;
            }, itemManager::canonicalize, itemManager::getItemStats, rules ->
            {
                BingoFeature bingo = bingoFeature;
                return bingo == null ? Collections.emptyMap() : bingo.bankDebits(rules);
            });
            overlayManager.add(dripBankOverlay);
            mouseManager.registerMouseListener(dripBankOverlay.getMouseListener());
            soloGearOverlay = new SoloGearOverlay(() ->
            {
                BingoFeature bingo = bingoFeature;
                return bingo == null ? null : bingo.gearWarning(loggedInRsn);
            });
            overlayManager.add(soloGearOverlay);
            if (config.bingoPasswordOverlay())
            {
                bingoPasswordOverlay = new BingoPasswordOverlay(
                    () -> bingoFeature == null ? null : bingoFeature.getOverlayManifest(),
                    () -> loggedInRsn,
                    config,
                    compact -> configManager.setConfiguration(
                        ClanHQVerifierConfig.GROUP, ClanHQVerifierConfig.BINGO_COMPACT, compact));
                overlayManager.add(bingoPasswordOverlay);
            }
        }
        if (config.dailyTasksEnabled())
        {
            dailyTasksFeature = new DailyTasksFeature(
                new DailyTasksApiClient(
                    httpClient, config, apiDestinationService),
                config,
                configManager,
                skillIconManager,
                executor,
                () -> { if (overviewFeature != null) overviewFeature.refreshSummary(); },
                itemManager,
                this,
                infoBoxManager,
                spriteManager);
            activityTelemetryDetector = new ActivityTelemetryDetector(
                dailyTasksFeature, this::currentRsn);
            clientThread.invokeLater(this::resetActivityTelemetry);
            enabled.add(dailyTasksFeature);
            if (config.dailyTasksOverlay()
                && config.dailyTasksDisplayMode()
                    != ClanHQVerifierConfig.DailyTasksDisplayMode.INFO_BOXES)
            {
                overlayManager.add(dailyTasksFeature.getOverlay());
            }
        }
        features = enabled;
        shellPanel = new ClanHQPanel(enabled);
        features.forEach(ClanHQFeature::startUp);
        navigationButton = NavigationButton.builder()
            .tooltip("ClanHQ")
            .icon(createIcon())
            .panel(shellPanel)
            .build();
        clientToolbar.addNavigation(navigationButton);
    }

    private void disposeFeatures()
    {
        if (soloGearOverlay != null)
        {
            overlayManager.remove(soloGearOverlay);
            soloGearOverlay = null;
        }
        if (dripBankOverlay != null)
        {
            mouseManager.unregisterMouseListener(dripBankOverlay.getMouseListener());
            overlayManager.remove(dripBankOverlay);
            dripBankOverlay.resetView();
            dripBankOverlay = null;
        }
        if (dailyTasksFeature != null)
        {
            overlayManager.remove(dailyTasksFeature.getOverlay());
        }
        if (bingoPasswordOverlay != null)
        {
            overlayManager.remove(bingoPasswordOverlay);
            bingoPasswordOverlay = null;
        }
        if (eventOverlay != null)
        {
            overlayManager.remove(eventOverlay);
            eventOverlay = null;
        }
        features.forEach(ClanHQFeature::shutDown);
        features = Collections.emptyList();
        overviewFeature = null;
        bingoFeature = null;
        eventFeature = null;
        dailyTasksFeature = null;
        activityTelemetryDetector = null;
        if (navigationButton != null)
        {
            clientToolbar.removeNavigation(navigationButton);
            navigationButton = null;
        }
    }

    // Let RuneLite and Bank Tags apply their own filters first.
    @Subscribe(priority = -1)
    public void onScriptPreFired(ScriptPreFired event)
    {
        if (event.getScriptId() != ScriptID.BANKMAIN_BUILD) { return; }
        DripBankOverlay bank = dripBankOverlay;
        if (bank != null) { bank.beforeBankBuild(); }
    }

    @Subscribe(priority = -1)
    public void onScriptCallbackEvent(ScriptCallbackEvent event)
    {
        DripBankOverlay bank = dripBankOverlay;
        if (bank != null) { bank.onBankScript(event.getEventName()); }
    }

    @Subscribe(priority = -100)
    public void onPostMenuSort(PostMenuSort event)
    {
        DripBankOverlay bank = dripBankOverlay;
        if (bank != null) { bank.onPostMenuSort(); }
    }

    @Subscribe
    public void onLootReceived(LootReceived event)
    {
        if (client.getLocalPlayer() == null) { return; }
        ObservedDrop observedDrop = new ObservedDrop(
            client.getLocalPlayer().getName(),
            event.getType().name(),
            event.getName(),
            event.getItems(),
            java.time.Instant.now());
        BingoFeature bingo = bingoFeature;
        if (bingo != null)
        {
            bingo.onBankLoot(currentRsn(), event);
            bingo.onDrop(observedDrop);
        }
        if (eventFeature != null) { eventFeature.onLoot(event.getName()); }
        if (dailyTasksFeature != null)
        {
            dailyTasksFeature.observeDrop(observedDrop);
            dailyTasksFeature.observeLoot(event.getName());
        }
    }

    @Subscribe
    public void onStatChanged(StatChanged event)
    {
        if (eventFeature != null)
        {
            eventFeature.onSkillExperience(
                event.getSkill().getName(), event.getXp());
        }
        if (dailyTasksFeature != null && client.getGameState() == GameState.LOGGED_IN)
        {
            dailyTasksFeature.observeSkillExperience(
                currentRsn(), event.getSkill().getName(), event.getXp());
        }
        if ((activityTelemetryDetector != null || soloTelemetry != null)
            && event.getSkill() == Skill.AGILITY
            && client.getLocalPlayer() != null)
        {
            WorldPoint location = client.getLocalPlayer().getWorldLocation();
            agility(activityTelemetryDetector, event.getXp(), location);
            agility(soloTelemetry, event.getXp(), location);
        }
    }

    private static void agility(ActivityTelemetryDetector detector, int xp, WorldPoint location)
    {
        if (detector != null)
        {
            detector.onAgilityExperience(xp, location.getRegionID(), location.getX(),
                location.getY(), location.getPlane());
        }
    }

    @Subscribe
    public void onChatMessage(ChatMessage event)
    {
        boolean game = event.getType() == ChatMessageType.GAMEMESSAGE
            || event.getType() == ChatMessageType.SPAM;
        if (game || event.getType() == ChatMessageType.MESBOX)
        {
            BingoFeature bingo = bingoFeature;
            if (game && bingo != null)
            {
                bingo.soloChat(currentRsn(), event.getMessage());
                bingo.onBankChat(currentRsn(), event);
            }
            if (soloTelemetry != null) { soloTelemetry.onChatMessage(Text.removeTags(event.getMessage())); }
        }
        else if (event.getType() != ChatMessageType.CONSOLE)
        {
            return;
        }
        if (activityTelemetryDetector != null)
        {
            activityTelemetryDetector.onChatMessage(Text.removeTags(event.getMessage()));
        }
    }

    @Subscribe
    public void onMenuOptionClicked(MenuOptionClicked event)
    {
        DripBankOverlay bank = dripBankOverlay;
        if (bank != null) { bank.onMenuOptionClicked(event); }
        if (event.isConsumed()) { return; }
        BingoFeature bingo = bingoFeature;
        if (bingo != null) { bingo.onMenuOptionClicked(event); }
    }

    @Subscribe
    public void onWidgetLoaded(WidgetLoaded event)
    {
        if (event.getGroupId() == InterfaceID.BARBASSAULT_WAVECOMPLETE)
        {
            if (activityTelemetryDetector != null) { activityTelemetryDetector.onBarbarianAssaultWaveCompleted(); }
            if (soloTelemetry != null) { soloTelemetry.onBarbarianAssaultWaveCompleted(); }
        }
    }

    @Subscribe
    public void onVarbitChanged(VarbitChanged event)
    {
        activityCounter(activityTelemetryDetector, event);
        activityCounter(soloTelemetry, event);
    }

    private static void activityCounter(ActivityTelemetryDetector activityTelemetryDetector, VarbitChanged event)
    {
        if (activityTelemetryDetector == null)
        {
            return;
        }
        if (event.getVarbitId() == VarbitID.HOSIDIUS_TITHE_SCORE)
        {
            activityTelemetryDetector.onTitheSackAmount(event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.COLLECTION_MINIGAMES_PEST_COMPLETED)
        {
            activityTelemetryDetector.onCompletionCounter(
                "pest_control_game", event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.COLLECTION_OTHER_HUNTER_GUILD_COMPLETED)
        {
            activityTelemetryDetector.onCompletionCounter(
                "hunter_rumour", event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.COLLECTION_MINIGAMES_TRAWLER_COMPLETED)
        {
            activityTelemetryDetector.onCompletionCounter(
                "fishing_trawler_game", event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.COLLECTION_MINIGAMES_GIANTSFOUNDRY_COMPLETED)
        {
            activityTelemetryDetector.onCompletionCounter(
                "giants_foundry_commission", event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.COLLECTION_MINIGAMES_CONSTRUCTIONCONTRACTS_COMPLETED)
        {
            activityTelemetryDetector.onCompletionCounter(
                "mahogany_homes_contract", event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.VARLAMORE_WYRM_AGILITY_BASIC_PROGRESS)
        {
            activityTelemetryDetector.onWyrmAgilityProgress(
                false, event.getValue());
        }
        else if (event.getVarbitId()
            == VarbitID.VARLAMORE_WYRM_AGILITY_ADVANCED_PROGRESS)
        {
            activityTelemetryDetector.onWyrmAgilityProgress(
                true, event.getValue());
        }
    }

    @Subscribe
    public void onGameStateChanged(GameStateChanged event)
    {
        if (event.getGameState() != GameState.LOGGED_IN)
        {
            DripBankOverlay bank = dripBankOverlay;
            if (bank != null) { bank.resetView(); }
            BingoFeature bingo = bingoFeature;
            if (bingo != null)
            {
                bingo.stopPlaytime();
                if (event.getGameState() != GameState.LOADING) { bingo.setAccount(null); }
            }
            if (event.getGameState() != GameState.LOADING)
            {
                soloEncounter.disconnected();
                soloTelemetry = null;
                soloOwner = null;
                soloBoard = null;
                soloRsn = null;
            }
            loggedInRsn = null;
            if (dailyTasksFeature != null) { dailyTasksFeature.setAccount(null); }
            return;
        }
        loggedInRsn = currentRsn();
        resetActivityTelemetry();
        if (overviewFeature != null) { overviewFeature.refresh(); }
        if (eventFeature != null) { eventFeature.refresh(); }
        if (bingoFeature != null)
        {
            bingoFeature.setAccount(loggedInRsn);
            bingoFeature.refreshManifest();
        }
    }

    @Subscribe
    public void onInteractingChanged(InteractingChanged event)
    {
        Player player = client.getLocalPlayer();
        BingoFeature bingo = bingoFeature;
        if (player == null || bingo == null) { return; }
        if (event.getSource() == player && event.getTarget() instanceof NPC)
        {
            bingo.soloCombat(player.getName(), (NPC) event.getTarget());
        }
        else if (event.getTarget() == player && event.getSource() instanceof NPC)
        {
            bingo.soloCombat(player.getName(), (NPC) event.getSource());
        }
    }

    @Subscribe
    public void onActorDeath(ActorDeath event)
    {
        if (event.getActor() instanceof NPC) { soloEncounter.departed((NPC) event.getActor()); }
    }

    @Subscribe
    public void onNpcDespawned(NpcDespawned event)
    {
        soloEncounter.departed(event.getNpc());
    }

    @Subscribe
    public void onItemContainerChanged(ItemContainerChanged event)
    {
        BingoFeature bingo = bingoFeature;
        if (bingo != null && (event.getContainerId() == InventoryID.WORN
            || event.getContainerId() == InventoryID.INV))
        {
            DripBankOverlay bank = dripBankOverlay;
            if (bank != null) { bank.onInventoryChanged(); }
            bingo.checkEquipment(currentRsn());
        }
    }

    private void resetSoloView()
    {
        DripBankOverlay bank = dripBankOverlay;
        if (bank != null) { bank.resetView(); }
        // A revoke and rejoin between ticks must start with fresh activity counters.
        clientThread.invokeLater(() ->
        {
            soloOwner = null;
            soloBoard = null;
            soloRsn = null;
            soloTelemetry = null;
        });
    }

    private void saveBingoPause(boolean paused)
    {
        configManager.setConfiguration(ClanHQVerifierConfig.GROUP, ClanHQVerifierConfig.BINGO_PAUSED, paused);
    }

    /**
     * LOGGED_IN can arrive before RuneLite has populated the local player.
     * Recheck on ticks and refresh Overview only when the character changes.
     */
    @Subscribe
    public void onGameTick(GameTick event)
    {
        if (client.getGameState() != GameState.LOGGED_IN)
        {
            return;
        }
        String current = currentRsn();
        BingoFeature bingo = bingoFeature;
        if (bingo != null && !Objects.equals(current, loggedInRsn))
        {
            bingo.setAccount(current);
            if (current != null && bingo.getManifest() == null) { bingo.refreshManifest(); }
        }
        BingoManifest board = bingo == null ? null : bingo.soloEvent(current);
        if (board != null)
        {
            if (soloOwner != bingo || !board.sameTrackingSession(soloBoard) || !Objects.equals(soloRsn, current))
            {
                soloOwner = bingo;
                soloBoard = board;
                soloRsn = current;
                soloTelemetry = new ActivityTelemetryDetector(
                    (rsn, key, quantity, metadata) ->
                    {
                        if (board.sameTrackingSession(bingo.getManifest())) { bingo.soloActivity(rsn, key, quantity); }
                    },
                    this::currentRsn);
                seedActivityTelemetry(soloTelemetry);
            }
            Player player = client.getLocalPlayer();
            if (board.getGearRules() != null && player != null && player.getInteracting() instanceof NPC)
            {
                bingo.soloCombat(current, (NPC) player.getInteracting());
            }
        }
        else
        {
            soloOwner = null;
            soloBoard = null;
            soloRsn = null;
            soloTelemetry = null;
        }
        if (bingo != null) { bingo.sampleSolo(current); }
        if (bingo != null && config.bingoPlaytimeEnabled() && config.bingoEnabled())
        {
            int idleTicks = Math.min(client.getMouseIdleTicks(), client.getKeyboardIdleTicks());
            bingo.samplePlaytime(current, System.currentTimeMillis(),
                Math.max(0L, idleTicks) * Constants.CLIENT_TICK_LENGTH);
        }
        // Bind only after login has populated the local player. Stat events
        // arriving earlier must not use the previous character's XP baseline.
        if (dailyTasksFeature != null && dailyTasksFeature.setAccount(current))
        {
            for (Skill skill : Skill.values())
            {
                if (skill != Skill.OVERALL)
                {
                    dailyTasksFeature.observeSkillExperience(
                        current, skill.getName(), client.getSkillExperience(skill));
                }
            }
        }
        if (!Objects.equals(current, loggedInRsn))
        {
            loggedInRsn = current;
            if (overviewFeature != null)
            {
                overviewFeature.refresh();
            }
        }
    }

    private String currentRsn()
    {
        return client.getLocalPlayer() == null
            ? null : client.getLocalPlayer().getName();
    }

    private void resetActivityTelemetry()
    {
        seedActivityTelemetry(activityTelemetryDetector);
    }

    private void seedActivityTelemetry(ActivityTelemetryDetector detector)
    {
        if (detector == null || client.getGameState() != GameState.LOGGED_IN)
        {
            return;
        }
        detector.resetSession(
            client.getSkillExperience(Skill.AGILITY),
            client.getVarbitValue(VarbitID.HOSIDIUS_TITHE_SCORE),
            client.getVarbitValue(
                VarbitID.VARLAMORE_WYRM_AGILITY_BASIC_PROGRESS),
            client.getVarbitValue(
                VarbitID.VARLAMORE_WYRM_AGILITY_ADVANCED_PROGRESS));
        detector.resetCompletionCounter("pest_control_game",
            client.getVarbitValue(
                VarbitID.COLLECTION_MINIGAMES_PEST_COMPLETED));
        detector.resetCompletionCounter("hunter_rumour",
            client.getVarbitValue(
                VarbitID.COLLECTION_OTHER_HUNTER_GUILD_COMPLETED));
        detector.resetCompletionCounter("fishing_trawler_game",
            client.getVarbitValue(
                VarbitID.COLLECTION_MINIGAMES_TRAWLER_COMPLETED));
        detector.resetCompletionCounter("giants_foundry_commission",
            client.getVarbitValue(
                VarbitID.COLLECTION_MINIGAMES_GIANTSFOUNDRY_COMPLETED));
        detector.resetCompletionCounter("mahogany_homes_contract",
            client.getVarbitValue(
                VarbitID.COLLECTION_MINIGAMES_CONSTRUCTIONCONTRACTS_COMPLETED));
    }

    private static BufferedImage createIcon()
    {
        return ImageUtil.loadImageResource(
            ClanHQVerifierPlugin.class,
            "/com/clanhq/verifier/icons/overview.png");
    }
}
