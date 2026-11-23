package com.neighbortrade.module.product.service;

import com.neighbortrade.common.api.ErrorCode;
import com.neighbortrade.common.exception.ApiException;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Locale;
import java.util.Optional;

/**
 * Validates actual image bytes without decoding them before the dimension
 * guard. A correct file header is never sufficient on its own.
 */
@Service
public class ImageValidationService {

    public static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;
    public static final int MAX_DIMENSION = 8_192;
    public static final long MAX_PIXELS = 20_000_000L;

    private final ImageEncoder encoder;

    public ImageValidationService() {
        this(new ImageIoEncoder());
    }

    ImageValidationService(ImageEncoder encoder) {
        this.encoder = encoder;
    }

    public ValidatedImage validate(byte[] content) {
        if (content == null || content.length == 0) {
            throw invalid("image file is empty");
        }
        if (content.length > MAX_IMAGE_BYTES) {
            throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE, "image file exceeds 10 MiB");
        }

        String detected = ImageFormatDetector.detect(content)
                .orElseThrow(() -> invalid("only JPEG and PNG images are accepted"));

        try (ImageInputStream input = ImageIO.createImageInputStream(new ByteArrayInputStream(content))) {
            if (input == null) {
                throw invalid("image cannot be read");
            }
            ImageReader reader = selectReader(input, detected);
            if (reader == null) {
                throw invalid("image format is not supported");
            }
            try {
                reader.setInput(input, true, true);
                int width;
                int height;
                try {
                    // These calls only parse the image header. They do not
                    // allocate the full decoded pixel buffer.
                    width = reader.getWidth(0);
                    height = reader.getHeight(0);
                } catch (IOException | RuntimeException ex) {
                    throw invalid("image header cannot be read");
                }
                validateDimensions(width, height);

                BufferedImage decoded;
                try {
                    decoded = reader.read(0);
                } catch (IOException | RuntimeException ex) {
                    throw invalid("image cannot be decoded");
                }
                if (decoded == null
                        || decoded.getWidth() != width
                        || decoded.getHeight() != height) {
                    throw invalid("image cannot be decoded");
                }

                ByteArrayOutputStream normalized = new ByteArrayOutputStream();
                try {
                    encoder.encode(decoded, "image/png".equals(detected) ? "png" : "jpeg", normalized);
                } catch (IOException | RuntimeException ex) {
                    throw invalid("image cannot be re-encoded");
                }

                byte[] safeBytes = normalized.toByteArray();
                if (safeBytes.length == 0 || safeBytes.length > MAX_IMAGE_BYTES) {
                    throw new ApiException(ErrorCode.PAYLOAD_TOO_LARGE, "normalized image exceeds 10 MiB");
                }
                return new ValidatedImage(safeBytes, detected, width, height, sha256(safeBytes));
            } finally {
                reader.dispose();
            }
        } catch (IOException ex) {
            throw invalid("image cannot be read");
        }
    }

    private static ImageReader selectReader(ImageInputStream input, String detected) throws IOException {
        Iterator<ImageReader> readers = ImageIO.getImageReaders(input);
        String expectedFormat = "image/png".equals(detected) ? "png" : "jpeg";
        while (readers.hasNext()) {
            ImageReader reader = readers.next();
            String format = reader.getFormatName() == null
                    ? ""
                    : reader.getFormatName().toLowerCase(Locale.ROOT);
            if (expectedFormat.equals(format) || ("jpeg".equals(expectedFormat) && "jpg".equals(format))) {
                return reader;
            }
            reader.dispose();
        }
        return null;
    }

    private static void validateDimensions(int width, int height) {
        if (width <= 0 || height <= 0) {
            throw invalid("image dimensions are invalid");
        }
        if (width > MAX_DIMENSION || height > MAX_DIMENSION) {
            throw invalid("image dimensions are too large");
        }
        if ((long) width * height > MAX_PIXELS) {
            throw invalid("image pixel count is too large");
        }
    }

    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.VALIDATION_ERROR, message);
    }

    private static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }

    @FunctionalInterface
    interface ImageEncoder {
        void encode(BufferedImage image, String format, ByteArrayOutputStream output) throws IOException;
    }

    private static final class ImageIoEncoder implements ImageEncoder {
        @Override
        public void encode(BufferedImage image, String format, ByteArrayOutputStream output) throws IOException {
            if (!ImageIO.write(image, format, output)) {
                throw new IOException("No ImageIO writer for " + format);
            }
        }
    }

    public record ValidatedImage(
            byte[] bytes,
            String mimeType,
            int width,
            int height,
            String sha256
    ) {
        public int size() {
            return bytes.length;
        }

        public Optional<String> extension() {
            return Optional.of("image/png".equals(mimeType) ? "png" : "jpg");
        }
    }
}