package com.clanhq.verifier.bingo.service;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import net.runelite.client.ui.DrawManager;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class BingoScreenshotServiceTest
{
    private final BingoDrop drop = new BingoDrop(
        "BINGO-ABC123", "Mr Dimples", new BingoItem(4151, "Abyssal whip", 1, 5),
        1, "EVENT", "Chambers of Xeric", Instant.parse("2026-08-02T03:04:05Z"));

    @Test
    public void scalesWatermarksAndEncodesScreenshot() throws Exception
    {
        BufferedImage source = new BufferedImage(
            1600,
            900,
            BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = source.createGraphics();
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 0, source.getWidth(), source.getHeight());
        graphics.dispose();
        BingoScreenshotService service = new BingoScreenshotService(null, null, drop::getRsn);

        byte[] encoded = service.render(source, drop, "Summer Bingo");
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));

        assertTrue(encoded.length > 1000);
        assertEquals((byte) 0xff, encoded[0]);
        assertEquals((byte) 0xd8, encoded[1]);
        assertNotNull(decoded);
        assertEquals(1280, decoded.getWidth());
        assertEquals(720, decoded.getHeight());
    }

    @Test
    public void onlyAttachesFrameWhenDropOwnerIsStillLoggedIn() throws Exception
    {
        DrawManager draws = new DrawManager();
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        AtomicReference<String> player = new AtomicReference<>(drop.getRsn());
        BingoScreenshotService service = new BingoScreenshotService(draws, executor, player::get);
        BufferedImage image = new BufferedImage(400, 160, BufferedImage.TYPE_INT_RGB);
        try
        {
            CompletableFuture<byte[]> samePlayer = service.capture(drop, "Summer Bingo");
            draws.processDrawComplete(() -> image);
            assertNotNull(samePlayer.get(5, TimeUnit.SECONDS));

            CompletableFuture<byte[]> switchedPlayer = service.capture(drop, "Summer Bingo");
            player.set("Second Iron");
            draws.processDrawComplete(() -> image);
            assertNull(switchedPlayer.get(5, TimeUnit.SECONDS));

            player.set(null);
            CompletableFuture<byte[]> loggedOut = service.capture(drop, "Summer Bingo");
            draws.processDrawComplete(() -> image);
            assertNull(loggedOut.get(5, TimeUnit.SECONDS));
        }
        finally
        {
            executor.shutdownNow();
        }
    }
}
