-- SKU 支持多图（与 spu.images 保持一致，逗号分隔 URL）
ALTER TABLE sku
    ADD COLUMN IF NOT EXISTS images TEXT NOT NULL DEFAULT '';
