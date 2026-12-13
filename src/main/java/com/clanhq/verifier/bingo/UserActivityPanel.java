package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.GridBagLayout;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.AsyncBufferedImage;

/** Session drops, newest first. A submission keeps its place when the response arrives. */
final class UserActivityPanel extends JPanel
{
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH)
        .withZone(ZoneId.systemDefault());
    private static final Color MUTED = new Color(0xB8BBC6);
    private static final Color SENT = new Color(0x7CD9A4);
    private static final Color FAILED = new Color(0xFF9287);
    private static final Color SENDING = new Color(0x8BC3FF);
    private final JLabel empty = new JLabel("No matching drops this session.");

    UserActivityPanel()
    {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(LEFT_ALIGNMENT);
        setOpaque(false);
        empty.setForeground(MUTED);
        empty.setBorder(BorderFactory.createEmptyBorder(4, 0, 6, 0));
        add(empty);
    }

    @Override
    public Dimension getMaximumSize()
    {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    void addDrop(BingoDrop drop, AsyncBufferedImage icon, Runnable onSend)
    {
        remove(empty);
        add(new DropCard(drop, icon, onSend), 0);
        revalidate();
        repaint();
    }

    void showResult(BingoDrop drop, boolean successful, String message)
    {
        for (Component component : getComponents())
        {
            if (component instanceof DropCard)
            {
                DropCard card = (DropCard) component;
                if (card.submissionId.equals(drop.getSubmissionId()))
                {
                    card.showResult(successful, message);
                    return;
                }
            }
        }
    }

    private static JPanel row(int gap)
    {
        JPanel row = new JPanel(new BorderLayout(gap, gap));
        row.setOpaque(false);
        return row;
    }

    private static JTextArea wrapped(String text, Font font, Color color, int width)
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

    private static final class DropCard extends JPanel
    {
        private final String submissionId;
        private final JLabel symbol = new JLabel();
        private final JLabel status = new JLabel();
        private final JPanel footer = row(3);
        private final JButton action;
        private JTextArea detail;

        private DropCard(BingoDrop drop, AsyncBufferedImage icon, Runnable onSend)
        {
            super(new BorderLayout(0, 7));
            submissionId = drop.getSubmissionId();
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
            String quantity = drop.getQuantity() > 1 ? " ×" + drop.getQuantity() : "";
            Font font = status.getFont();
            info.add(wrapped(drop.getItem().getName() + quantity, font.deriveFont(Font.BOLD),
                Color.WHITE, 132), BorderLayout.NORTH);
            info.add(wrapped(drop.getSourceName(), font, MUTED, 132), BorderLayout.CENTER);
            item.add(info, BorderLayout.CENTER);
            add(item, BorderLayout.NORTH);

            footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(0x47484E)),
                BorderFactory.createEmptyBorder(5, 0, 0, 0)));
            JPanel line = row(4);
            symbol.setFont(new Font(Font.DIALOG, Font.BOLD, 13));
            line.add(symbol, BorderLayout.WEST);
            status.setFont(status.getFont().deriveFont(Font.BOLD));
            line.add(status, BorderLayout.CENTER);
            JLabel time = new JLabel(TIME.format(drop.getOccurredAt()));
            time.setForeground(MUTED);
            line.add(time, BorderLayout.EAST);
            footer.add(line, BorderLayout.NORTH);
            if (onSend != null)
            {
                action = new JButton("Send to ClanHQ");
                action.setForeground(ColorScheme.BRAND_ORANGE);
                action.addActionListener(event ->
                {
                    action.setEnabled(false);
                    action.setVisible(false);
                    if (detail != null)
                    {
                        footer.remove(detail);
                        detail = null;
                    }
                    setStatus("◷", "Sending…", SENDING);
                    onSend.run();
                });
                footer.add(action, BorderLayout.SOUTH);
                setStatus("↑", "Ready to send", ColorScheme.BRAND_ORANGE);
            }
            else
            {
                action = null;
                setStatus("◷", "Sending…", SENDING);
            }
            add(footer, BorderLayout.CENTER);
        }

        private void showResult(boolean successful, String message)
        {
            if (!successful && message != null && !message.isBlank())
            {
                detail = wrapped(message, getFont(), new Color(0xE0D5D5), 178);
                footer.add(detail, BorderLayout.CENTER);
            }
            if (!successful && action != null)
            {
                action.setText("Retry");
                action.setEnabled(true);
                action.setVisible(true);
            }
            setStatus(successful ? "✓" : "✕", successful ? "Sent to ClanHQ" : "Not sent",
                successful ? SENT : FAILED);
        }

        private void setStatus(String mark, String text, Color color)
        {
            symbol.setText(mark);
            symbol.setForeground(color);
            status.setText(text);
            status.setForeground(color);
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
}
