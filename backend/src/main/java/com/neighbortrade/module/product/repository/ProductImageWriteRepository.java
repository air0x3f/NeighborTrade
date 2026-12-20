package com.neighbortrade.module.product.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * JDBC operations for product_images. Callers must already hold the products
 * row lock, so all image mutations for one product are serialized.
 */
@Repository
public class ProductImageWriteRepository {

    private final JdbcTemplate jdbcTemplate;

    public ProductImageWriteRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public List<ImageRow> findByProductId(Long productId) {
        return jdbcTemplate.query("""
                SELECT id, product_id, storage_provider, bucket_name, object_key,
                       mime_type, file_size_bytes, width_px, height_px, sort_order, is_cover
                FROM product_images
                WHERE product_id = ?
                ORDER BY sort_order ASC, id ASC
                """, (rs, rowNum) -> new ImageRow(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getString("storage_provider"),
                rs.getString("bucket_name"),
                rs.getString("object_key"),
                rs.getString("mime_type"),
                rs.getLong("file_size_bytes"),
                rs.getObject("width_px", Integer.class),
                rs.getObject("height_px", Integer.class),
                rs.getInt("sort_order"),
                rs.getBoolean("is_cover")), productId);
    }

    public List<ImageRow> findByObjectKeyPrefix(Long productId, String prefix) {
        return jdbcTemplate.query("""
                SELECT id, product_id, storage_provider, bucket_name, object_key,
                       mime_type, file_size_bytes, width_px, height_px, sort_order, is_cover
                FROM product_images
                WHERE product_id = ? AND object_key LIKE ?
                ORDER BY id ASC
                """, (rs, rowNum) -> new ImageRow(
                rs.getLong("id"),
                rs.getLong("product_id"),
                rs.getString("storage_provider"),
                rs.getString("bucket_name"),
                rs.getString("object_key"),
                rs.getString("mime_type"),
                rs.getLong("file_size_bytes"),
                rs.getObject("width_px", Integer.class),
                rs.getObject("height_px", Integer.class),
                rs.getInt("sort_order"),
                rs.getBoolean("is_cover")), productId, prefix + "%");
    }

    public Optional<ImageRow> findByIdAndProductId(Long imageId, Long productId) {
        return findByProductId(productId).stream()
                .filter(image -> image.id().equals(imageId))
                .findFirst();
    }

    public int countByObjectKey(Long productId, String objectKey) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_images WHERE product_id = ? AND object_key = ?",
                Integer.class, productId, objectKey);
        return count == null ? 0 : count;
    }

    public int countByProductId(Long productId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_images WHERE product_id = ?",
                Integer.class, productId);
        return count == null ? 0 : count;
    }

    public int nextSortOrder(Long productId) {
        Integer max = jdbcTemplate.queryForObject(
                "SELECT COALESCE(MAX(sort_order), -1) FROM product_images WHERE product_id = ?",
                Integer.class, productId);
        return (max == null ? -1 : max) + 1;
    }

    public boolean hasCover(Long productId) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM product_images WHERE product_id = ? AND is_cover = 1",
                Integer.class, productId);
        return count != null && count > 0;
    }

    public void insert(Long imageId,
                       Long productId,
                       String storageProvider,
                       String bucketName,
                       String objectKey,
                       String originalFilename,
                       String mimeType,
                       long fileSizeBytes,
                       int width,
                       int height,
                       int sortOrder,
                       boolean cover) {
        jdbcTemplate.update("""
                INSERT INTO product_images
                    (id, product_id, storage_provider, bucket_name, object_key,
                     original_filename, mime_type, file_size_bytes, width_px, height_px,
                     sort_order, is_cover)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, imageId, productId, storageProvider, bucketName, objectKey,
                originalFilename, mimeType, fileSizeBytes, width, height, sortOrder,
                cover ? 1 : 0);
    }

    public void delete(Long imageId, Long productId) {
        jdbcTemplate.update("DELETE FROM product_images WHERE id = ? AND product_id = ?",
                imageId, productId);
    }

    public void clearCover(Long productId) {
        jdbcTemplate.update(
                "UPDATE product_images SET is_cover = 0 WHERE product_id = ? AND is_cover = 1",
                productId);
    }

    public void setCover(Long imageId, Long productId) {
        jdbcTemplate.update(
                "UPDATE product_images SET is_cover = 1 WHERE id = ? AND product_id = ?",
                imageId, productId);
    }

    public void shiftSortOrders(Long productId, int offset) {
        jdbcTemplate.update(
                "UPDATE product_images SET sort_order = sort_order + ? WHERE product_id = ?",
                offset, productId);
    }

    public void updateSortOrder(Long imageId, Long productId, int sortOrder) {
        jdbcTemplate.update(
                "UPDATE product_images SET sort_order = ? WHERE id = ? AND product_id = ?",
                sortOrder, imageId, productId);
    }

    public void promoteLowestSortAsCover(Long productId) {
        List<Long> ids = jdbcTemplate.query("""
                SELECT id FROM product_images
                WHERE product_id = ?
                ORDER BY sort_order ASC, id ASC
                LIMIT 1
                """, (rs, rowNum) -> rs.getLong("id"), productId);
        if (!ids.isEmpty()) {
            setCover(ids.get(0), productId);
        }
    }

    public void markPendingIfApproved(Long productId) {
        jdbcTemplate.update("""
                UPDATE products
                SET trade_version=trade_version+1,audit_status = 'PENDING', updated_at = UTC_TIMESTAMP(3)
                WHERE id = ? AND audit_status = 'APPROVED'
                """, productId);
    }

    public record ImageRow(
            Long id,
            Long productId,
            String storageProvider,
            String bucketName,
            String objectKey,
            String mimeType,
            long fileSizeBytes,
            Integer widthPx,
            Integer heightPx,
            Integer sortOrder,
            boolean cover
    ) {
    }
}