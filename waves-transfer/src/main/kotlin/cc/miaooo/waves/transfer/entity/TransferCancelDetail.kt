package cc.miaooo.waves.transfer.entity

import cc.miaooo.waves.common.dto.SkuQty
import jakarta.persistence.CascadeType
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.CollectionTable
import jakarta.persistence.JoinColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.Table

enum class TransferCancelType { FULL, PARTIAL }

/**
 * 取消留痕（02 文档 §2）：append-only 人读快照，每次取消（整单/部分）追加一条，永不修改删除。
 * 因含嵌套集合保持实体映射（值化边界的显式例外）。
 */
@Entity
@Table(name = "transfer_cancel_detail")
class TransferCancelDetail(
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    var type: TransferCancelType = TransferCancelType.FULL,

    @Column(nullable = false, length = 512)
    var reason: String = "",

    @Column(name = "operator_id", nullable = false)
    var operatorId: String = "system",

    @Column(name = "operator_name", nullable = false)
    var operatorName: String = "系统",

) : cc.miaooo.waves.common.entity.BaseEntity() {

    @ElementCollection(fetch = jakarta.persistence.FetchType.EAGER)
    @CollectionTable(
        name = "transfer_cancel_detail_item",
        joinColumns = [JoinColumn(name = "cancel_detail_id", nullable = false)],
    )
    var items: MutableList<SkuQtyEmbeddable> = mutableListOf()
}

/** SkuQty 的可嵌入形态（SkuQty 本体在 waves-common 作事件/请求载荷，保持无 JPA 依赖） */
@jakarta.persistence.Embeddable
class SkuQtyEmbeddable(
    @Column(name = "sku_code", nullable = false)
    var skuCode: String = "",

    @Column(name = "quantity", nullable = false)
    var quantity: Int = 0,
) : cc.miaooo.waves.common.entity.ValueObject {
    constructor(sq: SkuQty) : this(sq.skuCode, sq.quantity)

    fun toSkuQty() = SkuQty(skuCode, quantity)
}
