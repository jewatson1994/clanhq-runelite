package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.geom.Area;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntUnaryOperator;
import java.util.function.Supplier;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.Menu;
import net.runelite.api.Point;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.gameval.InterfaceID.Bankmain;
import net.runelite.api.gameval.InterfaceID.BankpinKeypad;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.vars.InputType;
import net.runelite.api.widgets.Widget;
import net.runelite.client.game.ItemStats;
import net.runelite.client.input.MouseAdapter;
import net.runelite.client.input.MouseListener;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;
import net.runelite.client.ui.overlay.tooltip.Tooltip;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;
import net.runelite.client.util.QuantityFormatter;
import net.runelite.client.util.Text;

/** Filters the native bank layout. The game owns every item widget and every bank action. */
public final class DripBankOverlay extends Overlay
{
    private static final Color PANEL = new Color(0x181A1D);
    private static final Color HOVER = new Color(0x393A3F);
    private static final Color NORMAL = new Color(0xF2D29B);
    private static final Color USABLE = new Color(0x82F6AC);
    private static final Color REVIEW = new Color(0xFFBF52);
    private static final Color TRAVEL = new Color(0x7BCBFF);
    private static final Font LABEL = BingoStyle.BOLD.deriveFont(12f);
    private static final Font COUNT = BingoStyle.CODE.deriveFont(10f);
    private static final int HEIGHT = 22;
    private static final int WIDTH = 188;
    private static final int SORT_WIDTH = 64;

    private final Client client;
    private final TooltipManager tooltips;
    private final Consumer<Runnable> later;
    private final Runnable layoutBank;
    private final Supplier<DripBankRules> rules;
    private final IntFunction<ItemStats> itemStats;
    private final Set<Integer> usableIds = new HashSet<>();

    // The AWT listener only sees the last painted buttons. All game reads stay on the client thread.
    private volatile Rectangle[] buttons;
    private boolean sorted = true;
    private final DripBankWithdrawals withdrawals;
    private final Function<DripBankRules, Map<Integer, Integer>> debits;
    private boolean holdingsChanged;
    private volatile DripBankRules selectedRules;
    private final DripBankLayout layout = new DripBankLayout();
    private boolean refreshQueued;
    private final MouseListener mouse = new MouseAdapter()
    {
        @Override
        public MouseEvent mousePressed(MouseEvent event)
        {
            Rectangle[] painted = buttons;
            if (event.isConsumed() || event.getButton() != MouseEvent.BUTTON1 || painted == null) { return event; }
            for (int i = 0; i < painted.length; i++)
            {
                if (!painted[i].contains(event.getPoint())) { continue; }
                int button = i;
                later.accept(() ->
                {
                    if (!Arrays.equals(painted, buttons) || busy()) { return; }
                    if (button == 2) { toggleSort(); }
                    else { selectView(button == 1); }
                });
                event.consume();
                break;
            }
            return event;
        }
    };

    public DripBankOverlay(Client client, TooltipManager tooltips, Consumer<Runnable> later,
        Runnable layoutBank, Supplier<DripBankRules> rules, IntUnaryOperator canonicalize,
        IntFunction<ItemStats> itemStats, Function<DripBankRules, Map<Integer, Integer>> debits)
    {
        this.client = client;
        this.tooltips = tooltips;
        this.later = later;
        this.layoutBank = layoutBank;
        this.rules = rules;
        this.itemStats = itemStats;
        this.debits = debits;
        withdrawals = new DripBankWithdrawals(client, canonicalize);
        setPosition(OverlayPosition.DYNAMIC);
        setLayer(OverlayLayer.ABOVE_WIDGETS);
    }

    public MouseListener getMouseListener()
    {
        return mouse;
    }

    public void resetView()
    {
        buttons = null;
        if (selectedRules != null)
        {
            selectedRules = null;
            later.accept(() ->
            {
                if (selectedRules != null) { return; }
                holdingsChanged = false;
                withdrawals.refresh(null, Map.of());
                if (!bankOpen()) { layout.clear(); return; }
                layout.restore();
                layoutBank.run();
            });
        }
    }

    private boolean bankOpen()
    {
        return client.getGameState() == GameState.LOGGED_IN && visible(Bankmain.FRAME) && visible(Bankmain.ITEMS);
    }

