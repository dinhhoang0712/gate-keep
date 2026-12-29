package com.ticketing.catalog.application.service;

import com.ticketing.shared.storage.StorageProperties;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * Validates an uploaded image by decoding it (header first, so the pixel limit is enforced before any pixel buffer is
 * allocated) and produces two JPEG renditions: a banner (fits 1600x900) and a thumbnail (fits 480x270). Re-encoding
 * drops EXIF/ICC and any trailing payload. Images are never upscaled and the aspect ratio is never distorted.
 */
public class ImageNormalizer {

    public static final class InvalidImageException extends RuntimeException {
        public InvalidImageException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public record Rendition(byte[] bytes, int width, int height) {
    }

    public record Result(Rendition banner, Rendition thumbnail) {
    }

    private final StorageProperties.Image limits;

    public ImageNormalizer(StorageProperties.Image limits) {
        this.limits = limits;
    }

    public Result normalize(byte[] data) {
        BufferedImage source;
        try (var input = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            var readers = ImageIO.getImageReaders(input);
            if (!readers.hasNext()) throw new IOException("unknown format");
            var reader = readers.next();
            try {
                reader.setInput(input, true, true);
                String format = reader.getFormatName();
                if (!(format.equalsIgnoreCase("png") || format.equalsIgnoreCase("jpeg"))) throw new IOException("unsupported format");
                long w = reader.getWidth(0);
                long h = reader.getHeight(0);
                if (w < 1 || h < 1 || w * h > limits.getMaxPixels()) throw new IOException("too many pixels");
                source = reader.read(0);
                if (source == null) throw new IOException("undecodable");
            } finally {
                reader.dispose();
            }
        } catch (IOException | RuntimeException e) {
            throw new InvalidImageException("invalid image", e);
        }
        BufferedImage rgb = flatten(source);
        try {
            return new Result(
                    render(rgb, limits.getBannerWidth(), limits.getBannerHeight()),
                    render(rgb, limits.getThumbnailWidth(), limits.getThumbnailHeight()));
        } catch (IOException e) {
            throw new InvalidImageException("cannot encode image", e);
        }
    }

    private static BufferedImage flatten(BufferedImage src) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_RGB);
        var g = out.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, out.getWidth(), out.getHeight());
            g.drawImage(src, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private Rendition render(BufferedImage src, int maxW, int maxH) throws IOException {
        double scale = Math.min(1.0, Math.min((double) maxW / src.getWidth(), (double) maxH / src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * scale));
        int h = Math.max(1, (int) Math.round(src.getHeight() * scale));
        BufferedImage current = src;
        // Halve repeatedly while more than twice the target, then one final bicubic pass: much better quality than one big step.
        while (current.getWidth() / 2 >= w && current.getHeight() / 2 >= h && (w != current.getWidth())) {
            current = resample(current, current.getWidth() / 2, current.getHeight() / 2);
        }
        if (current.getWidth() != w || current.getHeight() != h) current = resample(current, w, h);
        return new Rendition(encodeJpeg(current), w, h);
    }

    private static BufferedImage resample(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = out.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, w, h, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    private byte[] encodeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (var buffer = new ByteArrayOutputStream(); var out = new MemoryCacheImageOutputStream(buffer)) {
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(limits.getJpegQualityPercent() / 100f);
            writer.setOutput(out);
            writer.write(null, new IIOImage(image, null, null), param);
            out.flush();
            return buffer.toByteArray();
        } finally {
            writer.dispose();
        }
    }
}
