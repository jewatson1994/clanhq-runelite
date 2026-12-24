package com.clanhq.verifier.bingo.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

public final class BingoManifest
{
    private final String eventId;
    private final String activityEventId;
    private final BingoPlaytime playtime;
    private final BingoGearRules gearRules;
    private final boolean solo;
    private final String soloRsn;
    private final String name;
    private final Instant startsAt;
    private final Instant endsAt;
    private final List<BingoItem> items;
    private final Map<Integer, BingoItem> itemsById;
    private final BingoCharacterCheckStatus characterCheck;
    private final String serverName;
    private final String siteUrl;
    private final Boolean joined;
    private final String teamName;
    private final String eventPassword;
    private final String challengePassword;

    public BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items)
    {
        this(eventId, name, startsAt, endsAt, items,
            BingoCharacterCheckStatus.empty(), "ClanHQ", null, false, null);
    }

    public BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items,
        BingoCharacterCheckStatus characterCheck)
    {
        this(eventId, name, startsAt, endsAt, items, characterCheck, "ClanHQ");
    }

    public BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items,
        BingoCharacterCheckStatus characterCheck, String serverName)
    {
        this(eventId, name, startsAt, endsAt, items, characterCheck,
            serverName, null, false, null);
    }

    public BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items,
        BingoCharacterCheckStatus characterCheck, String serverName,
        boolean joined, String teamName)
    {
        this(eventId, name, startsAt, endsAt, items, characterCheck,
            serverName, null, joined, teamName);
    }

    public BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items,
        BingoCharacterCheckStatus characterCheck, String serverName,
        String siteUrl,
        boolean joined, String teamName)
    {
        this(eventId, name, startsAt, endsAt, items, characterCheck,
            serverName, siteUrl, joined, teamName, null, null);
    }

    public BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items,
        BingoCharacterCheckStatus characterCheck, String serverName,
        String siteUrl,
        boolean joined, String teamName,
        String eventPassword, String challengePassword)
    {
        this(eventId, name, startsAt, endsAt, items, characterCheck, serverName,
            siteUrl, Boolean.valueOf(joined), teamName, eventPassword, challengePassword,
            null, null, null, null, false);
    }

    private BingoManifest(String eventId, String name, Instant startsAt,
        Instant endsAt, List<BingoItem> items,
        BingoCharacterCheckStatus characterCheck, String serverName, String siteUrl,
        Boolean joined, String teamName,
        String eventPassword, String challengePassword, String activityEventId,
        BingoPlaytime playtime, BingoGearRules gearRules, String soloRsn, boolean solo)
    {
        this.eventId = eventId;
        this.activityEventId = activityEventId;
        this.playtime = playtime;
        this.gearRules = gearRules;
        this.solo = solo;
        this.soloRsn = soloRsn;
        this.name = name;
        this.startsAt = startsAt;
        this.endsAt = endsAt;
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.characterCheck = characterCheck;
        this.serverName = serverName == null || serverName.trim().isEmpty()
            ? "ClanHQ" : serverName.trim();
        this.siteUrl = siteUrl == null || siteUrl.trim().isEmpty()
            ? null : siteUrl.trim();
        this.joined = joined;
        this.teamName = teamName == null || teamName.trim().isEmpty()
            ? null : teamName.trim();
        this.eventPassword = eventPassword == null || eventPassword.trim().isEmpty()
            ? null : eventPassword.trim();
        this.challengePassword = challengePassword == null
            || challengePassword.trim().isEmpty()
            ? null : challengePassword.trim();
        Map<Integer, BingoItem> indexed = new LinkedHashMap<>();
        for (BingoItem item : items)
        {
            indexed.put(item.getItemId(), item);
        }
        this.itemsById = Collections.unmodifiableMap(indexed);
    }

    public static BingoManifest fromJson(String json)
    {
        JsonObject root = new JsonParser().parse(json).getAsJsonObject();
        if (integer(root, "schema_version") != 1)
        {
            throw new IllegalArgumentException("Unsupported Bingo manifest");
        }
        JsonArray rawItems = root.getAsJsonArray("items");
        JsonElement tracking = root.get("tracking_enabled");
        if (tracking != null && (!tracking.isJsonPrimitive()
            || !tracking.getAsJsonPrimitive().isBoolean()))
        {
            throw new IllegalArgumentException("Invalid Bingo tracking setting");
        }
        boolean trackingEnabled = tracking == null || tracking.getAsBoolean();
        if (rawItems == null || (trackingEnabled && rawItems.size() == 0))
        {
            throw new IllegalArgumentException("Bingo board has no items");
        }
        List<BingoItem> items = new ArrayList<>();
        if (trackingEnabled)
        {
            for (JsonElement element : rawItems)
            {
                JsonObject item = element.getAsJsonObject();
                items.add(new BingoItem(
                    integer(item, "item_id"),
                    text(item, "name"),
                    integer(item, "minimum_quantity"),
                    integer(item, "points"),
                    optionalNullableText(item, "raid")));
            }
        }
        BingoCharacterCheckStatus characterCheck =
            BingoCharacterCheckStatus.empty();
        if (root.has("character_check")
            && root.get("character_check").isJsonObject())
        {
            JsonObject check = root.getAsJsonObject("character_check");
            characterCheck = new BingoCharacterCheckStatus(
                optionalText(check, "status", "NOT_SUBMITTED"),
                optionalText(check, "next_phase", "BASELINE"),
                optionalInteger(check, "checkpoint_count", 0),
                optionalNullableText(check, "baseline_captured_at"),
                optionalNullableText(check, "final_captured_at"));
        }
        Boolean joined = null;
        String teamName = null;
        if (root.has("participation")
            && root.get("participation").isJsonObject())
        {
            JsonObject participation = root.getAsJsonObject("participation");
            JsonElement membership = participation.get("joined");
            if (membership != null && membership.isJsonPrimitive()
                && membership.getAsJsonPrimitive().isBoolean())
            {
                joined = membership.getAsBoolean();
            }
            teamName = optionalNullableText(participation, "team");
        }
        String activityEventId = optionalNullableText(root, "activity_event_id");
        BingoGearRules gear = BingoGearRules.fromJson(root.get("solo_gear"));
        return new BingoManifest(
            text(root, "event_id"),
            text(root, "name"),
            Instant.parse(text(root, "starts_at")),
            Instant.parse(text(root, "ends_at")),
            items,
            characterCheck,
            root.has("server_name") ? root.get("server_name").getAsString()
                : "ClanHQ",
            optionalNullableText(root, "site_url"),
            joined,
            teamName,
            optionalNullableText(root, "event_password"),
            optionalNullableText(root, "challenge_password"),
            activityEventId,
            BingoPlaytime.fromJson(root.get("playtime"), activityEventId),
            gear, soloCharacter(root, trackingEnabled, gear),
            gear != null || (root.has("bingo_mode") && !"standard".equals(root.get("bingo_mode").getAsString())));
    }

    private static String soloCharacter(JsonObject root, boolean tracking, BingoGearRules gear)
    {
        JsonElement mode = root.get("bingo_mode");
        JsonElement name = root.get("solo_rsn");
        if (mode == null && name == null)
        {
            // Legacy boards may have gear rules without Drip Bank.
            return gear == null ? null : gear.registeredName();
        }
        if (mode != null && mode.isJsonPrimitive() && mode.getAsJsonPrimitive().isString())
        {
            switch (mode.getAsString())
            {
                case "standard":
                    if (gear == null && name == null) { return null; }
                    break;
                case "solo":
                    if (gear == null && !tracking && name == null) { return null; }
                    if (gear == null) { return BingoGearRules.registeredName(name); }
                    break;
                case "progression":
                    if (name == null && !tracking && gear == null) { return null; }
                    if (name == null && gear != null && gear.bank() != null) { return gear.registeredName(); }
                    break;
                default: break;
            }
        }
        throw new IllegalArgumentException("Invalid Bingo mode or conflicting solo settings");
    }

    private static String text(JsonObject value, String key)
    {
        if (!value.has(key) || !value.get(key).isJsonPrimitive())
        {
            throw new IllegalArgumentException("Missing Bingo " + key);
        }
        String result = value.get(key).getAsString().trim();
        if (result.isEmpty())
        {
            throw new IllegalArgumentException("Missing Bingo " + key);
        }
        return result;
    }

    private static int integer(JsonObject value, String key)
    {
        if (!value.has(key) || !value.get(key).isJsonPrimitive())
        {
            throw new IllegalArgumentException("Missing Bingo " + key);
        }
        return value.get(key).getAsInt();
    }

    private static String optionalText(JsonObject value, String key,
        String fallback)
    {
        String result = optionalNullableText(value, key);
        return result == null ? fallback : result;
    }

    private static String optionalNullableText(JsonObject value, String key)
    {
        if (!value.has(key) || value.get(key).isJsonNull()
            || !value.get(key).isJsonPrimitive())
        {
            return null;
        }
        String result = value.get(key).getAsString().trim();
        return result.isEmpty() ? null : result;
    }

    private static int optionalInteger(JsonObject value, String key,
        int fallback)
    {
        return value.has(key) && value.get(key).isJsonPrimitive()
            ? value.get(key).getAsInt() : fallback;
    }

    public String getEventId()
    {
        return eventId;
    }

    public String getActivityEventId()
    {
        return activityEventId;
    }

    public BingoPlaytime getPlaytime()
    {
        return playtime;
    }

    public BingoGearRules getGearRules()
    {
        return gearRules;
    }

    public boolean isSolo() { return solo; }

    public boolean matchesSoloRsn(String rsn)
    {
        return soloRsn != null && rsn != null && soloRsn.equals(BingoGearRules.normalize(rsn));
    }

    /** Routine refreshes and gear unlocks keep the current progress session. */
    public boolean sameTrackingSession(BingoManifest other)
    {
        return other != null && isTrackingEnabled() && other.isTrackingEnabled()
            && eventId.equals(other.eventId) && isJoined() == other.isJoined()
            && Objects.equals(soloRsn, other.soloRsn)
            && (gearRules == null) == (other.gearRules == null)
            && (gearRules == null || (gearRules.bank() == null) == (other.gearRules.bank() == null));
    }

    public String getName()
    {
        return name;
    }

    public Instant getStartsAt()
    {
        return startsAt;
    }

    public Instant getEndsAt()
    {
        return endsAt;
    }

    public List<BingoItem> getItems()
    {
        return items;
    }

    public BingoCharacterCheckStatus getCharacterCheck()
    {
        return characterCheck;
    }

    public String getServerName()
    {
        return serverName;
    }

    public String getSiteUrl()
    {
        return siteUrl;
    }

    public boolean isJoined()
    {
        return Boolean.TRUE.equals(joined);
    }

    public boolean hasParticipation()
    {
        return joined != null;
    }

    public boolean isTrackingEnabled()
    {
        return !items.isEmpty();
    }

    public String getTeamName()
    {
        return teamName;
    }

    /**
     * Clan-wide Bingo event password set by the event organizer, if any.
     * When present, this overrides each player's local overlay config
     * value; see {@link com.clanhq.verifier.bingo.BingoPasswordResolver}.
     */
    public String getEventPassword()
    {
        return eventPassword;
    }

    /**
     * Clan-wide Bingo challenge password set by the event organizer, if
     * any. Same override semantics as {@link #getEventPassword()}.
     */
    public String getChallengePassword()
    {
        return challengePassword;
    }

    public Optional<BingoItem> findItem(int itemId)
    {
        return Optional.ofNullable(itemsById.get(itemId));
    }
}
