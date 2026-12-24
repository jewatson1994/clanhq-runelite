package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import com.google.gson.JsonObject;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.runelite.api.ChatMessageType;
import net.runelite.api.Client;
import net.runelite.api.GameState;
import net.runelite.api.Item;
import net.runelite.api.ItemContainer;
import net.runelite.api.Skill;
import net.runelite.api.events.ChatMessage;
import net.runelite.api.events.MenuOptionClicked;
import net.runelite.api.gameval.AnimationID;
import net.runelite.api.gameval.InterfaceID;
import net.runelite.api.gameval.InventoryID;
import net.runelite.api.gameval.ItemID;
import net.runelite.api.gameval.VarbitID;
import net.runelite.api.widgets.Widget;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.ItemStack;
import net.runelite.client.plugins.loottracker.LootReceived;

/** Read-only client-thread observations, scoped to an active event and registered character. */
final class DripBankObserver
{
    private static final Set<Integer> STORAGE = Set.of(
        InterfaceID.BANKMAIN, InterfaceID.BANKSIDE, InterfaceID.BANK_DEPOSITBOX,
        InterfaceID.SHARED_BANK, InterfaceID.SHARED_BANK_SIDE, InterfaceID.SEED_VAULT,
        InterfaceID.SEED_VAULT_DEPOSIT, InterfaceID.RAIDS_STORAGE_PRIVATE,
        InterfaceID.RAIDS_STORAGE_SHARED, InterfaceID.RAIDS_STORAGE_SIDE,
        InterfaceID.GRAVESTONE_RETRIEVAL, InterfaceID.DEATH_OFFICE,
        InterfaceID.POH_COSTUMES, InterfaceID.POH_COSTUMES_SIDE,
        InterfaceID.FARMING_TOOLS, InterfaceID.FARMING_TOOLS_SIDE);
    private static final Set<Integer> TRADE = Set.of(InterfaceID.TRADEMAIN, InterfaceID.TRADESIDE,
        InterfaceID.TRADECONFIRM, InterfaceID.GE_OFFERS, InterfaceID.GE_OFFERS_SIDE, InterfaceID.GE_COLLECT);
    private static final Set<String> LOOT_TYPES = Set.of("NPC", "EVENT", "PICKPOCKET");
    private static final Skill[] SKILLS = Skill.values();

    private final Client client;
    private final ItemManager items;
    private DripBankChanges changes;
    private DripBankPoints points;
    private DripBankRules active;
    private String session;
    private int[] xp;
    private int lastTick;
    private boolean storage;
    private boolean bankLastTick;
    private boolean trade;
    private boolean dialogue;
    private boolean tool;
    private boolean missing;

    DripBankObserver(Client client, ItemManager items)
    {
        this.client = client;
        this.items = items;
    }

    synchronized void reset()
    {
        active = null;
        session = null;
        changes = null;
        points = null;
        xp = null;
        storage = bankLastTick = trade = dialogue = tool = missing = false;
    }

    synchronized Map<Integer, Integer> debitsFor(DripBankRules rules)
    {
        return active == rules && changes != null ? changes.debitsFor(rules.version()) : Map.of();
    }

    synchronized boolean holdXp()
    {
        return missing || tool || (changes != null && changes.holdXp());
    }

    synchronized void onMenuOptionClicked(MenuOptionClicked event)
    {
        if (active == null || event.isConsumed()) { return; }
        int group = event.getParam1() >>> 16;
        String option = event.getMenuOption().toLowerCase(Locale.ROOT);
        storage |= STORAGE.contains(group) || option.startsWith("withdraw-") || option.startsWith("deposit-");
        trade |= TRADE.contains(group);
        dialogue |= group == InterfaceID.CHATMENU || group == InterfaceID.CHAT_LEFT;
        if (event.getMenuAction().name().startsWith("GROUND_ITEM_") && option.equals("take"))
        {
            changes.take(items.canonicalize(event.getId()));
        }
        else if (event.getItemId() > 0)
        {
            int id = items.canonicalize(event.getItemId());
            if (option.startsWith("buy") && (group == InterfaceID.SHOPMAIN || group == InterfaceID.OMNISHOP_MAIN))
            {
                changes.buy(id);
            }
            if (option.equals("drop")) { changes.dropped(id); }
        }
    }

    synchronized void onChatMessage(ChatMessage event)
    {
        if (active != null && (event.getType() == ChatMessageType.GAMEMESSAGE
            || event.getType() == ChatMessageType.SPAM || event.getType() == ChatMessageType.MESBOX))
        {
            points.chat(event.getMessage());
        }
    }

    synchronized void onLootReceived(LootReceived event)
    {
        if (active == null || event.getType() == null || !LOOT_TYPES.contains(event.getType().name())) { return; }
        for (ItemStack stack : event.getItems())
        {
            int id = items.canonicalize(stack.getId());
            if (id == ItemID.COINS || active.material(id) || active.ammunition(id))
            {
                changes.loot(id, stack.getQuantity(), !"NPC".equals(event.getType().name()));
            }
        }
    }

    private boolean open(int group)
    {
        Widget root = client.getWidget(group, 0);
        return root != null && !root.isHidden();
    }

