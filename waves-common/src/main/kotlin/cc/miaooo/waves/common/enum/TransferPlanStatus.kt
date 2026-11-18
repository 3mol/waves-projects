package cc.miaooo.waves.common.enum

/** 调拨计划状态机（docs/transfer-ddd/01-plan-aggregate.md §6） */
enum class TransferPlanStatus {
    DRAFT,
    SUBMITTED,
    PERFORMING,
    FINISHED,
    CANCELLED
}
