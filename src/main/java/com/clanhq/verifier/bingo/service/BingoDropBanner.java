package com.clanhq.verifier.bingo.service;

import com.clanhq.verifier.bingo.model.BingoDrop;
import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.RenderingHints;
import java.awt.font.TextAttribute;
import java.awt.geom.CubicCurve2D;
import java.awt.image.BufferedImage;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.clanhq.verifier.bingo.BingoStyle.*;

/** A separate strip, never painted onto chat, inventory or the game itself. */
final class BingoDropBanner
{
    private static final Font LABEL = BOLD.deriveFont(11f)
        .deriveFont(Map.of(TextAttribute.TRACKING, 0.10f));
    private static final Font ITEM = TITLE.deriveFont(20f);
    private static final Font PLAYER = BOLD.deriveFont(18f);
    private static final Font ID = MONO.deriveFont(13f);
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss 'UTC'", Locale.ROOT);

    private BingoDropBanner()
    {
    }

    static BufferedImage render(int width, BingoDrop drop, String eventName, String teamName, BufferedImage icon)
    {
        // Keep fixed-mode clients legible and avoid a disproportionately tall bar on ultrawide clients.
        double scale = Math.min(1.65, width / 858.0);
        int w = (int) Math.round(width / scale);
        int middle = w / 2 - 8;
        int right = w - 218;
        String quantity = "×" + drop.getQuantity();
        Graphics2D measure = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB).createGraphics();
        configure(measure);
        int badge = Math.max(32, measure.getFontMetrics(CODE).stringWidth(quantity) + 12);
        List<String> item = wrap(measure, ITEM, drop.getItem().getName(), middle - 135 - badge);
        List<String> event = wrap(measure, MEDIUM, eventName, middle - 125);
        List<String> player = wrap(measure, PLAYER, drop.getRsn(), right - middle - 90);
        List<String> team = wrap(measure, BODY, teamName == null ? "" : teamName, right - middle - 90);
        List<String> id = wrap(measure, ID, drop.getEventId(), 174);
        measure.dispose();

        int extra = Math.max(0, Math.max((item.size() - 1) * 25 + (event.size() - 1) * 19,
            Math.max((player.size() - 1) * 22 + (team.size() - 1) * 19, (id.size() - 1) * 17)));
        int h = 106 + extra;
        BufferedImage image = new BufferedImage(width, Math.max(1, (int) Math.round(h * scale)), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        configure(g);
        g.scale((double) width / w, (double) image.getHeight() / h);
        background(g, w, h, middle, right);

        drawSlot(g, icon, 19, (h - 70) / 2);
        int y = 29 + (extra - (item.size() - 1) * 25 - (event.size() - 1) * 19) / 2;
        text(g, LABEL, "CLANHQ   /   BINGO", 106, y, 0x9BD0B0);
        y += 30;
        int badgeX = 115;
        for (String line : item)
        {
            text(g, ITEM, line, 105, y, 0xFFDD9E);
            badgeX = 115 + g.getFontMetrics(ITEM).stringWidth(line);
            y += 25;
        }
        g.setColor(new Color(0x41584A));
        g.fillRoundRect(badgeX, y - 44, badge, 23, 7, 7);
        int pad = (badge - g.getFontMetrics(CODE).stringWidth(quantity)) / 2;
        text(g, CODE, quantity, badgeX + pad, y - 27, 0xF8E1AE);
        lines(g, MEDIUM, event, 106, y - 1, 19, 0xE0E5D5);

        crest(g, middle + 20, h / 2 - 20, 41);
        y = 49 + (extra - (player.size() - 1) * 22 - (team.size() - 1) * 19) / 2;
        lines(g, PLAYER, player, middle + 75, y, 22, 0xFFF8E6);
        lines(g, BODY, team, middle + 75, y + 22 * player.size(), 19, 0xBCDBC4);

        ZonedDateTime occurred = drop.getOccurredAt().atZone(ZoneOffset.UTC);
        y = 40 + (extra - (id.size() - 1) * 17) / 2;
        clock(g, right + 33, y - 6, 0xA3CDB4);
        text(g, CODE.deriveFont(17f), TIME.format(occurred), right + 50, y, 0xFFF5DF);
        text(g, MONO.deriveFont(14f), occurred.toLocalDate().toString(), right + 27, y + 22, 0xC9DECF);
        lines(g, ID, id, right + 27, y + 41, 17, 0x9BBBA9);
        g.dispose();
        return image;
    }

    private static void lines(Graphics2D g, Font font, List<String> lines, int x, int y, int gap, int rgb)
    {
        for (String line : lines)
        {
            text(g, font, line, x, y, rgb);
            y += gap;
        }
    }

    private static void background(Graphics2D g, int w, int h, int middle, int right)
    {
        g.setPaint(new GradientPaint(0, 0, new Color(0x203C33), w, h, new Color(0x0C1B18)));
        g.fillRect(0, 0, w, h);
        g.setColor(new Color(0x19628A6A, true));
        for (int i = 0; i < 19; i++)
        {
            g.draw(new CubicCurve2D.Double(w - 255 + 12 * i, 0, w - 189 + 9 * i, 63,
                w - 255 + 9 * i, 50, w - 166 + 9 * i, h));
        }
        g.setColor(new Color(0xD9B77D));
        g.fillRect(0, 0, w, 2);
        g.setColor(new Color(0x475C4B));
        g.fillRect(0, 4, w, 1);
        g.setColor(new Color(0x45634E));
        g.fillRect(0, h - 2, w, 2);
        for (int x : new int[]{middle, right})
        {
            g.setColor(new Color(0x4B6351));
            g.drawLine(x, 21, x, h - 21);
            diamond(g, x, h / 2, 4, 0xC7AC75);
        }
    }

    private static void drawSlot(Graphics2D g, BufferedImage icon, int x, int y)
    {
        g.setPaint(new RadialGradientPaint(x + 35, y + 35, 48, new float[]{0, 1},
            new Color[]{new Color(0x395349), new Color(0x11231F)}));
        g.fillRoundRect(x, y, 70, 70, 12, 12);
        g.setColor(new Color(0xA88B55));
        g.drawRoundRect(x, y, 69, 69, 12, 12);
        g.setColor(new Color(0x506356));
        g.drawRoundRect(x + 3, y + 3, 63, 63, 9, 9);
        // RuneLite can return the async sprite before its first pixels are available.
        if (hasPixels(icon))
        {
            double factor = Math.min(60.0 / icon.getWidth(), 58.0 / icon.getHeight());
            int width = (int) Math.round(icon.getWidth() * factor);
            int height = (int) Math.round(icon.getHeight() * factor);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(icon, x + 35 - width / 2, y + 35 - height / 2, width, height, null);
        }
        else
        {
            crest(g, x + 14, y + 14, 42);
        }
        diamond(g, x + 15, y + 15, 4, 0xFFDA97);
        diamond(g, x + 51, y + 51, 3, 0xB5F4DA);
    }

    private static boolean hasPixels(BufferedImage icon)
    {
        if (icon == null)
        {
            return false;
        }
        for (int y = 0; y < icon.getHeight(); y++)
        {
            for (int x = 0; x < icon.getWidth(); x++)
            {
                if ((icon.getRGB(x, y) >>> 24) != 0)
                {
                    return true;
                }
            }
        }
        return false;
    }
}
