package com.clanhq.verifier.bingo.model;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class BingoGearRulesTest
{
    private static final String MANIFEST = "{"
        + "\"schema_version\":1,\"event_id\":\"evt-1\",\"name\":\"Solo Bingo\","
        + "\"starts_at\":\"2026-01-01T00:00:00Z\",\"ends_at\":\"2026-01-08T00:00:00Z\","
        + "\"items\":[{\"item_id\":1,\"name\":\"Item\",\"minimum_quantity\":1,\"points\":1}]";

    private static BingoGearRules rules(String json)
    {
        return BingoManifest.fromJson(MANIFEST + ",\"solo_gear\":" + json + "}").getGearRules();
    }

    @Test
    public void explicitModesKeepSoloAndProgressionSeparate()
    {
        String gear = ",\"solo_gear\":{\"rsn\":\"Test Name\",\"allowed_item_ids\":[1],"
            + "\"locked_inventory_item_ids\":[2],\"drip_bank\":{\"version\":1,\"allowances\":{}}}";
        BingoManifest standard = BingoManifest.fromJson(MANIFEST + ",\"bingo_mode\":\"standard\"}");
        BingoManifest solo = BingoManifest.fromJson(MANIFEST + ",\"bingo_mode\":\"solo\",\"solo_rsn\":\"Test Name\"}");
        BingoManifest progression = BingoManifest.fromJson(MANIFEST + ",\"bingo_mode\":\"progression\"" + gear + "}");
        assertFalse(standard.isSolo());
        assertTrue(standard.sameTrackingSession(BingoManifest.fromJson(MANIFEST + "}")));
        assertTrue(solo.matchesSoloRsn("test_NAME"));
        assertFalse(solo.matchesSoloRsn("wrong name"));
        assertNull(solo.getGearRules());
        assertTrue(progression.matchesSoloRsn("Test\u00a0Name"));
        assertEquals(1, progression.getGearRules().bank().version());
        assertTrue(progression.sameTrackingSession(BingoManifest.fromJson(MANIFEST + gear + "}")));
        assertFalse(standard.sameTrackingSession(solo));
        assertFalse(solo.sameTrackingSession(progression));
        assertFalse(solo.sameTrackingSession(BingoManifest.fromJson(
            MANIFEST + ",\"bingo_mode\":\"solo\",\"solo_rsn\":\"Other\"}")));
        for (String mode : List.of("standard", "solo", "progression"))
        {
            BingoManifest disabled = BingoManifest.fromJson(MANIFEST
                + ",\"tracking_enabled\":false,\"bingo_mode\":\"" + mode + "\"}");
            assertFalse(disabled.isTrackingEnabled());
            assertFalse(disabled.matchesSoloRsn("Test Name"));
        }
    }

    @Test
    public void rejectUnknownIncompleteOrConflictingModes()
    {
        String solo = "\"bingo_mode\":\"solo\"";
        String standard = "\"bingo_mode\":\"standard\"";
        String progression = "\"bingo_mode\":\"progression\"";
        String rsn = "\"solo_rsn\":\"Test\"";
        String gear = "\"solo_gear\":{\"rsn\":\"Test\",\"allowed_item_ids\":[],\"locked_inventory_item_ids\":[]}";
        for (String fields : List.of("\"bingo_mode\":\"future\"", "\"bingo_mode\":null", "\"bingo_mode\":1",
            rsn, solo, progression, solo + ",\"solo_rsn\":1", solo + ",\"solo_rsn\":\"_ \"",
            solo + ",\"solo_rsn\":\"1234567890123\"", standard + "," + rsn, standard + "," + gear,
            solo + "," + gear, solo + "," + rsn + "," + gear, progression + "," + gear,
            progression + "," + rsn, progression + "," + rsn + "," + gear))
        {
            assertThrows(fields, IllegalArgumentException.class, () -> BingoManifest.fromJson(MANIFEST + "," + fields + "}"));
        }
    }

    @Test
    public void bankedRunesAndScopedGearRemainSeparateFromEarnedMaterials()
    {
        BingoGearRules gear = rules("{\"rsn\":\"Test\",\"allowed_item_ids\":[20704],"
            + "\"locked_inventory_item_ids\":[23861],\"drip_bank\":{\"version\":1,"
            + "\"unrestricted_ids\":[560,20704],\"material_ids\":[440],"
            + "\"allowances\":{\"995\":100000,\"440\":4},"
            + "\"encounters\":{\"the_gauntlet\":[23861]}}}");
        assertEquals(20000, gear.bank().usable(560, 20000));
        assertEquals(100000, gear.bank().usable(995, 250000));
        assertEquals(4, gear.bank().usable(440, 100));
        assertEquals(2, gear.bank().usable(440, 2));
        assertTrue(gear.allows(20704));
        assertTrue(gear.inActivity("the_gauntlet").allows(23861));
        assertFalse(gear.inActivity("scurrius").allows(23861));
        assertTrue(gear.lockedInInventory(23861));
        assertEquals(0, gear.bank().usable(23861, 1));
    }

    @Test
    public void onlyOmittedRulesAreOptional()
    {
        assertNull(BingoManifest.fromJson(MANIFEST + "}").getGearRules());
        for (String invalid : List.of("null", "false", "[]", "{}",
            "{\"allowed_item_ids\":[1]}", "{\"rsn\":1,\"allowed_item_ids\":[1]}",
            "{\"rsn\":\"_ \",\"allowed_item_ids\":[1]}",
            "{\"rsn\":\"1234567890123\",\"allowed_item_ids\":[1]}",
            "{\"rsn\":\"A\"}", "{\"rsn\":\"A\",\"allowed_item_ids\":null}",
            "{\"rsn\":\"A\",\"allowed_item_ids\":1}"))
        {
            assertThrows(invalid, IllegalArgumentException.class, () -> rules(invalid));
        }
    }

    @Test
    public void rejectsAnEntireAllowlistWithOneMalformedId()
    {
        for (String invalid : List.of("null", "true", "[]", "{}", "\"1\"", "0", "-1",
            "1.5", "1.0", "1e2", "2147483648", "4294967297"))
        {
            assertThrows(invalid, IllegalArgumentException.class,
                () -> rules("{\"rsn\":\"A\",\"allowed_item_ids\":[1," + invalid
                    + "],\"locked_inventory_item_ids\":[]}"));
            assertThrows(invalid, IllegalArgumentException.class,
                () -> rules("{\"rsn\":\"A\",\"allowed_item_ids\":[1],\"locked_inventory_item_ids\":["
                    + invalid + "]}"));
        }
    }

    @Test
    public void requireExplicitNonConflictingInventoryRules()
    {
        String start = "{\"rsn\":\"A\",\"allowed_item_ids\":[1]";
        assertThrows(IllegalArgumentException.class, () -> rules(start + "}"));
        for (String invalid : List.of("null", "true", "1", "[1]", "[3,1]"))
        {
            assertThrows(IllegalArgumentException.class,
                () -> rules(start + ",\"locked_inventory_item_ids\":" + invalid + "}"));
        }
        BingoGearRules gear = rules(start + ",\"locked_inventory_item_ids\":[4087,4151]}");
        assertTrue(gear.lockedInInventory(4087));
        assertTrue(gear.lockedInInventory(4151));
        assertFalse(gear.lockedInInventory(1));
        assertFalse(gear.lockedInInventory(385)); // A shark is neither wearable nor restricted.
        assertFalse(gear.allows(385));
    }

    @Test
    public void provisionalListIsOptionalAndCannotUnlockOtherGear()
    {
        String start = "{\"rsn\":\"A\",\"allowed_item_ids\":[1],\"locked_inventory_item_ids\":[2,3]";
        assertFalse(rules(start + "}").canUnlock(2));
        for (String invalid : List.of("null", "true", "[1]", "[2,0]", "[3.1]"))
        {
            assertThrows(IllegalArgumentException.class,
                () -> rules(start + ",\"unlockable_item_ids\":" + invalid + "}"));
        }
        BingoGearRules gear = rules(start + ",\"unlockable_item_ids\":[2,4]}");
        BingoGearRules local = gear.withPending(Set.of(2, 3, 4));
        assertTrue(local.accepts("A", List.of(2, 4)));
        assertFalse(local.lockedInInventory(2));
        assertFalse(local.allows(3));
        assertTrue(local.lockedInInventory(3));
        assertFalse(gear.allows(2));
        assertTrue(gear.lockedInInventory(2));
    }

    @Test
    public void requiresTheNamedCharacterAndExactItemIds()
    {
        BingoGearRules gear = rules("{\"rsn\":\" Mr_Fixture \",\"allowed_item_ids\":[2,3],\"locked_inventory_item_ids\":[]}");
        assertTrue(gear.matches("MR\u00a0Fixture"));
        assertTrue(gear.matches("  mr_  fixture "));
        assertFalse(gear.matches("MrFixture"));
        assertFalse(gear.matches(null));
        assertFalse(gear.matches(" "));
        assertTrue(gear.allows(2));
        assertFalse(gear.allows(1));
        assertTrue(gear.accepts("Mr Fixture", List.of(2, 3)));
        assertFalse(gear.accepts("Other", List.of(2, 3)));
        assertFalse(gear.accepts("Mr Fixture", List.of(2, 1)));
        assertFalse(gear.accepts("Mr Fixture", List.of(0)));
        assertFalse(gear.accepts("Mr Fixture", List.of(-1)));
        assertFalse(gear.accepts("Mr Fixture", Arrays.asList(2, null)));
    }

    @Test
    public void requiresAnEquipmentSnapshotEvenWhenNothingIsWorn()
    {
        BingoGearRules gear = rules("{\"rsn\":\"123456789012\",\"allowed_item_ids\":[],\"locked_inventory_item_ids\":[]}");
        assertTrue(gear.accepts("123456789012", List.of()));
        assertFalse(gear.accepts("123456789012", null));
        assertFalse(gear.accepts("123456789012", List.of(1)));
        assertFalse(gear.accepts(null, List.of()));
        assertFalse(gear.accepts("Other", List.of()));
    }

    @Test
    public void countsEveryWornSlot()
    {
        BingoGearRules gear = rules("{\"rsn\":\"A\",\"allowed_item_ids\":[1],\"locked_inventory_item_ids\":[]}");
        assertTrue(gear.accepts("a", Collections.nCopies(14, 1)));
        assertFalse(gear.accepts("a", Collections.nCopies(15, 1)));
    }
}
