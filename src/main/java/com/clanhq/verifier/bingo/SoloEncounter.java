package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoGearRules;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import net.runelite.api.NPC;
import net.runelite.api.Player;
import net.runelite.api.WorldView;

/** Client-thread history. Losing a target, changing gear or refreshing the manifest
 * cannot make an observed fight clean. Keep it through late loot and KC callbacks. */
public final class SoloEncounter
{
    static final int SETTLE_TICKS = 10;
    private static final Pattern SEPARATORS = Pattern.compile("[^a-z0-9]");
    // A player can wait indefinitely at these chests. Require the matching
    // boss to be engaged while eligible, including after a full client restart.
    private static final Set<String> CHEST_BOSSES = Set.of("obor", "bryophyta", "gauntlet", "corruptedgauntlet");
    private final Map<NPC, String> opponents = new IdentityHashMap<>();
    private final Set<NPC> interrupted = Collections.newSetFromMap(new IdentityHashMap<>());
    // A delayed chest or loot notification can arrive well after combat settles.
    private final Set<String> disqualifiedSources = new HashSet<>();
    private final Set<Integer> items = new LinkedHashSet<>();
    private final Set<Integer> pendingGear = new HashSet<>();
    // Chest rewards can arrive after the ten-tick combat history has cleared.
    private final Map<String, Set<Integer>> pendingSources = new HashMap<>();
    private String event;
    private String owner;
    private boolean blocked = true;
    private boolean inventoryClear;
    private String recentCleanSource;
    private int cleanStartTicks;
    private int quietTicks;
    // Feature shutdown can run on Swing. Only the client thread touches NPCs.
    private volatile boolean stopped;

    void stop() { stopped = true; }

    void bind(String eventId, String rsn, BingoGearRules rules)
    {
        if (!eventId.equals(event) || !rules.matches(owner))
        {
            opponents.clear();
            interrupted.clear();
            disqualifiedSources.clear();
            pendingSources.clear();
            event = eventId;
            owner = rsn;
            disconnected();
        }
        else if (stopped) { disconnected(); }
    }

    // Interaction events from before a restart will not be replayed. Check both
    // directions, and remember injured NPCs even if the player stepped away.
    boolean scanRecovery(Player player)
    {
        // An observed opponent already prevents the timer advancing. Rescan
        // when the last one leaves, before counting any quiet ticks.
        if (!opponents.isEmpty()) { return true; }
        WorldView view = player == null ? null : player.getWorldView();
        if (view == null) { return false; }
        Set<NPC> visible = Collections.newSetFromMap(new IdentityHashMap<>());
        for (NPC npc : view.npcs())
        {
            if (npc == null || npc.isDead() || npc.getCombatLevel() <= 0) { continue; }
            visible.add(npc);
            if (npc.getInteracting() == player || player.getInteracting() == npc)
            {
                engage(npc);
            }
            int ratio = npc.getHealthRatio();
            if (ratio >= 0 && ratio < npc.getHealthScale()) { interrupted.add(npc); }
        }
        interrupted.retainAll(visible);
        return true;
    }

    void engage(NPC opponent)
    {
        recentCleanSource = null;
        if (interrupted.contains(opponent))
        {
            blocked = true;
            cleanStartTicks = 0;
        }
        if (!opponents.containsKey(opponent))
        {
            String source = sourceKey(opponent.getName());
            opponents.put(opponent, source);
            if (!blocked())
            {
                disqualifiedSources.remove(source);
                pendingSources.remove(source);
            }
        }
        resetQuiet();
    }

    public void departed(NPC opponent)
    {
        interrupted.remove(opponent);
        String source = opponents.remove(opponent);
        if (source != null)
        {
            if (blocked() && !source.isEmpty()) { disqualifiedSources.add(source); }
            else if (inventoryClear && !source.isEmpty())
            {
                recentCleanSource = source;
                if (!pendingGear.isEmpty()) { pendingSources.put(source, new HashSet<>(pendingGear)); }
            }
            resetQuiet();
        }
    }

