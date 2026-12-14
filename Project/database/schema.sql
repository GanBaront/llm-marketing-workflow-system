-- 脚本用途：数据库全量建表脚本，从零创建营销内容平台的核心表结构。
-- 主要内容：brands、products、product_facts、marketing_campaigns、generation_tasks、generation_candidates、generation_node_executions、generation_quality_checks、knowledge_articles、knowledge_versions 共 10 张表，含外键约束与索引。
USE `marketing_content_platform`;

CREATE TABLE IF NOT EXISTS `brands` (
  `brand_id` VARCHAR(64) NOT NULL,
  `name` VARCHAR(120) NOT NULL,
  `description` TEXT NULL,
  `positioning` VARCHAR(500) NULL,
  `tone` VARCHAR(120) NULL,
  `visual_guidelines` TEXT NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
    ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`brand_id`),
  KEY `idx_brands_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `products` (
  `product_id` VARCHAR(64) NOT NULL,
  `brand_id` VARCHAR(64) NULL,
  `name` VARCHAR(200) NOT NULL,
  `category` VARCHAR(120) NULL,
  `image_url` VARCHAR(1000) NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  `is_demo` TINYINT(1) NOT NULL DEFAULT 0,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
    ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`product_id`),
  KEY `idx_products_brand_id` (`brand_id`),
  KEY `idx_products_status` (`status`),
  CONSTRAINT `fk_products_brand`
    FOREIGN KEY (`brand_id`) REFERENCES `brands` (`brand_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `product_facts` (
  `fact_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `product_id` VARCHAR(64) NOT NULL,
  `fact_name` VARCHAR(120) NOT NULL,
  `fact_value` TEXT NOT NULL,
  `source_type` VARCHAR(32) NOT NULL
    COMMENT 'USER_CONFIRMED、IMAGE_OBSERVED 或 AI_INFERRED',
  `is_confirmed` TINYINT(1) NOT NULL DEFAULT 0,
  `source_note` VARCHAR(500) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
    ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`fact_id`),
  KEY `idx_product_facts_product` (`product_id`),
  KEY `idx_product_facts_confirmation` (`product_id`, `is_confirmed`),
  CONSTRAINT `fk_product_facts_product`
    FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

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

CREATE TABLE IF NOT EXISTS `generation_tasks` (
  `task_id` VARCHAR(64) NOT NULL,
  `product_id` VARCHAR(64) NULL,
  `campaign_id` VARCHAR(64) NULL,
  `mode` VARCHAR(24) NOT NULL
    COMMENT 'TEXT_ONLY、IMAGE_ONLY 或 TEXT_AND_IMAGE',
  `copy_tone` VARCHAR(32) NOT NULL,
  `image_ratio` VARCHAR(32) NOT NULL,
  `requirements` VARCHAR(2000) NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'QUEUED',
  `progress` TINYINT UNSIGNED NOT NULL DEFAULT 0,
  `stage` VARCHAR(120) NULL,
  `error_code` VARCHAR(64) NULL,
  `error_message` VARCHAR(1000) NULL,
  `workflow_trace` JSON NULL COMMENT '本次文案工作流的模板、输入依据、模型配置与改写原因',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
    ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`task_id`),
  KEY `idx_generation_tasks_product` (`product_id`),
  KEY `idx_generation_tasks_campaign_created` (`campaign_id`, `created_at`),
  KEY `idx_generation_tasks_campaign_product` (`campaign_id`, `product_id`),
  KEY `idx_generation_tasks_status_created` (`status`, `created_at`),
  CONSTRAINT `fk_generation_tasks_product`
    FOREIGN KEY (`product_id`) REFERENCES `products` (`product_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT,
  CONSTRAINT `fk_generation_tasks_campaign_product`
    FOREIGN KEY (`campaign_id`, `product_id`) REFERENCES `marketing_campaigns` (`campaign_id`, `product_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `generation_candidates` (
  `candidate_id` VARCHAR(64) NOT NULL,
  `task_id` VARCHAR(64) NOT NULL,
  `sort_order` INT UNSIGNED NOT NULL DEFAULT 1,
  `copy_title` VARCHAR(500) NULL,
  `copy_body` TEXT NULL,
  `hashtags` JSON NOT NULL,
  `image_url` VARCHAR(1000) NULL,
  `metadata` JSON NULL COMMENT '事实引用与工作流版本等非展示元数据',
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`candidate_id`),
  KEY `idx_candidates_task_order` (`task_id`, `sort_order`),
  CONSTRAINT `fk_candidates_task`
    FOREIGN KEY (`task_id`) REFERENCES `generation_tasks` (`task_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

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

CREATE TABLE IF NOT EXISTS `generation_quality_checks` (
  `check_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `task_id` VARCHAR(64) NOT NULL,
  `name` VARCHAR(120) NOT NULL,
  `passed` TINYINT(1) NOT NULL,
  `message` VARCHAR(1000) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`check_id`),
  KEY `idx_quality_checks_task` (`task_id`),
  CONSTRAINT `fk_quality_checks_task`
    FOREIGN KEY (`task_id`) REFERENCES `generation_tasks` (`task_id`)
    ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS knowledge_articles (
  article_id VARCHAR(64) NOT NULL,
  category VARCHAR(16) NOT NULL,
  created_by VARCHAR(64) NOT NULL,
  is_demo TINYINT(1) NOT NULL DEFAULT 0,
  latest_version INT UNSIGNED NOT NULL DEFAULT 1,
  published_version INT UNSIGNED NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (article_id),
  KEY idx_knowledge_release (category,published_version),
  KEY idx_knowledge_updated (updated_at,article_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS knowledge_versions (
  article_id VARCHAR(64) NOT NULL,
  version_no INT UNSIGNED NOT NULL,
  revision INT UNSIGNED NOT NULL DEFAULT 1,
  title VARCHAR(120) NOT NULL,
  channel VARCHAR(40) NULL,
  body TEXT NOT NULL,
  status VARCHAR(16) NOT NULL DEFAULT 'DRAFT',
  author_id VARCHAR(64) NOT NULL,
  reviewer_id VARCHAR(64) NULL,
  review_note VARCHAR(500) NULL,
  publisher_id VARCHAR(64) NULL,
  retired_by VARCHAR(64) NULL,
  submitted_at DATETIME(3) NULL,
  reviewed_at DATETIME(3) NULL,
  published_at DATETIME(3) NULL,
  retired_at DATETIME(3) NULL,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (article_id,version_no),
  CONSTRAINT fk_knowledge_version_article FOREIGN KEY (article_id) REFERENCES knowledge_articles(article_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS creative_projects (
  id CHAR(36) PRIMARY KEY,
  owner_id VARCHAR(64) NOT NULL,
  name VARCHAR(120) NOT NULL,
  board JSON NOT NULL,
  revision BIGINT NOT NULL DEFAULT 0,
  updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  INDEX ix_creative_projects_owner (owner_id, updated_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS app_notifications (
 id BIGINT PRIMARY KEY AUTO_INCREMENT,
 owner_id VARCHAR(64) NOT NULL,
 event_key VARCHAR(190) NOT NULL,
 kind VARCHAR(24) NOT NULL,
 title VARCHAR(100) NOT NULL,
 body VARCHAR(500) NOT NULL,
 target VARCHAR(512) NOT NULL,
 urgent BOOLEAN NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 read_at DATETIME(3),
 UNIQUE KEY uq_notice (owner_id,event_key),
 INDEX ix_inbox (owner_id,read_at,id),
 INDEX ix_history (owner_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS notification_mutes (
 owner_id VARCHAR(64) NOT NULL, kind VARCHAR(24) NOT NULL,
 PRIMARY KEY(owner_id,kind)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS notification_tasks (
 task_id VARCHAR(64) PRIMARY KEY,
 owner_id VARCHAR(64) NOT NULL,
 batch_id CHAR(36) NOT NULL,
 workflow BOOLEAN NOT NULL,
 done BOOLEAN NOT NULL DEFAULT FALSE,
 INDEX ix_waiting(done,batch_id),
 INDEX ix_batch(batch_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS user_settings (
 user_id VARCHAR(64) PRIMARY KEY,
 nickname VARCHAR(40) NOT NULL DEFAULT '',
 avatar MEDIUMTEXT,
 preferences JSON,
 administrator BOOLEAN NOT NULL DEFAULT FALSE,
 can_review BOOLEAN DEFAULT NULL,
 can_publish BOOLEAN DEFAULT NULL,
 updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
