-- 商品详情图从固定的主图/详情图改为商家确认的出图方案，每种用途一张。
-- SELLING_POINT 超出原先 VARCHAR(12) 的宽度；已有记录保持不变。
ALTER TABLE generation_image_outputs
    MODIFY image_role VARCHAR(24) NOT NULL;
