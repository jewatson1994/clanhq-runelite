package com.clanhq.verifier.bingo;

import java.util.HashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.client.util.Text;

/** Personal game completion messages for solo tiles outside the daily activity detector. */
public final class SoloActivities
{
    // RuneLite ChatCommandsPlugin's kill-count and Guardians of the Rift messages.
    // Crates, permits and reward searches have no one-to-one relationship with games.
    private static final Map<String, Pattern> COUNTS = Map.of(
        "wintertodt", count("Your subdued Wintertodt count is"),
        "tempoross", count("Your Tempoross kill count is"),
        "zalcano", count("Your Zalcano kill count is"),
        "guardians_of_the_rift", count("Amount of Rifts you have closed"));

    private final Map<String, Integer> lastCounts = new HashMap<>();

    private static Pattern count(String label)
    {
        return Pattern.compile("^\\h*" + Pattern.quote(label) + ":\\h*(?:@[^@\\s]+@)?"
            + "([1-9]\\d{0,8}|[1-9]\\d{0,2}(?:,\\d{3}){1,2})\\.?\\h*$",
            Pattern.CASE_INSENSITIVE | Pattern.MULTILINE);
    }

    /** Pass only game messages on the client thread. */
    public void chat(String rawGameMessage, BiConsumer<String, Integer> report)
    {
        if (rawGameMessage == null || rawGameMessage.indexOf(':') < 0)
        {
            return;
        }
        String message = Text.removeTags(rawGameMessage.replace("<br>", "\n"));
        for (Map.Entry<String, Pattern> entry : COUNTS.entrySet())
        {
            Matcher match = entry.getValue().matcher(message);
            if (match.find())
            {
                String key = entry.getKey();
                int total = Integer.parseInt(match.group(1).replace(",", ""));
                // A new lifetime total proves one observed completion. Never backfill gaps.
                if (total > lastCounts.getOrDefault(key, 0))
                {
                    lastCounts.put(key, total);
                    report.accept(key, 1);
                }
                return;
            }
        }
    }

    public void reset()
    {
        lastCounts.clear();
    }
}