    private boolean busy()
    {
        return client.isMenuOpen() || client.isDraggingWidget();
    }

    // Always called on the client thread, outside of bank scripts.
    private void selectView(boolean select)
    {
        if (!bankOpen()) { return; }
        DripBankRules next = select ? rules.get() : null;
        if (next == selectedRules && !holdingsChanged) { return; }
        layout.restore();
        holdingsChanged = false;
        withdrawals.refresh(next, next == null ? Map.of() : debits.apply(next));
        selectedRules = next;
        layoutBank.run();
        if (next != null && !refreshQueued && bankOpen()) { applyLayout(next); }
    }

    private void toggleSort()
    {
        DripBankRules active = selectedRules;
        if (active == null || active != rules.get() || holdingsChanged || !bankOpen()) { return; }
        sorted = !sorted;
        applyLayout(active);
    }

    private void applyLayout(DripBankRules active)
    {
        layout.filter(client.getWidget(Bankmain.ITEMS), withdrawals, sorted
            ? id -> new DripBankOrder(id, active, client.getItemDefinition(id), itemStats.apply(id)) : null);
    }

    public void onInventoryChanged()
    {
        if (selectedRules != null) { holdingsChanged = true; }
    }

    public void onPostMenuSort()
    {
        if (selectedRules != null && !holdingsChanged && !busy() && bankOpen())
        {
            withdrawals.sort(client.getMenu());
        }
    }

    public void onMenuOptionClicked(MenuOptionClicked event)
    {
        if (selectedRules != null && !event.isConsumed() && bankOpen())
        {
            withdrawals.check(event, holdingsChanged || selectedRules != rules.get());
        }
    }

    public void beforeBankBuild()
    {
        if (selectedRules == null) { return; }
        layout.restore();
        queueFilter();
    }

    // Recheck the actual children after a native rebuild, including layouts which
    // bypass the bankSearchFilter callback. Never move a live menu target.
    private void queueFilter()
    {
        if (refreshQueued || busy()) { return; }
        refreshQueued = true;
        later.accept(() ->
        {
            refreshQueued = false;
            DripBankRules selected = selectedRules;
            if (selected != null && bankOpen() && !busy())
            {
                applyLayout(selected);
            }
        });
    }

