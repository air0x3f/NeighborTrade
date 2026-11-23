package com.neighbortrade.module.product.service;

import java.io.IOException;
import java.util.Optional;

/**
 * Storage boundary for product images. Implementations must resolve object
 * keys against a server-owned root and must never accept a client-supplied
 * filesystem path.
 */
public interface ProductImageStorage {

    Optional<StoredImageContent> load(String storageProvider, String bucketName, String objectKey);

    /**
     * Stores immutable bytes under a server-generated object key. Existing
     * keys must not be overwritten.
     */
    void store(String objectKey, byte[] bytes) throws IOException;

    /**
     * Deletes one object. Missing objects are treated as already deleted.
     */
    void delete(String objectKey) throws IOException;

    record StoredImageContent(byte[] bytes) {
    }
}