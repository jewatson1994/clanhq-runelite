package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoManifest;
import com.clanhq.verifier.bingo.model.BingoActivity;
import com.clanhq.verifier.bingo.model.DripBankRules;
import com.clanhq.verifier.bingo.model.RaidProgress;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.net.URI;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.IntConsumer;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import net.runelite.api.gameval.ItemID;
import net.runelite.client.ui.ColorScheme;
import net.runelite.client.util.AsyncBufferedImage;
import net.runelite.client.util.LinkBrowser;
import net.runelite.client.util.QuantityFormatter;

final class BingoPanel extends JPanel
{
    private static final int WRAP_WIDTH = 200;
    private static final Color CARD_COLOR = new Color(39, 39, 43);
    private static final Color TITLE_COLOR = new Color(0x6FA8DC);
    private static final String PAUSED_MESSAGE =
        "Bingo tracking is paused. Drops, XP, activities and playtime won’t count.";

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
    private final JButton trackingButton = new JButton("Pause tracking");
    private final JButton siteButton = new JButton("Bingo site ↗");
    private final JLabel raidProgressHeader = sectionLabel("Raid Progress");
    private final JPanel raidProgressPanel = new JPanel();
    private final JPanel bankPanel = verticalPanel();
    private Integer selectedReward;
    private String siteUrl;
    private boolean trackingPaused;

    BingoPanel(Runnable refreshAction)
    {
        this(refreshAction, () -> {});
    }

    BingoPanel(Runnable refreshAction, Runnable toggleAction)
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
        header.add(Box.createVerticalStrut(5));
        trackingButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        trackingButton.setVisible(false);
        trackingButton.addActionListener(event -> toggleAction.run());
        capHeightToPreferred(trackingButton);
        header.add(trackingButton);
        header.add(Box.createVerticalStrut(5));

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
        bankPanel.setBackground(CARD_COLOR);
        bankPanel.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        bankPanel.setVisible(false);
        content.add(bankPanel);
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

    void setTrackingPaused(boolean paused)
    {
        if (trackingPaused == paused) { return; }
        trackingPaused = paused;
        trackingButton.setText(paused ? "Resume tracking" : "Pause tracking");
        showTrackingLabel(false);
        showStatus(paused ? PAUSED_MESSAGE : "Checking the active Bingo event…");
        if (paused)
        {
            showBank(null, null);
            playtime.showPlaytime(null, false);
        }
    }

    private void showTrackingLabel(boolean active)
    {
        String label = active ? "Tracking: Active" : "Tracking: Inactive";
        trackingLabel.setForeground(trackingPaused
            ? ColorScheme.BRAND_ORANGE : participationLabel.getForeground());
        trackingLabel.setText(trackingPaused ? "Tracking: Paused" : label);
    }

    void setLoading()
    {
        trackingButton.setVisible(false);
        showBank(null, null);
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
        if (!manifest.isTrackingEnabled() || !manifest.isJoined()
            || manifest.getGearRules() == null || manifest.getGearRules().bank() == null)
        {
            showBank(null, null);
        }
        refreshButton.setEnabled(true);
        updateTrackingControl(manifest, sharingTime, Instant.now());
        playtime.showPlaytime(trackingPaused ? null : manifest.getPlaytime(), !trackingPaused && sharingTime);
        siteUrl = manifest.getSiteUrl();
        titleLabel.setText("Bingo Companion");
        eventLabel.setText(wrappedText(manifest.getName()));
        String participation = manifest.isJoined() ? "Joined" : "Not joined";
        participationLabel.setText(manifest.hasParticipation() ? participation : "RSVP: Unknown");
        String missingTeam = manifest.hasParticipation() ? "Unassigned" : "Unknown";
        teamLabel.setText("Team: " + (manifest.getTeamName() == null
            ? missingTeam : manifest.getTeamName()));
        boolean tracking = manifest.isTrackingEnabled();
        showTrackingLabel(tracking);
        String message = tracking ? "Ready to track eligible Bingo drops."
            : "Use manual screenshots for this board. Automatic drop tracking is off.";
        showStatus(trackingPaused && trackingButton.isVisible() ? PAUSED_MESSAGE : message);
        if (tracking && manifest.isSolo())
        {
            boolean progression = manifest.getGearRules() != null;
            teamLabel.setText(progression ? "Progression bingo" : "Solo bingo");
            showSoloStatus(manifest, "Tile credit paused", progression
                ? "Checking worn gear and inventory…" : "Checking your registered character…");
        }
        if (manifest.getActivityEventId() == null)
        {
            showActivityMessage("Activity is unavailable for this bingo.");
        }
    }

    void updateTrackingControl(BingoManifest manifest, boolean sharingTime, Instant now)
    {
        boolean available = refreshButton.isEnabled() && manifest != null && manifest.isJoined()
            && (manifest.isTrackingEnabled() || (sharingTime && manifest.getPlaytime() != null))
            && !now.isBefore(manifest.getStartsAt()) && now.isBefore(manifest.getEndsAt());
        trackingButton.setVisible(available);
        trackingLabel.setVisible(available);
    }

    void showSoloStatus(BingoManifest active, String label, String reason)
    {
        if (trackingPaused) { return; }
        trackingLabel.setForeground(reason == null
            ? participationLabel.getForeground() : ColorScheme.BRAND_ORANGE);
        trackingLabel.setText(label);
        String ready = active.getGearRules() == null ? "Tracking drops, XP, kills and activities."
            : "Worn gear and inventory checks passed.";
        showStatus(reason == null ? ready : reason);
    }

