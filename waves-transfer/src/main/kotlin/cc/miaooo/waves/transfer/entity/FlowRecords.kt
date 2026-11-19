package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.entity.ValueObject
import jakarta.persistence.Column
import jakarta.persistence.Embeddable
import jakarta.persistence.Enumerated
import jakarta.persistence.EnumType
import jakarta.persistence.MappedSuperclass
import java.time.LocalDateTime

/**
 * 流水值基类（02 文档 §2 Flow 共同模式）：
 * qty 恒为正（方向由 kind 决定）；sourceRef 来源引用；operator 谁；createdAt 何时——审计闭环。
 * 不继承 BaseEntity、无代理主键、无 updated_at；createdAt 由构造器赋值
 * （@PrePersist 对 ElementCollection 不生效，恰好给出正确的事实时间语义）。
 * 子类不得声明为 data class（继承字段不参与 data equals）——判等基于全字段。
 */
// @MappedSuperclass 必须有：JPA 规定 @Embeddable 继承「非注解基类」时基类字段
// 不参与持久化（实测 insert 丢列、qty 违反非空约束）；标注后基类字段进入子类映射
@MappedSuperclass
abstract class FlowRecord(
    @Column(name = "qty", nullable = false)
    val qty: Int,

    @Column(name = "source_ref", nullable = false)
    val sourceRef: String,

    @Column(name = "operator_id", nullable = false)
    val operatorId: String,

    @Column(name = "operator_name", nullable = false)
    val operatorName: String,

    @Column(name = "created_at", nullable = false)
    val createdAt: LocalDateTime = LocalDateTime.now(),
) : ValueObject {

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is FlowRecord) return false
        return qty == other.qty && sourceRef == other.sourceRef &&
            operatorId == other.operatorId && createdAt == other.createdAt
    }

    override fun hashCode(): Int {
        var result = qty
        result = 31 * result + sourceRef.hashCode()
        result = 31 * result + operatorId.hashCode()
        result = 31 * result + createdAt.hashCode()
        return result
    }
}

enum class QuantityFlowKind { PLANNED, DISPATCHED, DELIVERED, CANCELLED }

/** 行级数量流水：宿主 = 货物行；append-only；同类可多条（流水是 List 不是 Set） */
@Embeddable
class QuantityFlow(
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    val kind: QuantityFlowKind = QuantityFlowKind.PLANNED,

    qty: Int = 0,
    sourceRef: String = "",
    operatorId: String = "system",
    operatorName: String = "系统",
    createdAt: LocalDateTime = LocalDateTime.now(),
) : FlowRecord(qty, sourceRef, operatorId, operatorName, createdAt) {

    override fun equals(other: Any?): Boolean = other is QuantityFlow && other.kind == kind && super.equals(other)

    override fun hashCode(): Int = 31 * super.hashCode() + kind.hashCode()
}

enum class QuotaFlowKind { OCCUPY, REDUCE, RELEASE }

/** 根级额度流水：宿主 = 单根，自身携带 sku 维度；投影 = Σ带方向增量（单一净值） */
@Embeddable
class QuotaFlow(
    @Column(name = "sku_code", nullable = false)
    val skuCode: String = "",

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false)
    val kind: QuotaFlowKind = QuotaFlowKind.OCCUPY,

    qty: Int = 0,
    sourceRef: String = "",
    operatorId: String = "system",
    operatorName: String = "系统",
    createdAt: LocalDateTime = LocalDateTime.now(),
) : FlowRecord(qty, sourceRef, operatorId, operatorName, createdAt) {

    override fun equals(other: Any?): Boolean = other is QuotaFlow && other.kind == kind && other.skuCode == skuCode && super.equals(other)

    override fun hashCode(): Int {
        var result = super.hashCode()
        result = 31 * result + skuCode.hashCode()
        result = 31 * result + kind.hashCode()
        return result
    }
}
