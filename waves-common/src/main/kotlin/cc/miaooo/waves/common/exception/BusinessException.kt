package cc.miaooo.waves.common.exception

class BusinessException(
    val code: Int = 500,
    message: String,
    cause: Throwable? = null
) : RuntimeException(message, cause) {
    companion object {
        const val GOODS_NOT_FOUND = 1001
        const val PLATFORM_SKU_DUPLICATE = 1002
        const val SPU_NOT_FOUND = 1003
        const val SKU_NOT_FOUND = 1004
        const val SPU_CODE_DUPLICATE = 1005
        const val SKU_CODE_DUPLICATE = 1006
        const val BUNDLE_COMPONENT_NOT_FOUND = 1007
        const val BUNDLE_CANNOT_CONTAIN_BUNDLE = 1008
        const val BUNDLE_COMPONENT_DUPLICATE = 1009
        const val ATTR_DEF_NOT_FOUND = 1010
        const val ATTR_DEF_CODE_DUPLICATE = 1011
        const val ATTR_GROUP_NOT_FOUND = 1012
        const val ATTR_GROUP_CODE_DUPLICATE = 1013
        const val ATTR_REQUIRED_MISSING = 1014
        const val ATTR_ENUM_VALUE_INVALID = 1015
        const val CATEGORY_NOT_FOUND = 1016
        const val CATEGORY_CODE_DUPLICATE = 1017
        const val GOODS_ON_SALE_REQUIRES_SKU = 1018
        const val GOODS_UNAVAILABLE = 1019
        const val GOODS_SHOP_PLATFORM_MISMATCH = 1020
        const val GOODS_PLATFORM_SKU_AMBIGUOUS = 1021
        const val SPU_LISTING_NOT_FOUND = 1022
        const val SPU_LISTING_STATUS_INVALID = 1023
        const val SPU_LISTING_PRECHECK_FAILED = 1024
        const val SOURCING_PROVIDER_UNAVAILABLE = 1025
        const val SOURCING_JOB_NOT_FOUND = 1026
        const val SOURCING_DRAFT_NOT_FOUND = 1027
        const val SOURCING_DRAFT_STATUS_INVALID = 1028
        const val SOURCING_REQUEST_LIMIT_EXCEEDED = 1029
        const val SOURCING_UPSTREAM_FAILED = 1030

        const val SALES_ORDER_NOT_FOUND = 2001
        const val SALES_ORDER_CODE_DUPLICATE = 2002
        const val SALES_ORDER_STATUS_INVALID = 2003
        const val FULFILLMENT_NOT_FOUND = 2004
        const val FULFILLMENT_CODE_DUPLICATE = 2005
        const val FULFILLMENT_STATUS_INVALID = 2006
        const val PACKAGE_NOT_FOUND = 2007
        const val PACKAGE_CODE_DUPLICATE = 2008
        const val FULFILLMENT_QTY_EXCEED = 2009
        const val PACKAGE_QTY_EXCEED = 2010
        const val SALES_ORDER_HAS_SHIPPED_FULFILLMENT = 2011
        const val SALES_ORDER_PLATFORM_MISMATCH = 2012
        const val SALES_ORDER_SHOP_MISMATCH = 2013

        const val SETTLEMENT_NOT_FOUND = 3001
        const val SETTLEMENT_CODE_DUPLICATE = 3002
        const val SETTLEMENT_STATUS_INVALID = 3003
        const val SETTLEMENT_ITEM_NOT_FOUND = 3004
        const val SETTLEMENT_ITEM_ALREADY_BILLED = 3005
        const val PAYMENT_EXCEEDS_TOTAL = 3006
        const val SETTLEMENT_ITEM_SOURCE_DUPLICATE = 3007
        const val SETTLEMENT_PERIOD_DUPLICATE = 3008
        const val PAYMENT_DIRECTION_MISMATCH = 3009
        const val SETTLEMENT_DIRECTION_MISMATCH = 3010
        // 结算增强（阶段 3 第 3 站）：多币种同池结算、账期与对账单差异核销
        const val SETTLEMENT_CURRENCY_MISMATCH = 3011
        const val CREDIT_TERM_NOT_FOUND = 3012
        const val CREDIT_TERM_DUPLICATE = 3013
        const val RECONCILIATION_NOT_FOUND = 3014
        const val RECONCILIATION_CODE_DUPLICATE = 3015
        const val RECONCILIATION_STATUS_INVALID = 3016
        const val RECONCILIATION_UNRESOLVED_DISCREPANCY = 3017

        const val SUPPLIER_NOT_FOUND = 4001
        const val SUPPLIER_CODE_DUPLICATE = 4002
        const val PO_NOT_FOUND = 4003
        const val PO_CODE_DUPLICATE = 4004
        const val PO_STATUS_INVALID = 4005
        const val RO_NOT_FOUND = 4006
        const val RO_CODE_DUPLICATE = 4007
        const val RECEIVE_QTY_EXCEED = 4008
        const val RETURN_NOT_FOUND = 4009
        const val RETURN_CODE_DUPLICATE = 4010
        const val RO_WAREHOUSE_NOT_FOUND = 4011
        const val RO_INBOUND_FAILED = 4012
        const val RETURN_OUTBOUND_FAILED = 4013
        const val RETURN_WAREHOUSE_UNRESOLVED = 4014
        // 采购成本构成（阶段 3 第 3 站）：附加费用归集与事后价差调账
        const val PURCHASE_COST_CHARGE_NOT_FOUND = 4015
        const val PURCHASE_COST_CHARGE_DUPLICATE = 4016
        const val PURCHASE_COST_CHARGE_STATUS_INVALID = 4017
        const val PURCHASE_PRICE_ADJUSTMENT_NOT_FOUND = 4018
        const val PURCHASE_PRICE_ADJUSTMENT_DUPLICATE = 4019
        const val PURCHASE_PRICE_ADJUSTMENT_INVALID = 4020
        // SKU 货源绑定（1688 采集直连采购单）
        const val SKU_SUPPLIER_NOT_FOUND = 4021
        const val SKU_SUPPLIER_DUPLICATE = 4022
        const val SKU_SUPPLIER_INVALID = 4023
        // 采购草稿池（自动合单 + 全仓可用库存告警确认）
        const val PURCHASE_DRAFT_NOT_FOUND = 4024
        const val PURCHASE_DRAFT_STATUS_INVALID = 4025
        const val PURCHASE_DRAFT_HIGH_STOCK_CONFIRM_REQUIRED = 4026
        const val PURCHASE_DRAFT_INVALID = 4027

        const val WAREHOUSE_NOT_FOUND = 5001
        const val WAREHOUSE_CODE_DUPLICATE = 5002
        const val INVENTORY_NOT_FOUND = 5003
        const val INSUFFICIENT_AVAILABLE = 5004
        const val INSUFFICIENT_LOCKED = 5005
        const val INSUFFICIENT_UNAVAILABLE = 5006
        const val IB_NOT_FOUND = 5007
        const val IB_CODE_DUPLICATE = 5008
        const val OB_NOT_FOUND = 5009
        const val OB_CODE_DUPLICATE = 5010
        const val ADJUSTMENT_FAILED = 5011
        const val IB_STATUS_INVALID = 5012
        const val OB_STATUS_INVALID = 5013
        const val TRANSFER_NOT_FOUND = 5014
        const val TRANSFER_CODE_DUPLICATE = 5015
        const val TRANSFER_STATUS_INVALID = 5016
        const val TRANSFER_SAME_WAREHOUSE = 5017
        const val BOX_NOT_FOUND = 5018
        const val BOX_CODE_DUPLICATE = 5019
        const val DISPATCH_DESTINATION_MISMATCH = 5020
        const val INSUFFICIENT_IN_TRANSIT = 5021

        // 调拨域 DDD 改造新增（docs/transfer-ddd/transfer-domain-design.md §10）
        const val TRANSFER_PLAN_NOT_FOUND = 5022
        const val TRANSFER_PLAN_CODE_DUPLICATE = 5023
        const val TRANSFER_PLAN_STATUS_INVALID = 5024
        const val TRANSFER_PLAN_QUOTA_INSUFFICIENT = 5025
        const val QUOTA_BATCH_IMPORT_DUPLICATE = 5026
        const val QUOTA_BATCH_NOT_FOUND = 5027
        const val TRANSFER_PLAN_HAS_ACTIVE_OCCUPATION = 5028
        const val TRANSFER_FULFILLMENT_NOT_FOUND = 5029
        const val TRANSFER_FULFILLMENT_CODE_DUPLICATE = 5030
        const val TRANSFER_FULFILLMENT_STATUS_INVALID = 5031
        const val FULFILLMENT_MERGE_POLICY_VIOLATION = 5032
        const val ORDER_ALREADY_IN_FULFILLMENT = 5033
        const val BOX_QTY_EXCEED = 5034
        const val BOX_SKU_NOT_IN_MEMBER_ORDERS = 5035
        const val TRANSFER_CANCEL_QTY_EXCEED = 5036
        const val BOX_ORDER_NOT_IN_FULFILLMENT = 5037
        const val WAREHOUSE_DICT_INVALID = 5038
        const val SHOP_RULE_INVALID = 5039
        const val SHOP_RULE_NOT_FOUND = 5040
        const val SHOP_SKU_RULE_INVALID = 5041
        const val SHOP_SKU_RULE_NOT_FOUND = 5042
        const val CHANNEL_RECONCILE_IN_PROGRESS = 5043

        // 存货成本引擎（阶段 3 第 3 站）：成本凭证、价格快照调整、会计期间与审计链
        const val COST_SNAPSHOT_NOT_FOUND = 5044
        const val COST_LEDGER_NOT_FOUND = 5045
        const val COST_ALREADY_REVERSED = 5046
        const val COST_ADJUSTMENT_INVALID = 5047
        const val COST_ADJUSTMENT_DUPLICATE = 5048
        const val COST_PERIOD_CLOSED = 5049
        const val COST_PERIOD_PREVIOUS_OPEN = 5050
        const val COST_TRANSIT_RECORD_MISSING = 5051
        const val COST_AUDIT_CHAIN_BROKEN = 5052

        const val CHANNEL_NOT_FOUND = 6001
        const val CHANNEL_CODE_DUPLICATE = 6002
        const val CHANNEL_DISABLED = 6003
        const val SHIPMENT_NOT_FOUND = 6004
        const val SHIPMENT_CODE_DUPLICATE = 6005
        const val SHIPMENT_STATUS_INVALID = 6006
        const val PACKAGE_ALREADY_SHIPPED = 6007
        const val LOGISTICS_ATTR_NOT_SUPPORTED = 6008
        const val FREIGHT_TEMPLATE_NOT_FOUND = 6009
        const val FREIGHT_TEMPLATE_CODE_DUPLICATE = 6010
        const val FREIGHT_ZONE_DUPLICATE = 6011

        // task 域
        const val TASK_NOT_FOUND = 7001
        const val TASK_STATUS_INVALID = 7002
        const val TASK_HAS_NO_OUTPUT = 7003
        const val TASK_TEMPLATE_NOT_FOUND = 7004
        const val TASK_DATASOURCE_NOT_ALLOWED = 7005
        const val TASK_PRECHECK_REMOTE_FAILED = 7006
        const val TASK_IMPORT_ROWS_LIMIT_EXCEEDED = 7007

        // auth / iam 域
        const val AUTH_INVALID_CREDENTIALS = 8001
        const val AUTH_ACCOUNT_DISABLED = 8002
        const val AUTH_ACCOUNT_LOCKED = 8003
        const val AUTH_OLD_PASSWORD_INCORRECT = 8004
        const val IAM_USER_NOT_FOUND = 8005
        const val IAM_USERNAME_DUPLICATE = 8006
        const val IAM_USER_CODE_DUPLICATE = 8007
        const val IAM_ROLE_NOT_FOUND = 8008
        const val IAM_ROLE_CODE_DUPLICATE = 8009
        const val IAM_BUILT_IN_ROLE_IMMUTABLE = 8010
        const val IAM_ROLE_IN_USE = 8011
        const val IAM_CANNOT_DISABLE_SELF = 8012
        const val IAM_PERMISSION_NOT_FOUND = 8013
        const val IAM_ADMIN_PERMISSIONS_IMMUTABLE = 8014
        const val IAM_PERMISSION_CONFLICT = 8015

        // 通用/并发域（跨服务，#23）：db profile 下 @Version 乐观锁冲突等，
        // 表示「操作因并发冲突未生效，可安全重试」，区别于确定性业务失败
        const val CONCURRENT_CONFLICT = 9001

        // base 基础数据域（阶段 3 第 1 站）
        const val DICT_TYPE_NOT_FOUND = 9101
        const val DICT_TYPE_CODE_DUPLICATE = 9102
        const val DICT_TYPE_BUILT_IN_IMMUTABLE = 9103
        const val DICT_ITEM_NOT_FOUND = 9104
        const val DICT_ITEM_CODE_DUPLICATE = 9105
        const val SHOP_NOT_FOUND = 9106
        const val SHOP_CODE_DUPLICATE = 9107
        const val EXCHANGE_RATE_NOT_FOUND = 9108
        const val EXCHANGE_RATE_INVALID = 9109
        const val SHOP_SECRET_CONFIG_INVALID = 9110
        const val ASSET_NOT_FOUND = 9111
        const val ASSET_UPLOAD_INVALID = 9112
        const val ASSET_STORAGE_ERROR = 9113
        const val ASSET_PRESIGN_UNSUPPORTED = 9114

        // stats 统计域（阶段 3 第 4 站）
        const val STATS_INVALID_DATE_RANGE = 9201
        const val STATS_REBUILD_IN_PROGRESS = 9202
        const val STATS_UNSUPPORTED_DIMENSION = 9203
        const val STATS_FACT_TRANSLATION_FAILED = 9204

        // demo 演示与链路测试域
        const val DEMO_INVALID_CONFIG = 9301
        const val DEMO_ROLE_NOT_FOUND = 9302
        const val DEMO_SCENARIO_NOT_FOUND = 9303
        const val DEMO_STATE_INVALID = 9304
        const val DEMO_SYNC_CONTROL_FAILED = 9305

        // order-sync 渠道集成中枢域
        const val SYNC_DOCUMENT_NOT_FOUND = 9401
        const val SYNC_ADAPTER_NOT_FOUND = 9402
        const val SYNC_WRITEBACK_NOT_FOUND = 9403
        const val SYNC_WRITEBACK_STATUS_INVALID = 9404
    }
}
