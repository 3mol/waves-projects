package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CalculateFreightRequest
import cc.miaooo.waves.logistics.dto.FreightResponse
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.ceil

@Service
@Transactional
class FreightCalculationService(
    private val freightTemplateService: FreightTemplateService
) {

    fun calculate(request: CalculateFreightRequest): FreightResponse {
        if (request.weight < BigDecimal.ZERO) {
            throw BusinessException(
                BusinessException.FREIGHT_TEMPLATE_NOT_FOUND,
                "重量不能为负"
            )
        }
        val template = freightTemplateService.findByChannelAndZone(request.channelCode, request.destinationZone)
            ?: throw BusinessException(
                BusinessException.FREIGHT_TEMPLATE_NOT_FOUND,
                "未找到匹配的运费模板: channel=${request.channelCode}, zone=${request.destinationZone}"
            )

        val freight = if (request.weight <= template.firstWeight) {
            template.firstWeightPrice
        } else {
            val additionalCount = ceil(
                (request.weight - template.firstWeight)
                    .divide(template.additionalWeight, 4, RoundingMode.HALF_UP)
                    .toDouble()
            ).toInt()
            template.firstWeightPrice + template.additionalWeightPrice.multiply(BigDecimal(additionalCount))
        }

        return FreightResponse(
            channelCode = request.channelCode,
            destinationZone = request.destinationZone,
            weight = request.weight,
            freight = freight.setScale(2, RoundingMode.HALF_UP),
            templateCode = template.code
        )
    }
}
