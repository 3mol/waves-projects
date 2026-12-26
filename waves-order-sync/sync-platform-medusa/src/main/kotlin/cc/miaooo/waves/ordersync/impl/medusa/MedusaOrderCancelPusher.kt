package cc.miaooo.waves.ordersync.impl.medusa

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.ordersync.spi.OrderCancelPushReceipt
import cc.miaooo.waves.ordersync.spi.PlatformOrderCancelPusher
import cc.miaooo.waves.ordersync.spi.PlatformPermanentException
import cc.miaooo.waves.ordersync.spi.PushOrderCancelCommand
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.stereotype.Component

/**
 * Medusa v2 取消订单回写适配器：
 * - 已是 `canceled` → 幂等返回 `alreadyCancelled = true`；
 * - 已存在非取消且已发货 Fulfillment → 抛 [PlatformPermanentException] 交由人工介入；
 * - 其余情况调用 `POST /admin/orders/{id}/cancel`。
 */
@Component
class MedusaOrderCancelPusher(
    private val props: MedusaSyncProperties,
    private val client: MedusaAdminClient,
    private val objectMapper: ObjectMapper = jacksonObjectMapper(),
) : PlatformOrderCancelPusher {

    @Autowired
    constructor(
        props: MedusaSyncProperties,
        client: MedusaAdminClient,
    ) : this(props, client, jacksonObjectMapper())

    override val platform: SalesPlatform = SalesPlatform.INDEPENDENT

    override val enabled: Boolean
        get() = props.enabled && props.cancelPushEnabled

    override val adapterName: String = "MedusaOrderCancelPusher"

    override val shopCode: String
        get() = props.shopCode.trim().uppercase()

    override fun supports(platform: SalesPlatform, shopCode: String): Boolean =
        this.platform == platform && shopCode.trim().equals(props.shopCode.trim(), ignoreCase = true)

    override fun pushOrderCancel(command: PushOrderCancelCommand): OrderCancelPushReceipt {
        if (props.apiKey.isBlank()) {
            throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_API_KEY_BLANK",
                message = "Medusa apiKey 未配置，无法同步取消订单",
            )
        }
        val orderId = command.platformOrderNo.trim()
        val rawOrder = callMedusa(adapterName, "查询订单状态") {
            client.getOrderRaw(orderId, ORDER_CANCEL_FIELDS)
        }
        val root = objectMapper.readTree(rawOrder)
        val orderNode = if (root.path("order").isObject) root.path("order") else root
        val status = orderNode.path("status").asText("").trim().lowercase()
        if (status == "canceled") {
            return OrderCancelPushReceipt(
                adapterName = adapterName,
                externalOrderId = orderId,
                alreadyCancelled = true,
                message = "Medusa 订单已处于 canceled 状态（幂等跳过）",
            )
        }

        val fulfillments = orderNode.path("fulfillments")
        val hasShipped = fulfillments.isArray && fulfillments.any { f ->
            val canceledAt = f.path("canceled_at")
            val isActive = canceledAt.isMissingNode || canceledAt.isNull || canceledAt.asText("").isBlank()
            val shippedAt = f.path("shipped_at")
            val isShipped = !shippedAt.isMissingNode && !shippedAt.isNull && shippedAt.asText("").isNotBlank()
            isActive && isShipped
        }
        if (hasShipped) {
            throw PlatformPermanentException(
                adapterName = adapterName,
                errorCode = "MEDUSA_ORDER_ALREADY_SHIPPED",
                message = "Medusa 订单已存在已发货 Fulfillment，禁止自动取消: $orderId",
            )
        }

        callMedusa(adapterName, "取消订单") {
            client.cancelOrder(orderId)
        }
        return OrderCancelPushReceipt(
            adapterName = adapterName,
            externalOrderId = orderId,
            alreadyCancelled = false,
            message = "Medusa 订单已同步取消: $orderId",
        )
    }

    companion object {
        const val ORDER_CANCEL_FIELDS = "id,status,fulfillment_status,*fulfillments"
    }
}
