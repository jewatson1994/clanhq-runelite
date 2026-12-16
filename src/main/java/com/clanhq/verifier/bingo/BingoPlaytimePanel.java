package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoPlaytime;
import com.clanhq.verifier.bingo.model.BingoPlaytime.Player;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.util.List;
import java.util.Locale;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JToggleButton;
import net.runelite.client.ui.ColorScheme;

final class BingoPlaytimePanel extends JPanel
{
    private static final int VISIBLE_ROWS = 4;
    private static final int WRAP_WIDTH = 188;
    private static final int GAP = 4;
    private static final Color ROW_COLOR = new Color(0x333439);
    private static final Color PLAY_COLOR = new Color(0x7CD9A4);
    private static final Font CLOCK_FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 11);
    private static final String HELP = "Enable “Share bingo playtime” in settings to share "
        + "with bingo participants and event managers. Idle time is estimated after 60s without input.";
    private static final String SHARING = "Sharing is on. Participants and event managers can see your time. "
        + "Idle starts after 60s without input.";

    private final JToggleButton toggle = new JToggleButton();
    private final JPanel details = new JPanel(new BorderLayout(0, GAP));
    private BingoPlaytime playtime;
    private boolean sharing;

    BingoPlaytimePanel()
    {
        super(new BorderLayout(0, GAP));
        setOpaque(false);
        setAlignmentX(LEFT_ALIGNMENT);
        setBorder(BorderFactory.createEmptyBorder(0, 0, 3, 0));
        toggle.setContentAreaFilled(false);
        toggle.setOpaque(true);
        toggle.setBackground(ROW_COLOR);
        toggle.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        toggle.setHorizontalAlignment(JLabel.LEFT);
        toggle.setForeground(ColorScheme.BRAND_ORANGE);
        toggle.addActionListener(event -> render());
        add(toggle, BorderLayout.NORTH);
        details.setOpaque(false);
        add(details, BorderLayout.CENTER);
        setVisible(false);
    }

    @Override
    public Dimension getMaximumSize()
    {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    void showPlaytime(BingoPlaytime value, boolean sharing)
    {
        playtime = value;
        this.sharing = sharing;
        setVisible(value != null);
        render();
    }

    private void render()
    {
        details.removeAll();
        boolean expanded = toggle.isSelected() && playtime != null;
        details.setVisible(expanded);
        int count = playtime == null ? 0 : playtime.getPlayers().size();
        toggle.setText((expanded ? "− " : "+ ") + "Playtime (" + count + ")");
        if (expanded)
        {
            details.add(ActivityCard.wrapped(sharing ? SHARING : HELP, getFont(),
                ActivityCard.MUTED, WRAP_WIDTH), BorderLayout.NORTH);
            details.add(playerList(playtime.getPlayers()));
        }
        revalidate();
        repaint();
    }

    private JComponent playerList(List<Player> players)
    {
        if (players.isEmpty())
        {
            return ActivityCard.wrapped("No one has shared playtime yet.", getFont(), Color.WHITE, WRAP_WIDTH);
        }
        JPanel rows = new JPanel(new GridLayout(0, 1, 0, GAP));
        rows.setOpaque(false);
        for (Player player : players)
        {
            rows.add(playerRow(player));
        }
        if (players.size() <= VISIBLE_ROWS)
        {
            return rows;
        }
        JScrollPane scroll = new JScrollPane(rows, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        scroll.getViewport().setBackground(ColorScheme.DARK_GRAY_COLOR);
        int step = (rows.getPreferredSize().height + GAP) / players.size();
        scroll.getVerticalScrollBar().setUnitIncrement(step);
        scroll.setPreferredSize(new Dimension(WRAP_WIDTH, step * VISIBLE_ROWS - GAP));
        return scroll;
    }

    private JPanel playerRow(Player player)
    {
        JPanel row = new JPanel(new BorderLayout(0, 2));
        row.setBackground(ROW_COLOR);
        row.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));
        row.add(ActivityCard.wrapped(player.rsn, getFont().deriveFont(Font.BOLD), Color.WHITE, 166),
            BorderLayout.NORTH);
        JPanel times = new JPanel(new GridLayout(2, 3));
        times.setOpaque(false);
        for (String title : new String[]{"Play", "Idle", "Total"})
        {
            JLabel header = new JLabel(title, JLabel.CENTER);
            header.setForeground(ActivityCard.MUTED);
            times.add(header);
        }
        times.add(clock(player.activeSeconds, PLAY_COLOR));
        times.add(clock(player.idleSeconds, ActivityCard.MUTED));
        times.add(clock(player.totalSeconds, Color.WHITE));
        row.add(times);
        return row;
    }

    private static JLabel clock(int seconds, Color color)
    {
        String time = String.format(Locale.ROOT, "%02d:%02d:%02d", seconds / 3600,
            seconds / 60 % 60, seconds % 60);
        JLabel label = new JLabel(time, JLabel.CENTER);
        label.setForeground(color);
        label.setFont(CLOCK_FONT);
        return label;
    }
}
