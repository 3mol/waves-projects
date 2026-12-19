-- 阶段 3 第 3 站：运单与多包裹货件补齐运费币种（默认本位币 CNY）

ALTER TABLE shipment
    ADD COLUMN currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY';

ALTER TABLE multi_package_shipment
    ADD COLUMN currency_code VARCHAR(16) NOT NULL DEFAULT 'CNY';
