-- 脚本用途：营销素材管理建表迁移。
-- 主要内容：新建 marketing_assets 表，含媒体类型、MIME、文件路径、标签 JSON 等字段，按类型/状态/时间、产品、活动的索引及对应外键。
CREATE TABLE IF NOT EXISTS `marketing_assets` (
  `asset_id` VARCHAR(64) NOT NULL,
  `name` VARCHAR(200) NOT NULL,
  `media_type` VARCHAR(40) NOT NULL,
  `mime_type` VARCHAR(100) NOT NULL,
  `file_path` VARCHAR(500) NOT NULL,
  `file_size` BIGINT UNSIGNED NOT NULL,
  `tags` JSON NULL,
  `product_id` VARCHAR(64) NULL,
  `campaign_id` VARCHAR(64) NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`asset_id`),
  KEY `idx_assets_type_status_created` (`media_type`,`status`,`created_at`),
  KEY `idx_assets_product` (`product_id`),
  KEY `idx_assets_campaign` (`campaign_id`),
  CONSTRAINT `fk_assets_product` FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`) ON UPDATE CASCADE ON DELETE RESTRICT,
  CONSTRAINT `fk_assets_campaign` FOREIGN KEY (`campaign_id`) REFERENCES `marketing_campaigns` (`campaign_id`) ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
