-- Optional local-only seed data for exercising the generation workbench.
-- All products are marked as demo and must not be treated as real catalog data.
USE `marketing_content_platform`;

INSERT IGNORE INTO `brands` (`brand_id`, `name`, `status`)
VALUES
  ('brd_demo_001', '晨光森林', 'ACTIVE'),
  ('brd_demo_002', '山野集', 'ACTIVE');

INSERT IGNORE INTO `products`
  (`product_id`, `brand_id`, `name`, `category`, `status`, `is_demo`)
VALUES
  ('prd_tea_001', 'brd_demo_001', '晨光森林·冷萃乌龙茶', '茶饮', 'ACTIVE', 1),
  ('prd_tea_002', 'brd_demo_002', '山野集·蜂蜜柚子茶', '茶饮', 'ACTIVE', 1);
