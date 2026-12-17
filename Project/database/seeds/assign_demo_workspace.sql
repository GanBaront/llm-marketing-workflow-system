-- 在演示脚本之后运行。单账号库自动选择，多个账号时在同一连接设置 @demo_owner_id。
-- 仅认领演示脚本刚导入且尚未分配的记录，不移动已有个人或组织数据。
SET @demo_owner_id=COALESCE(@demo_owner_id,(SELECT IF(COUNT(*)=1,MAX(user_id),NULL) FROM users));
SET @demo_space=(SELECT CONCAT('p:',user_id) FROM users WHERE user_id=BINARY @demo_owner_id);
SELECT IF(@demo_space IS NULL,'未指定有效的 @demo_owner_id，跳过分配','演示账号已确认') AS result;

START TRANSACTION;
UPDATE brands SET space_id=@demo_space
  WHERE @demo_space IS NOT NULL AND space_id='' AND brand_id IN ('brd_demo_001','brd_demo_002');
UPDATE products SET space_id=@demo_space
  WHERE @demo_space IS NOT NULL AND space_id='' AND is_demo=1
    AND product_id IN ('prd_tea_001','prd_tea_002','prd_demo_fresh_strawberry','prd_demo_digital_earbuds');
UPDATE marketing_campaigns SET space_id=@demo_space
  WHERE @demo_space IS NOT NULL AND space_id='' AND campaign_id IN ('cmp_demo_fresh_copy','cmp_demo_digital_copy')
    AND product_id IN (SELECT product_id FROM products WHERE space_id=@demo_space AND is_demo=1);
UPDATE knowledge_articles SET space_id=@demo_space
  WHERE @demo_space IS NOT NULL AND space_id='' AND is_demo=1
    AND article_id IN ('kb_demo_fresh_social','kb_demo_digital_detail');
COMMIT;
