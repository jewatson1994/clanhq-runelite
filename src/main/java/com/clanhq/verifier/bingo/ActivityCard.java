package com.clanhq.verifier.bingo;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.RenderingHints;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.AsyncBufferedImage;

/** Common layout for a session submission or a read-only Bingo activity entry. */
class ActivityCard extends JPanel
{
    static final Color MUTED = new Color(0xB8BBC6);
    private final JLabel symbol = new JLabel();
    private final JLabel status = new JLabel();
    private final JLabel time;
    private final JPanel line = row(4);
    final JPanel footer = row(3);

    ActivityCard(String name, int quantity, String attribution, AsyncBufferedImage icon, String timestamp)
    {
        super(new BorderLayout(0, 7));
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(8, 11, 14, 9));

        JPanel item = row(8);
        if (icon != null)
        {
            JLabel sprite = new JLabel();
            sprite.setHorizontalAlignment(JLabel.CENTER);
            sprite.setOpaque(true);
            sprite.setBackground(ColorScheme.DARKER_GRAY_COLOR);
            sprite.setPreferredSize(new Dimension(38, 38));
            icon.addTo(sprite);
            JPanel slot = new JPanel(new GridBagLayout());
            slot.setOpaque(false);
            slot.add(sprite);
            item.add(slot, BorderLayout.WEST);
        }
        JPanel info = row(1);
        int width = icon == null ? 178 : 132;
        String title = quantity > 1 ? name + " ×" + quantity : name;
        Font font = status.getFont();
        info.add(wrapped(title, font.deriveFont(Font.BOLD), Color.WHITE, width), BorderLayout.NORTH);
        if (attribution != null && !attribution.isBlank())
        {
            info.add(wrapped(attribution, font, MUTED, width), BorderLayout.CENTER);
        }
        item.add(info, BorderLayout.CENTER);
        add(item, BorderLayout.NORTH);

        footer.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0x47484E)),
            BorderFactory.createEmptyBorder(5, 0, 0, 0)));
        symbol.setFont(new Font(Font.DIALOG, Font.BOLD, 13));
        line.add(symbol, BorderLayout.WEST);
        status.setFont(status.getFont().deriveFont(Font.BOLD));
        line.add(status, BorderLayout.CENTER);
        time = new JLabel(timestamp);
        time.setForeground(MUTED);
        footer.add(line, BorderLayout.NORTH);
        add(footer, BorderLayout.CENTER);
    }

    private static JPanel row(int gap)
    {
        JPanel row = new JPanel(new BorderLayout(gap, gap));
        row.setOpaque(false);
        return row;
    }

    static JTextArea wrapped(String text, Font font, Color color, int width)
    {
        JTextArea area = new JTextArea(text);
        area.setOpaque(false);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(null);
        area.setFont(font);
        area.setForeground(color);
        // Measure wrapped lines before the first layout, including errors added after delivery.
        area.setSize(width, Short.MAX_VALUE);
        area.getUI().getRootView(area).setSize(width, Short.MAX_VALUE);
        return area;
    }

    final void setStatus(String mark, String text, Color color)
    {
        symbol.setText(mark);
        symbol.setForeground(color);
        status.setText(text);
        status.setForeground(color);
        // Allow wide dates and high credit numbers to wrap onto a second line.
        int width = symbol.getPreferredSize().width + status.getPreferredSize().width
            + time.getPreferredSize().width + 8;
        line.add(time, width > 178 ? BorderLayout.SOUTH : BorderLayout.EAST);
        // BoxLayout caches the height of the entire list until the list is invalidated.
        if (getParent() != null)
        {
            getParent().revalidate();
            getParent().repaint();
        }
    }

    @Override
    protected void paintComponent(Graphics graphics)
    {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setColor(new Color(0x333439));
        g.fillRoundRect(0, 0, getWidth(), getHeight() - 6, 9, 9);
        g.setColor(status.getForeground());
        g.fillRoundRect(0, 5, 3, getHeight() - 16, 3, 3);
        g.dispose();
    }
}
