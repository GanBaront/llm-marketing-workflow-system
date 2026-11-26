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
