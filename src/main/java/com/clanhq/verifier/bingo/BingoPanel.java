package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.BingoActivity;
import com.clanhq.verifier.bingo.model.RaidProgress;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.net.URI;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.LinkBrowser;

final class BingoPanel extends JPanel
{
    private static final int WRAP_WIDTH = 200;
    private static final Color CARD_COLOR = new Color(39, 39, 43);
    private static final Color TITLE_COLOR = new Color(0x6FA8DC);

    private final JLabel titleLabel = new JLabel("Bingo Companion");
    private final JLabel eventLabel = new JLabel("Bingo board");
    private final JLabel participationLabel = new JLabel("RSVP: Unknown");
    private final JLabel teamLabel = new JLabel("Team: Unknown");
    private final JLabel trackingLabel = new JLabel("Tracking: Inactive");
    private final JLabel statusLabel = new JLabel();
    private final BingoPlaytimePanel playtime = new BingoPlaytimePanel();
    private final UserActivityPanel userActivity = new UserActivityPanel();
    private final JPanel bingoActivity = verticalPanel();
    private static final DateTimeFormatter ACTIVITY_TIME =
        DateTimeFormatter.ofPattern("MMM d, h:mm a").withZone(ZoneId.systemDefault());
    private final JButton refreshButton = new JButton("Refresh");
    private final JButton siteButton = new JButton("Bingo site ↗");
    private final JLabel raidProgressHeader = sectionLabel("Raid Progress");
    private final JPanel raidProgressPanel = new JPanel();
    private String siteUrl;

