package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.BingoPlaytime;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public final class BingoManifestTest
{
    private static final String BASE_JSON = "{"
        + "\"schema_version\":1,"
        + "\"event_id\":\"evt-1\","
        + "\"name\":\"Winter Bingo\","
        + "\"starts_at\":\"2026-01-01T00:00:00Z\","
        + "\"ends_at\":\"2026-01-08T00:00:00Z\","
        + "\"items\":[{\"item_id\":1,\"name\":\"Item\","
        + "\"minimum_quantity\":1,\"points\":1}]";

    private static final String PLAYTIME = BASE_JSON
        + ",\"activity_event_id\":\"20\",\"playtime\":{\"event_id\":\"20\","
        + "\"rsn\":\"Mr Dimples\",\"players\":[]}}";

    @Test
    public void playtimeUsesOnlyTheEligibleNamesInTheManifest()
    {
        BingoPlaytime primary = BingoManifest.fromJson(PLAYTIME).getPlaytime();
        assertEquals("20", primary.getEventId());
        assertEquals("Mr Dimples", primary.getRsn());
        assertTrue(primary.getPlayers().isEmpty());
        assertTrue(primary.matchesRsn(" MR_dImPles "));
        assertFalse(primary.matchesRsn("Other Account"));
        BingoPlaytime linked = BingoManifest.fromJson(PLAYTIME.replace("\"players\"",
            "\"rsns\":[\"Other Account\",null,\"\"],\"players\"")).getPlaytime();
        assertTrue(linked.matchesRsn("Mr\u00a0Dimples"));
        assertTrue(linked.matchesRsn("other_  ACCOUNT"));
        assertFalse(linked.matchesRsn("OtherAccount"));
        assertFalse(linked.matchesRsn("__"));
        assertFalse(linked.matchesRsn(null));
    }

    @Test
    public void invalidPlaytimeNeverDisablesBingoTracking()
    {
        assertNull(BingoManifest.fromJson(BASE_JSON + "}").getPlaytime());
        assertNull(BingoManifest.fromJson(PLAYTIME.replace("\"20\",\"playtime\"", "\"21\",\"playtime\""))
            .getPlaytime());
        assertNull(BingoManifest.fromJson(PLAYTIME.replace("Mr Dimples", " ")).getPlaytime());
        assertNull(BingoManifest.fromJson(PLAYTIME.replace("[]", "null")).getPlaytime());
        BingoManifest badRows = BingoManifest.fromJson(PLAYTIME.replace("[]",
            "[null,{}, {\"rsn\":\"Test\",\"active_seconds\":-1,\"idle_seconds\":5,"
            + "\"total_seconds\":4},{\"rsn\":\"Test\",\"active_seconds\":999999999999,"
            + "\"idle_seconds\":5,\"total_seconds\":4}]"));
        assertTrue(badRows.getPlaytime().getPlayers().isEmpty());
        assertTrue(badRows.isTrackingEnabled());
    }

    @Test
    public void disabledTrackingCannotSupplyEligibleLoot()
    {
        BingoManifest full = BingoManifest.fromJson(BASE_JSON + "}");
        assertTrue(full.isTrackingEnabled());
        assertTrue(full.findItem(1).isPresent());
        BingoManifest manual = BingoManifest.fromJson(BASE_JSON + ",\"tracking_enabled\":false}");
        assertFalse(manual.isTrackingEnabled());
        assertFalse(manual.findItem(1).isPresent());
    }

    @Test
    public void emptyCatalogRequiresAnExplicitReadOnlyBoard()
    {
        String manual = BingoPanelTest.MANUAL_EVENT;
        assertEquals("https://example.com/events/20", BingoManifest.fromJson(manual).getSiteUrl());
        assertThrows(IllegalArgumentException.class, () -> BingoManifest.fromJson(
            manual.replace(",\"tracking_enabled\":false", "")));
        assertThrows(IllegalArgumentException.class, () -> BingoManifest.fromJson(
            manual.replace("false", "true")));
    }

    @Test
    public void parsesEventAndChallengePasswordsWhenPresent()
    {
        BingoManifest manifest = BingoManifest.fromJson(BASE_JSON
            + ",\"event_password\":\"clan-event\","
            + "\"challenge_password\":\"clan-challenge\"}");

        assertEquals("clan-event", manifest.getEventPassword());
        assertEquals("clan-challenge", manifest.getChallengePassword());
    }

    @Test
    public void passwordsAreNullWhenAbsentFromManifest()
    {
        BingoManifest manifest = BingoManifest.fromJson(BASE_JSON + "}");

        assertNull(manifest.getEventPassword());
        assertNull(manifest.getChallengePassword());
    }

    @Test
    public void blankPasswordsAreTreatedAsAbsent()
    {
        BingoManifest manifest = BingoManifest.fromJson(BASE_JSON
            + ",\"event_password\":\"   \","
            + "\"challenge_password\":\"\"}");

        assertNull(manifest.getEventPassword());
        assertNull(manifest.getChallengePassword());
    }

    @Test
    public void nullJsonPasswordsAreTreatedAsAbsent()
    {
        BingoManifest manifest = BingoManifest.fromJson(BASE_JSON
            + ",\"event_password\":null,"
            + "\"challenge_password\":null}");

        assertNull(manifest.getEventPassword());
        assertNull(manifest.getChallengePassword());
    }

    @Test
    public void passwordsAreTrimmed()
    {
        BingoManifest manifest = BingoManifest.fromJson(BASE_JSON
            + ",\"event_password\":\"  clan-event  \"}");

        assertEquals("clan-event", manifest.getEventPassword());
    }
}
