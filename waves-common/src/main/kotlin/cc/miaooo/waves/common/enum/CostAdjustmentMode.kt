package cc.miaooo.waves.common.enum

/**
 * 存货价格快照修改模式（见 docs/phase3-step3-finance-settlement-plan.md §4.3 B）：
 * - [PROSPECTIVE_CURRENT]：默认主模式，也是跨期（原业务已关账）时唯一合法的模式，只改写当前快照并追加 `snapshot_version`；
 * - [RETROACTIVE_REPLAY]：仅允许作用于未关账期间，通过 CQRS 事件重放生成新的 `projection_epoch` 快照时间线。
 */
enum class CostAdjustmentMode(val description: String) {
    PROSPECTIVE_CURRENT("当期即时重算"),
    RETROACTIVE_REPLAY("未关账期间事件重放"),
}
