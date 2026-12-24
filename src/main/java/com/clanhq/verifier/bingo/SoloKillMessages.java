package com.clanhq.verifier.bingo;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static java.util.Map.entry;

/** Personal cumulative counters from server game messages. The caller filters the chat channel. */
public final class SoloKillMessages
{
    private static final Pattern COLOR = Pattern.compile("</col>|<col=[0-9a-f]{1,6}>|@[a-z0-9]+@");
    private static final Pattern COUNTER = Pattern.compile(
        "your ([a-z ':\\-]+) count is: ?([1-9][0-9]{0,9}|[1-9][0-9]{0,2}(?:,[0-9]{3}){1,3})\\.?");

    // Match the whole label so team messages, alternate encounters and unrelated counters fail closed.
    private static final Map<String, String> KEYS = Map.ofEntries(
        entry("abyssal sire kill", "abyssal_sire"),
        entry("alchemical hydra kill", "alchemical_hydra"),
        entry("amoxliatl kill", "amoxliatl"),
        entry("araxxor kill", "araxxor"),
        entry("artio kill", "artio"),
        entry("callisto kill", "callisto"),
        entry("calvar'ion kill", "calvarion"),
        entry("cerberus kill", "cerberus"),
        entry("chaos elemental kill", "chaos_elemental"),
        entry("chaos fanatic kill", "chaos_fanatic"),
        entry("commander zilyana kill", "commander_zilyana"),
        entry("corporeal beast kill", "corporeal_beast"),
        entry("crazy archaeologist kill", "crazy_archaeologist"),
        entry("dagannoth prime kill", "dagannoth_prime"),
        entry("dagannoth rex kill", "dagannoth_rex"),
        entry("dagannoth supreme kill", "dagannoth_supreme"),
        entry("deranged archaeologist kill", "deranged_archaeologist"),
        entry("derwen kill", "derwen"),
        entry("justiciar zachariah kill", "justiciar_zachariah"),
        entry("porazdir kill", "porazdir"),
        entry("duke sucellus kill", "duke_sucellus"),
        entry("general graardor kill", "general_graardor"),
        entry("giant mole kill", "giant_mole"),
        entry("grotesque guardians kill", "grotesque_guardians"),
        entry("hueycoatl kill", "the_hueycoatl"),
        entry("the hueycoatl kill", "the_hueycoatl"),
        entry("kalphite queen kill", "kalphite_queen"),
        entry("king black dragon kill", "king_black_dragon"),
        entry("kraken kill", "kraken"),
        entry("kree'arra kill", "kreearra"),
        entry("k'ril tsutsaroth kill", "kril_tsutsaroth"),
        entry("leviathan kill", "the_leviathan"),
        entry("the leviathan kill", "the_leviathan"),
        entry("nex kill", "nex"),
        entry("nightmare kill", "nightmare"),
        entry("the nightmare kill", "nightmare"),
        entry("phantom muspah kill", "phantom_muspah"),
        entry("phosani's nightmare kill", "phosanis_nightmare"),
        entry("royal titans kill", "the_royal_titans"),
        entry("the royal titans kill", "the_royal_titans"),
        entry("sarachnis kill", "sarachnis"),
        entry("scorpia kill", "scorpia"),
        entry("scurrius kill", "scurrius"),
        entry("skotizo kill", "skotizo"),
        entry("sol heredit kill", "sol_heredit"),
        entry("spindel kill", "spindel"),
        entry("thermonuclear smoke devil kill", "thermonuclear_smoke_devil"),
        entry("tzkal-zuk kill", "tzkal_zuk"),
        entry("tztok-jad kill", "tztok_jad"),
        entry("vardorvis kill", "vardorvis"),
        entry("venenatis kill", "venenatis"),
        entry("vet'ion kill", "vetion"),
        entry("vorkath kill", "vorkath"),
        entry("whisperer kill", "the_whisperer"),
        entry("the whisperer kill", "the_whisperer"),
        entry("yama success", "yama"),
        entry("zulrah kill", "zulrah"),

        // Obor and Bryophyta award HiScores KC when their keyed chests are opened.
        entry("obor chests opened", "obor"),
        entry("bryophyta chests opened", "bryophyta"),
        entry("barrows chest", "barrows_chests"),
        entry("lunar chest", "lunar_chests"),
        entry("gauntlet completion", "the_gauntlet"),
        entry("corrupted gauntlet completion", "the_corrupted_gauntlet"),

        entry("completed chambers of xeric", "chambers_of_xeric"),
        entry("completed chambers of xeric challenge mode", "chambers_of_xeric_challenge_mode"),
        entry("completed chambers of xeric: challenge mode", "chambers_of_xeric_challenge_mode"),
        entry("completed theatre of blood", "theatre_of_blood"),
        entry("completed theatre of blood: hard mode", "theatre_of_blood_hard_mode"),
        entry("completed theatre of blood hard mode", "theatre_of_blood_hard_mode"),
        entry("completed tombs of amascut", "tombs_of_amascut"),
        entry("completed tombs of amascut: entry mode", "tombs_of_amascut"),
        entry("completed tombs of amascut: expert mode", "tombs_of_amascut")
    );

    private SoloKillMessages() {}

    private static Matcher match(String message)
    {
        if (message == null)
        {
            return null;
        }
        String plain = COLOR.matcher(message.toLowerCase(Locale.ROOT)).replaceAll("")
            .replace('\u00a0', ' ').trim();
        Matcher match = COUNTER.matcher(plain);
        if (!match.matches() || !KEYS.containsKey(match.group(1)) || total(match) > Integer.MAX_VALUE)
        {
            return null;
        }
        return match;
    }

    private static long total(Matcher match)
    {
        return Long.parseLong(match.group(2).replace(",", ""));
    }

    public static String key(String message)
    {
        Matcher match = match(message);
        return match == null ? null : KEYS.get(match.group(1));
    }

    public static long count(String message)
    {
        Matcher match = match(message);
        return match == null ? -1 : total(match);
    }

    /** Tombs modes share a tile but have independent cumulative counters. */
    public static String mode(String message)
    {
        Matcher match = match(message);
        if (match != null)
        {
            switch (match.group(1))
            {
                case "completed tombs of amascut: entry mode":
                    return "entry";
                case "completed tombs of amascut: expert mode":
                    return "expert";
            }
        }
        return "normal";
    }
}
