package com.neighbortrade.module.product.service;

import com.neighbortrade.common.exception.ApiException;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ImageValidationServiceTest {

    private static final ImageValidationService SERVICE = new ImageValidationService();

    @Test
    void normalPngAndJpegAreAccepted() throws IOException {
        ImageValidationService.ValidatedImage png = SERVICE.validate(image("png"));
        ImageValidationService.ValidatedImage jpeg = SERVICE.validate(image("jpeg"));

        assertThat(png.mimeType()).isEqualTo("image/png");
        assertThat(png.width()).isEqualTo(2);
        assertThat(png.height()).isEqualTo(2);
        assertThat(png.size()).isPositive();
        assertThat(jpeg.mimeType()).isEqualTo("image/jpeg");
        assertThat(jpeg.width()).isEqualTo(2);
        assertThat(jpeg.height()).isEqualTo(2);
    }

    @Test
    void widthHeightAndPixelLimitsAreCheckedBeforeDecode() {
        assertRejected(pngHeader(ImageValidationService.MAX_DIMENSION + 1, 1),
                "image dimensions are too large");
        assertRejected(pngHeader(1, ImageValidationService.MAX_DIMENSION + 1),
                "image dimensions are too large");
        assertRejected(pngHeader(5_000, 5_000), "image pixel count is too large");
    }

    @Test
    void headerDeclaredDimensionsWithIncompleteDataAreRejected() {
        assertRejected(pngHeader(2, 2), "image cannot be decoded");
    }

    @Test
    void damagedAndTruncatedFilesAreRejected() {
        assertRejected(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47}, "only JPEG and PNG images are accepted");
        byte[] truncated = pngHeader(2, 2);
        assertRejected(java.util.Arrays.copyOf(truncated, truncated.length - 8), "image cannot be decoded");
    }

    @Test
    void reencodeFailureIsReportedAsValidationError() throws IOException {
        ImageValidationService failing = new ImageValidationService((image, format, output) -> {
            throw new IOException("forced encoder failure");
        });

        assertThatThrownBy(() -> failing.validate(image("png")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("image cannot be re-encoded");
    }

    private static void assertRejected(byte[] bytes, String message) {
        assertThatThrownBy(() -> SERVICE.validate(bytes))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining(message);
    }

    private static byte[] image(String format) throws IOException {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(image, format, output)) {
            throw new IOException("No writer for " + format);
        }
        return output.toByteArray();
    }

    /**
     * Builds a PNG containing only a valid IHDR and IEND. The dimensions are
     * available to ImageReader, but the pixel data is absent.
     */
    private static byte[] pngHeader(int width, int height) {
        try {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            output.write(new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A});
            ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
            DataOutputStream data = new DataOutputStream(ihdr);
            data.writeInt(width);
            data.writeInt(height);
            data.writeByte(8);  // bit depth
            data.writeByte(2);  // RGB
            data.writeByte(0);  // compression
            data.writeByte(0);  // filter
            data.writeByte(0);  // interlace
            writeChunk(output, "IHDR", ihdr.toByteArray());
            writeChunk(output, "IEND", new byte[0]);
            return output.toByteArray();
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static void writeChunk(ByteArrayOutputStream output, String type, byte[] data) throws IOException {
        DataOutputStream chunk = new DataOutputStream(output);
        chunk.writeInt(data.length);
        byte[] typeBytes = type.getBytes(StandardCharsets.US_ASCII);
        chunk.write(typeBytes);
        chunk.write(data);
        CRC32 crc = new CRC32();
        crc.update(typeBytes);
        crc.update(data);
        chunk.writeInt((int) crc.getValue());
    }
}