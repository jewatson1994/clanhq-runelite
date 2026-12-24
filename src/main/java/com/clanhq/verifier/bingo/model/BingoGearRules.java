package com.clanhq.verifier.bingo.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Equipment allowed for the single character named in a solo bingo manifest. */
public final class BingoGearRules
{
    private static final int MAX_EQUIPPED_ITEMS = 14;
    private static final Pattern SPACES = Pattern.compile("[_\\s\u00a0]+");

    private final String rsn;
    private final Set<Integer> allowedItemIds;
    private final Set<Integer> lockedInventoryItemIds;
    private final Set<Integer> unlockableItemIds;
    private final DripBankRules bank;

    private BingoGearRules(String rsn, Set<Integer> allowedItemIds, Set<Integer> lockedInventoryItemIds,
        Set<Integer> unlockableItemIds, DripBankRules bank)
    {
        this.bank = bank;
        this.rsn = rsn;
        this.allowedItemIds = Set.copyOf(allowedItemIds);
        this.lockedInventoryItemIds = Set.copyOf(lockedInventoryItemIds);
        this.unlockableItemIds = Set.copyOf(unlockableItemIds);
    }

    static BingoGearRules fromJson(JsonElement value)
    {
        // Only omission means unrestricted. An explicit JSON null is invalid.
        if (value == null)
        {
            return null;
        }
        if (!value.isJsonObject())
        {
            throw new IllegalArgumentException("Invalid Bingo solo_gear");
        }
        JsonObject data = value.getAsJsonObject();
        String rsn = registeredName(data.get("rsn"));
        Set<Integer> allowed = itemIds(data, "allowed_item_ids");
        Set<Integer> locked = itemIds(data, "locked_inventory_item_ids");
        Set<Integer> unlockable = data.has("unlockable_item_ids")
            ? itemIds(data, "unlockable_item_ids") : Set.of();
        if (!Collections.disjoint(allowed, locked) || !Collections.disjoint(allowed, unlockable))
        {
            throw new IllegalArgumentException("Conflicting Bingo solo_gear rules");
        }
        return new BingoGearRules(rsn, allowed, locked, unlockable, data.has("drip_bank")
            ? DripBankRules.parse(data.getAsJsonObject("drip_bank")) : null);
    }

    public DripBankRules bank() { return bank; }

    static Set<Integer> itemIds(JsonObject data, String field)
    {
        JsonElement items = data.get(field);
        if (items == null || !items.isJsonArray())
        {
            throw new IllegalArgumentException("Invalid Bingo solo_gear " + field);
        }
        Set<Integer> ids = new HashSet<>();
        for (JsonElement item : items.getAsJsonArray())
        {
            if (!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber())
            {
                throw new IllegalArgumentException("Invalid Bingo solo_gear item ID");
            }
            // Gson's getAsInt() would truncate fractions and wrap out-of-range IDs.
            int itemId = Integer.parseInt(item.getAsString());
            if (itemId <= 0)
            {
                throw new IllegalArgumentException("Invalid Bingo solo_gear item ID");
            }
            ids.add(itemId);
        }
        return ids;
    }

    String registeredName() { return rsn; }

    static String registeredName(JsonElement name)
    {
        String rsn = name != null && name.isJsonPrimitive() && name.getAsJsonPrimitive().isString()
            ? normalize(name.getAsString()) : "";
        if (rsn.isEmpty() || rsn.length() > 12)
        {
            throw new IllegalArgumentException("Invalid Bingo solo character");
        }
        return rsn;
    }

    static String normalize(String name)
    {
        return SPACES.matcher(name).replaceAll(" ").trim().toLowerCase(Locale.ROOT);
    }

    public boolean matches(String rsn)
    {
        return rsn != null && this.rsn.equals(normalize(rsn));
    }

    public boolean allows(int itemId)
    {
        return allowedItemIds.contains(itemId);
    }

    public boolean canUnlock(int itemId)
    {
        return unlockableItemIds.contains(itemId);
    }

    /** For local observations only. Never replace the server's manifest with this view. */
    public BingoGearRules withPending(Set<Integer> pending)
    {
        if (pending.isEmpty()) { return this; }
        Set<Integer> allowed = new HashSet<>(allowedItemIds);
        Set<Integer> locked = new HashSet<>(lockedInventoryItemIds);
        for (int id : pending)
        {
            if (canUnlock(id))
            {
                allowed.add(id);
                locked.remove(id);
            }
        }
        return new BingoGearRules(rsn, allowed, locked, unlockableItemIds, bank);
    }

    public BingoGearRules inActivity(String key)
    {
        if (key == null || bank == null || bank.encounter(key).isEmpty()) { return this; }
        Set<Integer> allowed = new HashSet<>(allowedItemIds);
        allowed.addAll(bank.encounter(key));
        Set<Integer> locked = new HashSet<>(lockedInventoryItemIds);
        locked.removeAll(allowed);
        return new BingoGearRules(rsn, allowed, locked, unlockableItemIds, bank);
    }

    // Most carried items are supplies. Only the event's explicit list blocks combat.
    public boolean lockedInInventory(int itemId)
    {
        return lockedInventoryItemIds.contains(itemId);
    }

    public boolean accepts(String rsn, Collection<Integer> equipped)
    {
        if (!matches(rsn) || equipped == null || equipped.size() > MAX_EQUIPPED_ITEMS)
        {
            return false;
        }
        for (Integer itemId : equipped)
        {
            if (itemId == null || !allows(itemId))
            {
                return false;
            }
        }
        return true;
    }
}
