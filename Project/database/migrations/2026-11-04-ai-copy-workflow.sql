-- 脚本用途：AI 文案工作流相关迁移。
-- 主要内容：通过 information_schema 幂等地为 generation_candidates 增加 metadata JSON 列；新建 generation_node_executions 节点执行记录表。
USE `marketing_content_platform`;

SET @has_metadata_column = (
  SELECT COUNT(*) FROM information_schema.COLUMNS
  WHERE TABLE_SCHEMA = DATABASE()
    AND TABLE_NAME = 'generation_candidates'
    AND COLUMN_NAME = 'metadata'
);
SET @metadata_migration = IF(
  @has_metadata_column = 0,
  'ALTER TABLE `generation_candidates` ADD COLUMN `metadata` JSON NULL COMMENT ''事实引用与工作流版本等非展示元数据'' AFTER `image_url`',
  'SELECT 1'
);
PREPARE metadata_statement FROM @metadata_migration;
EXECUTE metadata_statement;
DEALLOCATE PREPARE metadata_statement;

CREATE TABLE IF NOT EXISTS `generation_node_executions` (
  `execution_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `task_id` VARCHAR(64) NOT NULL,
  `node_key` VARCHAR(80) NOT NULL,
  `status` VARCHAR(20) NOT NULL,
  `started_at` DATETIME(3) NOT NULL,
  `finished_at` DATETIME(3) NOT NULL,
  `duration_ms` INT UNSIGNED NOT NULL DEFAULT 0,
  `error_code` VARCHAR(64) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`execution_id`),
  KEY `idx_node_executions_task_order` (`task_id`, `execution_id`),
  CONSTRAINT `fk_node_executions_task`
    FOREIGN KEY (`task_id`) REFERENCES `generation_tasks` (`task_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
