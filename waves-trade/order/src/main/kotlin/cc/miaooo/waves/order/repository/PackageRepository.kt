package cc.miaooo.waves.order.repository

import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.common.repository.Repository
import cc.miaooo.waves.order.entity.Package
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface PackageRepository : Repository<Package, Long> {

    fun findByCode(code: String): Package?

    fun existsByCode(code: String): Boolean

    fun listByFulfillmentCode(fulfillmentOrderCode: String): List<Package>

    fun findByStatusIn(statuses: List<PackageStatus>, pageable: Pageable): Page<Package>

    fun countByStatus(status: PackageStatus): Long

    /**
     * 原子创建（putIfAbsent 语义，#23）：
     * - 编码未被占用 → 落库并返回入参实体（同一实例）；
     * - 编码已存在 → 返回已存在的实体（≠入参实例，调用方据此判定冲突）。
     *
     * in-memory 实现以仓储级互斥保证「按编码查 + 插入」为临界区；
     * db 实现依赖 package_code 唯一约束，并发撞约束时抛
     * BusinessException(PACKAGE_CODE_DUPLICATE)。
     */
    fun saveIfAbsent(entity: Package): Package
}
