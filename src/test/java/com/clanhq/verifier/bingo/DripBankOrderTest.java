package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import com.google.gson.JsonParser;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ItemComposition;
import net.runelite.client.game.ItemEquipmentStats;
import net.runelite.client.game.ItemStats;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public final class DripBankOrderTest
{
    private static final DripBankRules RULES = DripBankRules.parse(new JsonParser().parse(
        "{\"version\":1,\"allowances\":{},\"travel_ids\":[1704],\"tool_ids\":[1275],\"material_ids\":[1511]}")
        .getAsJsonObject());

    @Test
    public void ordersByTypeThenEquipmentSlotNameAndRemainingDoses()
    {
        List<DripBankOrder> expected = List.of(
            key(995, "Coins", null),
            key(1, "Rune full helm", EquipmentInventorySlot.HEAD),
            key(2, "Abyssal whip", EquipmentInventorySlot.WEAPON),
            key(3, "Zamorakian spear", EquipmentInventorySlot.WEAPON),
            key(4, "Bandos chestplate", EquipmentInventorySlot.BODY),
            key(5, "Unlisted armour", null, "Wear"),
            key(6, "Dragon dart", EquipmentInventorySlot.WEAPON),
            key(7, "Ruby bolts (e)", null, "Wield"),
            key(18, "Rune knife(p++)", EquipmentInventorySlot.WEAPON),
            key(8, "Unlisted missile", EquipmentInventorySlot.AMMO),
            key(9, "Air rune", null),
            key(10, "Water rune", null),
            key(11, "Shark", null, "Eat"),
            key(12, "Prayer potion(4)", null, "Drink"),
            key(13, "Prayer potion(1)", null, "Drink"),
            key(14, "Super restore(3)", null, "Drink"),
            key(1511, "Logs", null),
            key(1275, "Rune pickaxe", EquipmentInventorySlot.WEAPON),
            key(1704, "Amulet of glory", EquipmentInventorySlot.AMULET),
            key(15, "Teleport crystal (10)", null),
            key(16, "Teleport crystal (2)", null),
            new DripBankOrder(17, RULES, null, null));
        List<DripBankOrder> actual = new ArrayList<>(expected);
        Collections.reverse(actual);
        Collections.sort(actual);
        assertEquals(expected, actual);
    }

    private static DripBankOrder key(int id, String name, EquipmentInventorySlot slot, String... actions)
    {
        ItemComposition item = (ItemComposition) Proxy.newProxyInstance(ItemComposition.class.getClassLoader(),
            new Class<?>[] {ItemComposition.class}, (proxy, method, args) ->
            {
                switch (method.getName())
                {
                    case "getName": return name;
                    case "getInventoryActions": return actions;
                    default: throw new AssertionError(method.getName());
                }
            });
        ItemStats stats = slot == null ? null
            : new ItemStats(true, 0, 0, ItemEquipmentStats.builder().slot(slot.getSlotIdx()).build());
        return new DripBankOrder(id, RULES, item, stats);
    }
}
