package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import com.google.gson.JsonParser;
import java.awt.Canvas;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Map;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.HashTable;
import net.runelite.api.Item;
import net.runelite.api.ItemComposition;
import net.runelite.api.ItemContainer;
import net.runelite.api.Menu;
import net.runelite.api.MenuAction;
import net.runelite.api.MenuEntry;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.Point;
import net.runelite.api.WidgetNode;
import net.runelite.api.gameval.InterfaceID.Bankmain;
import net.runelite.api.gameval.InterfaceID.BankpinKeypad;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarClientID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.vars.InputType;
import net.runelite.api.widgets.Widget;
import net.runelite.client.ui.overlay.tooltip.TooltipManager;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DripBankOverlayTest
{
    private static final Rectangle FRAME = new Rectangle(10, 40, 480, 300);
    private static final Rectangle GRID = new Rectangle(40, 100, 380, 110);
    private static final DripBankRules RULES = DripBankRules.parse(new JsonParser().parse(
        "{\"version\":1,\"allowances\":{\"995\":100000,\"100\":5},\"unrestricted_ids\":[556],"
        + "\"travel_ids\":[1704],\"review_ids\":[100],\"unlockable_ids\":[23971],"
        + "\"reasons\":{\"23971\":\"Requires fresh seeds\"}}").getAsJsonObject());

    private GameState state = GameState.LOGGED_IN;
    private boolean open = true;
    private boolean menu;
    private boolean pin;
    private boolean popup;
    private final Rectangle frame = new Rectangle(FRAME);
    private Point pointer = new Point(-1, -1);
    private DripBankRules rules = RULES;
    private Widget[] slots = {};
    private boolean skipCallbacks;
    private int scrollHeight;
    private int scrollY = 30;
    private final Widget grid = widget(new Rectangle(GRID), -1, 0);
    private final TooltipManager tooltips = new TooltipManager();
    private int layouts;
    private int tab;
    private int input;
    private int[] stack;
    private Item[] items = {new Item(556, 25), new Item(995, 500_000), new Item(1704, 1),
        new Item(100, 13), new Item(23971, 1), new Item(42, 0), new Item(ItemID.BANK_FILLER, 1)};
    private Item[] inventory = {};
    private Item[] worn = {};
    private Map<Integer, Integer> debits = Map.of();
    private MenuEntry[] entries = {};
    private int tick = 1;
    private String message;
    private DripBankOverlay overlay = new DripBankOverlay(client(), tooltips, Runnable::run,
        this::layout, () -> rules,
        id -> id == 101 ? 100 : id, id -> null, ignored -> debits);

    private void layout()
    {
        layouts++;
        if (skipCallbacks) { return; }
        stack = new int[] {123, 0};
        overlay.onBankScript("bankBuildTab");
        assertEquals(123, stack[0]);
    }

    private int match(int id, int previous)
    {
        stack = new int[] {123, previous, id};
        overlay.onBankScript("bankSearchFilter");
        assertEquals(123, stack[0]);
        assertEquals(id, stack[2]);
        return stack[1];
    }

    @Test
    public void compactsRealChildrenWithoutSearchCallbacksAndRestoresTheOriginalTab()
    {
        skipCallbacks = true;
        Widget coins = slot(90, 104, 995, 500_000);
        Widget travel = slot(180, 104, 1704, 1);
        slots = new Widget[] {slot(45, 104, 23971, 1), coins, slot(135, 104, 556, 0),
            travel, slot(225, 104, 556, 1)};
        slots[4].setHidden(true);
        scrollHeight = 900;
        render();
        assertTrue(left(290, 24));
        assertTrue(slots[0].isSelfHidden());
        assertTrue(slots[2].isSelfHidden());
        assertTrue(slots[4].isSelfHidden());
        assertSame(coins, slots[1]);
        assertEquals(45, coins.getBounds().x);
        assertEquals(500_000, coins.getItemQuantity());
        assertEquals(90, travel.getBounds().x);
        assertEquals(GRID.height, scrollHeight);
        assertEquals(0, scrollY);
        assertFalse(press(48, 111, MouseEvent.BUTTON3));
        menu = true;
        render();
        assertEquals(45, coins.getBounds().x);
        menu = false;
        render();
        assertTrue(left(210, 24));
        assertFalse(slots[0].isSelfHidden());
        assertFalse(slots[2].isSelfHidden());
        assertTrue(slots[4].isSelfHidden());
        assertEquals(90, coins.getBounds().x);
        assertEquals(180, travel.getBounds().x);
        assertEquals(900, scrollHeight);
        assertEquals(30, scrollY);
    }

    @Test
    public void sortMovesOnlyVisibleWidgetsAndWithdrawalsStillUseTheirRealSlot()
    {
        frame.setBounds(4, 8, 500, 328);
        tab = 2;
        Widget air = slot(45, 104, 556, 25);
        Widget coins = slot(90, 104, 995, 500_000);
        Widget travel = slot(135, 104, 1704, 1);
        Widget drink = slot(180, 104, 100, 13);
        Widget excluded = slot(225, 104, 995, 1);
        excluded.setHidden(true);
        slots = new Widget[] {air, coins, travel, drink, excluded};
        render();
        assertTrue(left(290, 24));
        assertEquals(0, stack[1]);
        assertEquals(45, coins.getBounds().x);
        assertEquals(90, air.getBounds().x);
        assertEquals(135, drink.getBounds().x);
        assertEquals(180, travel.getBounds().x);
        assertSame(coins, slots[1]);
        assertSame(air, slots[0]);
        assertTrue(excluded.isSelfHidden());
        assertFalse(blocked(withdrawal(0, "All")));
        assertTrue(blocked(withdrawal(1, "All")));

        pointer = new Point(380, 24);
        scrollY = 15;
        render();
        assertTrue(tooltip().contains("use bank order"));
        assertFalse(press(380, 24, MouseEvent.BUTTON3));
        assertTrue(left(380, 24));
        assertEquals(1, layouts);
        assertEquals(15, scrollY);
        assertEquals(45, air.getBounds().x);
        assertEquals(90, coins.getBounds().x);
        assertTrue(excluded.isSelfHidden());
        render();
        assertTrue(tooltip().contains("group items"));
        assertTrue(left(380, 24));
        assertEquals(45, coins.getBounds().x);
        assertTrue(left(210, 24));
        assertEquals(45, air.getBounds().x);
        assertEquals(90, coins.getBounds().x);
        assertEquals(135, travel.getBounds().x);
        assertEquals(180, drink.getBounds().x);
        assertTrue(excluded.isSelfHidden());
    }

    @Test
    public void sortsReplacedSearchResultsAfterTheMenuClosesAndKeepsEqualKeysStable()
    {
        input = InputType.SEARCH.getType();
        render();
        assertTrue(left(290, 24));
        assertEquals(0, stack[1]);
        Widget first = slot(45, 104, 556, 10);
        Widget second = slot(90, 104, 556, 20);
        Widget coins = slot(135, 104, 995, 100);
        slots = new Widget[] {second, first, coins};
        menu = true;
        render();
        assertFalse(left(350, 24));
        assertEquals(135, coins.getBounds().x);
        menu = false;
        render();
        assertEquals(45, coins.getBounds().x);
        assertEquals(90, first.getBounds().x);
        assertEquals(135, second.getBounds().x);
        assertTrue(left(350, 24));
        assertEquals(45, first.getBounds().x);
        assertEquals(90, second.getBounds().x);
        assertEquals(135, coins.getBounds().x);
    }

    @Test
    public void rechecksNewChildrenEvenIfTheBankSkipsCallbacks()
    {
        skipCallbacks = true;
        render();
        assertTrue(left(290, 24));
        slots = new Widget[] {slot(45, 104, 23971, 1), slot(90, 104, 556, 10)};
        menu = true;
        render();
        assertFalse(slots[0].isSelfHidden());
        menu = false;
        render();
        assertTrue(slots[0].isSelfHidden());
        assertEquals(45, slots[1].getBounds().x);
        assertTrue(left(210, 24));
        assertFalse(slots[0].isSelfHidden());
        assertEquals(90, slots[1].getBounds().x);
    }

    @Test
    public void restoresBeforeNativeBuildAndFiltersNewTabAfterItFinishes()
    {
        ArrayDeque<Runnable> later = new ArrayDeque<>();
        overlay = new DripBankOverlay(client(), tooltips, later::add, this::layout, () -> rules,
            id -> id == 101 ? 100 : id, id -> null, ignored -> debits);
        skipCallbacks = true;
        slots = new Widget[] {slot(45, 104, 23971, 1), slot(90, 104, 995, 10)};
        render();
        assertTrue(left(290, 24));
        later.remove().run();
        assertTrue(slots[0].isSelfHidden());
        assertEquals(45, slots[1].getBounds().x);

        overlay.beforeBankBuild();
        assertFalse(slots[0].isSelfHidden());
        assertEquals(90, slots[1].getBounds().x);
        slots = new Widget[] {slot(45, 104, 23971, 2), slot(90, 104, 556, 12)};
        slots[1].setHidden(true);
        later.remove().run();
        assertTrue(slots[0].isSelfHidden());
        assertTrue(slots[1].isSelfHidden());
        assertTrue(left(210, 24));
        later.remove().run();
        assertFalse(slots[0].isSelfHidden());
        assertTrue(slots[1].isSelfHidden());
        assertTrue(later.isEmpty());
    }

    @Test
    public void filtersTheNativeGridAndRestoresNormalBank()
    {
        render();
        assertEquals(-1, match(23971, -1));
        assertTrue(left(290, 24));
        assertEquals(1, layouts);
        assertEquals(1, stack[1]);
        assertEquals(-1, match(556, -1));
        assertEquals(-1, match(1704, -1));
        assertEquals(-1, match(995, -1));
        assertEquals(1, match(100, 1));
        assertEquals(0, match(23971, 1));
        assertEquals(0, match(ItemID.BANK_FILLER, -1));
        assertEquals(0, match(-1, -1));
        items = new Item[] {new Item(556, 0)};
        layout();
        assertEquals(0, match(556, -1));
        assertTrue(left(210, 24));
        assertEquals(3, layouts);
        assertEquals(0, stack[1]);
        assertEquals(-1, match(23971, -1));
    }

    @Test
    public void respectsNumberedTabsNativeSearchAndOtherPluginExclusions()
    {
        tab = 4;
        render();
        assertTrue(left(290, 24));
        assertEquals(0, stack[1]);
        assertEquals(0, match(23971, -1));
        assertEquals(0, match(995, 0));
        assertEquals(-1, match(995, -1));
        tab = 0;
        input = InputType.SEARCH.getType();
        layout();
        assertEquals(0, stack[1]);
        assertEquals(-1, match(556, -1));
        assertEquals(0, match(23971, -1));
        overlay.resetView();
        assertEquals(3, layouts);
        assertEquals(1, match(23971, 1));
    }

    @Test
    public void rightClickKeepsGridAndLabelsWithoutPaintingOverOrInterceptingMenu()
    {
        slots = new Widget[] {slot(45, 104, 995, 500_000), slot(90, 104, 556, 1)};
        render();
        assertTrue(left(290, 24));
        assertFalse(press(92, 110, MouseEvent.BUTTON3));
        pointer = new Point(92, 110);
        menu = true;
        rules = DripBankRules.parse(new JsonParser().parse(
            "{\"version\":1,\"allowances\":{\"23971\":1}}").getAsJsonObject());
        BufferedImage image = render();
        assertNotEquals(0, image.getRGB(290, 24));
        assertNotEquals(0, image.getRGB(45, 104));
        assertEquals(0, image.getRGB(90, 104));
        assertTrue(tooltips.getTooltips().isEmpty());
        assertFalse(left(210, 24));
        assertEquals(1, layouts);
        assertEquals(0, match(23971, -1));
        menu = false;
        render();
        render();
        assertEquals(2, layouts);
        assertEquals(-1, match(23971, -1));
        assertEquals(0, match(556, -1));
        rules = null;
        assertHidden();
        assertEquals(3, layouts);
        assertEquals(-1, match(556, -1));
    }

    @Test
    public void onlyActiveViewButtonsConsumeLeftPressesAndNormalLeavesItemsUntouched()
    {
        slots = new Widget[] {slot(45, 104, 995, 500_000)};
        assertFalse(left(290, 24));
        assertEquals(0, render().getRGB(45, 104));
        assertFalse(press(290, 24, MouseEvent.BUTTON3));
        assertFalse(left(46, 105));
        assertTrue(left(290, 24));
        assertNotEquals(0, render().getRGB(45, 104));
        assertFalse(left(46, 105));
        assertTrue(left(210, 24));
        assertEquals(0, render().getRGB(45, 104));

        frame.y = 2;
        pointer = new Point(290, 12);
        render();
        assertTrue(tooltip().contains("Original bank value"));
        assertTrue(left(290, 12));
        assertNotEquals(0, render().getRGB(45, 104));
    }

    @Test
    public void fixedBankWithEmptyPopupLayerShowsToggleAndRestoresItAfterDialogs()
    {
        frame.setBounds(4, 8, 500, 328);
        slots = new Widget[] {slot(45, 104, 995, 500_000)};
        pin = true;
        assertHidden();
        pin = false;
        assertNotEquals(0, render().getRGB(290, 24));
        assertTrue(left(290, 24));
        assertNotEquals(0, render().getRGB(45, 104));

        popup = true;
        assertHidden();
        popup = false;
        assertNotEquals(0, render().getRGB(45, 104));
        assertTrue(left(210, 24));
        assertEquals(0, render().getRGB(45, 104));
    }

    @Test
    public void noControlsForBlockedScreensOrMissingRulesAndNoSelectionLeaks()
    {
        slots = new Widget[] {slot(45, 104, 995, 500_000)};
        render();
        assertTrue(left(290, 24));
        pin = true;
        assertHidden();
        pin = false;
        assertNotEquals(0, render().getRGB(45, 104));
        rules = null;
        assertHidden();
        rules = RULES;
        assertEquals(0, render().getRGB(45, 104));
        assertTrue(left(290, 24));
        state = GameState.LOGIN_SCREEN;
        assertHidden();
        state = GameState.LOGGED_IN;
        assertEquals(0, render().getRGB(45, 104));
        open = false;
        assertHidden();
        open = true;
        render();
        assertTrue(left(290, 24));
        overlay.resetView();
        assertFalse(left(290, 24));
        assertEquals(0, render().getRGB(45, 104));
    }

    @Test
    public void capsAndStatusAnnotationsFollowLiveWidgetsWithoutChangingTheBank()
    {
        slots = new Widget[] {slot(45, 104, 995, 500_000), slot(90, 104, 556, 750),
            slot(135, 104, 100, 13), slot(180, 104, 1704, 1), slot(225, 104, 23971, 1)};
        render();
        assertTrue(left(290, 24));
        pointer = new Point(50, 110);
        BufferedImage image = render();
        assertTrue(tooltip().contains("100,000 of 500,000 usable"));
        assertTrue(hasGreenCount(image, 45));
        assertTrue(hasGreenCount(image, 90));
        assertTrue(hasGreenCount(image, 135));
        assertEquals(0xFFFFBF52, image.getRGB(135, 104));
        assertEquals(0xFF7BCBFF, image.getRGB(180, 104));
        assertEquals(0, image.getRGB(50, 120));
        assertEquals(0, image.getRGB(230, 120));
        slots[0] = slot(45, 104, 995, 42);
        render();
        assertTrue(tooltip().contains("42 of 42 usable"));
        pointer = new Point(140, 110);
        render();
        assertTrue(tooltip().contains("5 of 13 usable"));
        assertTrue(tooltip().contains("organizer review"));
        pointer = new Point(185, 110);
        render();
        assertTrue(tooltip().contains("Travel only"));
        pointer = new Point(230, 110);
        render();
        assertTrue(tooltips.getTooltips().isEmpty());
    }

    @Test
    public void clipsScrolledSlotsAndSkipsFillersAndPlaceholders()
    {
        slots = new Widget[] {null, slot(45, 95, 556, 1), slot(90, 104, 556, 0),
            slot(135, 104, ItemID.BANK_FILLER, 1), slot(180, 212, 556, 1)};
        render();
        assertTrue(left(290, 24));
        pointer = new Point(46, 98);
        BufferedImage image = render();
        assertEquals(0, image.getRGB(46, 98));
        assertTrue(tooltips.getTooltips().isEmpty());
        assertNotEquals(0, image.getRGB(46, 101));
        assertTrue(slots[2].isSelfHidden());
        assertTrue(slots[3].isSelfHidden());
        assertNotEquals(0, image.getRGB(90, 104));
        assertEquals(0, image.getRGB(135, 104));
        assertEquals(0, image.getRGB(180, 212));
        assertEquals("9999", DripBankOverlay.shortCount(9_999));
        assertEquals("100K", DripBankOverlay.shortCount(100_999));
        assertEquals("2147M", DripBankOverlay.shortCount(Integer.MAX_VALUE));
    }

    private void assertHidden()
    {
        assertEquals(0, render().getRGB(290, 24));
        assertFalse(left(290, 24));
    }

    private static boolean hasGreenCount(BufferedImage image, int x)
    {
        return Arrays.stream(image.getRGB(x, 104, 36, 11, null, 0, 36))
            .anyMatch(rgb -> ((rgb >> 8) & 255) > ((rgb >> 16) & 255) + 45);
    }

    private String tooltip()
    {
        assertEquals(1, tooltips.getTooltips().size());
        return tooltips.getTooltips().get(0).getText();
    }

    private BufferedImage render()
    {
        tooltips.clear();
        BufferedImage image = new BufferedImage(512, 360, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        overlay.render(graphics);
        graphics.dispose();
        return image;
    }

    private boolean left(int x, int y)
    {
        return press(x, y, MouseEvent.BUTTON1);
    }

    private boolean press(int x, int y, int button)
    {
        MouseEvent event = new MouseEvent(new Canvas(), MouseEvent.MOUSE_PRESSED, 0, 0, x, y, 1, false, button);
        return overlay.getMouseListener().mousePressed(event).isConsumed();
    }

    private MenuEntry withdrawal(int slot, String label)
    {
        int id = items[slot].getId();
        return mock(MenuEntry.class, new InvocationHandler()
        {
            private String target = "item";
            private MenuAction type = label.equals("All") ? MenuAction.CC_OP : MenuAction.CC_OP_LOW_PRIORITY;

            @Override
            public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args)
            {
                switch (method.getName())
                {
                    case "getParam1": return Bankmain.ITEMS;
                    case "getParam0": return slot;
                    case "getOption": return "Withdraw-" + label;
                    case "getItemId": return id;
                    case "getTarget": return target;
                    case "setTarget": target = (String) args[0]; return proxy;
                    case "getType": return type;
                    case "setType": type = (MenuAction) args[0]; return proxy;
                    default: throw new AssertionError(method.getName());
                }
            }
        });
    }

    private boolean blocked(MenuEntry entry)
    {
        MenuOptionClicked event = new MenuOptionClicked(entry);
        overlay.onMenuOptionClicked(event);
        return event.isConsumed();
    }

    @Test
    public void promotesOnlyAnExistingExactWithdrawalAndGuardsAllAndDoubleClicks()
    {
        MenuEntry all = withdrawal(3, "All");
        MenuEntry five = withdrawal(3, "5");
        entries = new MenuEntry[] {five, withdrawal(3, "X"), all};
        render();
        overlay.onPostMenuSort();
        assertSame(all, entries[2]);
        assertFalse(blocked(all));
        assertTrue(left(290, 24));
        overlay.onPostMenuSort();
        assertSame(five, entries[2]);
        assertEquals(MenuAction.CC_OP, five.getType());
        assertTrue(five.getTarget().contains("Drip max 5"));
        assertTrue(blocked(all));
        assertTrue(blocked(withdrawal(3, "10")));
        assertFalse(blocked(five));
        assertTrue(blocked(five));
        assertTrue(left(210, 24));
        assertFalse(blocked(all));
    }

    @Test
    public void usesNativeXWhenNoExactOptionExistsAndKeepsTheRealSlot()
    {
        inventory = new Item[] {new Item(995, 99_963)};
        MenuEntry x = withdrawal(1, "X");
        MenuEntry all = withdrawal(1, "All");
        entries = new MenuEntry[] {x, withdrawal(3, "37"), withdrawal(1, "10"), all};
        render();
        assertTrue(left(290, 24));
        overlay.onPostMenuSort();
        assertSame(x, entries[3]);
        assertTrue(x.getTarget().contains("Drip max 37"));
        assertFalse(blocked(x));
        assertTrue(message.contains("37"));
        assertTrue(blocked(all));
        assertTrue(blocked(withdrawal(1, "All-but-1")));
        assertFalse(blocked(withdrawal(1, "10")));
        assertEquals(500_000, items[1].getQuantity());
    }

    @Test
    public void carriedNotedAndWornItemsReduceAllowanceAndDepositingReopensTheStack()
    {
        inventory = new Item[] {new Item(101, 2), new Item(100, 1)};
        worn = new Item[] {new Item(100, 1)};
        render();
        assertTrue(left(290, 24));
        MenuEntry one = withdrawal(3, "1");
        entries = new MenuEntry[] {one, withdrawal(3, "All")};
        overlay.onPostMenuSort();
        assertSame(one, entries[1]);
        assertTrue(one.getTarget().contains("Drip max 1"));
        assertFalse(blocked(one));
        inventory = new Item[] {new Item(101, 4)};
        overlay.onInventoryChanged();
        render();
        tick += 2;
        assertEquals(0, match(100, 1));
        assertTrue(blocked(one));
        worn = inventory = new Item[0];
        overlay.onInventoryChanged();
        render();
        assertEquals(1, match(100, 1));
        assertFalse(blocked(withdrawal(3, "5")));
    }

    @Test
    public void accountsForUnsyncedSpendingAndUsesTheSavedXAmount()
    {
        debits = Map.of(995, 2_000);
        inventory = new Item[] {new Item(995, 8_000)};
        MenuEntry saved = withdrawal(1, "90,000");
        entries = new MenuEntry[] {saved, withdrawal(1, "X"), withdrawal(1, "All")};
        render();
        assertTrue(left(290, 24));
        overlay.onPostMenuSort();
        assertSame(saved, entries[2]);
        assertTrue(blocked(withdrawal(1, "100000")));
        assertFalse(blocked(saved));
    }

    @Test
    public void fullStockAndTravelAndUnrestrictedActionsRemainUnchanged()
    {
        inventory = new Item[] {new Item(995, 50_000), new Item(1704, 1), new Item(556, 999)};
        items[1] = new Item(995, 40_000);
        render();
        assertTrue(left(290, 24));
        for (int slot = 0; slot < 3; slot++)
        {
            MenuEntry all = withdrawal(slot, "All");
            entries = new MenuEntry[] {withdrawal(slot, "X"), all};
            overlay.onPostMenuSort();
            assertSame(all, entries[1]);
            assertEquals("item", all.getTarget());
            assertFalse(blocked(all));
        }
    }

    @Test
    public void checksTheActualSlotAndBalanceAgainWhenTheMenuIsClicked()
    {
        render();
        assertTrue(left(290, 24));
        MenuEntry five = withdrawal(3, "5");
        menu = true;
        inventory = new Item[] {new Item(100, 5)};
        overlay.onInventoryChanged();
        assertTrue(blocked(five));
        menu = false;
        render();
        assertTrue(blocked(five));
        items[3] = new Item(556, 50);
        assertTrue(blocked(five));
        rules = null;
        assertTrue(blocked(withdrawal(0, "All")));
    }

    @Test
    public void allButOneCanMatchTheLimitAndManualLeftClickPreferencesArePreserved()
    {
        items[3] = new Item(100, 6);
        MenuEntry one = withdrawal(3, "1");
        MenuEntry almost = withdrawal(3, "All-but-1");
        entries = new MenuEntry[] {almost, withdrawal(3, "X"), withdrawal(3, "All"), one};
        render();
        assertTrue(left(290, 24));
        overlay.onPostMenuSort();
        assertSame(one, entries[3]);
        assertSame(almost, entries[2]);
        assertFalse(blocked(almost));
    }

    @Test
    public void showsTheExactLimitOnlyForTheActiveWithdrawXPrompt()
    {
        DripBankWithdrawals bank = new DripBankWithdrawals(client(), id -> id);
        inventory = new Item[] {new Item(995, 12_345)};
        bank.refresh(RULES, Map.of());
        bank.check(new MenuOptionClicked(withdrawal(1, "X")), false);
        assertEquals("Drip Bank", bank.buttonLabel());
        input = 1;
        assertEquals("Max 87,655", bank.buttonLabel());
        input = 0;
        assertEquals("Drip Bank", bank.buttonLabel());
        input = 1;
        assertEquals("Drip Bank", bank.buttonLabel());
    }

    private Client client()
    {
        return mock(Client.class, (proxy, method, args) ->
        {
            switch (method.getName())
            {
                case "getItemDefinition":
                    int id = (int) args[0];
                    return mock(ItemComposition.class, (item, call, params) ->
                    {
                        switch (call.getName())
                        {
                            case "getName": return id == 556 ? "Air rune" : "Item " + id;
                            case "getInventoryActions": return id == 100 ? new String[] {"Drink"} : null;
                            default: throw new AssertionError(call.getName());
                        }
                    });
                case "getIntStack": return stack;
                case "getIntStackSize": return stack.length;
                case "getVarbitValue":
                    assertEquals(VarbitID.BANK_CURRENTTAB, args[0]);
                    return tab;
                case "getVarcIntValue":
                    assertEquals(VarClientID.MESLAYERMODE, args[0]);
                    return input;
                case "getItemContainer":
                    int containerId = (int) args[0];
                    Item[] contents = containerId == InventoryID.INV ? inventory
                        : containerId == InventoryID.WORN ? worn : items;
                    return mock(ItemContainer.class, (container, call, params) ->
                    {
                        if ("getItem".equals(call.getName())) { return contents[(int) params[0]]; }
                        assertEquals("getItems", call.getName());
                        return contents;
                    });
                case "getTickCount": return tick;
                case "addChatMessage": message = (String) args[2]; return null;
                case "getMenu":
                    return mock(Menu.class, (context, call, params) ->
                    {
                        switch (call.getName())
                        {
                            case "getMenuEntries": return entries.clone();
                            case "setMenuEntries": entries = (MenuEntry[]) params[0]; return null;
                            case "getMenuX": return 80;
                            case "getMenuY": return 100;
                            case "getMenuWidth": return 100;
                            case "getMenuHeight": return 150;
                            default: throw new AssertionError(call.getName());
                        }
                    });
                case "getGameState": return state;
                case "getMouseCanvasPosition": return pointer;
                case "isDraggingWidget": return false;
                case "isMenuOpen": return menu;
                case "getComponentTable":
                    return mock(HashTable.class, (table, lookup, key) ->
                    {
                        assertEquals("get", lookup.getName());
                        assertEquals((long) Bankmain.POPUP, key[0]);
                        return popup ? mock(WidgetNode.class, (node, call, params) ->
                        {
                            throw new AssertionError(call.getName());
                        }) : null;
                    });
                case "getWidget":
                    switch ((int) args[0])
                    {
                        case Bankmain.FRAME: return open ? widget(frame, -1, 0) : null;
                        case Bankmain.ITEMS: return grid;
                        case Bankmain.TITLE: return widget(frame, -1, 0);
                        // The popup host itself stays visible even while it is empty.
                        case Bankmain.POPUP: return open ? widget(frame, -1, 0) : null;
                        case BankpinKeypad.UNIVERSE: return pin ? widget(frame, -1, 0) : null;
                    }
            }
            throw new AssertionError(method.getName());
        });
    }

    private Widget slot(int x, int y, int id, int amount)
    {
        return widget(new Rectangle(x, y, 36, 32), id, amount);
    }

    private Widget widget(Rectangle box, int id, int amount)
    {
        boolean[] hidden = {false};
        return mock(Widget.class, (proxy, method, args) ->
        {
            switch (method.getName())
            {
                case "getBounds": return box;
                case "getText": return "Original bank value";
                case "isHidden":
                case "isSelfHidden": return hidden[0];
                case "setHidden": hidden[0] = (boolean) args[0]; return proxy;
                case "getOriginalX": return box.x - GRID.x;
                case "getOriginalY": return box.y - GRID.y + 30;
                case "setOriginalX": box.x = (int) args[0] + GRID.x; return proxy;
                case "setOriginalY": box.y = (int) args[0] + GRID.y - 30; return proxy;
                case "revalidate": return null;
                case "getChildren": return slots;
                case "getRelativeY": return box.y - GRID.y + 30;
                case "getScrollY": return scrollY;
                case "getScrollHeight": return scrollHeight;
                case "setScrollHeight": scrollHeight = (int) args[0]; return proxy;
                case "setScrollY": scrollY = (int) args[0]; return proxy;
                case "getHeight": return box.height;
                case "getItemId": return id;
                case "getItemQuantity": return amount;
                default: throw new AssertionError(method.getName());
            }
        });
    }

    private static <T> T mock(Class<T> type, InvocationHandler handler)
    {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
