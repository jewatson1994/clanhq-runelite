package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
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
    private static final Color SENT = new Color(0x7CD9A4);
    private static final Color FAILED = new Color(0xFF9287);
    private static final Color SENDING = new Color(0x8BC3FF);
    private final JLabel empty = new JLabel("No matching drops this session.");

    UserActivityPanel()
    {
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setAlignmentX(LEFT_ALIGNMENT);
        setOpaque(false);
        empty.setForeground(ActivityCard.MUTED);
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

    void clear()
    {
        removeAll();
        add(empty);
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

    private static final class DropCard extends ActivityCard
    {
        private final String submissionId;
        private final JButton action;
        private JTextArea detail;

        private DropCard(BingoDrop drop, AsyncBufferedImage icon, Runnable onSend)
        {
            super(drop.getItem().getName(), drop.getQuantity(), drop.getSourceName(), icon,
                TIME.format(drop.getOccurredAt()));
            submissionId = drop.getSubmissionId();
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
    }
}
