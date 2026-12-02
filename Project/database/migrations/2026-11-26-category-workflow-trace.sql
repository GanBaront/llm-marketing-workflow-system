-- 脚本用途：文案工作流留痕迁移。
-- 主要内容：通过 information_schema 幂等地为 generation_tasks 增加 workflow_trace JSON 列，用于记录本次文案工作流的模板、输入依据、模型配置与改写原因。
USE `marketing_content_platform`;

SET @trace_sql = IF(
    EXISTS(SELECT 1 FROM information_schema.columns
           WHERE table_schema = DATABASE() AND table_name = 'generation_tasks' AND column_name = 'workflow_trace'),
    'SELECT 1',
    'ALTER TABLE generation_tasks ADD COLUMN workflow_trace JSON NULL AFTER error_message'
);
PREPARE trace_migration FROM @trace_sql;
EXECUTE trace_migration;
DEALLOCATE PREPARE trace_migration;
