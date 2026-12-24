package com.clanhq.verifier.bingo;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import net.runelite.client.ui.overlay.Overlay;
import net.runelite.client.ui.overlay.OverlayLayer;
import net.runelite.client.ui.overlay.OverlayPosition;

/** A movable local warning, independent of the screenshot password overlay. */
public final class SoloGearOverlay extends Overlay
{
    private static final int WIDTH = 282;
    private static final int ITEM_X = 88;
    private static final int ROW = 18;
    private static final int MAX_ROWS = 8;
    private static final long PAGE_NANOS = 5_000_000_000L;
    private static final Font TITLE = BingoStyle.BOLD.deriveFont(14f);
    private static final Font BODY = BingoStyle.BODY.deriveFont(13f);
    private static final Font ITEM = BingoStyle.BOLD.deriveFont(13f);
    private static final Font LABEL = BingoStyle.CODE.deriveFont(12f);
    private static final int GOLD = 0xffcc76;
    private static final int WHITE = 0xfff9ee;
    private final Supplier<SoloGearWarning> source;
    private final LongSupplier clock;
    private SoloGearWarning current;
    private List<BufferedImage> pages = List.of();
    private long since;

    private static final class Row
    {
        final String location;
        final String text;

        Row(String location, String text)
        {
            this.location = location;
            this.text = text;
        }
    }

    public SoloGearOverlay(Supplier<SoloGearWarning> source)
    {
        this(source, System::nanoTime);
    }

    SoloGearOverlay(Supplier<SoloGearWarning> source, LongSupplier clock)
    {
        this.source = source;
        this.clock = clock;
        setPosition(OverlayPosition.TOP_CENTER);
        setMovable(true);
        // Keep the bank and other interfaces usable while the player fixes their loadout.
        setLayer(OverlayLayer.UNDER_WIDGETS);
    }

    @Override
    public Dimension render(Graphics2D graphics)
    {
        SoloGearWarning warning = source.get();
        if (warning != current)
        {
            pages = warning == null ? List.of() : layout(warning);
            current = warning;
            since = clock.getAsLong();
        }
        if (pages.isEmpty()) { return null; }
        int index = (int) (((clock.getAsLong() - since) / PAGE_NANOS) % pages.size());
        BufferedImage image = pages.get(index);
        graphics.drawImage(image, 0, 0, null);
        return new Dimension(WIDTH, image.getHeight());
    }

    private static List<BufferedImage> layout(SoloGearWarning warning)
    {
        boolean equipped = !warning.equipped().isEmpty();
        String message = equipped
            ? "The following items need to be banked for tile credit to be active:"
            : "Bank these items for kill and loot credit. Carrying them doesn’t block skill XP.";
        Graphics2D metrics = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB).createGraphics();
        List<List<Row>> groups = new ArrayList<>();
        List<String> header;
        try
        {
            BingoStyle.configure(metrics);
            header = BingoStyle.wrap(metrics, BODY, message, WIDTH - 24);
            groups.add(new ArrayList<>());
            append(metrics, groups, "EQUIPPED", warning.equipped());
            append(metrics, groups, "INVENTORY", warning.inventory());
        }
        finally { metrics.dispose(); }
        List<BufferedImage> images = new ArrayList<>();
        for (int i = 0; i < groups.size(); i++)
        {
            images.add(paint(equipped, header, groups.get(i), i + 1, groups.size()));
        }
        return images;
    }

    // Keep wrapped names together. Repeat the location at the start of each page.
    private static void append(Graphics2D g, List<List<Row>> pages, String label, List<String> names)
    {
        List<Row> rows = pages.get(pages.size() - 1);
        boolean showLabel = true;
        for (String name : names)
        {
            List<String> lines = BingoStyle.wrap(g, ITEM, name, WIDTH - ITEM_X - 12);
            if (!rows.isEmpty() && rows.size() + lines.size() > MAX_ROWS)
            {
                rows = new ArrayList<>();
                pages.add(rows);
                showLabel = true;
            }
            for (String line : lines)
            {
                rows.add(new Row(showLabel ? label : "", line));
                showLabel = false;
            }
        }
    }

    private static BufferedImage paint(boolean equipped, List<String> header, List<Row> rows,
        int page, int count)
    {
        int divider = 40 + header.size() * 16;
        int height = divider + rows.size() * ROW + 13;
        BufferedImage image = new BufferedImage(WIDTH, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try
        {
            BingoStyle.configure(g);
            g.setColor(new Color(22, 19, 22, 239));
            g.fillRoundRect(0, 0, WIDTH, height, 10, 10);
            g.setColor(new Color(0x622e22));
            g.fillRoundRect(0, 0, WIDTH, 30, 10, 10);
            g.fillRect(0, 17, WIDTH, 13);
            g.setColor(new Color(0xe89a54));
            g.drawRoundRect(0, 0, WIDTH - 1, height - 1, 10, 10);
            g.setColor(new Color(GOLD));
            g.fillPolygon(new int[]{11, 20, 29}, new int[]{22, 6, 22}, 3);
            BingoStyle.text(g, LABEL, "!", 17, 21, 0x422016);
            BingoStyle.text(g, TITLE, equipped ? "Tile credit blocked" : "Kill & loot credit blocked",
                36, 20, WHITE);
            if (count > 1)
            {
                String number = page + " / " + count;
                BingoStyle.text(g, LABEL, number, WIDTH - 12 - g.getFontMetrics(LABEL).stringWidth(number),
                    20, GOLD);
            }
            int y = 47;
            for (String line : header)
            {
                BingoStyle.text(g, BODY, line, 12, y, 0xf5e8d7);
                y += 16;
            }
            g.setColor(new Color(0x655044));
            g.drawLine(12, divider, WIDTH - 12, divider);
            y = divider + ROW;
            for (Row row : rows)
            {
                BingoStyle.text(g, LABEL, row.location, 12, y, GOLD);
                BingoStyle.text(g, ITEM, row.text, ITEM_X, y, WHITE);
                y += ROW;
            }
        }
        finally { g.dispose(); }
        return image;
    }
}
