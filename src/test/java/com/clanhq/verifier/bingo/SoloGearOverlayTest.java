package com.clanhq.verifier.bingo;

import java.awt.Dimension;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.Test;

import static org.junit.Assert.*;

public final class SoloGearOverlayTest
{
    private SoloGearWarning warning;
    private long now;
    private final SoloGearOverlay overlay = new SoloGearOverlay(() -> warning, () -> now);

    private Dimension draw()
    {
        BufferedImage canvas = new BufferedImage(512, 334, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = canvas.createGraphics();
        try
        {
            Dimension size = overlay.render(g);
            if (size != null)
            {
                assertTrue(size.width <= 300 && size.height <= 250);
                assertNotEquals(0, canvas.getRGB(8, 8));
            }
            return size;
        }
        finally { g.dispose(); }
    }

    @Test
    public void showsBothLocationsWrapsNamesAndHidesOnClear()
    {
        assertNull(draw());
        warning = SoloGearWarning.update(null, List.of(1), List.of(2), id -> "Item " + id);
        Dimension shortList = draw();
        assertSame(warning, SoloGearWarning.update(warning, List.of(1), List.of(2),
            id -> { throw new AssertionError("Unchanged gear should reuse the snapshot"); }));
        warning = SoloGearWarning.update(warning, List.of(1), List.of(3),
            id -> id == 1 ? "Item 1" : "A very long item name with a decorative ornament kit");
        assertTrue(draw().height > shortList.height);
        warning = SoloGearWarning.update(warning, List.of(), List.of(), id -> "Unused");
        assertNull(draw());
    }

    @Test
    public void largeInventoriesRotateAndStableSnapshotsDoNotRestartPaging()
    {
        List<Integer> ids = IntStream.range(0, 28).boxed().collect(Collectors.toList());
        warning = SoloGearWarning.update(null, List.of(), ids, id -> "Item " + id);
        Dimension first = draw();
        now = TimeUnit.SECONDS.toNanos(15);
        warning = SoloGearWarning.update(warning, List.of(), ids, id -> "Item " + id);
        assertTrue(draw().height < first.height);
        now = TimeUnit.SECONDS.toNanos(20);
        assertEquals(first, draw());
        warning = null;
        assertNull(draw());
    }
}
