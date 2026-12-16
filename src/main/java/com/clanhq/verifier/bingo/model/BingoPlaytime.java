package com.clanhq.verifier.bingo.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** The eligible account and the players sharing time for this bingo. */
public final class BingoPlaytime
{
    private static final Pattern SPACES = Pattern.compile("[_\\s\u00a0]+");

    public static final class Player
    {
        public final String rsn;
        public final int activeSeconds;
        public final int idleSeconds;
        public final int totalSeconds;

        private Player(String rsn, int activeSeconds, int idleSeconds, int totalSeconds)
        {
            this.rsn = rsn;
            this.activeSeconds = activeSeconds;
            this.idleSeconds = idleSeconds;
            this.totalSeconds = totalSeconds;
        }
    }

    private final String eventId;
    private final String rsn;
    private final Set<String> eligibleNames = new HashSet<>();
    private final List<Player> players;

    private BingoPlaytime(String eventId, String rsn, JsonElement rsns, List<Player> players)
    {
        this.eventId = eventId;
        this.rsn = rsn;
        eligibleNames.add(normalize(rsn));
        if (rsns != null && rsns.isJsonArray())
        {
            for (JsonElement linked : rsns.getAsJsonArray())
            {
                eligibleNames.add(normalize(text(linked)));
            }
        }
        this.players = List.copyOf(players);
    }

    static BingoPlaytime fromJson(JsonElement value, String activityEventId)
    {
        if (value == null || !value.isJsonObject())
        {
            return null;
        }
        JsonObject data = value.getAsJsonObject();
        String eventId = text(data.get("event_id"));
        String rsn = text(data.get("rsn"));
        JsonElement rows = data.get("players");
        // The manifest's top-level event_id can be a private board key.
        if (eventId.isEmpty() || normalize(rsn).isEmpty() || rows == null || !rows.isJsonArray()
            || (activityEventId != null && !activityEventId.equals(eventId)))
        {
            return null;
        }
        List<Player> players = new ArrayList<>();
        for (JsonElement element : rows.getAsJsonArray())
        {
            if (!element.isJsonObject())
            {
                continue;
            }
            JsonObject row = element.getAsJsonObject();
            String name = text(row.get("rsn"));
            int active = seconds(row.get("active_seconds"));
            int idle = seconds(row.get("idle_seconds"));
            int total = seconds(row.get("total_seconds"));
            if (!name.isEmpty() && active >= 0 && idle >= 0 && total == (long) active + idle)
            {
                players.add(new Player(name, active, idle, total));
            }
        }
        players.sort(Comparator.comparingInt((Player player) -> player.activeSeconds)
            .reversed().thenComparing(player -> player.rsn, String.CASE_INSENSITIVE_ORDER));
        return new BingoPlaytime(eventId, rsn, data.get("rsns"), players);
    }

    private static String normalize(String name)
    {
        return name == null ? "" : SPACES.matcher(name).replaceAll(" ").trim().toLowerCase(Locale.ROOT);
    }

    private static String text(JsonElement field)
    {
        return field != null && field.isJsonPrimitive() && field.getAsJsonPrimitive().isString()
            ? field.getAsString().trim() : "";
    }

    private static int seconds(JsonElement field)
    {
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isNumber())
        {
            return -1;
        }
        try
        {
            return Integer.parseInt(field.getAsString());
        }
        catch (NumberFormatException invalid)
        {
            // A malformed optional row must not interrupt drop tracking.
            return -1;
        }
    }

    public String getEventId()
    {
        return eventId;
    }

    public String getRsn()
    {
        return rsn;
    }

    public boolean matchesRsn(String name)
    {
        String normalized = normalize(name);
        return !normalized.isEmpty() && eligibleNames.contains(normalized);
    }

    public List<Player> getPlayers()
    {
        return players;
    }
}
