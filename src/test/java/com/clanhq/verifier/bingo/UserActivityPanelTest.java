package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UserActivityPanelTest
{
    private static final String FAILURE = "ClanHQ could not post in the Bingo drops channel.";

    private static BingoDrop drop(int quantity)
    {
        return new BingoDrop("20", "Sample RSN", new BingoItem(28583, "Warped sceptre (uncharged)", 1, 0),
            quantity, "NPC", "Warped Tortoise", Instant.parse("2026-12-13T01:38:02Z"));
    }

    @Test
    public void repeatedDropsKeepTheirOwnResultsInDetectionOrder() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            UserActivityPanel panel = new UserActivityPanel();
            assertTrue(hasText(panel, "No matching drops this session."));
            BingoDrop first = drop(1);
            BingoDrop second = drop(2);
            panel.addDrop(first, null, null);
            panel.addDrop(second, null, null);
            assertEquals(2, panel.getComponentCount());
            Component newest = panel.getComponent(0);
            Component oldest = panel.getComponent(1);
            assertTrue(hasText(newest, "Warped sceptre (uncharged) ×2"));
            assertTrue(hasText(oldest, "Warped Tortoise"));

            panel.showResult(second, true, "OK");
            assertTrue(hasText(newest, "Sent to ClanHQ"));
            assertTrue(hasText(oldest, "Sending…"));
            panel.showResult(first, false, FAILURE);
            assertEquals(2, panel.getComponentCount());
            assertTrue(hasText(oldest, "Not sent"));
            assertTrue(hasText(oldest, FAILURE));
            assertFalse(hasText(newest, FAILURE));
            assertFalse(hasText(panel, "Sending…"));
            assertFalse(visible(panel).anyMatch(JButton.class::isInstance));
        });
    }

    @Test
    public void lateFailureExpandsAnAlreadyLaidOutCard() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            UserActivityPanel panel = new UserActivityPanel();
            BingoDrop drop = drop(1);
            panel.addDrop(drop, null, null);
            panel.addNotify();
            try
            {
                int sendingHeight = panel.getPreferredSize().height;
                panel.setSize(207, sendingHeight);
                panel.validate();
                panel.showResult(drop, false, FAILURE);
                int failedHeight = panel.getPreferredSize().height;
                assertTrue(failedHeight > sendingHeight);
                panel.setSize(207, failedHeight);
                panel.validate();
                JTextArea error = visible(panel).filter(JTextArea.class::isInstance)
                    .map(JTextArea.class::cast).filter(area -> FAILURE.equals(area.getText()))
                    .findFirst().orElseThrow();
                assertTrue(error.getHeight() >= error.getPreferredSize().height);
                assertTrue(error.getHeight() > error.getFontMetrics(error.getFont()).getHeight());
            }
            finally
            {
                panel.removeNotify();
            }
        });
    }

    @Test
    public void manualDropWaitsForConfirmationAndCanRetryOnTheSameCard() throws Exception
    {
        SwingUtilities.invokeAndWait(() ->
        {
            UserActivityPanel panel = new UserActivityPanel();
            BingoDrop drop = drop(1);
            AtomicInteger sends = new AtomicInteger();
            panel.addDrop(drop, null, sends::incrementAndGet);
            JButton button = (JButton) visible(panel).filter(JButton.class::isInstance)
                .findFirst().orElseThrow();
            assertEquals(0, sends.get());
            assertEquals("Send to ClanHQ", button.getText());
            button.doClick(0);
            button.doClick(0);
            assertEquals(1, sends.get());
            assertTrue(hasText(panel, "Sending…"));
            panel.showResult(drop, false, FAILURE);
            assertTrue(button.isVisible());
            assertEquals("Retry", button.getText());
            button.doClick(0);
            assertEquals(2, sends.get());
            assertFalse(hasText(panel, FAILURE));
            panel.showResult(drop, true, "OK");
            assertFalse(button.isVisible());
            assertTrue(hasText(panel, "Sent to ClanHQ"));
            assertEquals(1, panel.getComponentCount());
        });
    }

    private static Stream<Component> visible(Component component)
    {
        if (!component.isVisible())
        {
            return Stream.empty();
        }
        if (!(component instanceof Container))
        {
            return Stream.of(component);
        }
        return Stream.concat(Stream.of(component), Arrays.stream(((Container) component).getComponents())
            .flatMap(UserActivityPanelTest::visible));
    }

    private static boolean hasText(Component component, String text)
    {
        return visible(component).anyMatch(child ->
            child instanceof JLabel && text.equals(((JLabel) child).getText())
                || child instanceof JTextArea && text.equals(((JTextArea) child).getText()));
    }
}