    private int balance(int widgetId)
    {
        Widget widget = client.getWidget(widgetId);
        return widget == null || widget.isHidden() ? -1 : DripBankPoints.balance(widget.getText());
    }

    private int role(int base, int extra)
    {
        return client.getServerVarbitValue(base) + client.getServerVarbitValue(extra);
    }

    private void observePoints(List<JsonObject> reports)
    {
        points.homesShop(balance(InterfaceID.ConstructionContractShop.TOTAL));
        int pest = balance(InterfaceID.PestLanderOverlay.PEST_LANDER_OVER_POINTS);
        points.pestControl(open(InterfaceID.PEST_STATUS_OVERLAY),
            pest < 0 ? balance(InterfaceID.PestRewardshop.TOTAL) : pest);
        boolean playing = open(InterfaceID.BARBASSAULT_OVER_ATT) || open(InterfaceID.BARBASSAULT_OVER_COL)
            || open(InterfaceID.BARBASSAULT_OVER_HEAL) || open(InterfaceID.BARBASSAULT_OVER_DEF);
        boolean results = open(InterfaceID.BARBASSAULT_WAVECOMPLETE);
        if (playing || results)
        {
            points.barbarianAssault(playing, results, new int[]{
                role(VarbitID.BARBASSAULT_POINTS_ATTACKER_BASE, VarbitID.BARBASSAULT_POINTS_ATTACKER_EXTRA),
                role(VarbitID.BARBASSAULT_POINTS_COLLECTOR_BASE, VarbitID.BARBASSAULT_POINTS_COLLECTOR_EXTRA),
                role(VarbitID.BARBASSAULT_POINTS_HEALER_BASE, VarbitID.BARBASSAULT_POINTS_HEALER_EXTRA),
                role(VarbitID.BARBASSAULT_POINTS_DEFENDER_BASE, VarbitID.BARBASSAULT_POINTS_DEFENDER_EXTRA)});
        }
        JsonObject gains = points.drain();
        if (gains.size() > 0)
        {
            JsonObject report = new JsonObject();
            report.addProperty("source", "points");
            report.add("changes", gains);
            reports.add(report);
        }
    }

    private Set<Skill> gainedSkills()
    {
        Set<Skill> gained = EnumSet.noneOf(Skill.class);
        int[] totals = client.getSkillExperiences();
        if (xp != null)
        {
            for (Skill skill : SKILLS)
            {
                int i = skill.ordinal();
                if (i < totals.length && i < xp.length && totals[i] > xp[i]) { gained.add(skill); }
            }
        }
        xp = totals.clone();
        return gained;
    }

    synchronized List<JsonObject> tick(DripBankRules rules, String eventAndRsn)
    {
        if (rules == null || eventAndRsn == null || client == null || items == null
            || client.getGameState() != GameState.LOGGED_IN || client.getLocalPlayer() == null)
        {
            reset();
            missing = rules != null;
            return List.of();
        }
        ItemContainer backpack = client.getItemContainer(InventoryID.INV);
        ItemContainer equipped = client.getItemContainer(InventoryID.WORN);
        if (backpack == null || equipped == null)
        {
            reset();
            missing = true;
            return List.of();
        }
        int now = client.getTickCount();
        if (!eventAndRsn.equals(session) || now != lastTick + 1)
        {
            reset();
            session = eventAndRsn;
            changes = new DripBankChanges();
            points = new DripBankPoints();
        }
        lastTick = now;
        active = rules;
        boolean blockedBefore = tool;
        tool = false;
        Map<Integer, Integer> carried = new HashMap<>();
        // A switch, noting or unnoting must not masquerade as a new supply or purchase.
        for (ItemContainer container : List.of(backpack, equipped))
        {
            for (Item item : container.getItems())
            {
                if (item.getId() <= 0 || item.getQuantity() <= 0) { continue; }
                int id = items.canonicalize(item.getId());
                tool |= rules.tool(id);
                // An alchemy target can be ordinary gear outside the supply catalogue.
                carried.merge(id, item.getQuantity(), Integer::sum);
            }
        }
        boolean bankOpen = STORAGE.stream().anyMatch(this::open);
        boolean tradeOpen = TRADE.stream().anyMatch(this::open);
        boolean talking = open(InterfaceID.CHATMENU) || open(InterfaceID.CHAT_LEFT);
        Set<Skill> gained = gainedSkills();
        if (tool || blockedBefore) { gained = Set.of(); }
        int animation = client.getLocalPlayer().getAnimation();
        boolean highAlch = animation == AnimationID.HUMAN_CASTHIGHLVLALCHEMY
            || animation == AnimationID.HUMAN_CASTHIGHLVLALCHEMY_FIRE;
        int target = highAlch && gained.contains(Skill.MAGIC)
            ? changes.highAlchTarget(carried, id -> items.getItemComposition(id).getHaPrice()) : 0;
        // Allow a proven cast immediately after closing the bank. A real storage
        // click or open interface still takes precedence, including delayed transfers.
        List<JsonObject> reports = changes.sample(rules, carried, gained,
            storage || bankOpen || (bankLastTick && target == 0), trade || tradeOpen, dialogue || talking, target);
        bankLastTick = bankOpen;
        storage = false;
        trade = false;
        dialogue = talking;
        observePoints(reports);
        return reports;
    }
}
