-- 内置 4 组基础种子字典：国家二字码、仓库区域、币种、费用/成本项类型

INSERT INTO dict_type (code, name, description, built_in, status) VALUES
    ('COUNTRY_CODE', '国家/地区二字码', 'ISO 3166-1 alpha-2 国家或地区二字编码', TRUE, 1),
    ('WAREHOUSE_REGION', '仓库区域', '用于海外仓归属与店铺可售库存按区域聚合的仓组编码', TRUE, 1),
    ('CURRENCY', '币种', 'ISO 4217 常用结算与采购币种', TRUE, 1),
    ('COST_ITEM_TYPE', '费用与成本项类型', '采购附加费用与物流成本核算分类', TRUE, 1)
ON CONFLICT (code) DO NOTHING;

INSERT INTO dict_item (dict_type_code, item_code, item_label, sort_order, status) VALUES
    ('COUNTRY_CODE', 'CN', '中国', 10, 1),
    ('COUNTRY_CODE', 'US', '美国', 20, 1),
    ('COUNTRY_CODE', 'GB', '英国', 30, 1),
    ('COUNTRY_CODE', 'DE', '德国', 40, 1),
    ('COUNTRY_CODE', 'FR', '法国', 50, 1),
    ('COUNTRY_CODE', 'CA', '加拿大', 60, 1),
    ('COUNTRY_CODE', 'AU', '澳大利亚', 70, 1),
    ('COUNTRY_CODE', 'JP', '日本', 80, 1),
    ('COUNTRY_CODE', 'SG', '新加坡', 90, 1),

    ('WAREHOUSE_REGION', 'CN', '中国区', 10, 1),
    ('WAREHOUSE_REGION', 'NA', '北美区', 20, 1),
    ('WAREHOUSE_REGION', 'EU', '欧洲区', 30, 1),
    ('WAREHOUSE_REGION', 'APAC', '亚太区', 40, 1),

    ('CURRENCY', 'USD', '美元 (USD)', 10, 1),
    ('CURRENCY', 'EUR', '欧元 (EUR)', 20, 1),
    ('CURRENCY', 'GBP', '英镑 (GBP)', 30, 1),
    ('CURRENCY', 'CNY', '人民币 (CNY)', 40, 1),
    ('CURRENCY', 'JPY', '日元 (JPY)', 50, 1),
    ('CURRENCY', 'CAD', '加元 (CAD)', 60, 1),
    ('CURRENCY', 'AUD', '澳元 (AUD)', 70, 1),

    ('COST_ITEM_TYPE', 'GOODS_COST', '商品货款', 10, 1),
    ('COST_ITEM_TYPE', 'FREIGHT', '头程/物流运费', 20, 1),
    ('COST_ITEM_TYPE', 'CUSTOMS_DUTY', '关税与清关费', 30, 1),
    ('COST_ITEM_TYPE', 'INSURANCE', '货运保险费', 40, 1),
    ('COST_ITEM_TYPE', 'OTHER', '其他杂费', 50, 1)
ON CONFLICT (dict_type_code, item_code) DO NOTHING;
