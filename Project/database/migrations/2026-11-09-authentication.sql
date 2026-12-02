-- 脚本用途：用户认证功能建表迁移。
-- 主要内容：新建 users、auth_verification_codes、auth_sessions、auth_captcha_challenges 四张认证相关表，含账号唯一键、令牌哈希唯一键、验证码与验证码会话索引及外键。
CREATE TABLE IF NOT EXISTS `users` (
  `user_id` VARCHAR(64) NOT NULL,
  `account` VARCHAR(254) NOT NULL,
  `account_type` VARCHAR(10) NOT NULL,
  `password_hash` VARCHAR(100) NOT NULL,
  `status` VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
  `failed_attempts` INT UNSIGNED NOT NULL DEFAULT 0,
  `locked_until` DATETIME(3) NULL,
  `terms_accepted_at` DATETIME(3) NOT NULL,
  `privacy_accepted_at` DATETIME(3) NOT NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`user_id`), UNIQUE KEY `uk_users_account` (`account`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `auth_verification_codes` (
  `code_id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `account` VARCHAR(254) NOT NULL,
  `purpose` VARCHAR(20) NOT NULL,
  `code_hash` VARCHAR(100) NOT NULL,
  `expires_at` DATETIME(3) NOT NULL,
  `attempts` INT UNSIGNED NOT NULL DEFAULT 0,
  `consumed_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`code_id`), KEY `idx_auth_codes_account_purpose` (`account`,`purpose`,`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `auth_sessions` (
  `session_id` VARCHAR(64) NOT NULL,
  `user_id` VARCHAR(64) NOT NULL,
  `token_hash` CHAR(64) NOT NULL,
  `expires_at` DATETIME(3) NOT NULL,
  `revoked_at` DATETIME(3) NULL,
  `created_at` DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  PRIMARY KEY (`session_id`), UNIQUE KEY `uk_auth_token_hash` (`token_hash`),
  KEY `idx_auth_sessions_user` (`user_id`,`expires_at`),
  CONSTRAINT `fk_auth_sessions_user` FOREIGN KEY (`user_id`) REFERENCES `users` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS `auth_captcha_challenges` (
  `captcha_id` CHAR(36) NOT NULL,
  `requester_hash` CHAR(64) NOT NULL,
  `answer_hash` CHAR(64) NOT NULL,
  `expires_at` DATETIME(3) NOT NULL,
  `attempts` INT UNSIGNED NOT NULL DEFAULT 0,
  `consumed_at` DATETIME(3) NULL,
  PRIMARY KEY (`captcha_id`), KEY `idx_captcha_expiry` (`expires_at`), KEY `idx_captcha_requester_created` (`requester_hash`,`expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
