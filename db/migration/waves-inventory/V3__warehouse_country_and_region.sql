-- 仓库补充 ISO 3166-1 alpha-2 国家二字码与仓库区域编码（阶段 3 第 1 站 4/4）

ALTER TABLE warehouse
    ADD COLUMN country_code CHAR(2),
    ADD COLUMN region_code  VARCHAR(32);

CREATE INDEX idx_warehouse_region_code ON warehouse (region_code);
