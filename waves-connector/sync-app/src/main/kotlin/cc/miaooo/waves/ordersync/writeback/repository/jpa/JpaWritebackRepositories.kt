package cc.miaooo.waves.ordersync.writeback.repository.jpa

import cc.miaooo.waves.ordersync.writeback.WritebackStatus
import cc.miaooo.waves.ordersync.writeback.entity.FulfillmentWritebackRecord
import cc.miaooo.waves.ordersync.writeback.entity.OrderCancelWritebackRecord
import cc.miaooo.waves.ordersync.writeback.repository.FulfillmentWritebackRecordRepository
import cc.miaooo.waves.ordersync.writeback.repository.OrderCancelWritebackRecordRepository
import org.springframework.context.annotation.Profile
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable
import org.springframework.data.jpa.repository.JpaRepository
import org.springframework.data.jpa.repository.Query
import org.springframework.data.repository.query.Param
import org.springframework.stereotype.Repository

@Profile("db")
interface JpaFulfillmentWritebackRecordInner : JpaRepository<FulfillmentWritebackRecord, Long> {
    fun findByPackageCode(packageCode: String): FulfillmentWritebackRecord?

    @Query(
        """
        SELECT r FROM FulfillmentWritebackRecord r
        WHERE (:shopCode IS NULL OR r.shopCode = :shopCode)
          AND (:status IS NULL OR r.status = :status)
          AND (:packageCode IS NULL OR r.packageCode = :packageCode)
          AND (:salesOrderCode IS NULL OR r.salesOrderCode = :salesOrderCode)
        ORDER BY r.updatedAt DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("status") status: WritebackStatus?,
        @Param("packageCode") packageCode: String?,
        @Param("salesOrderCode") salesOrderCode: String?,
        pageable: Pageable,
    ): Page<FulfillmentWritebackRecord>
}

@Repository
@Profile("db")
class JpaFulfillmentWritebackRecordRepositoryAdapter(
    private val inner: JpaFulfillmentWritebackRecordInner,
) : FulfillmentWritebackRecordRepository {
    override fun save(entity: FulfillmentWritebackRecord): FulfillmentWritebackRecord = inner.save(entity)
    override fun findById(id: Long): FulfillmentWritebackRecord? = inner.findById(id).orElse(null)
    override fun findAll(): List<FulfillmentWritebackRecord> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<FulfillmentWritebackRecord> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findByPackageCode(packageCode: String): FulfillmentWritebackRecord? =
        inner.findByPackageCode(packageCode.trim())

    override fun search(
        shopCode: String?,
        status: WritebackStatus?,
        packageCode: String?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): Page<FulfillmentWritebackRecord> = inner.search(
        shopCode = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        status = status,
        packageCode = packageCode?.trim()?.takeIf { it.isNotEmpty() },
        salesOrderCode = salesOrderCode?.trim()?.takeIf { it.isNotEmpty() },
        pageable = pageable,
    )
}

@Profile("db")
interface JpaOrderCancelWritebackRecordInner : JpaRepository<OrderCancelWritebackRecord, Long> {
    fun findBySalesOrderCode(salesOrderCode: String): OrderCancelWritebackRecord?

    @Query(
        """
        SELECT r FROM OrderCancelWritebackRecord r
        WHERE (:shopCode IS NULL OR r.shopCode = :shopCode)
          AND (:status IS NULL OR r.status = :status)
          AND (:salesOrderCode IS NULL OR r.salesOrderCode = :salesOrderCode)
        ORDER BY r.updatedAt DESC
        """,
    )
    fun search(
        @Param("shopCode") shopCode: String?,
        @Param("status") status: WritebackStatus?,
        @Param("salesOrderCode") salesOrderCode: String?,
        pageable: Pageable,
    ): Page<OrderCancelWritebackRecord>
}

@Repository
@Profile("db")
class JpaOrderCancelWritebackRecordRepositoryAdapter(
    private val inner: JpaOrderCancelWritebackRecordInner,
) : OrderCancelWritebackRecordRepository {
    override fun save(entity: OrderCancelWritebackRecord): OrderCancelWritebackRecord = inner.save(entity)
    override fun findById(id: Long): OrderCancelWritebackRecord? = inner.findById(id).orElse(null)
    override fun findAll(): List<OrderCancelWritebackRecord> = inner.findAll()
    override fun findAll(pageable: Pageable): Page<OrderCancelWritebackRecord> = inner.findAll(pageable)
    override fun deleteById(id: Long): Boolean {
        if (!inner.existsById(id)) return false
        inner.deleteById(id)
        return true
    }

    override fun findBySalesOrderCode(salesOrderCode: String): OrderCancelWritebackRecord? =
        inner.findBySalesOrderCode(salesOrderCode.trim())

    override fun search(
        shopCode: String?,
        status: WritebackStatus?,
        salesOrderCode: String?,
        pageable: Pageable,
    ): Page<OrderCancelWritebackRecord> = inner.search(
        shopCode = shopCode?.trim()?.uppercase()?.takeIf { it.isNotEmpty() },
        status = status,
        salesOrderCode = salesOrderCode?.trim()?.takeIf { it.isNotEmpty() },
        pageable = pageable,
    )
}
