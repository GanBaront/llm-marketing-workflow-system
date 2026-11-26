-- Fictional editorial guidance and actors for the two demonstration products.
USE `marketing_content_platform`;
START TRANSACTION;
INSERT INTO knowledge_articles (article_id,category,created_by,is_demo,published_version) VALUES
  ('kb_demo_fresh_social','fresh','演示编写',1,1),
  ('kb_demo_digital_detail','digital','演示编写',1,1)
ON DUPLICATE KEY UPDATE article_id=knowledge_articles.article_id;

INSERT INTO knowledge_versions
    (article_id,version_no,title,channel,body,status,author_id,reviewer_id,publisher_id,
     submitted_at,reviewed_at,published_at)
SELECT a.article_id,1,d.title,d.channel,d.body,'PUBLISHED','演示编写','演示审核','演示发布',NOW(3),NOW(3),NOW(3)
FROM knowledge_articles a JOIN (
  SELECT 'kb_demo_fresh_social' id,'鲜果分享的表达顺序' title,'小红书' channel,
         '先用自然的食用场景引入，再用已确认的口感和包装信息展开。
涉及储存时保留商品资料中的条件，缺少产地或保鲜时长时省略该项。' body
  UNION ALL
  SELECT 'kb_demo_digital_detail','耳机详情页的规格说明','电商详情页',
         '按型号、接口、佩戴方式组织规格说明，数值和单位照录已确认资料。
兼容性、续航和降噪能力分别核对，缺少依据时省略相应栏目。'
) d ON d.id=a.article_id WHERE a.is_demo=1
ON DUPLICATE KEY UPDATE version_no=knowledge_versions.version_no;
COMMIT;
