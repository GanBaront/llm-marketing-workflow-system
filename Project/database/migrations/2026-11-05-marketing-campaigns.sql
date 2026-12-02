-- 脚本用途：营销活动功能迁移。
-- 主要内容：新建 marketing_campaigns 表；幂等地为 generation_tasks 增加 campaign_id 列、idx_generation_tasks_campaign_created 与 idx_generation_tasks_campaign_product 索引、fk_generation_tasks_campaign_product 外键。
USE `marketing_content_platform`;

CREATE TABLE IF NOT EXISTS `marketing_campaigns` (
  `campaign_id` VARCHAR(64) NOT NULL,
  `product_id` VARCHAR(64) NOT NULL,
  `name` VARCHAR(160) NOT NULL,
  `objective` VARCHAR(500) NOT NULL,
  `target_audience` VARCHAR(500) NOT NULL,
  `channels` JSON NOT NULL,
  `theme` VARCHAR(500) NOT NULL,
  `copy_tone` VARCHAR(32) NOT NULL,
  `requirements` VARCHAR(200) NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
    COMMENT 'DRAFT、ACTIVE、COMPLETED 或 ARCHIVED',
  `start_at` DATETIME(3) NULL,
  `end_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
    ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`campaign_id`),
  UNIQUE KEY `uq_campaigns_id_product` (`campaign_id`, `product_id`),
  KEY `idx_campaigns_product_status` (`product_id`, `status`),
  KEY `idx_campaigns_status_updated` (`status`, `updated_at`),
  CONSTRAINT `fk_campaigns_product`
    FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

SET @has_campaign_id = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'generation_tasks'
    AND COLUMN_NAME = 'campaign_id'
);
SET @campaign_column_migration = IF(
  @has_campaign_id = 0,
  'ALTER TABLE `generation_tasks` ADD COLUMN `campaign_id` VARCHAR(64) NULL AFTER `product_id`',
  'SELECT 1'
);
PREPARE campaign_column_statement FROM @campaign_column_migration;
EXECUTE campaign_column_statement;
DEALLOCATE PREPARE campaign_column_statement;

SET @has_campaign_index = (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'generation_tasks'
    AND INDEX_NAME = 'idx_generation_tasks_campaign_created'
);
SET @campaign_index_migration = IF(
  @has_campaign_index = 0,
  'ALTER TABLE `generation_tasks` ADD KEY `idx_generation_tasks_campaign_created` (`campaign_id`, `created_at`)',
  'SELECT 1'
);
PREPARE campaign_index_statement FROM @campaign_index_migration;
EXECUTE campaign_index_statement;
DEALLOCATE PREPARE campaign_index_statement;

SET @has_campaign_product_index = (
  SELECT COUNT(*) FROM information_schema.STATISTICS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'generation_tasks'
    AND INDEX_NAME = 'idx_generation_tasks_campaign_product'
);
SET @campaign_product_index_migration = IF(
  @has_campaign_product_index = 0,
  'ALTER TABLE `generation_tasks` ADD KEY `idx_generation_tasks_campaign_product` (`campaign_id`, `product_id`)',
  'SELECT 1'
);
PREPARE campaign_product_index_statement FROM @campaign_product_index_migration;
EXECUTE campaign_product_index_statement;
DEALLOCATE PREPARE campaign_product_index_statement;

SET @has_campaign_foreign_key = (
  SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
  WHERE CONSTRAINT_SCHEMA = DATABASE()
    AND TABLE_NAME = 'generation_tasks'
    AND CONSTRAINT_NAME = 'fk_generation_tasks_campaign_product'
    AND CONSTRAINT_TYPE = 'FOREIGN KEY'
);
SET @campaign_foreign_key_migration = IF(
  @has_campaign_foreign_key = 0,
  'ALTER TABLE `generation_tasks` ADD CONSTRAINT `fk_generation_tasks_campaign_product` FOREIGN KEY (`campaign_id`, `product_id`) REFERENCES `marketing_campaigns` (`campaign_id`, `product_id`) ON UPDATE CASCADE ON DELETE RESTRICT',
  'SELECT 1'
);
PREPARE campaign_foreign_key_statement FROM @campaign_foreign_key_migration;
EXECUTE campaign_foreign_key_statement;
DEALLOCATE PREPARE campaign_foreign_key_statement;
