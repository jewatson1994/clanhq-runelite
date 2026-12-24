package com.clanhq.verifier.bingo;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class SoloActivitiesTest
{
    private final SoloActivities activities = new SoloActivities();
    private final List<String> reports = new ArrayList<>();

    private void chat(String message)
    {
        activities.chat(message, (key, quantity) -> reports.add(key + "=" + quantity));
    }

    @Test
    public void creditsPersonalCompletionOnceForEachBoardActivity()
    {
        chat("Your subdued Wintertodt count is: <col=ff0000>4</col>.");
        chat("Your Tempoross kill count is: <col=ff0000>60</col>.");
        chat("Your <col=ff0000>Zalcano</col> kill count is: @red@60</col>.");
        chat("Amount of Rifts you have closed: <col=ff0000>1,200</col>.");
        assertEquals(List.of("wintertodt=1", "tempoross=1", "zalcano=1",
            "guardians_of_the_rift=1"), reports);
    }

    @Test
    public void ignoresDuplicateOrOlderTotalsAndDoesNotBackfillMissedGames()
    {
        chat("Amount of Rifts you have closed: <col=ff0000>1,200</col>.");
        chat("Amount of rifts you have closed: 1200.");
        chat("Amount of Rifts you have closed: 1,199.");
        chat("Amount of Rifts you have closed: 1,200.");
        chat("Amount of Rifts you have closed: 1,240.");
        assertEquals(List.of("guardians_of_the_rift=1", "guardians_of_the_rift=1"), reports);
    }

    @Test
    public void resetsCountsOnCharacterChange()
    {
        chat("Your Tempoross kill count is: 300.");
        activities.reset();
        chat("Subdued in 5:20.<br>Your Tempoross kill count is: 1.");
        assertEquals(List.of("tempoross=1", "tempoross=1"), reports);
    }

    @Test
    public void rejectsUnrelatedRewardsOtherBossesAndInvalidNumbers()
    {
        chat(null);
        chat("Reward permits: 12");
        chat("Wintertodt supply crate");
        chat("Your Vorkath kill count is: 50.");
        chat("A player: Your Zalcano kill count is: 3.");
        chat("Your Zalcano kill count is: 0.");
        chat("Your Zalcano kill count is: 1,2.");
        chat("Your Zalcano kill count is: 99999999999.");
        assertTrue(reports.isEmpty());
    }
}
