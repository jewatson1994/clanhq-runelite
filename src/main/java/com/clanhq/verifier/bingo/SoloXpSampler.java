package com.clanhq.verifier.bingo;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Reports absolute skill XP for consecutive eligible ticks. */
public final class SoloXpSampler
{
    private static final int SKILL_COUNT = 24; // Excludes Overall.

    private String eventId;
    private String rsn;
    private String session;
    private Map<String, Integer> previous = Map.of();

    public synchronized void reset()
    {
        eventId = null;
        rsn = null;
        session = null;
        previous = Map.of();
    }

    public synchronized JsonObject sample(String eventId, String rsn, List<Integer> equipped,
        Map<String, Integer> totals, Instant now)
    {
        if (equipped == null)
        {
            session = null;
            return null;
        }
        JsonObject payload = sample(eventId, rsn, totals, now);
        if (payload != null)
        {
            JsonArray gear = new JsonArray();
            equipped.forEach(gear::add);
            payload.add("equipped_item_ids", gear);
        }
        return payload;
    }

    synchronized JsonObject sample(String eventId, String rsn, Map<String, Integer> totals, Instant now)
    {
        if (eventId == null || eventId.isBlank() || rsn == null || rsn.isBlank())
        {
            reset();
            return null;
        }
        if (!eventId.equals(this.eventId) || !rsn.equals(this.rsn))
        {
            reset();
        }
        // Invalid ticks end the session. Keep the last good totals so repeated
        // partial refreshes cannot establish a lower baseline for this player.
        if (totals == null || totals.size() != SKILL_COUNT || now == null)
        {
            session = null;
            return null;
        }
        if (session != null && previous.equals(totals))
        {
            return null;
        }

        JsonObject xp = new JsonObject();
        boolean hasExperience = false;
        for (Map.Entry<String, Integer> entry : totals.entrySet())
        {
            String skill = entry.getKey();
            Integer total = entry.getValue();
            Integer last = skill == null ? null : previous.get(skill);
            if (skill == null || total == null || total < 0
                || (!previous.isEmpty() && (last == null || total < last)))
            {
                session = null;
                return null;
            }
            if ("sailing".equals(skill)) { continue; }
            hasExperience |= total > 0;
            if (session == null || !total.equals(last))
            {
                xp.addProperty(skill, total);
            }
        }
        if (!hasExperience)
        {
            // RuneLite can expose an all-zero snapshot while login is in progress.
            session = null;
            return null;
        }
        if (session == null)
        {
            this.eventId = eventId;
            this.rsn = rsn;
            session = UUID.randomUUID().toString();
        }
        previous = Map.copyOf(totals);
        if (xp.size() == 0) { return null; }

        JsonObject payload = new JsonObject();
        payload.addProperty("submission_id", UUID.randomUUID().toString());
        payload.addProperty("event_id", eventId);
        payload.addProperty("rsn", rsn);
        payload.addProperty("occurred_at", now.toString());
        payload.addProperty("session", session);
        payload.add("xp", xp);
        return payload;
    }
}
