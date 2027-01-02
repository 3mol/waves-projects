package cc.miaooo.waves.order.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.StatusStatsResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.dto.unwrapOrThrow
import cc.miaooo.waves.common.enum.FulfillmentStatus
import cc.miaooo.waves.common.enum.PackageStatus
import cc.miaooo.waves.common.event.EventPublisher
import cc.miaooo.waves.common.event.HandedOverItemPayload
import cc.miaooo.waves.common.event.SalesPackageHandedOver
import cc.miaooo.waves.common.event.SalesPackageHandedOverPayload
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.client.LogisticsFeignClient
import cc.miaooo.waves.logistics.client.dto.CreateShipmentRequest
import cc.miaooo.waves.logistics.client.dto.ShipmentClientResponse
import cc.miaooo.waves.order.dto.CreatePackageRequest
import cc.miaooo.waves.order.dto.HandoverRequest
import cc.miaooo.waves.order.dto.PackageItemResponse
import cc.miaooo.waves.order.dto.PackageResponse
import cc.miaooo.waves.order.entity.Package
import cc.miaooo.waves.order.entity.PackageItem
import cc.miaooo.waves.order.entity.SalesOrder
import cc.miaooo.waves.order.repository.PackageRepository
import cc.miaooo.waves.order.repository.SalesOrderRepository
import feign.FeignException
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap

