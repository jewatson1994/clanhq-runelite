package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import java.util.HashMap;
import java.util.Map;
import java.util.function.IntUnaryOperator;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.Menu;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.gameval.InterfaceID.Bankmain;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.client.util.QuantityFormatter;
import net.runelite.client.util.Text;

/** Client-thread view of the quantity that can still leave the bank. */
final class DripBankWithdrawals
{
    private static final int COUNT_DIALOG = 1;
    private final Client client;
    private final IntUnaryOperator canonicalize;
    private final Map<Integer, Long> used = new HashMap<>();
    private final Map<Integer, Integer> pending = new HashMap<>();
    private DripBankRules rules;
    private int promptItem;
    private int promptStock;
    private int promptUntil;

    DripBankWithdrawals(Client client, IntUnaryOperator canonicalize)
    {
        this.client = client;
        this.canonicalize = canonicalize;
    }

    void refresh(DripBankRules next, Map<Integer, Integer> debits)
    {
        rules = next;
        used.clear();
        if (next == null)
        {
            promptItem = 0;
            pending.clear();
            return;
        }
        debits.forEach((id, amount) -> used.put(id, amount.longValue()));
        count(InventoryID.INV);
        count(InventoryID.WORN);
    }

    private void count(int containerId)
    {
        ItemContainer container = client.getItemContainer(containerId);
        if (container == null) { return; }
        for (Item item : container.getItems())
        {
            if (item.getId() > 0 && item.getQuantity() > 0)
            {
                int id = canonicalize.applyAsInt(item.getId());
                used.merge(id, (long) item.getQuantity(), Long::sum);
            }
        }
    }

    int usable(int id, int stock)
    {
        if (rules == null || stock <= 0) { return 0; }
        if (rules.unrestricted(id) || rules.travelOnly(id)) { return stock; }
        long remaining = rules.usable(id, Integer.MAX_VALUE) - used.getOrDefault(id, 0L);
        return (int) Math.min(stock, Math.max(0L, remaining));
    }

    private static boolean bankOp(MenuEntry entry)
    {
        return entry.getParam1() == Bankmain.ITEMS && entry.getParam0() >= 0
            && (entry.getType() == MenuAction.CC_OP || entry.getType() == MenuAction.CC_OP_LOW_PRIORITY);
    }

    private Item resolve(MenuEntry entry)
    {
        ItemContainer bank = client.getItemContainer(InventoryID.BANK);
        Item item = bank == null ? null : bank.getItem(entry.getParam0());
        return item != null && item.getId() > 0 && item.getQuantity() > 0
            && (entry.getItemId() <= 0 || entry.getItemId() == item.getId()) ? item : null;
    }

    // The quantity buttons can change what op 1 means. Read the actual game
    // label, including a saved Withdraw-X quantity, rather than assuming op IDs.
    private static String option(MenuEntry entry)
    {
        return Text.removeTags(entry.getOption()).trim();
    }

    private static int quantity(String option, int stock)
    {
        if ("Withdraw-All".equalsIgnoreCase(option)) { return stock; }
        if ("Withdraw-All-but-1".equalsIgnoreCase(option)) { return stock - 1; }
        if ("Withdraw-X".equalsIgnoreCase(option)) { return -1; }
        if (!option.regionMatches(true, 0, "Withdraw-", 0, 9)) { return 0; }
        try
        {
            return Integer.parseInt(option.substring(9).replace(",", ""));
        }
        catch (NumberFormatException ignored)
        {
            return 0;
        }
    }

    // Only reorder existing actions on the same real bank slot. Never issue
    // an action, set the saved X value or enter a quantity for the player.
    void sort(Menu menu)
    {
        MenuEntry[] entries = menu.getMenuEntries();
        for (int i = entries.length - 1; i >= 0; i--)
        {
            MenuEntry all = entries[i];
            if (!bankOp(all) || !"Withdraw-All".equalsIgnoreCase(option(all))) { continue; }
            Item item = resolve(all);
            if (item == null) { return; }
            int stock = item.getQuantity();
            int limit = usable(item.getId(), stock);
            if (limit <= 0 || limit >= stock) { return; }

            int best = -1;
            for (int j = entries.length - 1; j >= 0; j--)
            {
                MenuEntry candidate = entries[j];
                if (!bankOp(candidate) || candidate.getParam0() != all.getParam0()
                    || (candidate.getItemId() > 0 && candidate.getItemId() != item.getId())) { continue; }
                int amount = quantity(option(candidate), stock);
                if (amount == limit) { best = j; break; }
                if (amount == -1 && best < 0) { best = j; }
            }
            mark(all, "ff9977", "over limit");
            if (best < 0) { return; }
            MenuEntry choice = entries[best];
            mark(choice, "80ffb0", "Drip max " + QuantityFormatter.formatNumber(limit));
            if (best < i)
            {
                choice.setType(MenuAction.CC_OP);
                entries[best] = all;
                entries[i] = choice;
                menu.setMenuEntries(entries);
            }
            return;
        }
    }

    private static void mark(MenuEntry entry, String color, String label)
    {
        String suffix = " <col=" + color + ">(" + label + ")</col>";
        if (!entry.getTarget().endsWith(suffix)) { entry.setTarget(entry.getTarget() + suffix); }
    }

    void check(MenuOptionClicked event, boolean stale)
    {
        MenuEntry entry = event.getMenuEntry();
        if (!bankOp(entry)) { return; }
        promptItem = 0;
        String action = option(entry);
        if (!action.regionMatches(true, 0, "Withdraw-", 0, 9)) { return; }
        Item item = resolve(entry);
        if (stale || item == null)
        {
            event.consume();
            message("Bank changed. Please select the item again.");
            return;
        }
        int id = item.getId();
        int stock = item.getQuantity();
        int limit = usable(id, stock);
        if (limit == 0)
        {
            event.consume();
            message("No remaining allowance for this item.");
            return;
        }
        if (pending.getOrDefault(id, 0) > client.getTickCount())
        {
            event.consume();
            message("Waiting for the bank to update.");
            return;
        }
        if (limit >= stock) { return; }
        int amount = quantity(action, stock);
        String max = QuantityFormatter.formatNumber(limit);
        if (amount == -1)
        {
            promptItem = id;
            promptStock = stock;
            promptUntil = client.getTickCount() + 2;
            message("Enter up to " + max + " in Withdraw-X.");
        }
        else if (amount <= 0 || amount > limit)
        {
            event.consume();
            message("Over limit. Use Withdraw-X for up to " + max + ".");
        }
        else
        {
            // Ignore double clicks before the server has reflected this transfer.
            pending.put(id, client.getTickCount() + 2);
        }
    }

    String buttonLabel()
    {
        if (promptItem != 0)
        {
            if (client.getVarcIntValue(VarClientID.MESLAYERMODE) == COUNT_DIALOG)
            {
                promptUntil = -1;
                return "Max " + QuantityFormatter.formatNumber(usable(promptItem, promptStock));
            }
            if (client.getTickCount() >= promptUntil) { promptItem = 0; }
        }
        return "Drip Bank";
    }

    private void message(String text)
    {
        client.addChatMessage(ChatMessageType.GAMEMESSAGE, "", "Drip Bank: " + text, null);
    }
}
