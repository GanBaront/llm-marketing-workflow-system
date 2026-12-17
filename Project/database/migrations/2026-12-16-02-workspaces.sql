-- Execute once after 2026-12-16-01. On multi-user installations first set
-- @legacy_owner_id to the verified platform owner's users.user_id in this session.
-- Refuse ambiguous backfills before altering any business table.
SET @legacy_owner_id = COALESCE(@legacy_owner_id,
  (SELECT IF(COUNT(*)=1,MAX(user_id),NULL) FROM users),
  (SELECT IF(COUNT(*)=1,MAX(user_id),NULL) FROM user_settings WHERE administrator=1));
SET @owner_valid = EXISTS(SELECT 1 FROM users WHERE user_id=BINARY @legacy_owner_id);
SET @legacy_data = EXISTS(SELECT 1 FROM brands) OR EXISTS(SELECT 1 FROM products)
  OR EXISTS(SELECT 1 FROM marketing_campaigns) OR EXISTS(SELECT 1 FROM marketing_assets)
  OR EXISTS(SELECT 1 FROM generation_tasks) OR EXISTS(SELECT 1 FROM knowledge_articles);
CREATE TEMPORARY TABLE IF NOT EXISTS workspace_preflight (
  owner_valid TINYINT NOT NULL,
  CONSTRAINT must_set_valid_legacy_owner_id CHECK (owner_valid=1)
);
INSERT INTO workspace_preflight VALUES (NOT @legacy_data OR @owner_valid);
SET @legacy_space=CONCAT('p:',@legacy_owner_id);

ALTER TABLE brands
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD INDEX ix_brands_space(space_id,status);

ALTER TABLE products
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD INDEX ix_products_space(space_id,status);

ALTER TABLE marketing_campaigns
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD INDEX ix_marketing_campaigns_space(space_id,status);

ALTER TABLE knowledge_articles
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD INDEX ix_knowledge_articles_space(space_id,category);

ALTER TABLE creative_projects
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD INDEX ix_creative_projects_space(space_id,owner_id);

ALTER TABLE generation_tasks
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD creator_id VARCHAR(64) NOT NULL DEFAULT '',
  ADD INDEX ix_generation_tasks_space(space_id,creator_id);

ALTER TABLE marketing_assets
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD space_department VARCHAR(64) NULL,
  ADD creator_id VARCHAR(64) NOT NULL DEFAULT '',
  ADD INDEX ix_marketing_assets_space(space_id,status);

ALTER TABLE app_notifications
  ADD space_department VARCHAR(64) NULL,
  ADD space_id VARCHAR(66) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL DEFAULT '',
  ADD INDEX ix_app_notifications_space(space_id,owner_id);

ALTER TABLE candidate_reviews
  ADD published_by VARCHAR(64) NULL,
  ADD published_at DATETIME(3) NULL;

CREATE TABLE knowledge_contributors (
  article_id VARCHAR(64) NOT NULL,
  version_no INT UNSIGNED NOT NULL,
  user_id VARCHAR(64) NOT NULL,
  submitted BOOLEAN NOT NULL,
  PRIMARY KEY(article_id,version_no,user_id),
  FOREIGN KEY(article_id,version_no) REFERENCES knowledge_versions(article_id,version_no) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE image_reviews (
  asset_id VARCHAR(64) PRIMARY KEY,
  status VARCHAR(20) NOT NULL,
  reviewer VARCHAR(64) NULL,
  comment VARCHAR(1000) NULL,
  reviewed_at DATETIME(3) NULL,
  published_by VARCHAR(64) NULL,
  published_at DATETIME(3) NULL,
  FOREIGN KEY (asset_id) REFERENCES marketing_assets(asset_id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

START TRANSACTION;
UPDATE brands SET space_id=@legacy_space, updated_at=updated_at WHERE space_id='';
UPDATE products SET space_id=@legacy_space, updated_at=updated_at WHERE space_id='';
UPDATE marketing_campaigns SET space_id=@legacy_space, updated_at=updated_at WHERE space_id='';
UPDATE knowledge_articles SET space_id=@legacy_space, updated_at=updated_at WHERE space_id='';
UPDATE creative_projects SET space_id=CONCAT('p:',owner_id), updated_at=updated_at WHERE space_id='';
UPDATE generation_tasks SET space_id=@legacy_space, creator_id=@legacy_owner_id, updated_at=updated_at WHERE space_id='';
UPDATE marketing_assets SET space_id=@legacy_space, creator_id=@legacy_owner_id, updated_at=updated_at WHERE space_id='';
UPDATE app_notifications SET space_id=CONCAT('p:',owner_id) WHERE space_id='';
COMMIT;
