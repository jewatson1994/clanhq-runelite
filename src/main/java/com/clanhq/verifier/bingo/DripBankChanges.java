package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import net.runelite.api.Skill;

import static net.runelite.api.gameval.ItemID.COINS;
import static net.runelite.api.gameval.ItemID.FEATHER;
import static net.runelite.api.gameval.ItemID.GRACE;

/** One session's short-lived evidence. Never serialize either inventory snapshot. */
final class DripBankChanges
{
    private static final Set<Skill> GATHER = EnumSet.of(Skill.MINING, Skill.WOODCUTTING,
        Skill.FISHING, Skill.FARMING, Skill.HUNTER);
    private static final Set<Skill> PROCESS = EnumSet.of(Skill.SMITHING, Skill.CRAFTING,
        Skill.HERBLORE, Skill.FLETCHING, Skill.COOKING, Skill.RUNECRAFT, Skill.MAGIC,
        Skill.FIREMAKING, Skill.CONSTRUCTION, Skill.PRAYER, Skill.FARMING);

    private final Map<Integer, Integer> debits = new HashMap<>();
    private final Map<Integer, Drop> loot = new HashMap<>();
    private Map<Integer, Integer> previous;
    private long revision;
    private long pendingCoins;
    private int tick;
    private int agilityUntil;
    private int markDroppedUntil;
    private int takeId;
    private int takeUntil;
    private int buyId;
    private int buyUntil;
    private boolean hold;
    private boolean trading;

    private static final class Drop
    {
        final int quantity;
        final int expires;
        final boolean direct;

        Drop(int quantity, int expires, boolean direct)
        {
            this.quantity = quantity;
            this.expires = expires;
            this.direct = direct;
        }
    }

    void loot(int id, int amount, boolean direct)
    {
        if (amount > 0)
        {
            // The last pile is an upper bound, not a credit for loot left on the ground.
            loot.put(id, new Drop(amount, tick + (direct ? 2 : 60), direct));
        }
    }

    void take(int id)
    {
        takeId = id;
        takeUntil = tick + 10;
    }

    void buy(int id)
    {
        buyId = id;
        buyUntil = tick + 3;
    }

    void dropped(int id)
    {
        loot.remove(id);
        if (id == GRACE) { markDroppedUntil = tick + 200; }
    }

    Map<Integer, Integer> debitsFor(long version)
    {
        return revision == version ? Map.copyOf(debits) : Map.of();
    }

    boolean holdXp() { return hold; }

    // A cast consumes one item, possibly alongside runes from the inventory.
    // Match its exact proceeds locally, independently of staff or pouch use.
    int highAlchTarget(Map<Integer, Integer> inventory, IntUnaryOperator highPrice)
    {
        if (previous == null) { return 0; }
        int gain = inventory.getOrDefault(COINS, 0) - previous.getOrDefault(COINS, 0);
        if (gain <= 0) { return 0; }
        int target = 0;
        for (Map.Entry<Integer, Integer> row : previous.entrySet())
        {
            int id = row.getKey();
            if (row.getValue() - inventory.getOrDefault(id, 0) == 1 && highPrice.applyAsInt(id) == gain)
            {
                if (target != 0) { return 0; }
                target = id;
            }
        }
        return target;
    }

    private static Skill singleSkill(Set<Skill> gained, Set<Skill> candidates)
    {
        Skill result = null;
        for (Skill skill : gained)
        {
            if (!candidates.contains(skill)) { continue; }
            if (result != null) { return null; }
            result = skill;
        }
        return result;
    }

    private static void add(List<JsonObject> reports, String source, Map<Integer, Integer> deltas, Skill skill)
    {
        if (deltas.isEmpty()) { return; }
        JsonObject body = new JsonObject();
        JsonObject changes = new JsonObject();
        deltas.forEach((id, quantity) -> changes.addProperty(id.toString(), quantity));
        body.addProperty("source", source);
        body.add("changes", changes);
        if (skill != null) { body.addProperty("skill", skill.name().toLowerCase(Locale.ROOT)); }
        reports.add(body);
    }

