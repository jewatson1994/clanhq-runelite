package com.clanhq.verifier.bingo;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.widgets.Widget;

/** Temporary presentation of the native bank children. Never change bank indices or actions. */
final class DripBankLayout
{
    private static final class Slot
    {
        final Widget widget;
        final int id;
        final int x;
        final int y;
        final boolean locked;
        final DripBankOrder order;

        Slot(Widget widget, DripBankWithdrawals rules, IntFunction<DripBankOrder> sort)
        {
            this.widget = widget;
            id = widget.getItemId();
            x = widget.getOriginalX();
            y = widget.getOriginalY();
            locked = !usable(rules, id, widget.getItemQuantity());
            order = locked || sort == null ? null : sort.apply(id);
        }

        void move(int left, int top)
        {
            if (widget.getOriginalX() == left && widget.getOriginalY() == top) { return; }
            widget.setOriginalX(left);
            widget.setOriginalY(top);
            widget.revalidate();
        }
    }

    private final Map<Widget, Slot> saved = new IdentityHashMap<>();
    private Widget grid;
    private int height;
    private int scroll;
    private boolean compacted;

    static boolean usable(DripBankWithdrawals rules, int id, int amount)
    {
        return id > 0 && id != ItemID.BANK_FILLER && amount > 0 && rules.usable(id, amount) > 0;
    }

    void restore()
    {
        for (Slot slot : saved.values())
        {
            if (slot.widget.getItemId() != slot.id) { continue; }
            if (slot.locked) { slot.widget.setHidden(false); }
            else { slot.move(slot.x, slot.y); }
        }
        if (compacted)
        {
            grid.setScrollHeight(height);
            grid.setScrollY(scroll);
        }
        clear();
    }

    void clear()
    {
        saved.clear();
        grid = null;
        compacted = false;
    }

    boolean contains(Widget widget)
    {
        Slot slot = saved.get(widget);
        return slot != null && slot.id == widget.getItemId() && !slot.locked;
    }

    void filter(Widget items, DripBankWithdrawals rules, IntFunction<DripBankOrder> sort)
    {
        if (grid == items) { restore(); }
        else { clear(); }
        Widget[] children = items.getChildren();
        if (children == null) { return; }
        // Only pack the slots the current tab/search actually laid out.
        List<Slot> visible = new ArrayList<>();
        for (Widget child : children)
        {
            if (child == null || child.isSelfHidden() || child.getItemId() <= 0) { continue; }
            Slot slot = new Slot(child, rules, sort);
            visible.add(slot);
            saved.put(child, slot);
        }

        // Positions stay in native reading order. Sort a separate list of usable
        // widgets, retaining the native order for equal keys and for Sort off.
        visible.sort(Comparator.comparingInt((Slot s) -> s.y).thenComparingInt(s -> s.x));
        List<Slot> usable = new ArrayList<>();
        for (Slot slot : visible)
        {
            if (slot.locked) { slot.widget.setHidden(true); }
            else { usable.add(slot); }
        }
        if (sort != null) { usable.sort(Comparator.comparing(slot -> slot.order)); }
        for (int i = 0; i < usable.size(); i++)
        {
            Slot target = visible.get(i);
            usable.get(i).move(target.x, target.y);
        }
        grid = items;
        int count = usable.size();
        if (count == visible.size()) { return; }
        height = grid.getScrollHeight();
        scroll = grid.getScrollY();
        int bottom = count == 0 ? 0 : visible.get(count - 1).y + 36;
        int compactHeight = Math.max(grid.getHeight(), bottom);
        if (height > compactHeight)
        {
            compacted = true;
            grid.setScrollHeight(compactHeight);
            grid.setScrollY(Math.min(scroll, compactHeight - grid.getHeight()));
        }
    }
}
