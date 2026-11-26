-- Fixed fictional products and activities for the category-copy demonstration.
USE `marketing_content_platform`;
START TRANSACTION;

INSERT IGNORE INTO products (product_id, name, category, status, is_demo) VALUES
  ('prd_demo_fresh_strawberry', '演示草莓鲜果盒', '生鲜', 'ACTIVE', 1),
  ('prd_demo_digital_earbuds', '演示 D1 入耳式耳机', '电子数码', 'ACTIVE', 1);

INSERT INTO product_facts (product_id, fact_name, fact_value, source_type, is_confirmed, source_note)
SELECT p.product_id, f.name, f.value, f.source, f.confirmed, '中期演示虚构资料'
FROM (
    SELECT 'prd_demo_fresh_strawberry' AS product, '规格' AS name, '300克/盒' AS value, 'USER_CONFIRMED' AS source, 1 AS confirmed
    UNION ALL SELECT 'prd_demo_fresh_strawberry','储存条件','2–8℃冷藏','USER_CONFIRMED',1
    UNION ALL SELECT 'prd_demo_fresh_strawberry','口感','酸甜','USER_CONFIRMED',1
    UNION ALL SELECT 'prd_demo_fresh_strawberry','产地','丹东','AI_INFERRED',0
    UNION ALL SELECT 'prd_demo_digital_earbuds','型号','D1','USER_CONFIRMED',1
    UNION ALL SELECT 'prd_demo_digital_earbuds','充电接口','USB-C','USER_CONFIRMED',1
    UNION ALL SELECT 'prd_demo_digital_earbuds','佩戴方式','入耳式','USER_CONFIRMED',1
    UNION ALL SELECT 'prd_demo_digital_earbuds','续航','24小时','AI_INFERRED',0
) f JOIN products p ON p.product_id=f.product AND p.is_demo=1
WHERE NOT EXISTS (SELECT 1 FROM product_facts pf WHERE pf.product_id=p.product_id AND pf.fact_name=f.name);

INSERT IGNORE INTO marketing_campaigns
    (campaign_id, product_id, name, objective, target_audience, channels, theme, copy_tone, status)
SELECT 'cmp_demo_fresh_copy', product_id, '【演示】鲜果日常', '介绍已确认的包装和储存条件', '喜欢水果的顾客',
       JSON_ARRAY('小红书'), '日常鲜果分享', 'FRESH_NATURAL', 'ACTIVE'
FROM products WHERE product_id='prd_demo_fresh_strawberry' AND is_demo=1
UNION ALL
SELECT 'cmp_demo_digital_copy', product_id, '【演示】耳机规格', '介绍已确认的耳机规格', '关注接口的顾客',
       JSON_ARRAY('电商详情页'), '耳机选购', 'PROFESSIONAL', 'ACTIVE'
FROM products WHERE product_id='prd_demo_digital_earbuds' AND is_demo=1;
COMMIT;