    BingoPanel(Runnable refreshAction)
    {
        setLayout(new BorderLayout());
        setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        setBackground(ColorScheme.DARK_GRAY_COLOR);

        JPanel header = verticalPanel();
        JPanel titleRow = new JPanel(new BorderLayout(6, 0));
        titleRow.setBackground(ColorScheme.DARK_GRAY_COLOR);
        titleRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        titleLabel.setFont(titleLabel.getFont().deriveFont(Font.BOLD, 16f));
        titleLabel.setForeground(TITLE_COLOR);
        titleRow.add(titleLabel, BorderLayout.CENTER);
        siteButton.setMargin(new java.awt.Insets(3, 6, 3, 6));
        siteButton.addActionListener(event -> openSite());
        titleRow.add(siteButton, BorderLayout.EAST);
        titleRow.setMaximumSize(new Dimension(Integer.MAX_VALUE,
            titleRow.getPreferredSize().height));
        header.add(titleRow);
        header.add(Box.createRigidArea(new Dimension(0, 5)));

        eventLabel.setFont(eventLabel.getFont().deriveFont(Font.BOLD));
        eventLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.add(eventLabel);
        header.add(Box.createRigidArea(new Dimension(0, 6)));
        statusLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        header.add(statusLabel);

        JPanel summary = new JPanel();
        summary.setLayout(new BoxLayout(summary, BoxLayout.Y_AXIS));
        summary.setBackground(CARD_COLOR);
        summary.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        summary.setAlignmentX(Component.LEFT_ALIGNMENT);
        participationLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        teamLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        trackingLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        summary.add(participationLabel);
        summary.add(Box.createRigidArea(new Dimension(0, 2)));
        summary.add(trackingLabel);
        summary.add(Box.createRigidArea(new Dimension(0, 2)));
        summary.add(teamLabel);
        summary.add(Box.createRigidArea(new Dimension(0, 4)));
        refreshButton.addActionListener(event -> refreshAction.run());
        refreshButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        summary.add(refreshButton);
        summary.setMaximumSize(new Dimension(Integer.MAX_VALUE,
            summary.getPreferredSize().height));

        JPanel content = verticalPanel();
        content.add(summary);
        content.add(Box.createRigidArea(new Dimension(0, 7)));
        content.add(playtime);

        raidProgressHeader.setAlignmentX(Component.LEFT_ALIGNMENT);
        raidProgressHeader.setVisible(false);
        content.add(raidProgressHeader);
        raidProgressPanel.setLayout(
            new BoxLayout(raidProgressPanel, BoxLayout.Y_AXIS));
        raidProgressPanel.setOpaque(false);
        raidProgressPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
        raidProgressPanel.setVisible(false);
        content.add(raidProgressPanel);
        content.add(Box.createRigidArea(new Dimension(0, 7)));

        content.add(sectionLabel("User Activity"));
        content.add(Box.createRigidArea(new Dimension(0, 4)));
        content.add(userActivity);
        content.add(Box.createRigidArea(new Dimension(0, 7)));

        content.add(sectionLabel("Bingo Activity"));
        content.add(Box.createRigidArea(new Dimension(0, 4)));
        bingoActivity.setOpaque(false);
        bingoActivity.setAlignmentX(Component.LEFT_ALIGNMENT);
        content.add(bingoActivity);
        showActivityMessage("Load a bingo to see recent drops.");
        content.add(Box.createRigidArea(new Dimension(0, 7)));
        content.add(Box.createVerticalGlue());

        JScrollPane scroll = new JScrollPane(content,
            JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
            JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(null);
        add(header, BorderLayout.NORTH);
        add(scroll, BorderLayout.CENTER);
        showStatus("Load the active Bingo event to begin.");
    }

    void setLoading()
    {
        playtime.showPlaytime(null, false);
        refreshButton.setEnabled(false);
        eventLabel.setText("Bingo board");
        showStatus("Loading the active Bingo event...");
        showActivityMessage("Loading Bingo Activity…");
    }

    void showManifest(BingoManifest manifest)
    {
        showManifest(manifest, false);
    }

    void showManifest(BingoManifest manifest, boolean sharingTime)
    {
        refreshButton.setEnabled(true);
        playtime.showPlaytime(manifest.getPlaytime(), sharingTime);
        siteUrl = manifest.getSiteUrl();
        titleLabel.setText("Bingo Companion");
        eventLabel.setText(wrappedText(manifest.getName()));
        String participation = manifest.isJoined() ? "Joined" : "Not joined";
        participationLabel.setText(manifest.hasParticipation() ? participation : "RSVP: Unknown");
        String missingTeam = manifest.hasParticipation() ? "Unassigned" : "Unknown";
        teamLabel.setText("Team: " + (manifest.getTeamName() == null
            ? missingTeam : manifest.getTeamName()));
        boolean tracking = manifest.isTrackingEnabled();
        trackingLabel.setText(tracking ? "Tracking: Active" : "Tracking: Inactive");
        showStatus(tracking ? "Ready to track eligible Bingo drops."
            : "Use manual screenshots for this board. Automatic drop tracking is off.");
        if (manifest.getActivityEventId() == null)
        {
            showActivityMessage("Activity is unavailable for this bingo.");
        }
    }

    void showManifestError(String message, String responseSiteUrl)
    {
        playtime.showPlaytime(null, false);
        refreshButton.setEnabled(true);
        siteUrl = responseSiteUrl;
        eventLabel.setText("Bingo board unavailable");
        participationLabel.setText("RSVP: Unknown");
        teamLabel.setText("Team: Unknown");
        trackingLabel.setText("Tracking: Inactive");
        showStatus(message);
        showActivityMessage("Load a bingo to see recent drops.");
    }

    void showActivityMessage(String message)
    {
        bingoActivity.removeAll();
        addActivityLine(message, ColorScheme.LIGHT_GRAY_COLOR);
        finishActivityLayout();
    }

    void showActivity(BingoActivity feed, Function<String, AsyncBufferedImage> icons)
    {
        bingoActivity.removeAll();
        for (BingoActivity.Entry entry : feed.entries)
        {
            String attribution = entry.team;
            if (!entry.board && entry.player != null && !entry.player.isBlank())
            {
                attribution = entry.player + (entry.team == null ? "" : "\n" + entry.team);
            }
            ActivityCard card = new ActivityCard(entry.item, entry.quantity, attribution,
                icons.apply(entry.item), ACTIVITY_TIME.format(entry.occurredAt));
            if (entry.board)
            {
                String credit = "Board credit" + (entry.ordinal > 1 ? " #" + entry.ordinal : "");
                card.setStatus("◆", credit, new Color(0xF6C96E));
            }
            else
            {
                card.setStatus("✓", "Drop", new Color(0x7CD9A4));
            }
            bingoActivity.add(card);
        }
        if (feed.boardUnavailable)
        {
            addActivityLine("Board updates are temporarily unavailable.", ColorScheme.LIGHT_GRAY_COLOR);
        }
        else if (feed.entries.isEmpty())
        {
            addActivityLine("No drops recorded for this bingo yet.", ColorScheme.LIGHT_GRAY_COLOR);
        }
        finishActivityLayout();
    }

    private void addActivityLine(String text, Color color)
    {
        JLabel line = new JLabel(wrappedText(text, WRAP_WIDTH - 12));
        line.setForeground(color);
        line.setAlignmentX(Component.LEFT_ALIGNMENT);
        bingoActivity.add(line);
    }

    private void finishActivityLayout()
    {
        capHeightToPreferred(bingoActivity);
        bingoActivity.revalidate();
        bingoActivity.repaint();
    }

    void showParticipation(boolean joined, String teamName, String message)
    {
        participationLabel.setText(joined ? "Joined" : "Not joined");
        teamLabel.setText("Team: "
            + (teamName == null ? "Unassigned" : teamName));
        showStatus(message);
    }

    /**
     * Renders the permanent, clan-wide "CoX - 3/12" style raid-unique
     * progress rows. The whole section stays hidden whenever there is
     * nothing to show - Bingo disabled server-side, or simply no raid
     * items tagged in the current manifest - rather than displaying an
     * empty or zeroed-out section.
     */
    void showRaidProgress(RaidProgress progress)
    {
        raidProgressPanel.removeAll();
        boolean hasRaids = progress != null && !progress.isEmpty();
        raidProgressHeader.setVisible(hasRaids);
        raidProgressPanel.setVisible(hasRaids);
        if (hasRaids)
        {
            for (String raidKey : progress.getRaidKeys())
            {
                RaidProgress.Raid raid = progress.getRaid(raidKey);
                JLabel label = new JLabel(raidDisplayName(raidKey) + " - "
                    + raid.getObtained() + "/" + raid.getTotal());
                label.setAlignmentX(Component.LEFT_ALIGNMENT);
                label.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
                raidProgressPanel.add(label);
                raidProgressPanel.add(Box.createRigidArea(new Dimension(0, 2)));
            }
        }
        revalidate();
        repaint();
    }

    private static String raidDisplayName(String raidKey)
    {
        switch (raidKey)
        {
            case "COX":
                return "CoX";
            case "TOB":
                return "ToB";
            case "TOA":
                return "ToA";
            default:
                return raidKey;
        }
    }

    void addUserDrop(BingoDrop drop, AsyncBufferedImage icon, Runnable onSend)
    {
        userActivity.addDrop(drop, icon, onSend);
    }

    void showUserActivityDelivery(BingoDrop drop, boolean successful, String message)
    {
        userActivity.showResult(drop, successful, message);
    }

    void setCharacterSubmitting()
    {
        showStatus("Capturing and submitting the character snapshot...");
    }

    void showCharacterSubmission(boolean successful, String message)
    {
        showStatus((successful ? "Character submitted. " : "Submission failed. ")
            + message);
    }

    void resetCharacterSubmission()
    {
    }

    void showCharacterSubmissionCancelled()
    {
        showStatus("Character submission cancelled.");
    }

    private void openSite()
    {
        String configured = siteUrl;
        try
        {
            URI uri = URI.create(configured == null ? "" : configured.trim());
            String scheme = uri.getScheme();
            if (uri.getHost() == null
                || !("https".equalsIgnoreCase(scheme)
                    || "http".equalsIgnoreCase(scheme)))
            {
                throw new IllegalArgumentException();
            }
            LinkBrowser.browse(uri.toString());
            showStatus("Opened the Bingo website.");
        }
        catch (IllegalArgumentException exception)
        {
            showStatus("ClanHQ did not provide a valid Bingo site URL.");
        }
    }

    private void showStatus(String message)
    {
        statusLabel.setText(wrappedText(message));
    }

    private static String wrappedText(String text)
    {
        return wrappedText(text, WRAP_WIDTH);
    }

    private static String wrappedText(String text, int width)
    {
        // Swing scales CSS px by 1.3, which pushes the feed outside the sidebar.
        return "<html><body style='width: " + width
            + "pt'>" + escapeHtml(text) + "</body></html>";
    }

    private static JLabel sectionLabel(String text)
    {
        JLabel label = new JLabel(text);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setForeground(ColorScheme.BRAND_ORANGE);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        return label;
    }

    private static String escapeHtml(String text)
    {
        return text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;");
    }

    private static void capHeightToPreferred(JComponent component)
    {
        component.setMaximumSize(new Dimension(Integer.MAX_VALUE,
            component.getPreferredSize().height));
    }

    private static JPanel verticalPanel()
    {
        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        panel.setBackground(ColorScheme.DARK_GRAY_COLOR);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }
}