    /** Only the sidebar can request a bingo allocation. Bank items stay under game control. */
    public void showBank(DripBankRules bank, IntConsumer allocate)
    {
        bankPanel.removeAll();
        boolean show = !trackingPaused && bank != null && allocate != null;
        bankPanel.setVisible(show);
        if (!show)
        {
            selectedReward = null;
            return;
        }

        List<Integer> ids = new ArrayList<>(bank.rewards().keySet());
        ids.sort(Comparator.comparing((Integer id) -> !bank.unlockable(id))
            .thenComparing(bank.rewards()::get, String.CASE_INSENSITIVE_ORDER));
        long ready = ids.stream().filter(bank::unlockable).count();
        bankPanel.add(sectionLabel("Drip Bank · " + ready + " ready"));
        int coins = bank.usable(ItemID.COINS, Integer.MAX_VALUE);
        JLabel total = new JLabel(QuantityFormatter.formatNumber(coins) + " eligible GP");
        total.setAlignmentX(Component.LEFT_ALIGNMENT);
        total.setToolTipText("Confirmed total, including carried coins. The bank shows how much more you can withdraw.");
        bankPanel.add(total);
        if (bank.inReview(ItemID.COINS))
        {
            JLabel pending = new JLabel("GP gain awaiting review");
            pending.setAlignmentX(Component.LEFT_ALIGNMENT);
            pending.setForeground(ColorScheme.BRAND_ORANGE);
            bankPanel.add(pending);
        }
        if (ids.isEmpty())
        {
            selectedReward = null;
            updateBankLayout();
            return;
        }
        bankPanel.add(Box.createVerticalStrut(4));
        JComboBox<String> choices = new JComboBox<>();
        for (int id : ids)
        {
            choices.addItem((bank.unlockable(id) ? "✓ " : "  ") + bank.rewards().get(id));
        }
        choices.setSelectedIndex(Math.max(0, ids.indexOf(selectedReward)));
        choices.setAlignmentX(Component.LEFT_ALIGNMENT);
        capHeightToPreferred(choices);
        bankPanel.add(choices);
        bankPanel.add(Box.createVerticalStrut(4));
        JLabel balance = new JLabel("Balance / cost");
        balance.setAlignmentX(Component.LEFT_ALIGNMENT);
        balance.setForeground(ColorScheme.LIGHT_GRAY_COLOR);
        bankPanel.add(balance);
        JLabel progress = new JLabel();
        progress.setAlignmentX(Component.LEFT_ALIGNMENT);
        bankPanel.add(progress);
        JLabel prompt = new JLabel();
        prompt.setForeground(Color.WHITE);
        prompt.setAlignmentX(Component.LEFT_ALIGNMENT);
        bankPanel.add(prompt);
        bankPanel.add(Box.createVerticalStrut(5));
        Box actions = Box.createHorizontalBox();
        actions.setAlignmentX(Component.LEFT_ALIGNMENT);
        JButton unlock = new JButton("Unlock gear…");
        JButton cancel = new JButton("Cancel");
        JButton confirm = new JButton("Confirm");
        actions.add(unlock);
        actions.add(cancel);
        actions.add(confirm);
        bankPanel.add(actions);

        Runnable select = () ->
        {
            if (choices.getParent() != bankPanel || choices.getSelectedIndex() < 0) { return; }
            selectedReward = ids.get(choices.getSelectedIndex());
            String reason = bank.reason(selectedReward);
            balance.setVisible(reason.contains("/"));
            progress.setText(wrappedText(reason, WRAP_WIDTH - 24));
            boolean available = bank.unlockable(selectedReward);
            progress.setForeground(available ? new Color(0x7CD9A4) : ColorScheme.LIGHT_GRAY_COLOR);
            choices.setEnabled(true);
            unlock.setEnabled(available);
            unlock.setVisible(true);
            prompt.setVisible(false);
            cancel.setVisible(false);
            confirm.setVisible(false);
            updateBankLayout();
        };
        choices.addActionListener(event -> select.run());
        cancel.addActionListener(event -> select.run());
        unlock.addActionListener(event ->
        {
            choices.setEnabled(false);
            unlock.setVisible(false);
            String name = bank.rewards().get(ids.get(choices.getSelectedIndex()));
            prompt.setText(wrappedText("Spend the listed cost to unlock " + name
                + " for bingo? Your game items stay unchanged.", WRAP_WIDTH - 24));
            prompt.setVisible(true);
            cancel.setVisible(true);
            confirm.setVisible(true);
            updateBankLayout();
        });
        confirm.addActionListener(event ->
        {
            // A refresh, sign-out or event change invalidates the entire confirmation.
            if (choices.getParent() != bankPanel || !confirm.isVisible() || choices.getSelectedIndex() < 0)
            {
                return;
            }
            int id = ids.get(choices.getSelectedIndex());
            if (!bank.unlockable(id)) { return; }
            confirm.setEnabled(false);
            cancel.setVisible(false);
            prompt.setText("Unlock requested.");
            updateBankLayout();
            allocate.accept(id);
        });
        select.run();
    }

    private void updateBankLayout()
    {
        bankPanel.invalidate();
        capHeightToPreferred(bankPanel);
        bankPanel.revalidate();
        bankPanel.repaint();
    }

    void clearUserDrops()
    {
        userActivity.clear();
    }

    void clearBoardActivity()
    {
        clearUserDrops();
        showActivityMessage("Load a bingo to see recent drops.");
    }

    void showManifestError(String message, String responseSiteUrl)
    {
        updateTrackingControl(null, false, Instant.now());
        showBank(null, null);
        playtime.showPlaytime(null, false);
        refreshButton.setEnabled(true);
        siteUrl = responseSiteUrl;
        eventLabel.setText("Bingo board unavailable");
        participationLabel.setText("RSVP: Unknown");
        teamLabel.setText("Team: Unknown");
        showTrackingLabel(false);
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
