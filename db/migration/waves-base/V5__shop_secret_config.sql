-- 店铺多态对接凭证配置（JSON：含 authorized 授权开关与多态 secret 对象）
ALTER TABLE shop
    ADD COLUMN secret_config_json TEXT;
