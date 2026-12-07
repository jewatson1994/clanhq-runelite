package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoManifest;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.image.BufferedImage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.runelite.client.ui.overlay.components.LineComponent;
import net.runelite.client.ui.overlay.components.PanelComponent;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

public final class BingoPasswordOverlayTest
{
    private static final Instant START = Instant.parse("2026-12-05T00:00:00Z");
    private static final ZoneId PLAYER_ZONE = ZoneOffset.ofHours(-5);
    private static final int WIDTH = 256;
    private static final int HEIGHT = 240;
    private final PanelComponent expectedPanel = new PanelComponent();
    private final AtomicReference<String> playerName = new AtomicReference<>("Player");

    @Test
    public void timestampAdvancesAcrossUtcMidnightAsScheduledEventStarts()
    {
        AtomicReference<Instant> now = new AtomicReference<>(START.minusSeconds(1));
        BingoManifest manifest = new BingoManifest("winter", "Winter Bingo",
            START, START.plusSeconds(3600), List.of());
        BingoPasswordOverlay overlay = overlay(manifest, "winter-code", clockAt(now, PLAYER_ZONE));

        assertScreenshot(overlay,
            line("Winter Bingo", Color.WHITE), line("Starts in 1s", new Color(0xFFB347)),
            line("RSN: Player", Color.LIGHT_GRAY), line("Team: No team yet", Color.LIGHT_GRAY),
            line("winter-code", Color.WHITE), line("2026-12-04 23:59:59 UTC", Color.LIGHT_GRAY));

        now.set(START.plusSeconds(2));
        assertScreenshot(overlay,
            line("Winter Bingo", Color.WHITE), line("RSN: Player", Color.LIGHT_GRAY),
            line("Team: No team yet", Color.LIGHT_GRAY), line("winter-code", Color.WHITE),
            line("2026-12-05 00:00:02 UTC", Color.LIGHT_GRAY));
    }

    @Test
    public void manualEventShowsItsNameAndCurrentPlayerWithoutTrackingOrPassword()
    {
        BingoManifest event = BingoManifest.fromJson(BingoPanelTest.MANUAL_EVENT);
        BingoPasswordOverlay overlay = overlay(event, "", Clock.fixed(START, PLAYER_ZONE));
        assertScreenshot(overlay, line("Climbing the Ladder", Color.WHITE),
            line("RSN: Player", Color.LIGHT_GRAY), line("Team: Unknown", Color.LIGHT_GRAY),
            line("2026-12-05 00:00:00 UTC", Color.LIGHT_GRAY));
    }

    @Test
    public void standaloneChallengeScreenshotsFollowTheLoggedInCharacter()
    {
        BingoPasswordOverlay overlay = overlay(null, "  solo-code  ", Clock.fixed(START, PLAYER_ZONE));

        assertScreenshot(overlay, line("RSN: Player", Color.LIGHT_GRAY), line("solo-code", Color.WHITE),
            line("2026-12-05 00:00:00 UTC", Color.LIGHT_GRAY));

        playerName.set(null);
        assertScreenshot(overlay, line("solo-code", Color.WHITE),
            line("2026-12-05 00:00:00 UTC", Color.LIGHT_GRAY));

        playerName.set("Second Iron");
        assertScreenshot(overlay, line("RSN: Second Iron", Color.LIGHT_GRAY), line("solo-code", Color.WHITE),
            line("2026-12-05 00:00:00 UTC", Color.LIGHT_GRAY));
    }

    @Test
    public void missingEventAndBlankChallengeLeaveOverlayHidden()
    {
        BingoPasswordOverlay overlay = overlay(null, "  ", Clock.fixed(START, PLAYER_ZONE));

        assertScreenshot(overlay);
    }

    private BingoPasswordOverlay overlay(BingoManifest manifest, String challenge, Clock clock)
    {
        return new BingoPasswordOverlay(() -> manifest, playerName::get,
            () -> challenge, () -> Color.WHITE, () -> Color.WHITE, clock);
    }

    private static LineComponent line(String text, Color color)
    {
        return LineComponent.builder().left(text).leftColor(color).build();
    }

    private void assertScreenshot(BingoPasswordOverlay overlay, LineComponent... lines)
    {
        // RuneLite sizes the panel background using the previous frame's measurements.
        expectedPanel.setGap(new Point(0, 2));
        expectedPanel.getChildren().clear();
        expectedPanel.getChildren().addAll(List.of(lines));
        BufferedImage expected = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        BufferedImage actual = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        Graphics2D expectedGraphics = expected.createGraphics();
        Graphics2D actualGraphics = actual.createGraphics();
        try
        {
            assertEquals(expectedPanel.render(expectedGraphics), overlay.render(actualGraphics));
            assertArrayEquals(expected.getRGB(0, 0, WIDTH, HEIGHT, null, 0, WIDTH),
                actual.getRGB(0, 0, WIDTH, HEIGHT, null, 0, WIDTH));
        }
        finally
        {
            expectedGraphics.dispose();
            actualGraphics.dispose();
        }
    }

    private static Clock clockAt(AtomicReference<Instant> now, ZoneId zone)
    {
        return new Clock()
        {
            @Override
            public ZoneId getZone()
            {
                return zone;
            }

            @Override
            public Clock withZone(ZoneId otherZone)
            {
                return clockAt(now, otherZone);
            }

            @Override
            public Instant instant()
            {
                return now.get();
            }
        };
    }
}
