package cc.miaooo.waves.ordersync.impl.medusa

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import java.math.BigDecimal

@JsonIgnoreProperties(ignoreUnknown = true)
data class MedusaOrderListResponse(
    val orders: List<MedusaOrderDto> = emptyList(),
    val count: Int = 0,
    val offset: Int = 0,
    val limit: Int = 50,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class MedusaOrderDto(
    val id: String,
    @JsonProperty("display_id")
    val displayId: Long? = null,
    val status: String? = null,
    @JsonProperty("payment_status")
    val paymentStatus: String? = null,
    @JsonProperty("currency_code")
    val currencyCode: String? = null,
    @JsonProperty("created_at")
    val createdAt: String? = null,
    val items: List<MedusaOrderItemDto> = emptyList(),
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class MedusaOrderItemDto(
    val id: String? = null,
    @JsonProperty("variant_sku")
    val variantSku: String? = null,
    val quantity: Int = 0,
    @JsonProperty("unit_price")
    val unitPrice: BigDecimal? = null,
)
