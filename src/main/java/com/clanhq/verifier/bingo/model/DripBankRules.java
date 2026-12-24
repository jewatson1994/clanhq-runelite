package com.clanhq.verifier.bingo.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Immutable personal allowances. Bank quantities are read locally by the overlay only. */
public final class DripBankRules
{
    private final long revision;
    private final Set<Integer> materials;
    private final Set<Integer> purchases;
    private final Set<Integer> ammo;
    private final Set<Integer> unrestricted;
    private final Set<Integer> travel;
    private final Set<Integer> review;
    private final Set<Integer> tools;
    private final Set<Integer> loot;
    private final Set<Integer> available;
    private final Map<Integer, Integer> balances;
    private final Map<Integer, String> reasons;
    private final Map<Integer, String> rewards;
    private final Map<String, Set<Integer>> encounters = new HashMap<>();

    private DripBankRules(JsonObject data)
    {
        revision = Long.parseLong(data.get("version").getAsString());
        materials = ids(data, "material_ids");
        purchases = ids(data, "purchase_ids");
        ammo = ids(data, "ammo_ids");
        unrestricted = ids(data, "unrestricted_ids");
        travel = ids(data, "travel_ids");
        review = ids(data, "review_ids");
        tools = ids(data, "tool_ids");
        loot = ids(data, "loot_ids");
        available = ids(data, "unlockable_ids");
        balances = new HashMap<>();
        for (Map.Entry<String, JsonElement> row : data.getAsJsonObject("allowances").entrySet())
        {
            int id = Integer.parseInt(row.getKey());
            int amount = Integer.parseInt(row.getValue().getAsString());
            if (id <= 0 || amount < 0) { throw new IllegalArgumentException("Invalid bank allowance"); }
            balances.put(id, amount);
        }
        reasons = labels(data, "reasons");
        rewards = labels(data, "rewards");
        if (data.has("encounters"))
        {
            JsonObject groups = data.getAsJsonObject("encounters");
            for (String group : groups.keySet()) { encounters.put(group, ids(groups, group)); }
        }
    }

    public static DripBankRules parse(JsonObject data)
    {
        if (data == null || !data.has("version") || !data.has("allowances"))
        {
            throw new IllegalArgumentException("Incomplete Drip Bank rules");
        }
        return new DripBankRules(data);
    }

    private static Set<Integer> ids(JsonObject data, String field)
    {
        return data.has(field) ? BingoGearRules.itemIds(data, field) : Set.of();
    }

    private static Map<Integer, String> labels(JsonObject data, String field)
    {
        Map<Integer, String> labels = new TreeMap<>();
        if (data.has(field))
        {
            data.getAsJsonObject(field).entrySet().forEach(row ->
                labels.put(Integer.parseInt(row.getKey()), row.getValue().getAsString()));
        }
        return java.util.Collections.unmodifiableMap(labels);
    }

    public long version() { return revision; }
    public boolean travelOnly(int id) { return travel.contains(id); }
    public boolean inReview(int id) { return review.contains(id); }
    public boolean unrestricted(int id) { return unrestricted.contains(id); }
    public boolean material(int id) { return materials.contains(id); }
    public boolean purchase(int id) { return purchases.contains(id); }
    public boolean ammunition(int id) { return ammo.contains(id); }
    public boolean tracked(int id) { return id == 995 || id == 11849 || material(id) || purchase(id); }
    public boolean tool(int id) { return tools.contains(id); }
    public boolean loot(int id) { return loot.contains(id); }
    public boolean unlockable(int id) { return available.contains(id); }
    public Map<Integer, String> rewards() { return rewards; }
    public Set<Integer> encounter(String key) { return encounters.getOrDefault(key, Set.of()); }

    public int usable(int id, int amount)
    {
        return Math.max(0, unrestricted(id) || travelOnly(id)
            ? amount : Math.min(amount, balances.getOrDefault(id, 0)));
    }

    public String reason(int id)
    {
        if (travelOnly(id)) { return "Travel only"; }
        if (inReview(id)) { return "Unverified gain waiting for organizer review"; }
        if (unrestricted(id)) { return "Available for this bingo"; }
        if (reasons.containsKey(id)) { return reasons.get(id); }
        if (ammunition(id)) { return "Earn this ammo type once through loot, purchase or crafting"; }
        if (purchase(id)) { return "Buy during bingo using eligible GP"; }
        if (material(id)) { return "Gather or process fresh materials during bingo"; }
        if (id == 995) { return "Eligible bingo GP"; }
        return "Locked for this bingo";
    }
}
