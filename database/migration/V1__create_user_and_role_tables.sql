-- =============================================================================
-- NeighborTrade 数据库迁移 V1
-- 主题：用户与权限
-- 目标数据库：MySQL 8.4 LTS / InnoDB / utf8mb4 / utf8mb4_0900_ai_ci
--
-- 设计约定：
-- 1. 业务实体主键由应用层生成，不使用 AUTO_INCREMENT。
-- 2. 基础角色使用保留 ID 1/2/3，业务 ID 生成器必须避开 1-999 保留段。
-- 3. 用户不做物理删除，通过 status 表达停用、封禁等状态，保留历史引用。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

CREATE TABLE users (
    id BIGINT UNSIGNED NOT NULL COMMENT '用户 ID，由应用层生成',
    username VARCHAR(50) NOT NULL COMMENT '登录名，大小写不敏感唯一',
    email VARCHAR(254) NULL COMMENT '邮箱，可为空；与手机号至少填写一个',
    phone VARCHAR(32) NULL COMMENT '手机号，可为空；与邮箱至少填写一个',
    password_hash VARCHAR(255) NOT NULL COMMENT '密码哈希，禁止保存明文密码',
    display_name VARCHAR(100) NOT NULL COMMENT '展示昵称',
    avatar_object_key VARCHAR(512) NULL COMMENT '头像对象存储 key，不保存公开 URL',
    bio VARCHAR(500) NULL COMMENT '个人简介',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE' COMMENT '账户状态',
    province_code CHAR(6) NULL COMMENT '省级行政区划代码',
    city_code CHAR(6) NULL COMMENT '市级行政区划代码',
    district_code CHAR(6) NULL COMMENT '区县行政区划代码',
    last_login_at DATETIME(3) NULL COMMENT '最近一次成功登录时间（UTC）',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_users_username (username),
    UNIQUE KEY uk_users_email (email),
    UNIQUE KEY uk_users_phone (phone),
    KEY idx_users_status_created (status, created_at),
    KEY idx_users_region (province_code, city_code, district_code),
    CONSTRAINT chk_users_status
        CHECK (status IN ('ACTIVE', 'SUSPENDED', 'BANNED', 'DEACTIVATED')),
    CONSTRAINT chk_users_contact
        CHECK (email IS NOT NULL OR phone IS NOT NULL),
    CONSTRAINT chk_users_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='用户主表；不物理删除，状态变化保留历史';

CREATE TABLE roles (
    id BIGINT UNSIGNED NOT NULL COMMENT '角色 ID；基础角色保留 1/2/3',
    role_code VARCHAR(32) NOT NULL COMMENT '角色编码，如 USER/AUDITOR/ADMIN',
    role_name VARCHAR(64) NOT NULL COMMENT '角色名称',
    description VARCHAR(255) NULL COMMENT '角色说明',
    is_system TINYINT(1) NOT NULL DEFAULT 1 COMMENT '是否系统内置角色',
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_roles_role_code (role_code),
    CONSTRAINT chk_roles_is_system
        CHECK (is_system IN (0, 1)),
    CONSTRAINT chk_roles_id_positive
        CHECK (id > 0)
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='角色定义表';

CREATE TABLE user_roles (
    user_id BIGINT UNSIGNED NOT NULL COMMENT '用户 ID',
    role_id BIGINT UNSIGNED NOT NULL COMMENT '角色 ID',
    granted_by BIGINT UNSIGNED NULL COMMENT '授予该角色的管理员用户 ID；系统初始化可为空',
    granted_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '授予时间（UTC）',
    PRIMARY KEY (user_id, role_id),
    KEY idx_user_roles_role (role_id),
    KEY idx_user_roles_granted_by (granted_by),
    CONSTRAINT fk_user_roles_user
        FOREIGN KEY (user_id) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_user_roles_role
        FOREIGN KEY (role_id) REFERENCES roles (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_user_roles_granted_by
        FOREIGN KEY (granted_by) REFERENCES users (id)
        ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB
  DEFAULT CHARSET=utf8mb4
  COLLATE=utf8mb4_0900_ai_ci
  COMMENT='用户与角色多对多关联；授予记录不随用户删除而丢失';