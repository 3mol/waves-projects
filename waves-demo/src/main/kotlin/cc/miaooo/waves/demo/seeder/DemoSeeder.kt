package cc.miaooo.waves.demo.seeder

import cc.miaooo.waves.demo.client.DemoApiException
import cc.miaooo.waves.demo.client.RoleHttpClient
import cc.miaooo.waves.demo.config.DemoProperties
import cc.miaooo.waves.demo.logging.DemoEventLogger
import org.springframework.stereotype.Component
import java.math.BigDecimal
import java.util.UUID

/**
 * 幂等初始化器：每次启动检查演示角色/账号、基础主数据、商品上架（绑定 WAVESSHOP）、
 * 店铺库存规则与期初入库单；缺失才创建，重复启动安全。
 */
@Component
class DemoSeeder(
    private val props: DemoProperties,
    private val http: RoleHttpClient,
    private val eventLogger: DemoEventLogger,
) {
    private val role = "seeder"
    private val admin get() = props.adminUsername

    data class DemoAccountSpec(
        val roleCode: String,
        val roleName: String,
        val username: String,
        val displayName: String,
        val permissions: List<String>,
    )

    private val accounts = listOf(
        DemoAccountSpec(
            roleCode = "DEMO_ORDER_REVIEWER",
            roleName = "演示-审单员",
            username = "demo_order_reviewer",
            displayName = "演示审单员",
            permissions = listOf("order:sales:read", "order:sales:confirm", "order:sales:write"),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_PICKER",
            roleName = "演示-拣货员",
            username = "demo_picker",
            displayName = "演示拣货员",
            permissions = listOf(
                "order:sales:read",
                "order:fulfillment:read",
                "order:fulfillment:write",
                "inventory:warehouse:read",
                "inventory:outbound:write",
                "inventory:outbound:confirm",
                "goods:sku:read",
            ),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_PACKER",
            roleName = "演示-打包交接员",
            username = "demo_packer",
            displayName = "演示打包交接员",
            permissions = listOf(
                "order:fulfillment:read",
                "order:package:read",
                "order:package:write",
                "order:package:handover",
                "inventory:outbound:write",
                "inventory:outbound:confirm",
                "logistics:shipment:read",
                "logistics:shipment:write",
                "base:dict:read",
            ),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_CARRIER",
            roleName = "演示-承运商",
            username = "demo_carrier",
            displayName = "演示承运商",
            permissions = listOf("logistics:shipment:read", "logistics:shipment:write", "base:dict:read"),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_BUYER",
            roleName = "演示-采购员",
            username = "demo_buyer",
            displayName = "演示采购员",
            permissions = listOf("inventory:stock:read", "goods:sku:read", "base:dict:read", "purchase:order:read", "purchase:order:write"),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_SUPPLIER",
            roleName = "演示-供应商",
            username = "demo_supplier",
            displayName = "演示供应商",
            permissions = listOf("purchase:order:read", "purchase:order:confirm", "purchase:order:write", "base:dict:read"),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_RECEIVER",
            roleName = "演示-收货员",
            username = "demo_receiver",
            displayName = "演示收货员",
            permissions = listOf(
                "purchase:order:read",
                "purchase:receive:read",
                "purchase:receive:write",
                "purchase:receive:confirm",
                "inventory:warehouse:read",
                "inventory:inbound:read",
                "inventory:inbound:write",
                "inventory:inbound:confirm",
                "goods:sku:read",
                "base:dict:read",
            ),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_TRANSFER_PLANNER",
            roleName = "演示-调拨计划员",
            username = "demo_transfer_planner",
            displayName = "演示调拨计划员",
            permissions = listOf(
                "inventory:stock:read",
                "inventory:warehouse:read",
                "inventory:outbound:write",
                "goods:sku:read",
                "transfer:plan:read",
                "transfer:plan:write",
                "transfer:order:read",
                "transfer:order:write",
                "transfer:order:confirm",
                "base:dict:read",
            ),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_TRANSFER_OPS",
            roleName = "演示-调拨仓干线",
            username = "demo_transfer_ops",
            displayName = "演示调拨仓干线",
            permissions = listOf(
                "transfer:order:read",
                "transfer:fulfillment:read",
                "transfer:fulfillment:write",
                "transfer:fulfillment:dispatch",
                "inventory:outbound:write",
                "inventory:outbound:confirm",
                "logistics:shipment:read",
                "logistics:shipment:write",
                "base:dict:read",
            ),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_FINANCE",
            roleName = "演示-财务",
            username = "demo_finance",
            displayName = "演示财务",
            permissions = listOf(
                "settlement:item:read",
                "settlement:order:read",
                "settlement:order:write",
                "settlement:order:confirm",
                "settlement:payment:read",
                "settlement:payment:write",
                "base:dict:read",
            ),
        ),
        DemoAccountSpec(
            roleCode = "DEMO_TASK_USER",
            roleName = "演示-任务中心用户",
            username = "demo_task_user",
            displayName = "演示任务中心用户",
            permissions = listOf("task:job:read", "task:export:create", "goods:sku:read"),
        ),
    )

    private val demoSkus = listOf(
        Triple("DEMO-SKU-01", "DEMO-PSKU-01", "演示商品 A"),
        Triple("DEMO-SKU-02", "DEMO-PSKU-02", "演示商品 B"),
        Triple("DEMO-SKU-03", "DEMO-PSKU-03", "演示商品 C"),
    )

    fun seed(runId: String) {
        eventLogger.control("seeder started", mapOf("runId" to runId))
        ensureRolesAndUsers(runId)
        ensureMasterData(runId)
        ensureGoodsAndRules(runId)
        ensureInitialStock(runId)
        eventLogger.control("seeder completed", mapOf("runId" to runId))
    }

    private fun ensureRolesAndUsers(runId: String) {
        val existingRoles = http.getJson(role, admin, runId, "/api/iam/roles")
            .map { it.path("roleCode").asText() }.toSet()
        val existingUsers = http.getJson(role, admin, runId, "/api/iam/users?page=0&size=200")
            .path("content").map { it.path("username").asText() }.toSet()

        for (spec in accounts) {
            if (spec.roleCode !in existingRoles) {
                runCatching {
                    http.postJson(
                        role,
                        admin,
                        runId,
                        "/api/iam/roles",
                        mapOf(
                            "roleCode" to spec.roleCode,
                            "roleName" to spec.roleName,
                            "description" to "waves-demo 自动创建的演示角色",
                            "permissionCodes" to spec.permissions,
                        ),
                    )
                }.onFailure {
                    eventLogger.control(
                        "create demo role failed (will continue if already exists): ${spec.roleCode}",
                        mapOf("error" to it.message),
                    )
                }
            } else {
                runCatching {
                    http.putJson(
                        role,
                        admin,
                        runId,
                        "/api/iam/roles/${spec.roleCode}/permissions",
                        mapOf("permissionCodes" to spec.permissions),
                    )
                }.onFailure {
                    eventLogger.control(
                        "sync demo role permissions failed: ${spec.roleCode}",
                        mapOf("error" to it.message),
                    )
                }
            }
            if (spec.username !in existingUsers) {
                runCatching {
                    http.postJson(
                        role,
                        admin,
                        runId,
                        "/api/iam/users",
                        mapOf(
                            "username" to spec.username,
                            "displayName" to spec.displayName,
                            "password" to props.demoUserPassword,
                            "roleCodes" to listOf(spec.roleCode),
                        ),
                    )
                }.onFailure {
                    eventLogger.control(
                        "create demo user failed (will continue if already exists): ${spec.username}",
                        mapOf("error" to it.message),
                    )
                }
            }
        }
    }

    private fun ensureMasterData(runId: String) {
        ensureIfMissing(runId, "/api/category/code/DEMO-CAT", "/api/category") {
            mapOf("code" to "DEMO-CAT", "name" to "演示分类")
        }
        ensureIfMissing(runId, "/api/warehouse/code/${props.warehouseCode}", "/api/warehouse") {
            mapOf(
                "code" to props.warehouseCode,
                "name" to "演示主仓",
                "address" to "北京市朝阳区演示园区 1 号",
                "type" to "SELF_OWNED",
            )
        }
        ensureIfMissing(runId, "/api/warehouse/code/${props.subWarehouseCode}", "/api/warehouse") {
            mapOf(
                "code" to props.subWarehouseCode,
                "name" to "演示次仓",
                "address" to "上海市浦东新区演示园区 2 号",
                "type" to "SELF_OWNED",
            )
        }
        ensureIfMissing(runId, "/api/supplier/code/${props.supplierCode}", "/api/supplier") {
            mapOf(
                "code" to props.supplierCode,
                "name" to "演示供应商",
                "contactName" to "演示联系人",
                "contactPhone" to "13800000000",
                "address" to "深圳市南山区",
            )
        }
        ensureIfMissing(runId, "/api/logistics-channel/code/${props.channelCode}", "/api/logistics-channel") {
            mapOf(
                "code" to props.channelCode,
                "name" to "演示快递渠道",
                "carrier" to "SF",
                "type" to "INTERNATIONAL_EXPRESS",
                "enabled" to true,
            )
        }
        ensureIfMissing(runId, "/api/freight-template/code/DEMO-FT-CN", "/api/freight-template") {
            mapOf(
                "code" to "DEMO-FT-CN",
                "channelCode" to props.channelCode,
                "destinationZone" to props.destinationZone,
                "firstWeight" to BigDecimal("1.0"),
                "firstWeightPrice" to BigDecimal("15.00"),
                "additionalWeight" to BigDecimal("0.5"),
                "additionalWeightPrice" to BigDecimal("5.00"),
            )
        }
    }

    private fun ensureGoodsAndRules(runId: String) {
        ensureIfMissing(runId, "/api/spu/code/DEMO-SPU-01", "/api/spu") {
            mapOf(
                "spuCode" to "DEMO-SPU-01",
                "name" to "演示标准商品",
                "categoryCode" to "DEMO-CAT",
                "brand" to "WAVES",
            )
        }
        for ((skuCode, platformSku, name) in demoSkus) {
            ensureIfMissing(runId, "/api/sku/code/$skuCode", "/api/sku/single") {
                mapOf(
                    "spuCode" to "DEMO-SPU-01",
                    "skuCode" to skuCode,
                    "name" to name,
                    "price" to BigDecimal("99.00"),
                    "attributes" to emptyList<Any>(),
                )
            }
            val existingGoods = runCatching {
                http.getJson(role, admin, runId, "/api/goods/by-shop/${props.shopCode}/platform-sku/$platformSku")
            }.getOrNull()
            if (existingGoods == null || existingGoods.isNull || existingGoods.isMissingNode) {
                val created = http.postJson(
                    role,
                    admin,
                    runId,
                    "/api/goods",
                    mapOf(
                        "shopCode" to props.shopCode,
                        "platformSku" to platformSku,
                        "relatedSkuCode" to skuCode,
                        "salesId" to "SALES-$platformSku",
                        "name" to name,
                        "salesPlatform" to "INDEPENDENT",
                    ),
                )
                val id = created.path("id").asLong()
                if (id > 0) {
                    http.putJson(
                        role,
                        admin,
                        runId,
                        "/api/goods/$id/status",
                        mapOf("salesStatus" to "ON_SALE"),
                    )
                }
            }
            runCatching {
                http.putJson(
                    role,
                    admin,
                    runId,
                    "/api/inventory/shop-sku-rules/${props.shopCode}/$skuCode",
                    mapOf("safetyStockOverride" to 10, "reportEnabledOverride" to true),
                )
            }
        }
    }

    private fun ensureInitialStock(runId: String) {
        val itemsToSeed = mutableListOf<Map<String, Any>>()
        for ((skuCode, _, _) in demoSkus) {
            val inv = runCatching {
                http.getJson(role, admin, runId, "/api/inventory/${props.warehouseCode}/$skuCode")
            }.getOrNull()
            val available = inv?.path("availableQty")?.asInt(0) ?: 0
            if (available < 100) {
                itemsToSeed.add(mapOf("skuCode" to skuCode, "quantity" to props.initialStock))
            }
        }
        if (itemsToSeed.isEmpty()) return

        val inboundCode = "DEMO-INIT-${UUID.randomUUID().toString().take(8).uppercase()}"
        http.postJson(
            role,
            admin,
            runId,
            "/api/inbound-order",
            mapOf(
                "inboundOrderCode" to inboundCode,
                "warehouseCode" to props.warehouseCode,
                "sourceType" to "MANUAL",
                "sourceCode" to "DEMO-SEED",
                "items" to itemsToSeed,
            ),
        )
        http.putJson(role, admin, runId, "/api/inbound-order/code/$inboundCode/confirm")
        eventLogger.control(
            "initial stock seeded via inbound order",
            mapOf("inboundOrderCode" to inboundCode, "items" to itemsToSeed.size),
        )
    }

    private fun ensureIfMissing(
        runId: String,
        getPath: String,
        postPath: String,
        bodySupplier: () -> Map<String, Any>,
    ) {
        val exists = try {
            val node = http.getJson(role, admin, runId, getPath)
            !node.isNull && !node.isMissingNode
        } catch (ex: DemoApiException) {
            if (ex.httpStatus == 404 || ex.errorCode in setOf(1003, 1004, 1016, 4001, 5001, 6001, 6009)) {
                false
            } else {
                throw ex
            }
        }
        if (!exists) {
            http.postJson(role, admin, runId, postPath, bodySupplier())
        }
    }
}
