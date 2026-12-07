package com.clanhq.verifier.bingo.model;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public final class BingoActivity
{
    public static final class Entry
    {
        public final String item;
        public final String player;
        public final String team;
        public final int quantity;
        public final int ordinal;
        public final boolean board;
        public final Instant occurredAt;

        private Entry(JsonObject row, boolean board)
        {
            this.board = board;
            item = row.get("item_name").getAsString();
            player = optionalText(row, "player_name");
            team = optionalText(row, "team_name");
            quantity = count(row, "quantity");
            ordinal = count(row, "ordinal");
            occurredAt = Instant.parse(row.get("occurred_at").getAsString());
        }
    }

    public final List<Entry> entries;
    public final boolean boardUnavailable;

    private BingoActivity(List<Entry> entries, boolean boardUnavailable)
    {
        this.entries = List.copyOf(entries);
        this.boardUnavailable = boardUnavailable;
    }

    public static BingoActivity fromJson(String json, String expectedEventId)
    {
        JsonObject root = new JsonParser().parse(json).getAsJsonObject();
        if (!expectedEventId.equals(optionalText(root, "event_id")))
        {
            throw new IllegalArgumentException("Activity belongs to a different bingo.");
        }
        List<Entry> entries = new ArrayList<>();
        for (JsonElement element : root.getAsJsonArray("recent_activity"))
        {
            JsonObject row = element.getAsJsonObject();
            String kind = optionalText(row, "kind");
            if ("drop".equals(kind) || "board".equals(kind))
            {
                entries.add(new Entry(row, "board".equals(kind)));
            }
        }
        return new BingoActivity(entries,
            root.has("board_available") && !root.get("board_available").getAsBoolean());
    }

    private static String optionalText(JsonObject row, String key)
    {
        JsonElement field = row.get(key);
        return field == null || field.isJsonNull() ? null : field.getAsString();
    }

    private static int count(JsonObject row, String key)
    {
        JsonElement field = row.get(key);
        return field == null || field.isJsonNull() ? 0 : field.getAsInt();
    }
}
