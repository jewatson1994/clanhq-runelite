package com.clanhq.verifier.bingo;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import net.runelite.api.Skill;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

public final class SoloXpSamplerTest
{
    private static final Instant NOW = Instant.parse("2026-07-19T01:02:03.456Z");
    private final SoloXpSampler sampler = new SoloXpSampler();

    private static Map<String, Integer> totals()
    {
        Map<String, Integer> totals = new HashMap<>();
        for (Skill skill : Skill.values())
        {
            if (skill != Skill.OVERALL)
            {
                totals.put(skill.name().toLowerCase(Locale.ROOT), 0);
            }
        }
        totals.put("hitpoints", 1154);
        totals.put("mining", 123);
        return totals;
    }

    private JsonObject sample(Map<String, Integer> totals)
    {
        return sampler.sample("20", "Mr Fixture", List.of(2, 3), totals, NOW);
    }

    @Test
    public void sailingNeverLeavesTheClient()
    {
        Map<String, Integer> totals = totals();
        assertNull(sample(totals).getAsJsonObject("xp").get("sailing"));
        totals.put("sailing", 50);
        assertNull(sample(totals));
    }

    @Test
    public void sendsOneBaselineThenOnlyChangedAbsoluteTotalsWithCurrentGear()
    {
        Map<String, Integer> totals = totals();
        JsonObject first = sample(totals);
        UUID.fromString(first.get("submission_id").getAsString());
        UUID.fromString(first.get("session").getAsString());
        assertEquals("20", first.get("event_id").getAsString());
        assertEquals("Mr Fixture", first.get("rsn").getAsString());
        assertEquals(NOW.toString(), first.get("occurred_at").getAsString());
        assertEquals("[2,3]", first.get("equipped_item_ids").toString());
        assertEquals(23, first.getAsJsonObject("xp").entrySet().size());
        assertEquals(0, first.getAsJsonObject("xp").get("fishing").getAsInt());
        assertNull(sample(totals));

        totals.put("mining", 130);
        totals.put("fishing", 20);
        JsonObject next = sampler.sample("20", "Mr Fixture", List.of(), totals, NOW.plusSeconds(1));
        assertEquals("[]", next.get("equipped_item_ids").toString());
        assertEquals(first.get("session"), next.get("session"));
        assertNotEquals(first.get("submission_id"), next.get("submission_id"));
        assertEquals(2, next.getAsJsonObject("xp").entrySet().size());
        assertEquals(130, next.getAsJsonObject("xp").get("mining").getAsInt());
        assertEquals(20, next.getAsJsonObject("xp").get("fishing").getAsInt());
        assertNull(sample(totals));
    }

    private static void assertNewBaseline(JsonObject before, JsonObject after)
    {
        assertNotEquals(before.get("session"), after.get("session"));
        assertEquals(23, after.getAsJsonObject("xp").entrySet().size());
    }

    @Test
    public void restartsAfterPauseOrChangeOfCharacterOrEvent()
    {
        JsonObject first = sample(totals());
        sampler.reset();
        JsonObject resumed = sample(totals());
        assertNewBaseline(first, resumed);
        JsonObject other = sampler.sample("20", "Other", List.of(), totals(), NOW);
        assertNewBaseline(resumed, other);
        JsonObject event = sampler.sample("21", "Other", List.of(), totals(), NOW);
        assertNewBaseline(other, event);
    }

    @Test
    public void ignoresAllZeroLoginTicksUntilSkillsAreReady()
    {
        Map<String, Integer> empty = totals();
        empty.replaceAll((skill, xp) -> 0);
        assertNull(sample(empty));
        assertNull(sample(empty));
        assertEquals(23, sample(totals()).getAsJsonObject("xp").entrySet().size());
    }

    @Test
    public void invalidReadingsAndRollbacksBreakTheSessionForEverySkill()
    {
        JsonObject last = sample(totals());
        Map<String, Integer> incomplete = totals();
        incomplete.remove("mining");
        Map<String, Integer> missing = totals();
        missing.put("mining", null);
        Map<String, Integer> negative = totals();
        negative.put("mining", -1);
        Map<String, Integer> rollback = totals();
        rollback.put("mining", 100);
        rollback.put("fishing", 25);
        for (Map<String, Integer> invalid : List.of(incomplete, missing, negative, rollback))
        {
            assertNull(sample(invalid));
            assertNull(sample(invalid));
            JsonObject restored = sample(totals());
            assertNewBaseline(last, restored);
            last = restored;
        }
        assertNull(sample(null));
        Map<String, Integer> recovered = totals();
        recovered.put("mining", 456);
        assertNewBaseline(last, sample(recovered));
    }
}
