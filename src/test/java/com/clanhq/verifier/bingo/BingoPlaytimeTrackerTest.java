package com.clanhq.verifier.bingo;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public final class BingoPlaytimeTrackerTest
{
    private final List<List<?>> batches = new ArrayList<>();
    private final BingoPlaytimeTracker tracker = new BingoPlaytimeTracker((event, rsn, start, active, idle) ->
        batches.add(List.of(event, rsn, start, active, idle)));

    @Test
    public void excludesPartialSecondsAtBothEndsAndStopsOnlyOnce()
    {
        for (long time = 10_200; time <= 12_600; time += 600)
        {
            tracker.sample("event", "Player", time, 0);
        }
        tracker.stop();
        tracker.stop();
        assertEquals(List.of(List.of("event", "Player", 11L, 1, 0)), batches);
    }

    @Test
    public void splitsAtThirtySecondsEvenWhenATickCrossesTheBatchBoundary()
    {
        long epoch = 1_800_000_000_000L;
        for (int time = 0; time < 30_000; time += 600)
        {
            tracker.sample("event", "Player", epoch + time, 0);
        }
        assertTrue(batches.isEmpty());
        tracker.sample("event", "Player", epoch + 31_200, 0);
        assertEquals(List.of(List.of("event", "Player", epoch / 1000, 30, 0)), batches);
        tracker.stop();
        assertEquals(List.of("event", "Player", epoch / 1000 + 30, 1, 0), batches.get(1));
    }

    @Test
    public void classifiesEachSecondAtTheIdleThresholdAndAfterNewInput()
    {
        tracker.sample("event", "Player", 0, 58_000);
        tracker.sample("event", "Player", 3_000, 61_000);
        tracker.sample("event", "Player", 3_600, 61_600);
        // Input at 4.1 seconds must leave the fourth second idle.
        tracker.sample("event", "Player", 4_200, 100);
        tracker.sample("event", "Player", 5_000, 900);
        tracker.stop();
        assertEquals(List.of(List.of("event", "Player", 0L, 2, 3)), batches);
    }

    @Test
    public void flushesBeforeLongGapsWithoutFillingThemIn()
    {
        tracker.sample("event", "Player", 1_000, 0);
        tracker.sample("event", "Player", 4_000, 0);
        tracker.sample("event", "Player", 7_001, 0);
        tracker.sample("event", "Player", 9_001, 0);
        tracker.stop();
        assertEquals(List.of(
            List.of("event", "Player", 1L, 3, 0),
            List.of("event", "Player", 8L, 1, 0)), batches);
    }

    @Test
    public void clockRollbackDoesNotReportTheSameSecondsTwice()
    {
        tracker.sample("event", "Player", 100_000, 0);
        tracker.sample("event", "Player", 102_000, 0);
        tracker.sample("event", "Player", 101_000, 0);
        tracker.sample("event", "Player", 103_000, 0);
        tracker.stop();
        assertEquals(List.of(
            List.of("event", "Player", 100L, 2, 0),
            List.of("event", "Player", 102L, 1, 0)), batches);
    }

    @Test
    public void separatesPlayersAndEventsWithoutAttributingTheSwitch()
    {
        tracker.sample("one", "A", 0, 0);
        tracker.sample("one", "A", 1_000, 0);
        tracker.sample("one", "B", 2_000, 0);
        tracker.sample("one", "B", 3_000, 0);
        tracker.sample("two", "B", 4_000, 0);
        tracker.sample("two", "B", 5_000, 0);
        tracker.sample("two", null, 6_000, 0);
        assertEquals(List.of(
            List.of("one", "A", 0L, 1, 0),
            List.of("one", "B", 2L, 1, 0),
            List.of("two", "B", 4L, 1, 0)), batches);
    }

    @Test
    public void optingOutDropsPendingSecondsAndResetsTheSession()
    {
        tracker.sample("event", "Player", 0, 0);
        tracker.sample("event", "Player", 2_000, 0);
        tracker.discard();
        tracker.stop();
        assertTrue(batches.isEmpty());
        tracker.sample("event", "Player", 3_000, 0);
        tracker.sample("event", "Player", 4_000, 0);
        tracker.stop();
        assertEquals(List.of(List.of("event", "Player", 3L, 1, 0)), batches);
    }
}
