package com.cainanbt.softwares.controleja.services.support;

import com.sun.management.ThreadMXBean;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SupportImageSanitizerTest {
    private static final int INFLATED = 50 * 1024 * 1024;

    private final SupportImageSanitizer sanitizer = new SupportImageSanitizer();

    @Test
    void neverInflatesCompressedTextOfRgbPng() throws IOException {
        assertIgnoresText(new BufferedImage(5, 5, BufferedImage.TYPE_INT_RGB));
    }

    @Test
    void neverInflatesCompressedTextOfIndexedPngAndKeepsTransparency() throws IOException {
        var palette = new IndexColorModel(8, 2, new byte[]{0, 10}, new byte[]{0, 20}, new byte[]{0, 30}, 0);
        var image = assertIgnoresText(new BufferedImage(5, 5, BufferedImage.TYPE_BYTE_INDEXED, palette));
        assertEquals(0, image.getRGB(0, 0) >>> 24);
    }

    private BufferedImage assertIgnoresText(BufferedImage source) throws IOException {
        var output = new ByteArrayOutputStream();
        ImageIO.write(source, "png", output);
        byte[] bomb = withCompressedText(output.toByteArray());
        var threads = (ThreadMXBean) ManagementFactory.getThreadMXBean();

        long before = threads.getCurrentThreadAllocatedBytes();
        var result = sanitizer.sanitize(bomb);
        long allocated = threads.getCurrentThreadAllocatedBytes() - before;

        assertTrue(allocated < INFLATED / 2, "alocou " + allocated);
        return ImageIO.read(new ByteArrayInputStream(result.content()));
    }

    /** Insere um zTXt logo depois do IHDR (33 bytes iniciais). */
    private static byte[] withCompressedText(byte[] png) throws IOException {
        var data = new ByteArrayOutputStream();
        data.write("zTXtComment\0\0".getBytes(StandardCharsets.US_ASCII));
        try (var deflater = new DeflaterOutputStream(data)) {
            byte[] block = new byte[1024 * 1024];
            for (int i = 0; i < INFLATED / block.length; i++) {
                deflater.write(block);
            }
        }
        byte[] chunk = data.toByteArray();
        var crc = new CRC32();
        crc.update(chunk);
        return ByteBuffer.allocate(png.length + chunk.length + 8)
                .put(png, 0, 33)
                .putInt(chunk.length - 4).put(chunk).putInt((int) crc.getValue())
                .put(png, 33, png.length - 33)
                .array();
    }
}
