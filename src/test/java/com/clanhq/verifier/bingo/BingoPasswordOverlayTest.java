package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoCharacterCheckStatus;
import com.clanhq.verifier.bingo.model.BingoManifest;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;

import static org.junit.Assert.*;

public final class BingoPasswordOverlayTest
{
    private static final Instant START = Instant.parse("2026-12-05T00:00:00Z");
    private static final ZoneId PLAYER_ZONE = ZoneOffset.ofHours(-5);
    private final AtomicReference<String> playerName = new AtomicReference<>("Player");

    @Test
    public void timestampAdvancesAcrossUtcMidnightAsScheduledEventStarts()
    {
        AtomicReference<Instant> now = new AtomicReference<>(START.minusSeconds(1));
        BingoManifest manifest = new BingoManifest("winter", "Winter Bingo",
            START, START.plusSeconds(3600), List.of());
        BingoPasswordOverlay overlay = overlay(manifest, "winter-code", clockAt(now, PLAYER_ZONE));
        BufferedImage before = render(overlay);
        now.set(START);
        BufferedImage started = render(overlay);
        assertEquals(before.getHeight() - 21, started.getHeight());
        assertArrayEquals(pixels(started), pixels(render(overlay(manifest, "winter-code",
            Clock.fixed(START, ZoneOffset.UTC)))));
        now.set(START.plusSeconds(2));
        BufferedImage advanced = render(overlay);
        int aboveClock = (started.getHeight() - 33) * started.getWidth();
        assertArrayEquals(Arrays.copyOf(pixels(started), aboveClock), Arrays.copyOf(pixels(advanced), aboveClock));
        assertFalse(Arrays.equals(pixels(started), pixels(advanced)));
    }

    @Test
    public void manualEventShowsItsNameAndCurrentPlayerWithoutTrackingOrPassword()
    {
        BingoManifest event = BingoManifest.fromJson(BingoPanelTest.MANUAL_EVENT);
        BingoPasswordOverlay overlay = overlay(event, "", Clock.fixed(START, PLAYER_ZONE));
        assertTrue(overlay.isMovable());
        assertTrue(overlay.isResizable());
        BufferedImage first = render(overlay);
        assertEquals(264, first.getWidth());
        assertEquals(133, first.getHeight());
        assertTrue(containsColor(first, 0xF2D29B));
        playerName.set("Second Iron");
        assertFalse(Arrays.equals(pixels(first), pixels(render(overlay))));
    }

    @Test
    public void configuredColorsAndLongCodesSurviveNarrowResizes()
    {
        BingoManifest event = new BingoManifest("winter", "Winter Bingo", START, START.plusSeconds(3600),
            List.of(), BingoCharacterCheckStatus.empty(), "ClanHQ", null, true,
            "A very long team name that needs multiple lines", "event-password", "organizer-code");
        BingoPasswordOverlay panel = overlay(event, "local", Clock.fixed(START, PLAYER_ZONE));
        panel.setPreferredSize(new Dimension(236, 80));
        BufferedImage small = render(panel);
        assertEquals(236, small.getWidth());
        assertTrue(containsColor(small, Color.RED.getRGB()));
        assertTrue(containsColor(small, Color.CYAN.getRGB()));
        assertTrue(containsColor(small, 0xC3D6CD));
        panel.setPreferredSize(new Dimension(510, 80));
        BufferedImage wide = render(panel);
        assertTrue(wide.getHeight() < small.getHeight());
        assertTrue(containsColor(wide, Color.RED.getRGB()));
        assertTrue(containsColor(wide, Color.CYAN.getRGB()));
    }

    @Test
    public void standaloneChallengeScreenshotsFollowTheLoggedInCharacter()
    {
        BingoPasswordOverlay overlay = overlay(null, "  solo-code  ", Clock.fixed(START, PLAYER_ZONE));
        BufferedImage first = render(overlay);
        playerName.set(null);
        BufferedImage noPlayer = render(overlay);
        assertEquals(first.getHeight() - 21, noPlayer.getHeight());
        assertTrue(containsColor(noPlayer, Color.CYAN.getRGB()));
        playerName.set("Second Iron");
        assertFalse(Arrays.equals(pixels(first), pixels(render(overlay))));
    }

    @Test
    public void backgroundOpacityChangesWithinTheSameSecondAndPreservesForeground()
    {
        AtomicInteger opacity = new AtomicInteger(100);
        BingoPasswordOverlay panel = new BingoPasswordOverlay(() -> null, playerName::get,
            () -> "local", () -> Color.RED, () -> Color.CYAN, opacity::get, Clock.fixed(START, PLAYER_ZONE));
        BufferedImage opaque = render(panel);
        assertEquals(255, opaque.getRGB(10, 55) >>> 24);
        opacity.set(50);
        BufferedImage half = render(panel);
        assertEquals(128, half.getRGB(10, 55) >>> 24);
        assertEquals(128, half.getRGB(102, 44) >>> 24);
        opacity.set(0);
        BufferedImage clear = render(panel);
        assertEquals(0, clear.getRGB(10, 55) >>> 24);
        assertEquals(0, clear.getRGB(102, 44) >>> 24);
        assertTrue(containsColor(clear, 0xF2D29B));
        assertTrue(containsColor(clear, Color.CYAN.getRGB()));
        assertTrue(containsColor(clear, 0xC3D6CD));
        opacity.set(-5);
        assertArrayEquals(pixels(clear), pixels(render(panel)));
        opacity.set(150);
        assertArrayEquals(pixels(opaque), pixels(render(panel)));
    }

    @Test
    public void missingEventAndBlankChallengeLeaveOverlayHidden()
    {
        assertNull(render(overlay(null, "  ", Clock.fixed(START, PLAYER_ZONE))));
    }

    private BingoPasswordOverlay overlay(BingoManifest manifest, String challenge, Clock clock)
    {
        return new BingoPasswordOverlay(() -> manifest, playerName::get,
            () -> challenge, () -> Color.RED, () -> Color.CYAN, () -> 100, clock);
    }

    private static BufferedImage render(BingoPasswordOverlay overlay)
    {
        BufferedImage frame = new BufferedImage(640, 480, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = frame.createGraphics();
        Dimension size = overlay.render(graphics);
        graphics.dispose();
        return size == null ? null : frame.getSubimage(0, 0, size.width, size.height);
    }

    private static int[] pixels(BufferedImage image)
    {
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static boolean containsColor(BufferedImage image, int rgb)
    {
        return Arrays.stream(pixels(image)).anyMatch(pixel -> pixel == (rgb | 0xFF000000));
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
