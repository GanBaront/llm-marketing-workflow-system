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
