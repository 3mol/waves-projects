-- 阶段 3 第 2 站：内置系统默认店铺 WAVESSHOP（展示名 WavesShop）

INSERT INTO shop (shop_code, shop_name, sales_platform, status)
VALUES ('WAVESSHOP', 'WavesShop', 'INDEPENDENT', 1)
ON CONFLICT (shop_code) DO NOTHING;