@Service
@Transactional
class PackageService protected constructor(
    private val packageRepository: PackageRepository,
    private val fulfillmentOrderServiceSupplier: () -> FulfillmentOrderService,
    private val logisticsFeignClient: LogisticsFeignClient,
    private val salesOrderRepository: SalesOrderRepository? = null,
    private val eventPublisher: EventPublisher? = null,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Spring AOT / GraalVM Native 下 `@Lazy` 与 `@Transactional` 叠加会触发 CGLIB `setCallbacks` 类型转换异常，
     * 使用 [ObjectProvider] 延迟解析循环依赖，避免生成额外的懒加载 CGLIB 代理。
     */
    @Autowired
    constructor(
        packageRepository: PackageRepository,
        fulfillmentOrderServiceProvider: ObjectProvider<FulfillmentOrderService>,
        logisticsFeignClient: LogisticsFeignClient,
        salesOrderRepository: SalesOrderRepository,
        eventPublisher: EventPublisher,
    ) : this(
        packageRepository = packageRepository,
        fulfillmentOrderServiceSupplier = { fulfillmentOrderServiceProvider.getObject() },
        logisticsFeignClient = logisticsFeignClient,
        salesOrderRepository = salesOrderRepository,
        eventPublisher = eventPublisher,
    )

    constructor(
        packageRepository: PackageRepository,
        fulfillmentOrderService: FulfillmentOrderService,
        logisticsFeignClient: LogisticsFeignClient,
        salesOrderRepository: SalesOrderRepository? = null,
        eventPublisher: EventPublisher? = null,
    ) : this(
        packageRepository = packageRepository,
        fulfillmentOrderServiceSupplier = { fulfillmentOrderService },
        logisticsFeignClient = logisticsFeignClient,
        salesOrderRepository = salesOrderRepository,
        eventPublisher = eventPublisher,
    )

    private val fulfillmentOrderService: FulfillmentOrderService
        get() = fulfillmentOrderServiceSupplier()

    /**
     * #23：同一履约单的「累计打包量校验 + 创建」互斥体（按 fulfillmentOrderCode 粒度，
     * 参照 InventoryService 的服务级锁模式）。校验与落库不在同一临界区时，
     * 并发包裹可双双通过「已打包 + 本次 ≤ 履约量」校验造成超打包。
     */
    private val createLocks = ConcurrentHashMap<String, Any>()

    private fun createLock(fulfillmentOrderCode: String): Any =
        createLocks.computeIfAbsent(fulfillmentOrderCode) { Any() }

    fun create(request: CreatePackageRequest): PackageResponse =
        synchronized(createLock(request.fulfillmentOrderCode)) {
            doCreate(request)
        }

    private fun doCreate(request: CreatePackageRequest): PackageResponse {
        if (packageRepository.existsByCode(request.packageCode)) {
            throw BusinessException(
                BusinessException.PACKAGE_CODE_DUPLICATE,
                "包裹编码已存在: ${request.packageCode}"
            )
        }

        val f = fulfillmentOrderService.findByCode(request.fulfillmentOrderCode)
            ?: throw BusinessException(
                BusinessException.FULFILLMENT_NOT_FOUND,
                "履约单不存在: ${request.fulfillmentOrderCode}"
            )

        if (f.status != FulfillmentStatus.PENDING && f.status != FulfillmentStatus.PICKING) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "仅PENDING/PICKING状态的履约单可创建包裹，当前状态: ${f.status}"
            )
        }

        // Enforce cumulative package qty ≤ fulfillment qty per SKU.
        // 与下方落库在同一互斥区内（#23），并发创建不会双双通过累计量校验。
        request.items.forEach { reqItem ->
            val fulfillmentQty = f.items.find { it.skuCode == reqItem.skuCode }?.quantity
                ?: throw BusinessException(
                    BusinessException.PACKAGE_QTY_EXCEED,
                    "履约单中不存在此SKU: ${reqItem.skuCode}"
                )
            val alreadyPacked = packageRepository
                .listByFulfillmentCode(request.fulfillmentOrderCode)
                .flatMap { it.items }
                .filter { it.skuCode == reqItem.skuCode }
                .sumOf { it.quantity }
            if (alreadyPacked + reqItem.quantity > fulfillmentQty) {
                throw BusinessException(
                    BusinessException.PACKAGE_QTY_EXCEED,
                    "包裹数量超过履约数量: SKU=${reqItem.skuCode}, 履约=$fulfillmentQty, 已打包=$alreadyPacked, 本次=${reqItem.quantity}"
                )
            }
        }

        val pkg = Package().apply {
            packageCode = request.packageCode
            fulfillmentOrderCode = request.fulfillmentOrderCode
            status = PackageStatus.CREATED
            items = request.items.map { PackageItem(it.skuCode, it.quantity) }.toMutableList()
        }
        val saved = packageRepository.saveIfAbsent(pkg)
        if (saved !== pkg) {
            // 并发同码（跨履约单，未被履约单级互斥区覆盖）抢先落库——判为编码冲突
            throw BusinessException(
                BusinessException.PACKAGE_CODE_DUPLICATE,
                "包裹编码已存在: ${request.packageCode}"
            )
        }
        return toResponse(saved)
    }

    fun getByCode(code: String): PackageResponse {
        val p = findByCode(code)
            ?: throw BusinessException(BusinessException.PACKAGE_NOT_FOUND, "包裹不存在: $code")
        return toResponse(p)
    }

    fun list(
        pageable: Pageable,
        statuses: List<PackageStatus>? = null,
    ): PageResponse<PackageResponse> {
        val page = if (statuses.isNullOrEmpty()) {
            packageRepository.findAll(pageable)
        } else {
            packageRepository.findByStatusIn(statuses, pageable)
        }
        return page.toResponse(::toResponse)
    }

    fun stats(): StatusStatsResponse {
        val byStatus = PackageStatus.entries.associate {
            it.name to packageRepository.countByStatus(it)
        }
        return StatusStatsResponse(
            total = byStatus.values.sum(),
            byStatus = byStatus,
        )
    }

    fun findByFulfillmentCode(fulfillmentOrderCode: String): List<Package> =
        packageRepository.listByFulfillmentCode(fulfillmentOrderCode)

    fun weigh(code: String, weight: BigDecimal): PackageResponse {
        val p = findByCode(code)
            ?: throw BusinessException(BusinessException.PACKAGE_NOT_FOUND, "包裹不存在: $code")
        if (p.status != PackageStatus.CREATED) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "仅CREATED状态可称重，当前状态: ${p.status}"
            )
        }
        p.weight = weight
        return toResponse(p)
    }

    fun pack(code: String): PackageResponse {
        val p = findByCode(code)
            ?: throw BusinessException(BusinessException.PACKAGE_NOT_FOUND, "包裹不存在: $code")
        if (p.status != PackageStatus.CREATED) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "仅CREATED状态可打包，当前状态: ${p.status}"
            )
        }
        ensureFulfillmentNotCancelled(p.fulfillmentOrderCode, action = "打包")
        p.status = PackageStatus.PACKED
        fulfillmentOrderService.markPackedIfAllPacked(p.fulfillmentOrderCode)
        return toResponse(p)
    }

    fun handover(code: String, request: HandoverRequest): PackageResponse {
        val p = findByCode(code)
            ?: throw BusinessException(BusinessException.PACKAGE_NOT_FOUND, "包裹不存在: $code")
        if (p.status != PackageStatus.PACKED) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "仅PACKED状态可交接物流，当前状态: ${p.status}"
            )
        }
        // 前置校验全部通过后才调 logistics 创建运单，避免已取消履约单的包裹被交接出库
        ensureFulfillmentNotCancelled(p.fulfillmentOrderCode, action = "交接物流")

        // Call logistics to create a shipment
        val shipment = createShipment(p.packageCode, request, p.weight)
        p.shipmentCode = shipment.shipmentCode
        p.status = PackageStatus.HANDED_OVER

        // When all packages of the fulfillment are handed over, confirm the outbound and mark shipped
        fulfillmentOrderService.markShippedIfAllHandedOver(p.fulfillmentOrderCode)
        publishPackageHandedOver(p, shipment, request)
        return toResponse(p)
    }

    private fun publishPackageHandedOver(
        p: Package,
        shipment: ShipmentClientResponse,
        request: HandoverRequest,
    ) {
        val publisher = eventPublisher ?: return
        val fulfillment = fulfillmentOrderService.findByCode(p.fulfillmentOrderCode) ?: return
        val order = salesOrderRepository?.findByCode(fulfillment.salesOrderCode) ?: return
        val mappedItems = mapPackageItemsToOrderLines(p, order)
        val event = SalesPackageHandedOver(
            aggregateId = "${order.shopCode}:${p.packageCode}",
            payload = SalesPackageHandedOverPayload(
                salesOrderCode = order.salesOrderCode,
                platformOrderNo = order.platformOrderNo,
                salesPlatform = order.salesPlatform,
                shopCode = order.shopCode,
                fulfillmentOrderCode = p.fulfillmentOrderCode,
                packageCode = p.packageCode,
                shipmentCode = shipment.shipmentCode,
                channelCode = shipment.channelCode.ifBlank { request.channelCode },
                trackingNo = shipment.trackingNo,
                handedOverAt = LocalDateTime.now(),
                items = mappedItems,
            ),
        )
        if (publisher.isTransactional) {
            publisher.publish(event)
        } else {
            runCatching { publisher.publish(event) }
                .onFailure { log.warn("发布 SalesPackageHandedOver 失败: pkg={}, {}", p.packageCode, it.message) }
        }
    }

    private fun mapPackageItemsToOrderLines(p: Package, order: SalesOrder): List<HandedOverItemPayload> {
        val remainingLines = order.items.map { it.platformSku to (it.productSku to it.quantity) }.toMutableList()
        val result = mutableListOf<HandedOverItemPayload>()
        for (pkgItem in p.items) {
            var needed = pkgItem.quantity
            var idx = 0
            while (needed > 0 && idx < remainingLines.size) {
                val (platformSku, skuAndQty) = remainingLines[idx]
                val (productSku, availQty) = skuAndQty
                if (productSku == pkgItem.skuCode && availQty > 0) {
                    val take = minOf(needed, availQty)
                    result.add(HandedOverItemPayload(platformSku = platformSku, productSku = productSku, quantity = take))
                    remainingLines[idx] = platformSku to (productSku to (availQty - take))
                    needed -= take
                }
                idx++
            }
            if (needed > 0) {
                result.add(HandedOverItemPayload(platformSku = pkgItem.skuCode, productSku = pkgItem.skuCode, quantity = needed))
            }
        }
        return result
    }

    /** Internal cascade-cancel used when a fulfillment is cancelled. */
    fun cancelInternal(code: String) {
        val p = findByCode(code) ?: return
        if (p.status == PackageStatus.CREATED || p.status == PackageStatus.PACKED) {
            p.status = PackageStatus.CANCELLED
        }
    }

    fun findByCode(code: String): Package? = packageRepository.findByCode(code)

    private fun ensureFulfillmentNotCancelled(fulfillmentOrderCode: String, action: String) {
        val f = fulfillmentOrderService.findByCode(fulfillmentOrderCode) ?: return
        if (f.status == FulfillmentStatus.CANCELLED) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "履约单已取消，包裹不可$action: $fulfillmentOrderCode"
            )
        }
    }

    private fun createShipment(
        packageCode: String,
        request: HandoverRequest,
        weight: BigDecimal?
    ): ShipmentClientResponse {
        val createRequest = CreateShipmentRequest(
            shipmentCode = "SHP-$packageCode",
            packageCode = packageCode,
            channelCode = request.channelCode,
            destinationCountry = request.destinationCountry,
            destinationZone = request.destinationZone,
            logisticsAttributes = request.logisticsAttributes,
            weight = weight
        )
        try {
            return logisticsFeignClient.createShipment(createRequest).unwrapOrThrow()
        } catch (e: BusinessException) {
            if (e.code == BusinessException.SHIPMENT_CODE_DUPLICATE ||
                e.code == BusinessException.PACKAGE_ALREADY_SHIPPED
            ) {
                val existing = try {
                    logisticsFeignClient.listByPackage(packageCode).unwrapOrThrow()
                        .firstOrNull { it.packageCode == packageCode }
                } catch (fe: FeignException) {
                    throw BusinessException(
                        BusinessException.FULFILLMENT_STATUS_INVALID,
                        "调用 logistics 服务查询包裹运单失败: ${fe.message}"
                    )
                }
                if (existing != null) {
                    return existing
                }
            }
            throw e
        } catch (e: FeignException) {
            throw BusinessException(
                BusinessException.FULFILLMENT_STATUS_INVALID,
                "调用 logistics 服务创建运单失败: ${e.message}"
            )
        }
    }

    fun toResponse(p: Package): PackageResponse {
        return PackageResponse(
            id = p.id,
            packageCode = p.packageCode,
            fulfillmentOrderCode = p.fulfillmentOrderCode,
            weight = p.weight,
            shipmentCode = p.shipmentCode,
            status = p.status,
            items = p.items.map { PackageItemResponse(it.skuCode, it.quantity) },
            createdAt = p.createdAt,
            updatedAt = p.updatedAt,
        )
    }
}
