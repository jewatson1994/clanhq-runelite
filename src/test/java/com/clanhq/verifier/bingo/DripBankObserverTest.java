package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.DripBankRules;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.runelite.api.Skill;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class DripBankObserverTest
{
    private static final int GP = 995;
    private static final int ORE = 440;
    private static final int BAR = 2351;
    private static final int MARK = 11849;
    private static final int CAPE = 9747;
    private static final int RUNE = 554;
    private static final int NATURE = 561;
    private static final int PLATEBODY = 1127;
    private static final DripBankRules RULES = DripBankRules.parse(new JsonParser().parse(
        "{\"version\":2,\"material_ids\":[44,53,314,335,440,2351],\"purchase_ids\":[892,9747],\"ammo_ids\":[892],"
        + "\"unrestricted_ids\":[554,561,1127],\"allowances\":{\"44\":15,\"53\":15,\"314\":1,\"440\":2,\"995\":100000}}").getAsJsonObject());

    private final DripBankChanges watcher = new DripBankChanges();
    private final DripBankPoints points = new DripBankPoints();

    private List<JsonObject> sample(Map<Integer, Integer> carried, Skill... skills)
    {
        return watcher.sample(RULES, carried, Set.of(skills), false, false, false, 0);
    }

    private static JsonObject report(List<JsonObject> found, String source)
    {
        assertEquals(1, found.size());
        JsonObject body = found.get(0);
        assertEquals(source, body.get("source").getAsString());
        return body.getAsJsonObject("changes");
    }

    @Test
    public void fletchingReportsFirstAmmoWithBothInputsAndDoesNotCreditTransfers()
    {
        assertTrue(sample(Map.of(44, 15, 53, 15)).isEmpty());
        List<JsonObject> reports = sample(Map.of(892, 15), Skill.FLETCHING);
        JsonObject delta = report(reports, "ammunition");
        assertEquals("fletching", reports.get(0).get("skill").getAsString());
        assertEquals(-15, delta.get("44").getAsInt());
        assertEquals(-15, delta.get("53").getAsInt());
        assertEquals(15, delta.get("892").getAsInt());
        assertTrue(watcher.sample(RULES, Map.of(892, 40), Set.of(), true, false, false, 0).isEmpty());
        assertTrue(sample(Map.of(892, 40)).isEmpty());
        watcher.loot(892, 10, true);
        assertTrue(sample(Map.of(892, 50)).isEmpty());
        report(sample(Map.of(892, 60)), "review");
    }

    @Test
    public void anUnavailableActiveBankHoldsXpButStoppingReleasesIt()
    {
        DripBankObserver observer = new DripBankObserver(null, null);
        assertFalse(observer.holdXp());
        assertTrue(observer.tick(RULES, "race/player").isEmpty());
        assertTrue(observer.holdXp());
        observer.reset();
        assertFalse(observer.holdXp());
    }

    @Test
    public void sessionStartsWithNoCreditAndBankingIsNeutral()
    {
        assertTrue(sample(Map.of(GP, 200000)).isEmpty());
        assertTrue(watcher.holdXp());
        assertTrue(watcher.sample(RULES, Map.of(ORE, 20, MARK, 1), Set.of(), true, false, false, 0).isEmpty());
        assertTrue(watcher.sample(RULES, Map.of(), Set.of(), true, false, false, 0).isEmpty());
        assertFalse(watcher.holdXp());
        assertTrue(sample(Map.of()).isEmpty());
        DripBankChanges reconnect = new DripBankChanges();
        assertTrue(reconnect.sample(RULES, Map.of(ORE, 30), Set.of(Skill.MINING), false, false, false, 0).isEmpty());
        assertTrue(reconnect.holdXp());
    }

    @Test
    public void tradeOffersCanBeCancelledAndAcceptedGainsWaitForReview()
    {
        sample(Map.of(GP, 2000));
        assertTrue(watcher.sample(RULES, Map.of(), Set.of(), false, true, false, 0).isEmpty());
        assertTrue(sample(Map.of(GP, 2000)).isEmpty());
        watcher.sample(RULES, Map.of(GP, 2000), Set.of(), false, true, false, 0);
        watcher.loot(ORE, 1, true);
        JsonObject held = report(sample(Map.of(GP, 2000, ORE, 1), Skill.MINING), "review");
        assertEquals("{\"440\":1}", held.toString());
    }

    @Test
    public void onlyTheHarvestDeltaIsSent()
    {
        sample(Map.of(ORE, 10, GP, 123456));
        List<JsonObject> reports = sample(Map.of(ORE, 11, GP, 123456), Skill.MINING);
        assertEquals("{\"440\":1}", report(reports, "gather").toString());
        assertEquals("mining", reports.get(0).get("skill").getAsString());
        report(sample(Map.of(ORE, 12, GP, 123456)), "review");
        watcher.take(ORE);
        report(sample(Map.of(ORE, 13, GP, 123456), Skill.MINING), "review");
    }

    @Test
    public void anEligibleFeatherIsSpentBeforeReportingTheCatch()
    {
        sample(Map.of(314, 1));
        List<JsonObject> reports = sample(Map.of(335, 1), Skill.FISHING);
        assertEquals(2, reports.size());
        assertEquals("spend", reports.get(0).get("source").getAsString());
        assertEquals("gather", reports.get(1).get("source").getAsString());
        assertEquals("fishing", reports.get(1).get("skill").getAsString());
        assertFalse(watcher.holdXp());
    }

    @Test
    public void freshInputsAndOutputsAreOneReceiptAndPendingSpendingCannotBeReused()
    {
        sample(Map.of(ORE, 2));
        List<JsonObject> observed = sample(Map.of(ORE, 1, BAR, 1), Skill.SMITHING);
        JsonObject changes = report(observed, "recipe");
        assertEquals(-1, changes.get("440").getAsInt());
        assertEquals(1, changes.get("2351").getAsInt());
        assertEquals("smithing", observed.get(0).get("skill").getAsString());
        assertFalse(watcher.holdXp());
        report(sample(Map.of(BAR, 2)), "recipe"); // also supports zero-XP intermediate products
        watcher.sample(RULES, Map.of(BAR, 2, ORE, 1), Set.of(), true, false, false, 0);
        report(sample(Map.of(BAR, 3), Skill.SMITHING), "review");
        assertTrue(watcher.holdXp());
    }

    @Test
    public void mixedStacksAndUnfundedRecipesNeverProveOutputsOrXp()
    {
        sample(Map.of(ORE, 3));
        List<JsonObject> reports = sample(Map.of(ORE, 2, BAR, 1), Skill.SMITHING);
        assertTrue(watcher.holdXp());
        assertEquals(2, reports.size());
        assertEquals("spend", reports.get(0).get("source").getAsString());
        assertEquals("review", reports.get(1).get("source").getAsString());
        assertTrue(sample(Map.of(ORE, 2), Skill.SMITHING).isEmpty());
        assertTrue(watcher.holdXp());
    }

    @Test
    public void castingWithBankedRunesDoesNotSpendOrBlockXp()
    {
        sample(Map.of(RUNE, 100));
        assertTrue(sample(Map.of(RUNE, 95), Skill.MAGIC).isEmpty());
        assertFalse(watcher.holdXp());
    }

    private List<JsonObject> cast(Map<Integer, Integer> carried)
    {
        int target = watcher.highAlchTarget(carried, id -> id == PLATEBODY ? 39000 : 0);
        return watcher.sample(RULES, carried, Set.of(Skill.MAGIC), false, false, false, target);
    }

    @Test
    public void highAlchOfOneNotedPlatebodyReportsOnlyTheItemAndObservedProceeds()
    {
        sample(Map.of(PLATEBODY, 2, GP, 100000, RUNE, 5, NATURE, 1));
        watcher.loot(GP, 39000, true); // a stale loot hint cannot credit the same coins
        List<JsonObject> reports = cast(Map.of(PLATEBODY, 1, GP, 139000));
        JsonObject changes = report(reports, "alchemy");
        assertEquals("magic", reports.get(0).get("skill").getAsString());
        assertEquals(2, changes.size());
        assertEquals(-1, changes.get("1127").getAsInt());
        assertEquals(39000, changes.get("995").getAsInt());
        assertTrue(cast(Map.of(PLATEBODY, 1, GP, 139000)).isEmpty());
        assertTrue(watcher.debitsFor(RULES.version()).isEmpty());
        assertEquals(-139000, report(sample(Map.of(PLATEBODY, 1)), "spend").get("995").getAsInt());
        assertEquals(Map.of(GP, 100000), watcher.debitsFor(RULES.version()));
    }

    @Test
    public void alchWithPouchAndStaffCanFundAPurchaseBeforeRefresh()
    {
        sample(Map.of(GP, 100000, PLATEBODY, 1));
        report(sample(Map.of(GP, 60000, PLATEBODY, 1)), "spend");
        report(cast(Map.of(GP, 99000)), "alchemy");
        watcher.buy(CAPE);
        JsonObject purchase = report(sample(Map.of(CAPE, 1)), "purchase");
        assertEquals(-99000, purchase.get("995").getAsInt());
        assertEquals(1, purchase.get("9747").getAsInt());
        assertFalse(watcher.holdXp());
    }

    @Test
    public void aLockedTargetCanBeReviewedButCannotFundAPurchase()
    {
        sample(Map.of(GP, 100000, 1123, 1));
        report(sample(Map.of(GP, 90000, 1123, 1)), "spend");
        Map<Integer, Integer> next = Map.of(GP, 99984);
        int target = watcher.highAlchTarget(next, id -> 9984);
        report(watcher.sample(RULES, next, Set.of(Skill.MAGIC),
            false, false, false, target), "alchemy");
        watcher.buy(CAPE);
        List<JsonObject> reports = sample(Map.of(GP, 984, CAPE, 1));
        assertEquals(2, reports.size());
        assertEquals(-90000, reports.get(0).getAsJsonObject("changes").get("995").getAsInt());
        assertEquals("review", reports.get(1).get("source").getAsString());
    }

    @Test
    public void alchemyRequiresAnUnambiguousSingleTargetAndMatchingCast()
    {
        sample(Map.of(PLATEBODY, 2, NATURE, 1));
        assertEquals(0, watcher.highAlchTarget(Map.of(GP, 39000, PLATEBODY, 1), id -> 39000));
        assertEquals(0, watcher.highAlchTarget(Map.of(GP, 39000, NATURE, 1), id -> 39000));
        report(cast(Map.of(PLATEBODY, 1, GP, 38999)), "review");
        report(sample(Map.of(GP, 77999), Skill.MAGIC), "review"); // no high-alch animation
        report(cast(Map.of(GP, 116999)), "review"); // no item consumed
        assertTrue(watcher.sample(RULES, Map.of(PLATEBODY, 1), Set.of(), true, false, false, 0).isEmpty());
        assertTrue(watcher.sample(RULES, Map.of(GP, 39000), Set.of(Skill.MAGIC),
            true, false, false, PLATEBODY).isEmpty());
    }

    @Test
    public void anEligibleMaterialIsDebitedOnceWithItsAlchemyCredit()
    {
        sample(Map.of(ORE, 2));
        Map<Integer, Integer> next = Map.of(ORE, 1, GP, 10);
        int target = watcher.highAlchTarget(next, id -> 10);
        JsonObject changes = report(watcher.sample(RULES, next, Set.of(Skill.MAGIC),
            false, false, false, target), "alchemy");
        assertEquals(-1, changes.get("440").getAsInt());
        assertEquals(10, changes.get("995").getAsInt());
        assertEquals(Map.of(ORE, 1), watcher.debitsFor(RULES.version()));
    }

    @Test
    public void permittedShopAndDialogueRepurchasesNeedEnoughEligibleCoins()
    {
        sample(Map.of(GP, 200000));
        watcher.buy(CAPE);
        JsonObject change = report(sample(Map.of(GP, 101000, CAPE, 1)), "purchase");
        assertEquals(-99000, change.get("995").getAsInt());
        assertEquals(1, change.get("9747").getAsInt());
        List<JsonObject> shortfall = sample(Map.of(GP, 2000, CAPE, 2));
        assertEquals(2, shortfall.size());
        assertEquals(-1000, shortfall.get(0).getAsJsonObject("changes").get("995").getAsInt());
        assertEquals("review", shortfall.get(1).get("source").getAsString());
        DripBankChanges dialogue = new DripBankChanges();
        dialogue.sample(RULES, Map.of(GP, 99000), Set.of(), false, false, false, 0);
        report(dialogue.sample(RULES, Map.of(CAPE, 1), Set.of(), false, false, true, 0), "purchase");
    }

    @Test
    public void lootNeedsAnObservedReceiptAndPickupOrADirectReward()
    {
        sample(Map.of());
        watcher.loot(GP, 32, false);
        assertTrue(sample(Map.of()).isEmpty());
        watcher.take(GP);
        report(sample(Map.of(GP, 32)), "loot");
        watcher.take(GP);
        report(sample(Map.of(GP, 64)), "review");
        watcher.loot(ORE, 1, true);
        report(sample(Map.of(GP, 64, ORE, 1)), "loot");
        watcher.loot(ORE, 1, true);
        report(sample(Map.of(GP, 64, ORE, 3)), "review");
        watcher.loot(ORE, 1, true);
        for (int i = 0; i < 3; i++) { sample(Map.of(GP, 64, ORE, 3)); }
        report(sample(Map.of(GP, 64, ORE, 4)), "review");
    }

    @Test
    public void aMarkNeedsACourseAndPickupAndCannotBeRecycled()
    {
        sample(Map.of());
        watcher.take(MARK);
        report(sample(Map.of(MARK, 1)), "review");
        watcher.take(MARK);
        report(sample(Map.of(MARK, 2), Skill.AGILITY), "pickup");
        watcher.dropped(MARK);
        sample(Map.of(MARK, 1));
        watcher.take(MARK);
        report(sample(Map.of(MARK, 2), Skill.AGILITY), "review");
    }

    @Test
    public void homesRequiresConsecutivePersonalCountersAndIgnoresRepeats()
    {
        points.chat("You have completed 554 contracts with a total of 197 points.");
        assertEquals(0, points.drain().size());
        points.chat("You have completed <col=ff0000>555</col> contracts with a total of 201 points.");
        assertEquals(4, points.drain().get("mahogany_homes").getAsInt());
        points.chat("You have completed 555 contracts with a total of 201 points.");
        points.chat("You have completed 557 contracts with a total of 205 points.");
        assertEquals(0, points.drain().size());
    }

    @Test
    public void balancesAreNotWinsAndRepeatedResultScreensDoNotDuplicatePoints()
    {
        assertEquals(1531, DripBankPoints.balance("Points: <col=ffffff>1,531</col>"));
        assertEquals(-1, DripBankPoints.balance("5/10"));
        assertEquals(-1, DripBankPoints.balance("Total cost: 5 points"));
        points.pestControl(false, 1531);
        points.pestControl(false, 1538);
        points.barbarianAssault(false, true, new int[]{90, 90, 90, 90});
        assertEquals(0, points.drain().size());
        points.pestControl(true, -1);
        points.pestControl(false, 1546);
        points.barbarianAssault(true, false, new int[]{300, 10, 900, 1});
        points.barbarianAssault(false, true, new int[]{300, 10, 900, 1});
        points.barbarianAssault(false, true, new int[]{322, 15, 905, 6});
        JsonObject gains = points.drain();
        assertEquals(8, gains.get("pest_control").getAsInt());
        assertEquals(22, gains.get("ba_attacker").getAsInt());
        assertEquals(5, gains.get("ba_defender").getAsInt());
        assertEquals(5, gains.get("ba_collector").getAsInt());
        assertEquals(5, gains.get("ba_healer").getAsInt());
        points.pestControl(false, 1546);
        points.barbarianAssault(false, true, new int[]{322, 15, 905, 6});
        assertEquals(0, points.drain().size());
    }
}