    public void onBankScript(String name)
    {
        DripBankRules active = selectedRules;
        if (active == null) { return; }
        if ("bankBuildTab".equals(name))
        {
            // Snapshot once per layout. The per-item callback only gives us an ID,
            // so check bank quantities here to exclude zero-quantity placeholders.
            usableIds.clear();
            ItemContainer bank = client.getItemContainer(InventoryID.BANK);
            if (bank == null) { return; }
            for (Item item : bank.getItems())
            {
                int id = item.getId();
                if (id > 0 && id != ItemID.BANK_FILLER && withdrawals.usable(id, item.getQuantity()) > 0)
                {
                    usableIds.add(id);
                }
            }

            // Use one compact grid on the main tab. The native numbered-tab
            // and search layouts already call bankSearchFilter in their own scope.
            int size = client.getIntStackSize();
            if (size > 0 && client.getVarbitValue(VarbitID.BANK_CURRENTTAB) == 0
                && client.getVarcIntValue(VarClientID.MESLAYERMODE) != InputType.SEARCH.getType())
            {
                client.getIntStack()[size - 1] = 1;
            }
        }
        else if ("bankSearchFilter".equals(name))
        {
            int[] stack = client.getIntStack();
            int size = client.getIntStackSize();
            // [match, itemId]. Only veto items. Preserve native search (-1)
            // and any explicit match / exclusion from other bank plugins.
            if (size >= 2 && !usableIds.contains(stack[size - 1]))
            {
                stack[size - 2] = 0;
            }
        }
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        Widget frame = client.getGameState() == GameState.LOGGED_IN ? client.getWidget(Bankmain.FRAME) : null;
        Widget grid = frame == null || frame.isHidden() ? null : client.getWidget(Bankmain.ITEMS);
        DripBankRules active = grid == null || grid.isHidden() ? null : rules.get();
        if (active == null)
        {
            resetView();
            return null;
        }
        // The popup layer stays visible on a normal bank. Only an attached interface blocks it.
        if (client.getComponentTable().get(Bankmain.POPUP) != null || visible(BankpinKeypad.UNIVERSE))
        {
            buttons = null;
            return null;
        }

        boolean blocked = busy();
        DripBankRules selected = selectedRules;
        if (selected != null && (selected != active || holdingsChanged) && !blocked && !refreshQueued)
        {
            // Defer manifest changes until the menu closes so its target can't move.
            refreshQueued = true;
            later.accept(() ->
            {
                refreshQueued = false;
                if (selectedRules != null && !busy()) { selectView(true); }
            });
        }
        Graphics2D g = (Graphics2D) graphics.create();
        try
        {
            BingoStyle.configure(g);
            Point pointer = blocked ? new Point(-1, -1) : client.getMouseCanvasPosition();
            Rectangle bank = frame.getBounds();
            // Fixed mode leaves no space above the bank. Use the non-interactive title strip there.
            boolean inTitle = bank.y < HEIGHT + 3;
            int minimum = selected == null ? WIDTH : WIDTH + SORT_WIDTH;
            int width = inTitle ? Math.max(minimum, Math.min(324, bank.width - 176)) : minimum;
            Rectangle bar = new Rectangle(bank.x + (bank.width - width) / 2,
                inTitle ? bank.y + 5 : bank.y - HEIGHT - 3, width, HEIGHT);
            if (client.isMenuOpen())
            {
                Menu menu = client.getMenu();
                Area area = new Area(bank.union(bar));
                area.subtract(new Area(new Rectangle(menu.getMenuX(), menu.getMenuY(),
                    menu.getMenuWidth(), menu.getMenuHeight())));
                g.clip(area);
            }
            Rectangle[] painted = drawButtons(g, bar, selected != null, pointer, inTitle);
            buttons = blocked ? null : painted;
            if (selected != null)
            {
                drawBank(g, grid, selected, pointer);
            }
        }
        finally
        {
            g.dispose();
        }
        return null;
    }

    private boolean visible(int id)
    {
        Widget widget = client.getWidget(id);
        return widget != null && !widget.isHidden();
    }

    private Rectangle[] drawButtons(Graphics2D g, Rectangle bar, boolean selected, Point pointer, boolean inTitle)
    {
        int views = selected ? bar.width - SORT_WIDTH : bar.width;
        int half = views / 2;
        Rectangle[] targets = new Rectangle[selected ? 3 : 2];
        targets[0] = new Rectangle(bar.x, bar.y, half, HEIGHT);
        targets[1] = new Rectangle(bar.x + half, bar.y, views - half, HEIGHT);
        if (selected) { targets[2] = new Rectangle(bar.x + views, bar.y, SORT_WIDTH, HEIGHT); }
        g.setColor(PANEL);
        g.fillRoundRect(bar.x, bar.y, bar.width, bar.height, 8, 8);
        for (int i = 0; i < targets.length; i++)
        {
            Rectangle target = targets[i];
            boolean on = i == 2 ? sorted : selected == (i == 1);
            boolean hover = target.contains(pointer.getX(), pointer.getY());
            g.setColor(on ? (i == 2 ? TRAVEL : selected ? USABLE : NORMAL) : hover ? HOVER : PANEL);
            g.fillRoundRect(target.x + 2, bar.y + 2, target.width - 4, HEIGHT - 4, 6, 6);
            g.setColor(on ? PANEL : Color.WHITE);
            g.setFont(LABEL);
            String text = i == 2 ? (sorted ? "Sort on" : "Sort off")
                : i == 0 ? "Normal Bank" : selected ? withdrawals.buttonLabel() : "Drip Bank";
            if (g.getFontMetrics().stringWidth(text) > target.width - 6)
            {
                g.setFont(COUNT);
                text = text.replace(",", "");
            }
            g.drawString(text, target.x + (target.width - g.getFontMetrics().stringWidth(text)) / 2, bar.y + 15);
        }
        if (selected && targets[2].contains(pointer.getX(), pointer.getY()))
        {
            tooltips.add(new Tooltip((sorted ? "Click to use bank order." : "Click to group items by type.")
                + "<br>Coins, gear, ammo, runes, food, potions,<br>skilling, travel and other items."
                + "<br>Only the Drip Bank view changes."));
        }
        else if (bar.contains(pointer.getX(), pointer.getY()))
        {
            Widget title = inTitle ? client.getWidget(Bankmain.TITLE) : null;
            String original = title == null ? null : title.getText();
            tooltips.add(new Tooltip((original == null || original.isBlank() ? "" : Text.removeTags(original) + "<br>")
                + "Drip Bank hides locked items. Green shows how much more you can take.<br>"
                + "? marks pending gains. T means travel only.<br>"
                + "All uses a matching amount or prompts for Withdraw-X."));
        }
        return targets;
    }

