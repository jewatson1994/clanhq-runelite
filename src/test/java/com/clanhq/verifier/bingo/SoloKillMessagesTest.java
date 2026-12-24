package com.clanhq.verifier.bingo;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public final class SoloKillMessagesTest
{
    private static void counter(String key, long count, String message)
    {
        assertEquals(message, key, SoloKillMessages.key(message));
        assertEquals(message, count, SoloKillMessages.count(message));
    }

    private static void ignored(String message)
    {
        assertNull(message, SoloKillMessages.key(message));
        assertEquals(message, -1, SoloKillMessages.count(message));
    }

    @Test
    public void acceptsPersonalKillCountersAndPreservesExactBoardNames()
    {
        counter("scurrius", 10, "Your Scurrius kill count is: <col=ff0000>10</col>.");
        counter("kreearra", 1234, "Your <col=aa33ff>Kree'arra</col> kill count is:<col=FF0000>1,234</col>");
        counter("kril_tsutsaroth", 1001, "Your K'ril Tsutsaroth kill count is: 1001.");
        counter("calvarion", 23, "Your Calvar'ion kill count is: 23.");
        counter("phosanis_nightmare", 81, "Your Phosani's Nightmare kill count is: 81.");
        counter("the_leviathan", 42, "Your Leviathan kill count is: @red@42</col>.");
        counter("the_whisperer", 5, "Your The Whisperer kill count is: 5.");
        counter("the_hueycoatl", 36, "Your Hueycoatl kill count is: 36.");
        counter("the_royal_titans", 4, "Your Royal Titans kill count is: 4.");
        counter("tzkal_zuk", 1, "Your TzKal-Zuk kill count is: 1.");
        counter("yama", 13, "Your Yama success count is: 13.");
        assertEquals("normal", SoloKillMessages.mode("Your Nex kill count is: 1."));
    }

    @Test
    public void usesChestAndGauntletCountersOncePerCompletion()
    {
        counter("barrows_chests", 14, "Your Barrows chest count is: <col=ff0000>14</col>.");
        counter("lunar_chests", 7, "Your Lunar Chest count is: 7.");
        counter("bryophyta", 2, "Your Bryophyta chests opened count is: 2.");
        counter("obor", 3, "Your Obor chests opened count is: 3.");
        ignored("Your Bryophyta kill count is: 30.");
        ignored("Your Obor kill count is: 80.");
        counter("the_gauntlet", 1, "Your Gauntlet completion count is: 1.");
        counter("the_corrupted_gauntlet", 2, "Your Corrupted Gauntlet completion count is: 2.");
        ignored("Your Corrupted Hunllef kill count is: 2.");
    }

    @Test
    public void keepsRaidCountersSeparateEvenWhenModesShareOneTile()
    {
        counter("chambers_of_xeric", 7, "Your completed Chambers of Xeric count is: 7.");
        counter("chambers_of_xeric_challenge_mode", 7,
            "Your completed Chambers of Xeric Challenge Mode count is: 7.");
        counter("theatre_of_blood", 15, "Your completed Theatre of Blood count is: 15.");
        counter("theatre_of_blood_hard_mode", 2, "Your completed Theatre of Blood: Hard Mode count is: 2.");
        ignored("Your completed Theatre of Blood: Entry Mode count is: 21.");

        String normal = "Your completed Tombs of Amascut count is: 4.";
        String entry = "Your completed Tombs of Amascut: Entry Mode count is: <col=ff0000>4</col>.";
        String expert = "Your completed Tombs of Amascut: Expert Mode count is: 4.";
        counter("tombs_of_amascut", 4, normal);
        counter("tombs_of_amascut", 4, entry);
        counter("tombs_of_amascut", 4, expert);
        assertEquals("normal", SoloKillMessages.mode(normal));
        assertEquals("entry", SoloKillMessages.mode(entry));
        assertEquals("expert", SoloKillMessages.mode(expert));
    }

    @Test
    public void rejectsTeamMessagesUnrelatedCountersAndMalformedCounts()
    {
        ignored(null);
        ignored("");
        ignored("Congratulations - your raid is complete!<br>Team size: 2 players Duration: 39:01");
        ignored("Your team's Nex kill count is: 12.");
        ignored("Friend: Your Zulrah kill count is: 11.");
        ignored("Your Zulrah kill count is: 12.<br>Your Zulrah kill count is: 13.");
        ignored("Your Kalphite Queen (Echo) kill count is: 9.");
        ignored("Your Vardorvis (awakened) kill count is: 3.");
        ignored("Your subdued Wintertodt count is: 3.");
        ignored("Your Tempoross kill count is: 4.");
        ignored("Your completed Tombs of Amascut: Other Mode count is: 5.");
        for (String value : new String[]{"", "-1", "+1", "0", "1,2", "1,,002", "2.3", "99999999999999999999"})
        {
            ignored("Your Zulrah kill count is: " + value + ".");
        }
    }
}
