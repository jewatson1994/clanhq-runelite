package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoGearRules;
import com.clanhq.verifier.bingo.model.BingoManifest;
import java.lang.reflect.Proxy;
import java.util.List;
import net.runelite.api.NPC;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public final class SoloEncounterTest
{
    private static final String RSN = "Mr Fixture";
    private static final List<Integer> ALLOWED = List.of(101);
    private final BingoGearRules rules = rules(RSN, "[101,102,103]");
    private final SoloEncounter fight = new SoloEncounter();
    private final NPC first = opponent();

    private static BingoGearRules rules(String rsn, String items)
    {
        return BingoManifest.fromJson("{\"schema_version\":1,\"event_id\":\"20\",\"name\":\"Solo\","
            + "\"starts_at\":\"2026-01-01T00:00:00Z\",\"ends_at\":\"2099-01-01T00:00:00Z\","
            + "\"items\":[{\"item_id\":1,\"name\":\"Item\",\"minimum_quantity\":1,\"points\":1}],"
            + "\"solo_gear\":{\"rsn\":\"" + rsn + "\",\"allowed_item_ids\":" + items
            + ",\"locked_inventory_item_ids\":[]}}")
            .getGearRules();
    }

    private static NPC opponent()
    {
        return opponent("Obor");
    }

    private static NPC opponent(String name)
    {
        return (NPC) Proxy.newProxyInstance(NPC.class.getClassLoader(), new Class<?>[] {NPC.class},
            (proxy, method, args) ->
            {
                if ("getName".equals(method.getName())) { return name; }
                throw new AssertionError(method);
            });
    }

    @Before
    public void startFight()
    {
        fight.bind("20", RSN, rules);
        cleanTicks(10);
        fight.engage(first);
    }

    private void cleanTicks(int ticks)
    {
        for (int i = 0; i < ticks; i++)
        {
            fight.observe(rules, RSN, ALLOWED, true);
        }
    }

    @Test
    public void cleanRewardEnteringBackpackAfterDeathCannotDisqualifyItsOwnKill()
    {
        fight.observeInventory(true);
        fight.observe(rules, RSN, ALLOWED, true);
        fight.departed(first);
        fight.observeInventory(false);
        assertTrue(fight.inventoryPermitsReward("Obor (Chest)"));
        assertFalse(fight.inventoryPermitsReward("Scurrius"));
        cleanTicks(10);
        assertFalse(fight.inventoryPermitsReward("Obor (Chest)"));
        fight.engage(opponent());
        fight.observeInventory(false);
        assertTrue(fight.blocked());
    }

    @Test
    public void inventoryViolationDuringCombatSurvivesRemovalAndDelayedLoot()
    {
        fight.observeInventory(true);
        fight.observeInventory(false);
        fight.observeInventory(true);
        cleanTicks(15);
        assertNull(fight.evidence(rules, ALLOWED));
        fight.departed(first);
        cleanTicks(10);
        assertTrue(fight.disqualified("Obor (Chest)"));
        fight.engage(opponent());
        fight.observeInventory(true);
        assertFalse(fight.disqualified("Obor (Chest)"));
        assertFalse(fight.blocked());
    }

    @Test
    public void restartWhileIdleRequiresTenConsecutiveTicksAndCannotBeRushedByEquipmentUpdates()
    {
        fight.departed(first);
        fight.stop();
        assertNull(fight.evidence(rules, ALLOWED));
        fight.bind("20", RSN, rules);
        cleanTicks(9);
        assertEquals(9, fight.cleanStartTicks());
        fight.observe(rules, RSN, List.of(999), false);
        for (int i = 0; i < 100; i++) { fight.observe(rules, RSN, ALLOWED, false); }
        assertEquals(0, fight.cleanStartTicks());
        cleanTicks(9);
        assertTrue(fight.blocked());
        fight.bind("20", RSN, rules);
        cleanTicks(1);
        assertEquals(ALLOWED, fight.evidence(rules, ALLOWED));
        cleanTicks(25);
        assertEquals(10, fight.cleanStartTicks());
        fight.disconnected();
        assertTrue(fight.recovering());
        assertNull(fight.evidence(rules, ALLOWED));
    }

    @Test
    public void deathWhileSharingIsOffStillInvalidatesDelayedLoot()
    {
        NPC boss = opponent("Scurrius");
        fight.departed(first);
        fight.engage(boss);
        fight.stop();
        fight.departed(boss);
        fight.bind("20", RSN, rules);
        cleanTicks(10);
        assertTrue(fight.disqualified("Scurrius"));
    }

    @Test
    public void resumingAnInterruptedFightCannotRestoreCreditEvenAfterWaitingAwayFromTarget()
    {
        fight.stop();
        fight.bind("20", RSN, rules);
        cleanTicks(100);
        assertFalse(fight.blocked());
        fight.engage(first);
        cleanTicks(100);
        assertTrue(fight.blocked());
        fight.departed(first);
        cleanTicks(10);
        assertTrue(fight.disqualified("Obor (Chest)"));
        fight.engage(opponent());
        assertFalse(fight.disqualified("Obor (Chest)"));
        assertEquals(ALLOWED, fight.evidence(rules, ALLOWED));
    }

    @Test
    public void takingOffDisallowedGearCannotRestoreCreditDuringLongCombat()
    {
        cleanTicks(1);
        fight.observe(rules, RSN, List.of(101, 999), false);
        fight.observe(rules, RSN, List.of(), false);
        cleanTicks(6000);
        assertTrue(fight.blocked());
        assertNull(fight.evidence(rules, ALLOWED));
    }

    @Test
    public void unreadableGearBlocksOverlappingOpponentsUntilTenQuietGameTicks()
    {
        NPC second = opponent();
        fight.observe(rules, RSN, null, true);
        fight.engage(second);
        fight.departed(first);
        cleanTicks(20);
        assertTrue(fight.blocked());

        fight.departed(second);
        for (int i = 0; i < 20; i++)
        {
            fight.observe(rules, RSN, ALLOWED, false);
        }
        cleanTicks(9);
        assertNull(fight.evidence(rules, ALLOWED));
        cleanTicks(1);
        assertFalse(fight.blocked());
        assertEquals(ALLOWED, fight.evidence(rules, ALLOWED));
    }

    @Test
    public void waitingToOpenAChestDoesNotEraseDisqualifiedCombat()
    {
        fight.observe(rules, RSN, List.of(999), false);
        fight.observe(rules, RSN, ALLOWED, false);
        fight.departed(first);
        cleanTicks(6000);
        assertFalse(fight.blocked());
        assertTrue(fight.disqualified("obor"));
        assertTrue(fight.disqualified("Obor (Chest)"));
        assertFalse(fight.disqualified("Scurrius"));
        fight.engage(opponent());
        cleanTicks(1);
        assertFalse(fight.disqualified("Obor (Chest)"));
    }

    @Test
    public void waitingAtAnUnobservedChestThroughAColdStartDoesNotQualifyTheReward()
    {
        SoloEncounter restarted = new SoloEncounter();
        restarted.bind("20", RSN, rules);
        for (int i = 0; i < 100; i++) { restarted.observe(rules, RSN, ALLOWED, true); }
        assertFalse(restarted.blocked());
        assertTrue(restarted.disqualified("Obor (Chest)"));
        assertTrue(restarted.disqualified("Bryophyta's Chest"));
        assertTrue(restarted.disqualified("the_gauntlet"));
        assertTrue(restarted.disqualified("Corrupted Gauntlet"));
        restarted.engage(first);
        restarted.departed(first);
        assertFalse(restarted.disqualified("Obor (Chest)"));
        assertTrue(restarted.disqualified("Bryophyta (Chest)"));
    }

    @Test
    public void losingActiveEntitiesBlocksLateLootAndThenSettles()
    {
        fight.observe(rules, RSN, List.of(102), true);
        fight.disconnected();
        cleanTicks(9);
        assertTrue(fight.blocked());
        assertNull(fight.evidence(rules, ALLOWED));
        cleanTicks(1);
        assertEquals(ALLOWED, fight.evidence(rules, ALLOWED));
    }

    @Test
    public void cleanSwitchesRemainInEvidenceThroughRefreshAndLateLoot()
    {
        fight.observe(rules, RSN, ALLOWED, true);
        fight.observe(rules, RSN, List.of(102), false);
        BingoGearRules refreshed = rules("MR_FIXTURE", "[101,102,103]");
        fight.bind("20", "MR_FIXTURE", refreshed);
        fight.departed(first);
        cleanTicks(9);
        assertEquals(List.of(101, 102, 103), fight.evidence(refreshed, List.of(103, 101)));
        assertNull(fight.evidence(rules(RSN, "[101,103]"), ALLOWED));
        assertNull(fight.evidence(refreshed, null));
        cleanTicks(1);
        assertEquals(List.of(103), fight.evidence(refreshed, List.of(103)));
    }

    @Test
    public void expandedRulesForSameCharacterDoNotRetroactivelyAllowGear()
    {
        fight.observe(rules, RSN, List.of(999), true);
        BingoGearRules expanded = rules("MR_FIXTURE", "[101,999]");
        fight.bind("20", "MR_FIXTURE", expanded);
        fight.observe(expanded, RSN, List.of(999), true);
        assertTrue(fight.blocked());
        assertNull(fight.evidence(expanded, ALLOWED));
    }

    @Test
    public void newEventOrCharacterStartsWithNoOpponentsOrGearHistory()
    {
        fight.observe(rules, RSN, List.of(102), true);
        fight.observe(rules, RSN, List.of(999), true);
        fight.bind("21", RSN, rules);
        assertNull(fight.evidence(rules, ALLOWED));
        cleanTicks(10);
        assertEquals(ALLOWED, fight.evidence(rules, ALLOWED));
        fight.observe(rules, RSN, List.of(103), true);
        assertEquals(ALLOWED, fight.evidence(rules, ALLOWED));

        fight.engage(opponent());
        fight.observe(rules, RSN, null, true);
        BingoGearRules other = rules("Other", "[103]");
        fight.bind("21", "Other", other);
        assertTrue(fight.blocked());
        for (int i = 0; i < 10; i++) { fight.observe(other, "Other", List.of(103), true); }
        assertFalse(fight.blocked());
        assertEquals(List.of(103), fight.evidence(other, List.of(103)));
    }
}
