package com.clanhq.verifier.bingo;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Shared Java2D artwork and typography for the live panel and the drop caption. */
public final class BingoStyle
{
    public static final Font TITLE = loadTitle();
    public static final Font BODY = font("Segoe UI", Font.SANS_SERIF, Font.PLAIN);
    public static final Font MEDIUM = font("Segoe UI Semibold", Font.SANS_SERIF, Font.PLAIN);
    public static final Font BOLD = BODY.deriveFont(Font.BOLD);
    public static final Font MONO = font("Consolas", Font.MONOSPACED, Font.PLAIN);
    public static final Font CODE = MONO.deriveFont(Font.BOLD);

    private BingoStyle()
    {
    }

    private static Font font(String name, String fallback, int style)
    {
        Font requested = new Font(name, style, 15);
        return requested.getFamily().equalsIgnoreCase(Font.DIALOG)
            ? new Font(fallback, style, 15) : requested;
    }

    private static Font loadTitle()
    {
        try (InputStream stream = BingoStyle.class.getResourceAsStream("YoungSerif-Regular.ttf"))
        {
            if (stream != null)
            {
                return Font.createFont(Font.TRUETYPE_FONT, stream);
            }
        }
        catch (IOException | FontFormatException | SecurityException ignored)
        {
            // A missing or blocked custom typeface must never prevent a submission.
        }
        return new Font(Font.SERIF, Font.BOLD, 17);
    }

    public static void configure(Graphics2D g)
    {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
    }

    public static void text(Graphics2D g, Font font, String value, int x, int y, int rgb)
    {
        g.setFont(font);
        g.setColor(new Color(rgb));
        g.drawString(value, x, y);
    }

    /** Wrap even a single long word, without dropping letters from an event code. */
    public static List<String> wrap(Graphics2D g, Font font, String text, int width)
    {
        List<String> lines = new ArrayList<>();
        int start = 0;
        while (start < text.length())
        {
            int end = start;
            int space = -1;
            while (end < text.length())
            {
                int next = text.offsetByCodePoints(end, 1);
                if (end > start && g.getFontMetrics(font).stringWidth(text.substring(start, next)) > width)
                {
                    break;
                }
                if (text.charAt(end) == ' ')
                {
                    space = end;
                }
                end = next;
            }
            if (end < text.length() && space > start && text.charAt(end) != ' ')
            {
                end = space;
            }
            lines.add(text.substring(start, end).strip());
            start = end;
            while (start < text.length() && text.charAt(start) == ' ')
            {
                start++;
            }
        }
        return lines;
    }

    public static void diamond(Graphics2D g, int x, int y, int size, int rgb)
    {
        g.setColor(new Color(rgb));
        g.fillPolygon(new int[]{x - size, x, x + size, x},
            new int[]{y, y - size, y, y + size}, 4);
    }

    public static void crest(Graphics2D source, int x, int y, int size)
    {
        Graphics2D g = (Graphics2D) source.create();
        g.translate(x, y);
        g.scale(size / 64.0, size / 64.0);
        Path2D shield = new Path2D.Double();
        shield.moveTo(32, 2);
        shield.lineTo(58, 12);
        shield.lineTo(58, 34);
        shield.curveTo(58, 47, 32, 62, 32, 62);
        shield.curveTo(32, 62, 6, 47, 6, 34);
        shield.lineTo(6, 12);
        shield.closePath();
        g.setColor(new Color(0x122E27));
        g.fill(shield);
        g.setColor(new Color(0xF8CE85));
        g.setStroke(new BasicStroke(3.2f));
        g.draw(shield);

        Path2D drop = new Path2D.Double();
        drop.moveTo(32, 13);
        drop.curveTo(30, 21, 20, 29, 20, 37);
        drop.curveTo(20, 53, 44, 53, 44, 37);
        drop.curveTo(44, 29, 34, 21, 32, 13);
        g.fill(drop);
        g.dispose();
    }

    public static void clock(Graphics2D source, int x, int y, int rgb)
    {
        Graphics2D g = (Graphics2D) source.create();
        g.setColor(new Color(rgb));
        g.setStroke(new BasicStroke(1.5f));
        g.drawOval(x - 6, y - 6, 12, 12);
        g.drawLine(x, y - 3, x, y);
        g.drawLine(x, y, x + 3, y + 2);
        g.dispose();
    }
}
