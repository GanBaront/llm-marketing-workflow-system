-- 脚本用途：品类知识库建表迁移。
-- 主要内容：新建 knowledge_articles 文章主表与 knowledge_versions 版本表，版本表含草稿、审核、发布、下线的状态与时间字段，及外键与发布/更新索引。
USE `marketing_content_platform`;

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
