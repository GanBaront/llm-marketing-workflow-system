-- 脚本用途：图片生成输入输出建表迁移。
-- 主要内容：新建 generation_image_inputs（每个任务一条，含参考素材与 brief、重试次数）与 generation_image_outputs（按 image_role 记录出图模型、尺寸与耗时）两张表，含指向 generation_tasks 与 marketing_assets 的外键。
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