    private void drawBank(Graphics2D g, Widget grid, DripBankRules active, Point pointer)
    {
        Widget[] slots = grid.getChildren();
        if (slots == null) { return; }
        Rectangle viewport = grid.getBounds();
        g.clip(viewport);
        g.setFont(COUNT);
        int scroll = grid.getScrollY();
        for (Widget slot : slots)
        {
            if (slot == null || slot.isSelfHidden() || slot.getRelativeY() + slot.getHeight() <= scroll
                || slot.getRelativeY() >= scroll + viewport.height)
            {
                continue;
            }
            int id = slot.getItemId();
            int amount = slot.getItemQuantity();
            if (id <= 0) { continue; }
            if (!DripBankLayout.usable(withdrawals, id, amount))
            {
                queueFilter();
                continue;
            }
            if (!layout.contains(slot)) { queueFilter(); }
            Rectangle box = slot.getBounds();
            if (!viewport.intersects(box)) { continue; }
            int usable = withdrawals.usable(id, amount);
            drawSlot(g, box, amount, usable, active.inReview(id), active.travelOnly(id));
            if (viewport.contains(pointer.getX(), pointer.getY()) && box.contains(pointer.getX(), pointer.getY()))
            {
                tooltips.add(new Tooltip(description(active, id, amount, usable)));
            }
        }
    }

    private static void drawSlot(Graphics2D g, Rectangle box, int amount, int usable, boolean review, boolean travel)
    {
        // Cover the native stack label, preserving the icon and slot geometry.
        String label = shortCount(usable);
        int digits = amount == usable ? label.length() : Math.max(label.length(), shortCount(amount).length());
        int width = Math.min(box.width, digits * 6 + 4);
        g.setColor(PANEL);
        g.fillRect(box.x, box.y, width, 11);
        g.setColor(USABLE);
        g.drawString(label, box.x + 2, box.y + 9);
        if (travel || review)
        {
            g.setColor(review ? REVIEW : TRAVEL);
            g.drawRect(box.x, box.y, box.width - 1, box.height - 1);
            int x = box.x + box.width - 11;
            int y = box.y + box.height - 11;
            if (review) { badge(g, x, y, REVIEW, "?"); }
            if (travel) { badge(g, review ? x - 12 : x, y, TRAVEL, "T"); }
        }
    }

    private static void badge(Graphics2D g, int x, int y, Color color, String label)
    {
        g.setColor(color);
        g.fillRect(x, y, 11, 11);
        g.setColor(PANEL);
        g.drawString(label, x + 3, y + 9);
    }

    // Round down like bank stack labels. Hovering always gives the exact count.
    static String shortCount(int quantity)
    {
        if (quantity >= 10_000_000) { return quantity / 1_000_000 + "M"; }
        if (quantity >= 10_000) { return quantity / 1_000 + "K"; }
        return Integer.toString(quantity);
    }

    private static String description(DripBankRules active, int id, int amount, int usable)
    {
        String text = "Drip Bank  " + QuantityFormatter.formatNumber(usable)
            + " of " + QuantityFormatter.formatNumber(amount) + " usable";
        if (usable < amount) { text += "<br>Withdraw-X limit: " + QuantityFormatter.formatNumber(usable); }
        if (active.travelOnly(id) || active.inReview(id))
        {
            text += "<br>" + Text.removeTags(active.reason(id));
        }
        if (active.travelOnly(id) && active.inReview(id)) { text += "<br>Pending gains await organizer review."; }
        if (active.unlockable(id)) { text += "<br>Open the Bingo sidebar to unlock this item."; }
        return text;
    }
}
