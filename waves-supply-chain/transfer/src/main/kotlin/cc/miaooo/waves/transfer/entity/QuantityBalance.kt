package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.entity.ValueObject
import cc.miaooo.waves.common.exception.BusinessException

/**
 * 行级数量投影（02 文档 §3）：由 QuantityFlow 流水聚合而来，无任何可变数量列（INV-T9）。
 * checkAppend 是非负链守卫（INV-T1/T2/T3）的唯一校验入口。
 */
class QuantityBalance private constructor(
    private val quantities: Map<QuantityFlowKind, Int>,
) : ValueObject {

    fun qtyOf(kind: QuantityFlowKind): Int = quantities[kind] ?: 0

    /** 余量 = planned − cancelled − dispatched（派生，不入集合） */
    val remainingQty: Int
        get() = qtyOf(QuantityFlowKind.PLANNED) - qtyOf(QuantityFlowKind.CANCELLED) - qtyOf(QuantityFlowKind.DISPATCHED)

    fun checkAppend(flow: QuantityFlow) {
        when (flow.kind) {
            QuantityFlowKind.CANCELLED -> {
                // INV-T1：cancelled ≤ planned − dispatched
                val bound = qtyOf(QuantityFlowKind.PLANNED) - qtyOf(QuantityFlowKind.DISPATCHED)
                if (qtyOf(QuantityFlowKind.CANCELLED) + flow.qty > bound) {
                    throw cancelExceed("取消", qtyOf(QuantityFlowKind.CANCELLED), flow.qty, bound)
                }
            }
            QuantityFlowKind.DISPATCHED -> {
                // INV-T2：dispatched ≤ planned − cancelled
                val bound = qtyOf(QuantityFlowKind.PLANNED) - qtyOf(QuantityFlowKind.CANCELLED)
                if (qtyOf(QuantityFlowKind.DISPATCHED) + flow.qty > bound) {
                    throw cancelExceed("交运", qtyOf(QuantityFlowKind.DISPATCHED), flow.qty, bound)
                }
            }
            QuantityFlowKind.DELIVERED -> {
                // INV-T3：delivered ≤ dispatched
                val bound = qtyOf(QuantityFlowKind.DISPATCHED)
                if (qtyOf(QuantityFlowKind.DELIVERED) + flow.qty > bound) {
                    throw cancelExceed("签收", qtyOf(QuantityFlowKind.DELIVERED), flow.qty, bound)
                }
            }
            QuantityFlowKind.PLANNED -> Unit // 确认时逐行首条，无前置约束
        }
    }

    private fun cancelExceed(action: String, current: Int, delta: Int, bound: Int) = BusinessException(
        BusinessException.TRANSFER_CANCEL_QTY_EXCEED,
        "${action}数量超出守恒余量: 当前=$current, 本次=$delta, 上限=$bound"
    )

    companion object {
        fun of(flows: List<QuantityFlow>): QuantityBalance =
            QuantityBalance(flows.groupBy({ it.kind }) { it.qty }.mapValues { (_, v) -> v.sum() })
    }
}
