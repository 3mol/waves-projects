package cc.miaooo.waves.purchase.repository

import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.purchase.entity.PurchaseCostCharge
import cc.miaooo.waves.purchase.enum.PurchaseCostChargeStatus
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface PurchaseCostChargeRepository : Repository<PurchaseCostCharge, Long> {

    fun findByCode(code: String): PurchaseCostCharge?

    fun existsByCode(code: String): Boolean

    /** 按采购单编码与状态过滤分页，两个条件为 null 时不过滤；结果按创建先后倒序。 */
    fun search(
        purchaseOrderCode: String?,
        status: PurchaseCostChargeStatus?,
        pageable: Pageable,
    ): Page<PurchaseCostCharge>

    fun countByStatus(status: PurchaseCostChargeStatus): Long
}
