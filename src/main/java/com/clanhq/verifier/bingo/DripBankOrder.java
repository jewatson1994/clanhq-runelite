package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.EquipmentInventorySlot;
import net.runelite.api.ItemComposition;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.game.ItemStats;
import net.runelite.client.util.Text;

/** A display key computed once per usable widget during a grouped bank layout. */
final class DripBankOrder implements Comparable<DripBankOrder>
{
    private enum Group { COINS, GEAR, AMMO, RUNES, FOOD, POTIONS, SKILLING, TRAVEL, OTHER }

    private static final Pattern CHARGES = Pattern.compile("\\s*\\((\\d{1,9})\\)$");
    private static final Pattern AMMO = Pattern.compile(
        "\\b(?:arrows?|bolts?|dart|javelin|cannonball|chinchompa|throwing axe"
            + "|(?:bronze|iron|steel|black|mithril|adamant|rune|dragon|throwing) knife)"
            + "(?:\\s*\\((?:e|p\\+{0,2})\\))?$");
    private static final Comparator<DripBankOrder> ORDER = Comparator
        .comparing((DripBankOrder key) -> key.group)
        .thenComparingInt(key -> key.slot)
        .thenComparing(key -> key.name)
        .thenComparingInt(key -> -key.charges);

    private final Group group;
    private final int slot;
    private final String name;
    private final int charges;

    DripBankOrder(int id, DripBankRules rules, ItemComposition item, ItemStats stats)
    {
        String raw = item == null ? null : item.getName();
        String label = raw == null ? "" : Text.removeTags(raw).toLowerCase(Locale.ROOT);
        Matcher suffix = CHARGES.matcher(label);
        // Full potions and charged jewellery first, including double-digit charges.
        if (suffix.find())
        {
            name = label.substring(0, suffix.start());
            charges = Integer.parseInt(suffix.group(1));
        }
        else
        {
            name = label;
            charges = 0;
        }
        int equipment = stats == null || stats.getEquipment() == null
            ? -1 : stats.getEquipment().getSlot();
        group = classify(id, rules, item, equipment);
        slot = group == Group.GEAR && equipment >= 0 ? equipment : Integer.MAX_VALUE;
    }

    private Group classify(int id, DripBankRules rules, ItemComposition item, int equipment)
    {
        if (id == ItemID.COINS) { return Group.COINS; }
        if (rules.travelOnly(id) || name.contains("teleport")) { return Group.TRAVEL; }
        if (rules.tool(id)) { return Group.SKILLING; }
        if (equipment == EquipmentInventorySlot.AMMO.getSlotIdx() || AMMO.matcher(name).find()) { return Group.AMMO; }
        if (equipment >= 0) { return Group.GEAR; }
        if (name.endsWith(" rune")) { return Group.RUNES; }
        // RuneLite's equipment data can be absent while loading or for new items.
        String[] actions = item == null ? null : item.getInventoryActions();
        if (actions != null)
        {
            for (String action : actions)
            {
                if ("Wear".equalsIgnoreCase(action) || "Wield".equalsIgnoreCase(action)
                    || "Equip".equalsIgnoreCase(action)) { return Group.GEAR; }
                if ("Eat".equalsIgnoreCase(action)) { return Group.FOOD; }
                if ("Drink".equalsIgnoreCase(action)) { return Group.POTIONS; }
                if ("Clean".equalsIgnoreCase(action)) { return Group.SKILLING; }
            }
        }
        return rules.material(id) ? Group.SKILLING : Group.OTHER;
    }

    @Override
    public int compareTo(DripBankOrder other)
    {
        return ORDER.compare(this, other);
    }
}
