package cc.miaooo.waves.inventory.repository.jpa

import cc.miaooo.waves.inventory.entity.InventoryCostAuditLog
import cc.miaooo.waves.inventory.repository.InventoryCostAuditLogRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

interface JpaInventoryCostAuditLogRepositoryInner : JpaRepository<InventoryCostAuditLog, Long> {
    fun findByAuditCode(auditCode: String): InventoryCostAuditLog?
    fun findFirstByWarehouseCodeAndSkuCodeOrderByIdDesc(warehouseCode: String, skuCode: String): InventoryCostAuditLog?
    fun findByWarehouseCodeAndSkuCodeOrderByIdAsc(warehouseCode: String, skuCode: String): List<InventoryCostAuditLog>

    @Query(
        """
        SELECT a FROM InventoryCostAuditLog a
        WHERE (:warehouseCode IS NULL OR a.warehouseCode = :warehouseCode)
          AND (:skuCode IS NULL OR a.skuCode = :skuCode)
          AND (:actionType IS NULL OR a.actionType = :actionType)
        ORDER BY a.id DESC
        """,
    )
    fun search(
        @Param("warehouseCode") warehouseCode: String?,
        @Param("skuCode") skuCode: String?,
        @Param("actionType") actionType: String?,
        pageable: Pageable,
    ): Page<InventoryCostAuditLog>
}

@Repository
@Profile("db")
class JpaInventoryCostAuditLogRepositoryAdapter(
    private val inner: JpaInventoryCostAuditLogRepositoryInner,
) : InventoryCostAuditLogRepository {

    override fun save(entity: InventoryCostAuditLog): InventoryCostAuditLog = inner.save(entity)

    override fun findByAuditCode(auditCode: String): InventoryCostAuditLog? =
        inner.findByAuditCode(auditCode)

    override fun findLatestByWarehouseAndSku(warehouseCode: String, skuCode: String): InventoryCostAuditLog? =
        inner.findFirstByWarehouseCodeAndSkuCodeOrderByIdDesc(warehouseCode, skuCode)

    override fun findByWarehouseAndSkuOrderByIdAsc(
        warehouseCode: String,
        skuCode: String,
    ): List<InventoryCostAuditLog> =
        inner.findByWarehouseCodeAndSkuCodeOrderByIdAsc(warehouseCode, skuCode)

    override fun search(
        warehouseCode: String?,
        skuCode: String?,
        actionType: String?,
        pageable: Pageable,
    ): Page<InventoryCostAuditLog> = inner.search(
        warehouseCode?.trim()?.takeIf { it.isNotEmpty() },
        skuCode?.trim()?.takeIf { it.isNotEmpty() },
        actionType?.trim()?.takeIf { it.isNotEmpty() },
        pageable,
    )
}
