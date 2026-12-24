package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoGearRules;
import com.clanhq.verifier.bingo.model.BingoManifest;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** Short-lived local permissions for eligible loot being submitted. Guarded by SoloBingoTracker. */
final class SoloUnlocks
{
    private static final Set<String> SOURCES = Set.of("NPC", "EVENT", "PICKPOCKET");
    private static final int TIMEOUT_SECONDS = 30;
    private final Map<Integer, Entry> pending = new LinkedHashMap<>();
    private Instant nextRefresh;

    private static final class Entry
    {
        final BingoDrop drop;
        final CompletableFuture<Boolean> confirmed = new CompletableFuture<>();
        boolean present;
        boolean wornSinceSample;

        Entry(BingoDrop drop) { this.drop = drop; }
    }

    void begin(BingoManifest active, BingoDrop drop, Instant now)
    {
        BingoGearRules rules = active.getGearRules();
        int id = drop.getItem().getItemId();
        if (rules != null && active.isJoined() && active.getEventId().equals(drop.getEventId())
            && rules.matches(drop.getRsn()) && rules.canUnlock(id) && SOURCES.contains(drop.getSourceType())
            && drop.getEncounterItemIds() != null && drop.getCleanStartTicks() == SoloEncounter.SETTLE_TICKS
            && now.isBefore(drop.getOccurredAt().plusSeconds(TIMEOUT_SECONDS)))
        {
            // A repeat must not extend the wait or replace a previous submission's verdict.
            if (pending.isEmpty()) { nextRefresh = now.plusSeconds(10); }
            pending.computeIfAbsent(id, ignored -> new Entry(drop));
        }
    }

    // The immediate post-upload refresh can be stale or temporarily unavailable.
    // Check again twice within the window, sharing one request across all items.
    boolean refreshDue(Instant now)
    {
        if (pending.isEmpty() || now.isBefore(nextRefresh)) { return false; }
        nextRefresh = now.plusSeconds(10);
        return true;
    }

    void reject(BingoDrop drop)
    {
        Entry entry = pending.get(drop.getItem().getItemId());
        if (entry != null && entry.drop == drop) { entry.confirmed.complete(false); }
    }

    void clear()
    {
        for (Entry entry : pending.values()) { entry.confirmed.complete(false); }
        pending.clear();
    }

    // An upload receipt or a stale refresh alone never authorizes dependent reports.
    void reconcile(BingoManifest active, Instant now, SoloEncounter encounter, SoloXpSampler xp)
    {
        BingoGearRules rules = active.getGearRules();
        Iterator<Entry> entries = pending.values().iterator();
        while (entries.hasNext())
        {
            Entry entry = entries.next();
            int id = entry.drop.getItem().getItemId();
            entry.present = false;
            boolean valid = active.getEventId().equals(entry.drop.getEventId())
                && rules.matches(entry.drop.getRsn()) && !entry.confirmed.isDone()
                && now.isBefore(entry.drop.getOccurredAt().plusSeconds(TIMEOUT_SECONDS));
            if (valid && rules.canUnlock(id)) { continue; }
            boolean confirmed = valid && rules.allows(id);
            entries.remove();
            encounter.resolvePending(id, confirmed);
            if (!confirmed && entry.wornSinceSample) { xp.reset(); }
            entry.confirmed.complete(confirmed);
        }
    }

    BingoGearRules localRules(BingoGearRules rules)
    {
        return rules.withPending(pending.keySet());
    }

    void observeWorn(List<Integer> worn, SoloEncounter encounter)
    {
        if (worn == null || pending.isEmpty()) { return; }
        for (int id : worn)
        {
            Entry entry = pending.get(id);
            if (entry != null)
            {
                entry.wornSinceSample = true;
                entry.present = true;
                encounter.observePending(id);
            }
        }
    }

    boolean lockedInInventory(int id, BingoGearRules rules, SoloEncounter encounter)
    {
        if (!rules.lockedInInventory(id)) { return false; }
        Entry entry = pending.get(id);
        if (entry == null) { return true; }
        entry.present = true;
        encounter.observePending(id);
        return false;
    }

    boolean holdXp()
    {
        for (Entry entry : pending.values())
        {
            if (entry.wornSinceSample) { return true; }
        }
        return false;
    }

    String pendingName()
    {
        return pending.isEmpty() ? null : pending.values().iterator().next().drop.getItem().getName();
    }

    // Freeze the dependencies at observation time, before registering any items in this loot pile.
    CompletableFuture<Boolean> approval(SoloEncounter encounter, String source)
    {
        CompletableFuture<Boolean> result = CompletableFuture.completedFuture(true);
        for (Entry entry : pending.values())
        {
            if (entry.present || encounter.usedPending(entry.drop.getItem().getItemId(), source))
            {
                result = result.thenCombine(entry.confirmed, (prior, current) -> prior && current);
            }
        }
        return result;
    }
}
