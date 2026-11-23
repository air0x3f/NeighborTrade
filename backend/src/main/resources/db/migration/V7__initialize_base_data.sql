-- =============================================================================
-- NeighborTrade 数据库迁移 V7
-- 主题：基础数据初始化
--
-- 幂等策略：
--   每个 INSERT 都先按唯一业务编码判断是否已存在；重复执行不会产生重复角色
--   或重复分类，也不会覆盖运营人员后续修改的名称/排序。
--
-- 保留 ID：
--   角色 1-999；分类 1001-1999。应用层生成业务 ID 时必须避开这些区间。
-- =============================================================================

SET NAMES utf8mb4 COLLATE utf8mb4_0900_ai_ci;

-- 基础角色 -----------------------------------------------------------------
INSERT INTO roles (id, role_code, role_name, description, is_system)
SELECT 1, 'USER', '普通用户', '普通注册用户，可发布商品、发起预约和评价', 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE role_code = 'USER');

INSERT INTO roles (id, role_code, role_name, description, is_system)
SELECT 2, 'AUDITOR', '审核员', '负责商品审核、纠纷调查和证据审查', 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE role_code = 'AUDITOR');

INSERT INTO roles (id, role_code, role_name, description, is_system)
SELECT 3, 'ADMIN', '管理员', '负责平台运营、处罚复核和账户关联审查', 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM roles WHERE role_code = 'ADMIN');

-- 顶级商品分类 -------------------------------------------------------------
INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1001, NULL, 'DIGITAL', '数码电子', '手机、电脑、摄影、影音等数码产品', 10, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'DIGITAL');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1002, NULL, 'HOME_LIVING', '家居生活', '家具、厨具、收纳和居家用品', 20, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'HOME_LIVING');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1003, NULL, 'FASHION', '服饰鞋包', '服装、鞋靴、箱包和配饰', 30, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'FASHION');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1004, NULL, 'BOOKS_STATIONERY', '图书文具', '图书、教材、文具和办公用品', 40, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'BOOKS_STATIONERY');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1005, NULL, 'SPORTS_OUTDOOR', '运动户外', '健身器材、球类、露营和户外装备', 50, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'SPORTS_OUTDOOR');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1006, NULL, 'MOTHER_BABY_TOYS', '母婴玩具', '母婴用品、儿童玩具和童装', 60, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'MOTHER_BABY_TOYS');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1007, NULL, 'BEAUTY_CARE', '美妆个护', '护肤、彩妆、个人护理和小家电', 70, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'BEAUTY_CARE');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1008, NULL, 'HOME_APPLIANCES', '家用电器', '大家电、小家电和智能家居设备', 80, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'HOME_APPLIANCES');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1009, NULL, 'INSTRUMENTS', '乐器音乐', '乐器、音频设备和音乐周边', 90, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'INSTRUMENTS');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1010, NULL, 'OTHER', '其他', '暂不属于以上分类的闲置物品', 999, 1
FROM DUAL
WHERE NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'OTHER');

-- 二级商品分类 -------------------------------------------------------------
INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1101, p.id, 'PHONE_COMMUNICATION', '手机通讯', '手机、平板和通讯配件', 10, 1
FROM categories p
WHERE p.category_code = 'DIGITAL'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'PHONE_COMMUNICATION');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1102, p.id, 'COMPUTER_OFFICE', '电脑办公', '电脑、显示器、键鼠和办公设备', 20, 1
FROM categories p
WHERE p.category_code = 'DIGITAL'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'COMPUTER_OFFICE');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1103, p.id, 'FURNITURE', '家具', '桌、椅、柜、床等家具', 10, 1
FROM categories p
WHERE p.category_code = 'HOME_LIVING'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'FURNITURE');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1104, p.id, 'KITCHEN', '厨房用品', '锅具、餐具、收纳和厨房小物', 20, 1
FROM categories p
WHERE p.category_code = 'HOME_LIVING'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'KITCHEN');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1105, p.id, 'BOOKS', '图书', '小说、教材、专业书和童书', 10, 1
FROM categories p
WHERE p.category_code = 'BOOKS_STATIONERY'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'BOOKS');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1106, p.id, 'STATIONERY', '文具', '书写工具、本册和办公文具', 20, 1
FROM categories p
WHERE p.category_code = 'BOOKS_STATIONERY'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'STATIONERY');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1107, p.id, 'KIDS_TOYS', '童装玩具', '儿童服装、益智玩具和婴童用品', 10, 1
FROM categories p
WHERE p.category_code = 'MOTHER_BABY_TOYS'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'KIDS_TOYS');

INSERT INTO categories (id, parent_id, category_code, name, description, sort_order, is_active)
SELECT 1108, p.id, 'MUSICAL_INSTRUMENTS', '乐器', '吉他、键盘、管乐和民族乐器', 10, 1
FROM categories p
WHERE p.category_code = 'INSTRUMENTS'
  AND NOT EXISTS (SELECT 1 FROM categories WHERE category_code = 'MUSICAL_INSTRUMENTS');