    List<JsonObject> sample(DripBankRules rules, Map<Integer, Integer> inventory, Set<Skill> xp,
        boolean storage, boolean trade, boolean dialogue, int alchTarget)
    {
        tick++;
        hold = previous == null;
        Map<Integer, Integer> before = previous;
        if (revision != rules.version())
        {
            debits.clear();
            pendingCoins = 0;
            revision = rules.version();
        }
        if (xp.contains(Skill.AGILITY)) { agilityUntil = tick + 20; }
        loot.values().removeIf(drop -> drop.expires < tick);
        if (takeUntil < tick) { takeId = 0; }
        if (buyUntil < tick) { buyId = 0; }
        boolean exchange = trading || trade;
        trading = trade;
        if (storage || exchange)
        {
            takeId = buyId = 0;
            loot.clear();
        }
        List<JsonObject> reports = new ArrayList<>();
        // A trade offer may reserve inventory slots and then be cancelled.
        // Compare the last pre-trade quantities to the first post-trade snapshot.
        if (trade && before != null) { return reports; }
        previous = inventory;
        if (before == null || before.equals(inventory)) { return reports; }
        if (storage)
        {
            // Never interpret moving stock as a gain or debit. If a skilling
            // action overlaps the transfer we can't prove which inputs it used.
            hold = xp.stream().anyMatch(PROCESS::contains);
            return reports;
        }

        Map<Integer, Integer> losses = new HashMap<>();
        Map<Integer, Integer> gains = new HashMap<>();
        boolean clean = true;
        for (Map.Entry<Integer, Integer> row : before.entrySet())
        {
            int id = row.getKey();
            if (id != COINS && !rules.material(id)) { continue; }
            int spent = row.getValue() - inventory.getOrDefault(id, 0);
            if (spent <= 0) { continue; }
            int balance = Math.max(0, rules.usable(id, Integer.MAX_VALUE) - debits.getOrDefault(id, 0));
            int debit = Math.min(spent, balance);
            if (debit > 0) { debits.merge(id, debit, Integer::sum); }
            // Receipts are processed in order. A player can spend witnessed earnings
            // before the next refresh, but only confirmed GP can be withdrawn.
            if (id == COINS && spent > debit)
            {
                int extra = (int) Math.min(spent - debit, pendingCoins);
                debit += extra;
                pendingCoins -= extra;
            }
            // Mixed material stacks can't identify which units were processed.
            // GP is fungible: an overlarge cash stack may still pay a permitted cost.
            if (spent > debit || (id != COINS && row.getValue() > balance))
            {
                clean = false;
                hold = true;
            }
            if (debit > 0) { losses.put(id, -debit); }
        }
        Map<Integer, Integer> witnessed = new HashMap<>();
        for (Map.Entry<Integer, Integer> row : inventory.entrySet())
        {
            int id = row.getKey();
            int amount = row.getValue() - before.getOrDefault(id, 0);
            if (amount <= 0 || !rules.tracked(id)) { continue; }
            Drop drop = loot.remove(id);
            // The solo loot report handles the unlock. Picking up the same
            // ammo should not also create an organizer review.
            if (rules.ammunition(id) && drop != null && (drop.direct || takeId == id)
                && amount <= drop.quantity) { continue; }
            if (id == GRACE && takeId == GRACE && agilityUntil >= tick
                && tick > markDroppedUntil && amount == 1)
            {
                add(reports, "pickup", Map.of(id, amount), null);
            }
            else if (((id == COINS && alchTarget == 0) || rules.material(id)) && drop != null
                && (drop.direct || takeId == id) && amount <= drop.quantity)
            {
                witnessed.put(id, amount);
            }
            else { gains.put(id, amount); }
        }
        add(reports, "loot", witnessed, null);
        pendingCoins += witnessed.getOrDefault(COINS, 0);
        int output = gains.size() == 1 ? gains.keySet().iterator().next() : 0;
        boolean ground = gains.containsKey(takeId);
        boolean approvedPurchase = buyId == output || (dialogue && rules.purchase(output));
        if (ground || witnessed.containsKey(takeId) || (takeId == GRACE && !reports.isEmpty())) { takeId = 0; }
        if (gains.containsKey(buyId)) { buyId = 0; }

        if (!exchange && !ground && clean && output > 0)
        {
            Skill process = singleSkill(xp, PROCESS);
            Skill gather = singleSkill(xp, GATHER);
            String source = null;
            Skill skill = null;
            if (output == COINS && alchTarget > 0 && xp.contains(Skill.MAGIC)
                && (losses.isEmpty() || losses.keySet().equals(Set.of(alchTarget))))
            {
                // The server checks the target's eligibility and debits metered
                // inputs in the same transaction as the GP credit.
                if (rules.unrestricted(alchTarget) || rules.material(alchTarget))
                {
                    pendingCoins += gains.get(COINS);
                }
                add(reports, "alchemy", Map.of(alchTarget, -1, COINS, gains.get(COINS)), Skill.MAGIC);
                return reports;
            }
            else if (losses.size() == 1 && losses.containsKey(COINS) && approvedPurchase
                && (rules.purchase(output) || rules.material(output)))
            {
                source = "purchase";
            }
            else if (rules.material(output) && gather != null && gains.get(output) <= 28
                && (losses.isEmpty() || (gather == Skill.FISHING && losses.keySet().equals(Set.of(FEATHER)))))
            {
                add(reports, "spend", losses, null);
                add(reports, "gather", gains, gather);
                return reports;
            }
            else if (rules.ammunition(output) && (process == Skill.FLETCHING || process == Skill.SMITHING)
                && !losses.isEmpty() && losses.keySet().stream().allMatch(rules::material))
            {
                source = "ammunition";
                skill = process;
            }
            // Some intermediate products (e.g. unfinished potions) award no
            // XP. The server still requires an exact known recipe and ratio.
            else if (rules.material(output) && !losses.isEmpty()
                && losses.keySet().stream().anyMatch(rules::material))
            {
                source = "recipe";
                skill = process;
            }
            if (source != null)
            {
                gains.putAll(losses);
                add(reports, source, gains, skill);
                return reports;
            }
        }
        add(reports, "spend", losses, null);
        add(reports, "review", gains, null);
        return reports;
    }
}
