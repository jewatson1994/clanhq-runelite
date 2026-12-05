package com.clanhq.verifier.bingo;

import com.clanhq.verifier.bingo.model.BingoCharacterCheckStatus;
import com.clanhq.verifier.bingo.model.BingoManifest;
import java.awt.Component;
import java.awt.Container;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JLabel;
import javax.swing.SwingUtilities;
import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BingoPanelTest
{
    @Test
    public void showsWhatIsKnownBeforeAndAfterManifestLoads() throws Exception
    {
        BingoManifest manifest = new BingoManifest("summer", "Climb & Collect",
            Instant.EPOCH, Instant.EPOCH.plusSeconds(60), List.of(),
            BingoCharacterCheckStatus.empty(), "Test Clan", true, "Blue");
        SwingUtilities.invokeAndWait(() ->
        {
            BingoPanel panel = new BingoPanel(() -> {});
            assertTrue(labels(panel).contains("RSVP: Unknown"));
            panel.setLoading();
            assertFalse(labels(panel).contains("No active Bingo"));

            panel.showManifest(manifest);
            List<String> loaded = labels(panel);
            assertTrue(loaded.stream().anyMatch(text -> text.contains("Climb &amp; Collect")));
            assertTrue(loaded.contains("Joined"));
            assertTrue(loaded.contains("Team: Blue"));

            panel.showManifestError("Bingo is not enabled", null);
            List<String> failed = labels(panel);
            assertTrue(failed.contains("Bingo board unavailable"));
            assertTrue(failed.stream().anyMatch(text -> text.contains("Bingo is not enabled")));
            assertTrue(failed.contains("RSVP: Unknown"));
            assertTrue(failed.contains("Team: Unknown"));
            assertFalse(failed.contains("No active Bingo"));
            assertFalse(failed.contains("Team: Blue"));

            panel.showManifestError("No active Bingo is available", null);
            assertTrue(labels(panel).stream().anyMatch(text -> text.contains("No active Bingo is available")));
        });
    }

    private static List<String> labels(Container container)
    {
        List<String> texts = new ArrayList<>();
        for (Component component : container.getComponents())
        {
            if (component instanceof JLabel)
            {
                texts.add(((JLabel) component).getText());
            }
            else if (component instanceof Container)
            {
                texts.addAll(labels((Container) component));
            }
        }
        return texts;
    }
}
