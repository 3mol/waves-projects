package cc.miaooo.waves.common.enum

/**
 * 调拨单流程标签轴（docs/transfer-ddd/02-transfer-order-aggregate.md §6）：
 * 不改主状态但需要防重入/筛选的第二状态轴。标签不得成为绕过主状态机守卫的旁路。
 */
enum class ProcessLabel {
    /** cancelItems 首次成功后打标：发生过部分取消的单 */
    PARTIAL_CANCELLED
}
