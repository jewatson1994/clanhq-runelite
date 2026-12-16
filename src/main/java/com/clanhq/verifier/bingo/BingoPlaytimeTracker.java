package com.clanhq.verifier.bingo;

/** Counts whole seconds covered by consecutive eligible game ticks. */
public final class BingoPlaytimeTracker
{
    private static final long MAX_GAP_MILLIS = 3_000;
    private static final long IDLE_AFTER_MILLIS = 60_000;
    private static final int BATCH_SECONDS = 30;

    @FunctionalInterface
    public interface Sink
    {
        void submit(String eventId, String rsn, long startedAtEpochSeconds, int activeSeconds, int idleSeconds);
    }

    private final Sink sink;
    private String eventId;
    private String rsn;
    private long lastSampleMillis;
    private long lastInputIdleMillis;
    private long submittedUntil;
    private long nextSecond;
    private int activeSeconds;
    private int idleSeconds;

    public BingoPlaytimeTracker(Sink sink)
    {
        this.sink = sink;
    }

    public synchronized void sample(String eventId, String rsn, long nowMillis, long inputIdleMillis)
    {
        if (eventId == null || eventId.isBlank() || rsn == null || rsn.isBlank())
        {
            stop();
            return;
        }

        if (!eventId.equals(this.eventId) || !rsn.equals(this.rsn)
            || nowMillis < lastSampleMillis || nowMillis - lastSampleMillis > MAX_GAP_MILLIS)
        {
            stop();
            this.eventId = eventId;
            this.rsn = rsn;
            // Skip a partial first second and any time already reported before a clock rollback.
            nextSecond = Math.max(submittedUntil, (nowMillis + 999) / 1000);
        }

        while (nextSecond < nowMillis / 1000)
        {
            nextSecond++;
            long endMillis = nextSecond * 1000;
            long idleAtEnd = inputIdleMillis - (nowMillis - endMillis);
            if (idleAtEnd < 0)
            {
                // New input after this boundary cannot change an already completed second.
                idleAtEnd = lastInputIdleMillis + (endMillis - lastSampleMillis);
            }
            if (idleAtEnd >= IDLE_AFTER_MILLIS)
            {
                idleSeconds++;
            }
            else
            {
                activeSeconds++;
            }
            if (activeSeconds + idleSeconds == BATCH_SECONDS)
            {
                flush();
            }
        }
        lastSampleMillis = nowMillis;
        lastInputIdleMillis = inputIdleMillis;
    }

    /** End an eligible session, submitting its last complete seconds. */
    public synchronized void stop()
    {
        flush();
        discard();
    }

    /** Opt out without submitting the pending batch. */
    public synchronized void discard()
    {
        eventId = null;
        rsn = null;
        activeSeconds = 0;
        idleSeconds = 0;
    }

    private void flush()
    {
        int total = activeSeconds + idleSeconds;
        if (total > 0)
        {
            sink.submit(eventId, rsn, nextSecond - total, activeSeconds, idleSeconds);
            submittedUntil = nextSecond;
            activeSeconds = 0;
            idleSeconds = 0;
        }
    }
}
