-- 脚本用途：候选文案审核功能建表迁移。
-- 主要内容：新建 candidate_reviews 表，含审核状态、审核人、意见等字段、状态与更新时间索引，以及指向 generation_candidates 的外键。
CREATE TABLE IF NOT EXISTS `candidate_reviews` (
  `candidate_id` VARCHAR(64) NOT NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING',
  `reviewer` VARCHAR(120) NULL,
  `comment` VARCHAR(1000) NULL,
  `reviewed_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  `updated_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`candidate_id`),
  KEY `idx_candidate_reviews_status_updated` (`status`, `updated_at`),
  CONSTRAINT `fk_candidate_reviews_candidate` FOREIGN KEY (`candidate_id`)
    REFERENCES `generation_candidates` (`candidate_id`) ON UPDATE CASCADE ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
