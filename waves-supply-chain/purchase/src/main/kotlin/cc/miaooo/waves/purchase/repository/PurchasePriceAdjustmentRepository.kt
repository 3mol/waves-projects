package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchasePriceAdjustment
import cc.miaooo.waves.purchase.enum.PurchasePriceAdjustmentStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface PurchasePriceAdjustmentRepository : Repository<PurchasePriceAdjustment, Long> {

    fun findByCode(code: String): PurchasePriceAdjustment?

    fun existsByCode(code: String): Boolean

    /** 按采购单编码、收货单编码与状态过滤分页，条件为 null 时不过滤；结果按创建先后倒序。 */
    fun search(
        purchaseOrderCode: String?,
        receiveOrderCode: String?,
        status: PurchasePriceAdjustmentStatus?,
        pageable: Pageable,
    ): Page<PurchasePriceAdjustment>

    fun countByStatus(status: PurchasePriceAdjustmentStatus): Long
}
