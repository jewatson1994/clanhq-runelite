package com.clanhq.verifier.bingo.service;

import com.clanhq.verifier.bingo.model.BingoDrop;
import com.clanhq.verifier.bingo.model.BingoItem;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.ByteArrayInputStream;
import java.time.Instant;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import net.runelite.client.ui.DrawManager;
import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;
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
    public void appendsBannerBelowLosslessFullSizeFrameIncludingChat() throws Exception
    {
        int width = 1920;
        int height = 1080;
        BufferedImage source = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = source.createGraphics();
        graphics.setColor(Color.BLUE);
        graphics.fillRect(0, 0, width, height);
        graphics.setColor(Color.WHITE);
        graphics.drawString("Valuable drop: Abyssal whip", 8, height - 4);
        graphics.drawLine(0, height - 1, width - 1, height - 1);
        graphics.dispose();
        BingoScreenshotService service = new BingoScreenshotService(null, null, drop::getRsn);
        BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB);
        BufferedImage banner = BingoDropBanner.render(width, drop, "Summer Bingo", "My Team", icon);

        byte[] encoded = service.render(source, drop, "Summer Bingo", "My Team", icon);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(encoded));

        assertEquals((byte) 0x89, encoded[0]);
        assertEquals('P', encoded[1]);
        assertEquals(width, decoded.getWidth());
        assertEquals(height + banner.getHeight(), decoded.getHeight());
        assertArrayEquals(source.getRGB(0, 0, width, height, null, 0, width),
            decoded.getRGB(0, 0, width, height, null, 0, width));
        assertArrayEquals(banner.getRGB(0, 0, width, banner.getHeight(), null, 0, width),
            decoded.getRGB(0, height, width, banner.getHeight(), null, 0, width));
    }

    @Test
    public void fixedModeBannerWrapsLongNamesAndHandlesAnUnloadedSprite()
    {
        BufferedImage icon = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        BufferedImage solo = BingoDropBanner.render(765, drop, "Summer Bingo", null, null);
        BufferedImage pending = BingoDropBanner.render(765, drop, "Summer Bingo", null, icon);
        assertArrayEquals(solo.getRGB(0, 0, 765, solo.getHeight(), null, 0, 765),
            pending.getRGB(0, 0, 765, pending.getHeight(), null, 0, 765));

        Arrays.fill(((DataBufferInt) icon.getRaster().getDataBuffer()).getData(), Color.MAGENTA.getRGB());
        BufferedImage loaded = BingoDropBanner.render(765, drop, "Summer Bingo", null, icon);
        assertEquals(Color.MAGENTA.getRGB(), loaded.getRGB(48, loaded.getHeight() / 2));

        BufferedImage longTeam = BingoDropBanner.render(765, drop, "Summer Bingo",
            "The team whose name needs several lines in a fixed mode game window", icon);
        assertEquals(765, longTeam.getWidth());
        assertTrue(longTeam.getHeight() > solo.getHeight());
    }

    @Test
    public void usesFullSizeJpegWhenLosslessImageExceedsUploadLimit() throws Exception
    {
        BufferedImage decoded = renderNoisyFrame(1600, 900);
        assertEquals(1600, decoded.getWidth());
        assertTrue(decoded.getHeight() > 900);
    }

    @Test
    public void scalesLargeJpegToFitWithoutCroppingTheFrame() throws Exception
    {
        BufferedImage decoded = renderNoisyFrame(3200, 1800);
        int width = decoded.getWidth();
        assertTrue(width < 3200);
        int height = (int) Math.round(width * 9.0 / 16);
        BufferedImage banner = BingoDropBanner.render(width, drop, "Summer Bingo", null, null);
        assertEquals(height + banner.getHeight(), decoded.getHeight());
        assertTrue(new Color(decoded.getRGB(0, 0)).getRed() > 230);
        assertTrue(new Color(decoded.getRGB(width - 1, height - 2)).getBlue() > 230);
    }

    private BufferedImage renderNoisyFrame(int width, int height) throws Exception
    {
        BufferedImage source = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Random noise = new Random(42);
        int[] pixels = ((DataBufferInt) source.getRaster().getDataBuffer()).getData();
        Arrays.setAll(pixels, index -> noise.nextInt());
        Graphics2D graphics = source.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, 32, 32);
        graphics.setColor(Color.BLUE);
        graphics.fillRect(width - 32, height - 32, 32, 32);
        graphics.dispose();
        BingoScreenshotService service = new BingoScreenshotService(null, null, drop::getRsn);
        byte[] encoded = service.render(source, drop, "Summer Bingo", null, null);
        assertEquals((byte) 0xff, encoded[0]);
        assertEquals((byte) 0xd8, encoded[1]);
        assertTrue(encoded.length <= 4 * 1024 * 1024);
        return ImageIO.read(new ByteArrayInputStream(encoded));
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
            CompletableFuture<byte[]> samePlayer = service.capture(drop, "Summer Bingo", null, null);
            draws.processDrawComplete(() -> image);
            assertNotNull(samePlayer.get(5, TimeUnit.SECONDS));

            CompletableFuture<byte[]> switchedPlayer = service.capture(drop, "Summer Bingo", null, null);
            player.set("Second Iron");
            draws.processDrawComplete(() -> image);
            assertNull(switchedPlayer.get(5, TimeUnit.SECONDS));

            player.set(null);
            CompletableFuture<byte[]> loggedOut = service.capture(drop, "Summer Bingo", null, null);
            draws.processDrawComplete(() -> image);
            assertNull(loggedOut.get(5, TimeUnit.SECONDS));
        }
        finally
        {
            executor.shutdownNow();
        }
    }
}
