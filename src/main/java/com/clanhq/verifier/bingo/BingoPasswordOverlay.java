package com.clanhq.verifier.bingo;

import com.clanhq.verifier.ClanHQVerifierConfig;
import com.clanhq.verifier.bingo.model.BingoManifest;
import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Polygon;
import java.awt.image.BufferedImage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.runelite.api.MenuAction;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayMenuEntry;
import net.runelite.client.ui.overlay.OverlayPosition;

import static com.clanhq.verifier.bingo.BingoStyle.*;

/**
 * Shows the active/scheduled ClanHQ Bingo event in the game overlay:
 * the event name, a countdown when it hasn't started yet, the player's own
 * RSN and ClanHQ team (both automatic - never typed in), and the event's
 * passwords. A live UTC timestamp is visible in manual screenshots.
 * The Event Password is always whatever the active manifest
 * carries; the Challenge Password falls back to a local config value when
 * the clan hasn't set one centrally - see {@link BingoPasswordResolver}.
 * Compact mode keeps just the event name and UTC clock during gameplay.
 */
public final class BingoPasswordOverlay extends Overlay
{
    private static final int DEFAULT_WIDTH = 264;
    private static final Font HEADING = TITLE.deriveFont(17f);
    private static final Font PLAYER = BOLD.deriveFont(18f);
    private static final Font STAMP = MONO.deriveFont(14f);
    private static final Font COMPACT_TITLE = TITLE.deriveFont(12f);
    private static final Font COMPACT_STAMP = MONO.deriveFont(Font.BOLD, 12f);
    private static final DateTimeFormatter CLOCK_FORMAT =
        DateTimeFormatter.ofPattern("HH:mm:ss 'UTC'", Locale.ROOT).withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter TIMESTAMP_FORMAT =
        DateTimeFormatter.ofPattern("uuuu-MM-dd  HH:mm:ss 'UTC'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);

    private final Clock clock;
    private final Supplier<BingoManifest> manifestSupplier;
    private final Supplier<String> rsnSupplier;
    private final ClanHQVerifierConfig config;
    private final Consumer<Boolean> setCompact;

    private OverlayMenuEntry layoutAction;
    private List<?> lastFrame;
    private BufferedImage card;

    public BingoPasswordOverlay(
        Supplier<BingoManifest> manifestSupplier,
        Supplier<String> rsnSupplier,
        ClanHQVerifierConfig config,
        Consumer<Boolean> setCompact)
    {
        this(manifestSupplier, rsnSupplier, config, setCompact, Clock.systemUTC());
    }

    BingoPasswordOverlay(
        Supplier<BingoManifest> manifestSupplier,
        Supplier<String> rsnSupplier,
        ClanHQVerifierConfig config,
        Consumer<Boolean> setCompact,
        Clock clock)
    {
        this.clock = clock;
        this.manifestSupplier = manifestSupplier;
        this.rsnSupplier = rsnSupplier;
        this.config = config;
        this.setCompact = setCompact;
        setPosition(OverlayPosition.TOP_LEFT);
        setMovable(true);
        setResizable(true);
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        BingoManifest event = manifestSupplier.get();
        String challenge = BingoPasswordResolver.resolve(config.bingoChallengePassword(),
            event == null ? null : event.getChallengePassword());
        if (event == null && challenge.isEmpty())
        {
            lastFrame = null;
            card = null;
            return null;
        }

        Instant now = clock.instant();
        String name = rsnSupplier.get();
        String rsn = name == null ? "" : name.trim();
        Dimension size = getPreferredSize();
        boolean compact = config.bingoOverlayCompact();
        int width = size == null || size.width <= 0 ? DEFAULT_WIDTH
            : Math.max(compact ? 144 : 236, Math.min(600, size.width));
        Color eventColor = config.bingoEventPasswordColor();
        Color challengeColor = config.bingoChallengePasswordColor();
        int opacity = Math.max(0, Math.min(100, config.bingoOverlayOpacity()));
        // Only repaint once a second unless the player, event or settings change.
        List<?> key = java.util.Arrays.asList(now.getEpochSecond(), event, rsn, challenge,
            eventColor, challengeColor, width, opacity, compact);
        if (!key.equals(lastFrame))
        {
            updateMenu(compact);
            String title = event == null ? "Bingo challenge" : event.getName();
            card = compact ? drawCompact(width, title, CLOCK_FORMAT.format(now), opacity)
                : draw(width, title, event, now, rsn, eventColor, challenge, challengeColor, opacity);
            lastFrame = key;
        }
        graphics.drawImage(card, 0, 0, null);
        return new Dimension(card.getWidth(), card.getHeight());
    }

    private void updateMenu(boolean compact)
    {
        String option = compact ? "Expand" : "Collapse";
        if (layoutAction != null)
        {
            if (option.equals(layoutAction.getOption()))
            {
                return;
            }
            getMenuEntries().remove(layoutAction);
        }
        layoutAction = addMenuEntry(MenuAction.RUNELITE_OVERLAY, option, "ClanHQ Bingo",
            entry -> setCompact.accept(!compact));
    }

    private static BufferedImage drawCompact(int width, String title, String time, int opacity)
    {
        int height = 38;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        configure(g);
        frame(g, width, height, 0, opacity);
        crest(g, 12, 8, 22);
        int timeX = width - 14 - g.getFontMetrics(COMPACT_STAMP).stringWidth(time);
        String name = fitTitle(g.getFontMetrics(COMPACT_TITLE), title, timeX - 37 - 7);
        Color shadow = textShadow(opacity);
        label(g, COMPACT_TITLE, name, 37, 23, new Color(0xF2D29B), shadow);
        label(g, COMPACT_STAMP, time, timeX, 23, new Color(0xC3D6CD), shadow);
        g.dispose();
        return image;
    }

    private static String fitTitle(FontMetrics metrics, String title, int available)
    {
        if (metrics.stringWidth(title) <= available)
        {
            return title;
        }
        // At the narrowest sizes, leave room for the clock instead of showing a few letters.
        if (available < metrics.stringWidth("Bingo…"))
        {
            return metrics.stringWidth("Bingo") <= available ? "Bingo" : "";
        }
        int end = 0;
        while (end < title.length())
        {
            int next = title.offsetByCodePoints(end, 1);
            if (metrics.stringWidth(title.substring(0, next) + "…") > available)
            {
                break;
            }
            end = next;
        }
        return title.substring(0, end).stripTrailing() + "…";
    }

    private static BufferedImage draw(int width, String title, BingoManifest event, Instant now,
        String rsn, Color eventColor, String challenge, Color challengeColor, int opacity)
    {
        String countdown = event != null && now.isBefore(event.getStartsAt())
            ? "Starts in " + BingoCountdownFormatter.format(Duration.between(now, event.getStartsAt())) : "";
        String team = "";
        if (event != null)
        {
            team = event.getTeamName() != null ? event.getTeamName()
                : (event.hasParticipation() ? "No team yet" : "Unknown");
        }
        String password = event == null || event.getEventPassword() == null ? "" : event.getEventPassword();
        String timestamp = TIMESTAMP_FORMAT.format(now);
        // Measure using the same font context as the off-screen card (independent of client scaling).
        Graphics2D measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        configure(measure);
        List<String> heading = wrap(measure, HEADING, title, width - 62);
        List<String> teams = wrap(measure, MEDIUM, team, width - 54);
        List<String> codes = wrap(measure, CODE, password, width - 54);
        List<String> challenges = wrap(measure, CODE, challenge, width - 54);
        int keyX = Math.max(width / 2 + 15, 17 + measure.getFontMetrics(PLAYER).stringWidth(rsn) + 21);
        boolean inline = !rsn.isEmpty() && codes.size() == 1
            && keyX + 13 + measure.getFontMetrics(CODE).stringWidth(password) <= width - 12;
        Font stamp = measure.getFontMetrics(STAMP).stringWidth(timestamp) > width - 50
            ? MONO.deriveFont(12f) : STAMP;
        measure.dispose();

        int divider = 44 + Math.max(0, heading.size() - 1) * 22;
        int height = divider + 47 + (countdown.isEmpty() ? 0 : 21) + (rsn.isEmpty() ? 0 : 21)
            + (teams.size() + challenges.size() + (inline ? 0 : codes.size())) * 21;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        configure(g);
        frame(g, width, height, divider, opacity);
        Color shadow = textShadow(opacity);
        crest(g, 13, 10, 28);
        int y = 30;
        for (String line : heading)
        {
            label(g, HEADING, line, 48, y, new Color(0xF2D29B), shadow);
            y += 22;
        }
        y = divider + 25;
        if (!countdown.isEmpty())
        {
            label(g, BOLD, countdown, 17, y, new Color(0xFFB347), shadow);
            y += 21;
        }
        if (!rsn.isEmpty())
        {
            label(g, PLAYER, rsn, 17, y, new Color(0xFFF7E5), shadow);
            if (inline)
            {
                drawCode(g, keyX, y, password, eventColor, shadow);
            }
            y += 21;
        }
        if (!teams.isEmpty())
        {
            g.setColor(new Color(0x98D1A6));
            g.fillPolygon(new int[]{18, 29, 29, 24, 18},
                new int[]{y - 12, y - 12, y + 2, y - 1, y + 2}, 5);
            for (String line : teams)
            {
                label(g, MEDIUM, line, 38, y, new Color(0xCCE6CE), shadow);
                y += 21;
            }
        }
        if (!inline)
        {
            for (String code : codes)
            {
                drawCode(g, 24, y, code, eventColor, shadow);
                y += 21;
            }
        }
        for (String code : challenges)
        {
            drawCode(g, 24, y, code, challengeColor, shadow);
            y += 21;
        }
        BingoStyle.clock(g, 23, y - 2, 0x93B4A6);
        label(g, stamp, timestamp, 38, y + 3, new Color(0xC3D6CD), shadow);
        g.dispose();
        return image;
    }

    private static Color textShadow(int opacity)
    {
        return new Color(0, 0, 0, Math.min(220, (100 - opacity) * 4));
    }

    private static void label(Graphics2D g, Font font, String value, int x, int y, Color color, Color shadow)
    {
        g.setFont(font);
        if (shadow.getAlpha() > 0)
        {
            g.setColor(shadow);
            g.drawString(value, x + 1, y + 1);
        }
        g.setColor(color);
        g.drawString(value, x, y);
    }

    private static void drawCode(Graphics2D g, int x, int y, String code, Color color, Color shadow)
    {
        Graphics2D key = (Graphics2D) g.create();
        key.translate(x, y - 6);
        key.rotate(-Math.PI / 4);
        key.setColor(new Color(0xEAC378));
        key.setStroke(new BasicStroke(2));
        key.drawOval(-8, -3, 6, 6);
        key.drawLine(-2, 0, 7, 0);
        key.drawLine(7, 0, 7, 3);
        key.drawLine(3, 0, 3, 2);
        key.dispose();
        label(g, CODE, code, x + 13, y - 1, color, shadow);
    }

    private static void frame(Graphics2D g, int width, int height, int divider, int opacity)
    {
        Polygon outer = outline(width - 1, height - 1, 8);
        g.setPaint(new GradientPaint(0, 0, new Color(0x254139), width, height, new Color(0x0C1D19)));
        g.fill(outer);
        g.setColor(new Color(0xBDA572));
        g.draw(outer);
        g.setColor(new Color(0x486454));
        g.translate(3, 3);
        g.draw(outline(width - 7, height - 7, 6));
        g.translate(-3, -3);
        for (int x : new int[]{9, width - 10})
        {
            diamond(g, x, 9, 2, 0xD3B97E);
            diamond(g, x, height - 10, 2, 0xD3B97E);
        }
        if (divider > 0)
        {
            g.setColor(new Color(0x617365));
            g.drawLine(15, divider, width - 16, divider);
            diamond(g, width / 2, divider, 3, 0xD0AC68);
        }

        // Fade the completed frame once, including overlapping border strokes.
        if (opacity < 100)
        {
            g.setComposite(AlphaComposite.DstIn.derive(opacity / 100f));
            g.fillRect(0, 0, width, height);
            g.setComposite(AlphaComposite.SrcOver);
        }
    }

    private static Polygon outline(int w, int h, int k)
    {
        return new Polygon(new int[]{0, k, w - k, w, w, w - k, k, 0},
            new int[]{k, 0, 0, k, h - k, h, h, h - k}, 8);
    }
}
