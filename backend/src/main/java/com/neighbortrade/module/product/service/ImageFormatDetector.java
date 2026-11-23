package com.neighbortrade.module.product.service;

import java.util.Optional;

/**
 * Content-based detection for the only image formats accepted by stage 0.
 * The database mime_type is never trusted as the source of truth.
 */
public final class ImageFormatDetector {

    private static final byte[] PNG_SIGNATURE = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A
    };

    private ImageFormatDetector() {
    }

    public static Optional<String> detect(byte[] content) {
        if (content == null || content.length == 0) {
            return Optional.empty();
        }
        if (content.length >= PNG_SIGNATURE.length && startsWith(content, PNG_SIGNATURE)) {
            return Optional.of("image/png");
        }
        if (content.length >= 3
                && (content[0] & 0xFF) == 0xFF
                && (content[1] & 0xFF) == 0xD8
                && (content[2] & 0xFF) == 0xFF) {
            return Optional.of("image/jpeg");
        }
        return Optional.empty();
    }

    private static boolean startsWith(byte[] content, byte[] signature) {
        for (int i = 0; i < signature.length; i++) {
            if (content[i] != signature[i]) {
                return false;
            }
        }
        return true;
    }
}