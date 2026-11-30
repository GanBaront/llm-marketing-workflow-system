CREATE TABLE IF NOT EXISTS generation_image_inputs (
    task_id VARCHAR(64) NOT NULL PRIMARY KEY,
    reference_asset_id VARCHAR(64) NOT NULL,
    brief JSON NOT NULL,
    retry_count TINYINT UNSIGNED NOT NULL DEFAULT 0,
    FOREIGN KEY (task_id) REFERENCES generation_tasks(task_id),
    FOREIGN KEY (reference_asset_id) REFERENCES marketing_assets(asset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE IF NOT EXISTS generation_image_outputs (
    task_id VARCHAR(64) NOT NULL,
    image_role VARCHAR(12) NOT NULL,
    asset_id VARCHAR(64) NOT NULL UNIQUE,
    model VARCHAR(160) NOT NULL,
    duration_ms BIGINT UNSIGNED NOT NULL,
    width_px INT UNSIGNED NOT NULL,
    height_px INT UNSIGNED NOT NULL,
    PRIMARY KEY (task_id, image_role),
    FOREIGN KEY (task_id) REFERENCES generation_image_inputs(task_id),
    FOREIGN KEY (asset_id) REFERENCES marketing_assets(asset_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
