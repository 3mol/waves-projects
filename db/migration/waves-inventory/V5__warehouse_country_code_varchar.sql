-- 将 warehouse.country_code 从 CHAR(2) (bpchar) 调整为 VARCHAR(2)，与 JPA 实体及 waves-base.shop 保持一致

ALTER TABLE warehouse
    ALTER COLUMN country_code TYPE VARCHAR(2) USING TRIM(country_code);