    // Compare a board key or Loot Tracker label with the opponent observed at combat start.
    private static String sourceKey(String label)
    {
        if (label == null) { return ""; }
        String key = SEPARATORS.matcher(label.toLowerCase(Locale.ROOT)).replaceAll("");
        switch (key)
        {
            case "oborchest":
            case "oborschest": return "obor";
            case "bryophytachest":
            case "bryophytaschest": return "bryophyta";
            case "crystallinehunllef":
            case "thegauntlet": return "gauntlet";
            case "corruptedhunllef":
            case "thecorruptedgauntlet": return "corruptedgauntlet";
            case "scurriustheratking": return "scurrius";
            case "thenightmare": return "nightmare";
            case "thehueycoatl": return "hueycoatl";
            case "theleviathan": return "leviathan";
            case "thewhisperer": return "whisperer";
            default: return key;
        }
    }

    boolean disqualified(String label)
    {
        return !disqualifiedSources.isEmpty() && disqualifiedSources.contains(sourceKey(label));
    }

    public void disconnected()
    {
        stopped = false;
        blocked = true;
        inventoryClear = false;
        recentCleanSource = null;
        cleanStartTicks = 0;
        quietTicks = 0;
        items.clear();
        pendingGear.clear();
        disqualifiedSources.addAll(pendingSources.keySet());
        pendingSources.clear();
        disqualifiedSources.addAll(CHEST_BOSSES);
        interrupted.addAll(opponents.keySet());
        for (String source : opponents.values())
        {
            if (!source.isEmpty()) { disqualifiedSources.add(source); }
        }
        opponents.clear();
    }

    private void resetQuiet()
    {
        quietTicks = 0;
        if (recovering()) { cleanStartTicks = 0; }
    }

    // Banking a switch before combat is enough. Once engaged, even a very
    // brief violation must outlive the inventory change and the NPC's death.
    void observeInventory(boolean clear)
    {
        inventoryClear = clear;
        if (!clear && !opponents.isEmpty())
        {
            blocked = true;
            resetQuiet();
        }
    }

    boolean inCombat() { return !opponents.isEmpty(); }

    boolean justFinishedClean() { return !inCombat() && recentCleanSource != null; }

    void observePending(int itemId)
    {
        if (inCombat()) { pendingGear.add(itemId); }
    }

    boolean usedPending(int itemId, String source)
    {
        if (pendingGear.contains(itemId)) { return true; }
        Set<Integer> prior = source == null ? null : pendingSources.get(sourceKey(source));
        return prior != null && prior.contains(itemId);
    }

    void resolvePending(int itemId, boolean confirmed)
    {
        pendingSources.entrySet().removeIf(entry ->
        {
            if (!entry.getValue().remove(itemId)) { return false; }
            if (!confirmed) { disqualifiedSources.add(entry.getKey()); }
            return !confirmed || entry.getValue().isEmpty();
        });
        if (pendingGear.remove(itemId) && !confirmed)
        {
            blocked = true;
            resetQuiet();
            recentCleanSource = null;
        }
    }

    boolean inventoryPermitsReward(String source)
    {
        // A reward may enter the backpack before the KC or loot callback.
        // Only the opponent just observed clean can use that earlier reading.
        return inventoryClear || (recentCleanSource != null && recentCleanSource.equals(sourceKey(source)));
    }

    void observe(BingoGearRules rules, String rsn, List<Integer> worn, boolean tick)
    {
        if (!rules.accepts(rsn, worn))
        {
            blocked = true;
            resetQuiet();
            return;
        }
        if (opponents.isEmpty() && tick)
        {
            quietTicks++;
            if (recovering()) { cleanStartTicks = quietTicks; }
            if (quietTicks >= SETTLE_TICKS) { clear(); }
        }
        if (!opponents.isEmpty() && !blocked)
        {
            items.addAll(worn);
            if (items.size() > 512) { blocked = true; }
        }
    }

    boolean recovering() { return cleanStartTicks < SETTLE_TICKS; }
    int cleanStartTicks() { return cleanStartTicks; }
    boolean blocked() { return stopped || blocked; }

    List<Integer> evidence(BingoGearRules rules, List<Integer> worn)
    {
        if (blocked() || worn == null) { return null; }
        Set<Integer> history = new LinkedHashSet<>(items);
        history.addAll(worn);
        if (history.size() > 512 || !history.stream().allMatch(rules::allows)) { return null; }
        return List.copyOf(history);
    }

    private void clear()
    {
        items.clear();
        pendingGear.clear();
        recentCleanSource = null;
        blocked = false;
        quietTicks = 0;
    }
}
