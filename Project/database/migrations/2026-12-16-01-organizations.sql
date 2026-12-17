-- 先执行认证与用户设置迁移。解散组织、停用邀请均保留历史记录。
CREATE TABLE IF NOT EXISTS organizations (
 id VARCHAR(64) PRIMARY KEY,
 name VARCHAR(60) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 dissolved_at DATETIME(3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS org_departments (
 id VARCHAR(64) PRIMARY KEY,
 organization_id VARCHAR(64) NOT NULL,
 name VARCHAR(60) NOT NULL,
 UNIQUE KEY uk_org_department_name (organization_id,name),
 UNIQUE KEY uk_org_department_id (organization_id,id),
 FOREIGN KEY (organization_id) REFERENCES organizations(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS org_members (
 organization_id VARCHAR(64) NOT NULL,
 user_id VARCHAR(64) NOT NULL,
 department_id VARCHAR(64),
 roles VARCHAR(100) NOT NULL DEFAULT 'MEMBER',
 joined_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 owner_slot TINYINT GENERATED ALWAYS AS (IF(roles='OWNER',1,NULL)) STORED,
 PRIMARY KEY (organization_id,user_id),
 UNIQUE KEY uk_org_single_owner (organization_id,owner_slot),
 FOREIGN KEY (organization_id) REFERENCES organizations(id),
 FOREIGN KEY (organization_id,department_id) REFERENCES org_departments(organization_id,id),
 FOREIGN KEY (user_id) REFERENCES users(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS org_invites (
 id VARCHAR(64) PRIMARY KEY,
 organization_id VARCHAR(64) NOT NULL,
 department_id VARCHAR(64),
 creator_id VARCHAR(64) NOT NULL,
 code_hash CHAR(64) NOT NULL UNIQUE,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 expires_at DATETIME(3) NOT NULL,
 max_uses INT UNSIGNED NOT NULL,
 used_count INT UNSIGNED NOT NULL DEFAULT 0,
 revoked_at DATETIME(3),
 INDEX idx_org_invites (organization_id,created_at),
 FOREIGN KEY (organization_id) REFERENCES organizations(id),
 FOREIGN KEY (organization_id,department_id) REFERENCES org_departments(organization_id,id),
 FOREIGN KEY (creator_id) REFERENCES users(user_id),
 CHECK (used_count <= max_uses)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS org_logs (
 id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
 organization_id VARCHAR(64) NOT NULL,
 department_id VARCHAR(64),
 actor_id VARCHAR(64) NOT NULL,
 action VARCHAR(40) NOT NULL,
 detail VARCHAR(512) NOT NULL,
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 INDEX idx_org_logs (organization_id,id),
 FOREIGN KEY (organization_id) REFERENCES organizations(id),
 FOREIGN KEY (actor_id) REFERENCES users(user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
