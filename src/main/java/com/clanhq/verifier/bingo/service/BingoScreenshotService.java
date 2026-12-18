package com.clanhq.verifier.bingo.service;

import com.clanhq.verifier.bingo.model.BingoDrop;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.function.Supplier;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import net.runelite.client.ui.DrawManager;

public final class BingoScreenshotService
{
    // Keep normal and ultrawide frames up to a 4K pixel budget at native resolution.
    private static final int MAX_FRAME_PIXELS = 3840 * 2160;
    private static final int MAX_FRAME_SIDE = 8192;
    private static final int MAX_UPLOAD_BYTES = 4 * 1024 * 1024;
    private final DrawManager drawManager;
    private final ScheduledExecutorService executor;
    private final Supplier<String> loggedInRsn;

    public BingoScreenshotService(
        DrawManager drawManager,
        ScheduledExecutorService executor,
        Supplier<String> loggedInRsn)
    {
        this.drawManager = drawManager;
        this.executor = executor;
        this.loggedInRsn = loggedInRsn;
    }

    public CompletableFuture<byte[]> capture(
        BingoDrop drop,
        String eventName,
        String teamName,
        BufferedImage icon)
    {
        CompletableFuture<Image> frame = new CompletableFuture<>();
        // A manually confirmed drop may belong to a character who has logged out.
        drawManager.requestNextFrameListener(image ->
            frame.complete(drop.getRsn().equals(loggedInRsn.get()) ? image : null));
        return frame.thenApplyAsync(image ->
        {
            if (image == null)
            {
                return null;
            }
            try
            {
                return render(image, drop, eventName, teamName, icon);
            }
            catch (IOException exception)
            {
                throw new CompletionException(exception);
            }
        }, executor);
    }

    byte[] render(Image image, BingoDrop drop, String eventName,
        String teamName, BufferedImage icon) throws IOException
    {
        int sourceWidth = image.getWidth(null);
        int sourceHeight = image.getHeight(null);
        if (sourceWidth <= 0 || sourceHeight <= 0)
        {
            throw new IOException("RuneLite screenshot was unavailable");
        }
        double scale = Math.min(1.0, Math.min(
            Math.sqrt((double) MAX_FRAME_PIXELS / sourceWidth / sourceHeight),
            (double) MAX_FRAME_SIDE / Math.max(sourceWidth, sourceHeight)));
        BufferedImage screenshot = compose(image, scale, drop, eventName, teamName, icon);
        // PNG quality controls compression effort only. The pixels stay lossless.
        byte[] encoded = encode(screenshot, "png", 0.35f);
        if (encoded == null)
        {
            encoded = encode(screenshot, "jpg", 0.96f);
        }
        if (encoded == null)
        {
            encoded = encode(screenshot, "jpg", 0.90f);
        }
        // Scale only after trying both JPEG settings at full size. Always resample
        // the original frame and draw fresh banner text at the output resolution.
        for (int retry = 0; encoded == null && retry < 4; retry++)
        {
            scale *= 0.8;
            screenshot = compose(image, scale, drop, eventName, teamName, icon);
            encoded = encode(screenshot, "jpg", 0.90f);
        }
        if (encoded == null)
        {
            throw new IOException("Bingo screenshot exceeds the upload limit");
        }
        return encoded;
    }

    private static BufferedImage compose(Image image, double scale, BingoDrop drop,
        String eventName, String teamName, BufferedImage icon)
    {
        int width = Math.max(1, (int) Math.round(image.getWidth(null) * scale));
        int height = Math.max(1, (int) Math.round(image.getHeight(null) * scale));
        BufferedImage banner = BingoDropBanner.render(width, drop, eventName, teamName, icon);
        BufferedImage screenshot = new BufferedImage(width, height + banner.getHeight(),
            BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = screenshot.createGraphics();
        try
        {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.drawImage(image, 0, 0, width, height, null);
            graphics.drawImage(banner, 0, height, null);
        }
        finally
        {
            graphics.dispose();
        }
        return screenshot;
    }

    private static byte[] encode(BufferedImage image, String format, float quality) throws IOException
    {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName(format);
        if (!writers.hasNext())
        {
            throw new IOException(format + " encoder is unavailable");
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        LimitedImageOutput imageOutput = new LimitedImageOutput(output);
        try (imageOutput)
        {
            ImageWriteParam parameters = writer.getDefaultWriteParam();
            parameters.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            parameters.setCompressionQuality(quality);
            writer.setOutput(imageOutput);
            writer.write(null, new IIOImage(image, null, null), parameters);
            imageOutput.flush();
            return output.toByteArray();
        }
        catch (IOException error)
        {
            // ImageIO writers may wrap the size exception in an IIOException.
            if (imageOutput.tooLarge)
            {
                return null;
            }
            throw error;
        }
        finally
        {
            writer.dispose();
        }
    }

    // Stop an oversized encode as soon as it crosses the cap, before the
    // encoder can buffer a multi-megabyte remainder or use a disk cache.
    private static final class LimitedImageOutput extends MemoryCacheImageOutputStream
    {
        private boolean tooLarge;

        private LimitedImageOutput(ByteArrayOutputStream output)
        {
            super(output);
        }

        @Override
        public void write(int value) throws IOException
        {
            checkLength(1);
            super.write(value);
        }

        @Override
        public void write(byte[] data, int offset, int length) throws IOException
        {
            checkLength(length);
            super.write(data, offset, length);
        }

        private void checkLength(int length) throws IOException
        {
            if (getStreamPosition() + length > MAX_UPLOAD_BYTES)
            {
                tooLarge = true;
                throw new IOException("Bingo screenshot exceeds the upload limit");
            }
        }
    }
}
