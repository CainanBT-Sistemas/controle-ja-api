package com.cainanbt.softwares.controleja.services.support;

import com.cainanbt.softwares.controleja.exceptions.models.BadRequestException;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import javax.imageio.stream.MemoryCacheImageInputStream;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;

/** Confere a imagem pelo conteudo e regrava apenas os pixels, sem EXIF, localizacao ou dados extras. */
@Component
public class SupportImageSanitizer {
    public static final int MAX_BYTES = 2 * 1024 * 1024;
    private static final long MAX_PIXELS = 16_000_000L;
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    public record Image(String contentType, byte[] content) {
    }

    /** Sincronizado: uma decodificacao por vez mantem a memoria do servidor unico sob controle. */
    public synchronized Image sanitize(byte[] input) {
        if (input.length > MAX_BYTES) {
            throw invalid("Cada imagem deve ter até 2 MB.");
        }
        boolean jpeg = input.length > 3 && input[0] == (byte) 0xFF && input[1] == (byte) 0xD8
                && input[2] == (byte) 0xFF;
        boolean png = input.length > PNG.length
                && java.util.Arrays.equals(input, 0, PNG.length, PNG, 0, PNG.length);
        if (!jpeg && !png) {
            throw invalid("Use uma imagem JPEG ou PNG.");
        }
        try {
            BufferedImage image = decode(input, jpeg ? "jpeg" : "png");
            if (jpeg) {
                return new Image("image/jpeg", writeJpeg(upright(image, orientation(input))));
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            try (ImageOutputStream stream = new MemoryCacheImageOutputStream(output)) {
                ImageIO.write(image, "png", stream);
            }
            return new Image("image/png", output.toByteArray());
        } catch (IOException | RuntimeException exception) {
            if (exception instanceof BadRequestException badRequest) {
                throw badRequest;
            }
            throw invalid("Não foi possível ler a imagem.");
        }
    }

    private BufferedImage decode(byte[] input, String format) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReadersByFormatName(format);
        ImageReader reader = readers.next();
        try (ImageInputStream stream = new MemoryCacheImageInputStream(new ByteArrayInputStream(input))) {
            // Ignora metadados: um texto compactado no PNG nunca e descompactado (estouro de memoria).
            reader.setInput(stream, true, true);
            // Le so o cabecalho antes de alocar os pixels (imagem pequena que descompacta gigante).
            if ((long) reader.getWidth(0) * reader.getHeight(0) > MAX_PIXELS) {
                throw invalid("A resolução da imagem é grande demais.");
            }
            return reader.read(0);
        } finally {
            reader.dispose();
        }
    }

    private byte[] writeJpeg(BufferedImage image) throws IOException {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        try (ImageOutputStream stream = new MemoryCacheImageOutputStream(output)) {
            writer.setOutput(stream);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(0.9f);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return output.toByteArray();
    }

    /** Aplica a orientacao do EXIF, que deixa de existir na regravacao. */
    private BufferedImage upright(BufferedImage image, int orientation) {
        int w = image.getWidth();
        int h = image.getHeight();
        AffineTransform transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> null;
        };
        if (transform == null) {
            return image;
        }
        BufferedImage result = new BufferedImage(orientation > 4 ? h : w, orientation > 4 ? w : h,
                BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = result.createGraphics();
        graphics.drawImage(image, transform, null);
        graphics.dispose();
        return result;
    }

    private int orientation(byte[] jpeg) {
        try {
            ByteBuffer data = ByteBuffer.wrap(jpeg);
            int position = 2;
            while (position + 4 <= jpeg.length && jpeg[position] == (byte) 0xFF) {
                int marker = jpeg[position + 1] & 0xFF;
                int length = data.getShort(position + 2) & 0xFFFF;
                if (marker == 0xDA) {
                    break;
                }
                if (marker == 0xE1 && new String(jpeg, position + 4, 4, StandardCharsets.US_ASCII).equals("Exif")) {
                    int tiff = position + 10;
                    ByteBuffer exif = ByteBuffer.wrap(jpeg, tiff, jpeg.length - tiff).slice()
                            .order(jpeg[tiff] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                    int directory = exif.getInt(4);
                    int entries = exif.getShort(directory) & 0xFFFF;
                    for (int i = 0; i < entries; i++) {
                        int entry = directory + 2 + i * 12;
                        if ((exif.getShort(entry) & 0xFFFF) == 0x0112) {
                            return exif.getShort(entry + 8);
                        }
                    }
                }
                position += 2 + length;
            }
        } catch (IndexOutOfBoundsException exception) {
            // EXIF malformado: mantem a imagem como esta.
        }
        return 1;
    }

    private static BadRequestException invalid(String detail) {
        return new BadRequestException("Imagem inválida", detail);
    }
}
