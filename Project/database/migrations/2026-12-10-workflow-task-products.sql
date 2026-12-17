-- Recover the product selected at execution time from the saved run signature.
UPDATE creative_projects AS cp
JOIN JSON_TABLE(cp.board, '$.nodes[*].runs[*]' COLUMNS (
    task_id VARCHAR(128) PATH '$.id',
    run_signature LONGTEXT PATH '$.signature'
)) AS r ON TRUE
JOIN generation_tasks AS t ON t.task_id = r.task_id COLLATE utf8mb4_unicode_ci
JOIN products AS p ON p.product_id = JSON_UNQUOTE(JSON_EXTRACT(
    CASE WHEN JSON_VALID(r.run_signature) THEN r.run_signature ELSE '[]' END, '$[0]'))
SET t.product_id = p.product_id
WHERE t.product_id IS NULL
  AND LEFT(t.task_id, 36) = CONCAT('wf_', REPLACE(cp.id, '-', ''), '_') COLLATE utf8mb4_unicode_ci
  AND t.mode IN ('CUTOUT','RETOUCH','WATERMARK','REMIX');
