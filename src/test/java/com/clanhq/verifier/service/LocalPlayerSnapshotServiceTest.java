package com.clanhq.verifier.service;

import net.runelite.api.QuestState;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LocalPlayerSnapshotServiceTest
{
    @Test
    public void bingoWarningsUseContrastingLabelsAndRestoreNormalChatText()
    {
        String warning = "Locked gear in inventory: Karamja gloves 4.";
        assertEquals("<col=720b12>ClanHQ Bingo:</col> " + warning,
            LocalPlayerSnapshotService.soloWarning(warning, false));
        assertEquals("<col=ffdb7a>ClanHQ Bingo:</col> " + warning,
            LocalPlayerSnapshotService.soloWarning(warning, true));
    }

    @Test
    public void verifiesPietyFromKingsRansomAndKnightWavesCompletion()
    {
        assertTrue(LocalPlayerSnapshotService.hasPietyUnlock(
            QuestState.FINISHED, 8));
        assertFalse(LocalPlayerSnapshotService.hasPietyUnlock(
            QuestState.FINISHED, 7));
        assertFalse(LocalPlayerSnapshotService.hasPietyUnlock(
            QuestState.IN_PROGRESS, 8));
    }
}
