-- =============================================================================
-- NeighborTrade 数据库迁移 V2
-- 主题：商品管理
--
-- 关键设计：
-- 1. audit_status（审核状态）与 listing_status（上架状态）分开。
-- 2. products 不保存“是否被预约占用”字段；有效占用完全以 reservations 为准，
--    避免商品表与预约表出现两个互相冲突的事实来源。
-- 3. 商品图片只保存对象存储 key，不依赖永久公开 URL。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE categories (
    id BIGINT UNSIGNED NOT NULL COMMENT '分类 ID；基础分类保留 1001-1999',
    parent_id BIGINT UNSIGNED NULL COMMENT '父分类 ID；顶级分类为 NULL',
    category_code VARCHAR(64) NOT NULL COMMENT '稳定的分类编码',
    name VARCHAR(100) NOT NULL COMMENT '分类名称',
    description VARCHAR(500) NULL COMMENT '分类说明',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示排序，越小越靠前',
    is_active TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否启用',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_categories_category_code (category_code),
    KEY idx_categories_parent_sort (parent_id, sort_order),
    KEY idx_categories_active_sort (is_active, sort_order),
    CONSTRAINT fk_categories_parent
        FOREIGN KEY (parent_id) REFERENCES categories (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_categories_not_self
        CHECK (parent_id IS NULL OR parent_id <> id),
    CONSTRAINT chk_categories_is_active
        CHECK (is_active IN (0, 1)),
    CONSTRAINT chk_categories_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='商品分类表；支持父子层级，循环引用由应用层额外校验';

CREATE TABLE products (
    id BIGINT UNSIGNED NOT NULL COMMENT '商品 ID，由应用层生成',
    seller_id BIGINT UNSIGNED NOT NULL COMMENT '发布用户 ID',
    category_id BIGINT UNSIGNED NOT NULL COMMENT '分类 ID',
    title VARCHAR(200) NOT NULL COMMENT '商品名称',
    description TEXT NOT NULL COMMENT '商品描述',
    price DECIMAL(10,2) NOT NULL COMMENT '商品价格，单位元',
    condition_code VARCHAR(20) NOT NULL COMMENT '商品成色',
    defects TEXT NULL COMMENT '瑕疵情况；无瑕疵时为 NULL',
    usage_description TEXT NULL COMMENT '使用情况说明',
    repair_history TEXT NULL COMMENT '维修记录；无维修时为 NULL',
    province_code CHAR(6) NOT NULL COMMENT '省级行政区划代码',
    city_code CHAR(6) NOT NULL COMMENT '市级行政区划代码',
    district_code CHAR(6) NOT NULL COMMENT '区县行政区划代码',
    location_text VARCHAR(255) NOT NULL COMMENT '展示用地区文本',
    audit_status VARCHAR(20) NOT NULL DEFAULT 'PENDING' COMMENT '审核状态',
    listing_status VARCHAR(20) NOT NULL DEFAULT 'DRAFT' COMMENT '上架状态',
    published_at DATETIME(3) NULL COMMENT '最近一次上架时间（UTC）',
    delisted_at DATETIME(3) NULL COMMENT '最近一次下架时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    KEY idx_products_seller_created (seller_id, created_at),
    KEY idx_products_browse (audit_status, listing_status, category_id, created_at),
    KEY idx_products_region (province_code, city_code, district_code),
    KEY idx_products_category_price (category_id, price),
    KEY idx_products_listing_created (listing_status, created_at),
    KEY idx_products_title (title),
    FULLTEXT KEY ft_products_search (title, description) WITH PARSER ngram,
    CONSTRAINT fk_products_seller
        FOREIGN KEY (seller_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_products_category
        FOREIGN KEY (category_id) REFERENCES categories (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_products_price
        CHECK (price >= 0),
    CONSTRAINT chk_products_condition
        CHECK (condition_code IN ('NEW', 'LIKE_NEW', 'GOOD', 'FAIR', 'POOR')),
    CONSTRAINT chk_products_audit_status
        CHECK (audit_status IN ('PENDING', 'APPROVED', 'REJECTED')),
    CONSTRAINT chk_products_listing_status
        CHECK (listing_status IN ('DRAFT', 'LISTED', 'DELISTED', 'SOLD')),
    CONSTRAINT chk_products_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='商品主表；预约占用不在此表维护';

CREATE TABLE product_images (
    id BIGINT UNSIGNED NOT NULL COMMENT '商品图片 ID，由应用层生成',
    product_id BIGINT UNSIGNED NOT NULL COMMENT '商品 ID',
    storage_provider VARCHAR(32) NOT NULL DEFAULT 'OBJECT_STORAGE' COMMENT '存储提供方标识',
    bucket_name VARCHAR(128) NULL COMMENT '对象存储桶名称；本地存储可为空',
    object_key VARCHAR(512) NOT NULL COMMENT '对象存储 key，不保存公开 URL',
    original_filename VARCHAR(255) NULL COMMENT '原始文件名，仅用于展示',
    mime_type VARCHAR(127) NOT NULL COMMENT 'MIME 类型，如 image/jpeg',
    file_size_bytes BIGINT UNSIGNED NOT NULL COMMENT '文件大小（字节）',
    width_px INT UNSIGNED NULL COMMENT '图片宽度（像素）',
    height_px INT UNSIGNED NULL COMMENT '图片高度（像素）',
    sort_order INT UNSIGNED NOT NULL DEFAULT 0 COMMENT '展示顺序',
    is_cover TINYINT(1) NOT NULL DEFAULT 0 COMMENT '是否封面图',
    cover_product_id BIGINT UNSIGNED
        GENERATED ALWAYS AS (CASE WHEN is_cover = 1 THEN product_id ELSE NULL END) STORED
        COMMENT '生成列：用于保证每个商品最多一张封面图',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_images_sort (product_id, sort_order),
    UNIQUE KEY uk_product_images_object (product_id, object_key),
    UNIQUE KEY uk_product_images_cover (cover_product_id),
    KEY idx_product_images_product (product_id, sort_order),
    CONSTRAINT fk_product_images_product
        FOREIGN KEY (product_id) REFERENCES products (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_product_images_is_cover
        CHECK (is_cover IN (0, 1)),
    CONSTRAINT chk_product_images_file_size
        CHECK (file_size_bytes > 0),
    CONSTRAINT chk_product_images_dimensions
        CHECK ((width_px IS NULL AND height_px IS NULL)
            OR (width_px IS NOT NULL AND height_px IS NOT NULL
                AND width_px > 0 AND height_px > 0)),
    CONSTRAINT chk_product_images_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='商品图片；每商品最多一张封面由生成列唯一索引保证';

CREATE TABLE product_audits (
    id BIGINT UNSIGNED NOT NULL COMMENT '审核记录 ID，由应用层生成',
    product_id BIGINT UNSIGNED NOT NULL COMMENT '商品 ID',
    auditor_id BIGINT UNSIGNED NOT NULL COMMENT '审核员用户 ID',
    audit_round INT UNSIGNED NOT NULL DEFAULT 1 COMMENT '第几轮审核，从 1 开始',
    decision VARCHAR(20) NOT NULL COMMENT '审核结论',
    audit_note VARCHAR(1000) NULL COMMENT '审核意见',
    product_updated_at DATETIME(3) NOT NULL COMMENT '审核时商品 updated_at 快照',
    decided_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '审核时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录创建时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_product_audits_round (product_id, audit_round),
    KEY idx_product_audits_product_time (product_id, decided_at),
    KEY idx_product_audits_auditor (auditor_id, decided_at),
    CONSTRAINT fk_product_audits_product
        FOREIGN KEY (product_id) REFERENCES products (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_product_audits_auditor
        FOREIGN KEY (auditor_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT chk_product_audits_decision
        CHECK (decision IN ('APPROVED', 'REJECTED')),
    CONSTRAINT chk_product_audits_round
        CHECK (audit_round >= 1),
    CONSTRAINT chk_product_audits_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='商品审核历史；追加写入，不覆盖旧审核结论';