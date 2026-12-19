package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.TransferInTransitCost
import cc.miaooo.waves.inventory.entity.TransferTransitCostStatus
import cc.miaooo.waves.inventory.repository.TransferInTransitCostRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaTransferInTransitCostRepositoryInner : JpaRepository<TransferInTransitCost, Long> {
    fun findByShipmentCodeAndSkuCode(shipmentCode: String, skuCode: String): TransferInTransitCost?
    fun findByShipmentCodeOrderBySkuCodeAsc(shipmentCode: String): List<TransferInTransitCost>
    fun findByTransferOrderCodeAndStatusOrderByShipmentCodeAscSkuCodeAsc(
        transferOrderCode: String,
        status: TransferTransitCostStatus,
    ): List<TransferInTransitCost>

    @Query(
        """
        SELECT t FROM TransferInTransitCost t
        WHERE (:shipmentCode IS NULL OR t.shipmentCode = :shipmentCode)
          AND (:transferOrderCode IS NULL OR t.transferOrderCode = :transferOrderCode)
          AND (:toWarehouseCode IS NULL OR t.toWarehouseCode = :toWarehouseCode)
          AND (:status IS NULL OR t.status = :status)
        ORDER BY t.id DESC
        """,
    )
    fun search(
        @Param("shipmentCode") shipmentCode: String?,
        @Param("transferOrderCode") transferOrderCode: String?,
        @Param("toWarehouseCode") toWarehouseCode: String?,
        @Param("status") status: TransferTransitCostStatus?,
        pageable: Pageable,
    ): Page<TransferInTransitCost>
}

@Repository
@Profile("db")
class JpaTransferInTransitCostRepositoryAdapter(
    private val inner: JpaTransferInTransitCostRepositoryInner,
) : TransferInTransitCostRepository {

    override fun save(entity: TransferInTransitCost): TransferInTransitCost = inner.save(entity)
    override fun findById(id: Long): TransferInTransitCost? = inner.findById(id).orElse(null)
    override fun findAll(): List<TransferInTransitCost> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<TransferInTransitCost> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        val exists = inner.existsById(id)
        if (exists) inner.deleteById(id)
        return exists
    }

    override fun findByShipmentCodeAndSkuCode(shipmentCode: String, skuCode: String): TransferInTransitCost? =
        inner.findByShipmentCodeAndSkuCode(shipmentCode, skuCode)

    override fun findByShipmentCode(shipmentCode: String): List<TransferInTransitCost> =
        inner.findByShipmentCodeOrderBySkuCodeAsc(shipmentCode)

    override fun findByTransferOrderCodeAndStatus(
        transferOrderCode: String,
        status: TransferTransitCostStatus,
    ): List<TransferInTransitCost> =
        inner.findByTransferOrderCodeAndStatusOrderByShipmentCodeAscSkuCodeAsc(transferOrderCode, status)

    override fun search(
        shipmentCode: String?,
        transferOrderCode: String?,
        toWarehouseCode: String?,
        status: TransferTransitCostStatus?,
        pageable: Pageable,
    ): Page<TransferInTransitCost> = inner.search(
        shipmentCode?.trim()?.takeIf { it.isNotEmpty() },
        transferOrderCode?.trim()?.takeIf { it.isNotEmpty() },
        toWarehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        status,
        pageable,
    )
}
