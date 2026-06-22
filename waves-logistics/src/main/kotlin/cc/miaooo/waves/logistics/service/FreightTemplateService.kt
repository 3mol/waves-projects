package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CreateFreightTemplateRequest
import cc.miaooo.waves.logistics.dto.FreightTemplateResponse
import cc.miaooo.waves.logistics.dto.UpdateFreightTemplateRequest
import cc.miaooo.waves.logistics.entity.FreightTemplate
import org.springframework.stereotype.Service
import java.math.BigDecimal
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class FreightTemplateService(
    private val logisticsChannelService: LogisticsChannelService
) {

    private val templateMap = ConcurrentHashMap<Long, FreightTemplate>()
    private val idGenerator = AtomicLong(1)

    fun create(request: CreateFreightTemplateRequest): FreightTemplateResponse {
        if (templateMap.values.any { it.code == request.code }) {
            throw BusinessException(
                BusinessException.FREIGHT_TEMPLATE_CODE_DUPLICATE,
                "模板编码已存在: ${request.code}"
            )
        }
        if (logisticsChannelService.findByCode(request.channelCode) == null) {
            throw BusinessException(
                BusinessException.CHANNEL_NOT_FOUND,
                "渠道不存在: ${request.channelCode}"
            )
        }
        if (templateMap.values.any { it.channelCode == request.channelCode && it.destinationZone == request.destinationZone }) {
            throw BusinessException(
                BusinessException.FREIGHT_ZONE_DUPLICATE,
                "同渠道同区域模板已存在: channel=${request.channelCode}, zone=${request.destinationZone}"
            )
        }
        validatePositive(request.firstWeight, "首重")
        validatePositive(request.firstWeightPrice, "首重运费")
        validatePositive(request.additionalWeight, "续重单位")
        validateNotNegative(request.additionalWeightPrice, "续重运费")

        val template = FreightTemplate().apply {
            id = idGenerator.getAndIncrement()
            code = request.code
            channelCode = request.channelCode
            destinationZone = request.destinationZone
            firstWeight = request.firstWeight
            firstWeightPrice = request.firstWeightPrice
            additionalWeight = request.additionalWeight
            additionalWeightPrice = request.additionalWeightPrice
        }
        templateMap[template.id!!] = template
        return toResponse(template)
    }

    fun update(code: String, request: UpdateFreightTemplateRequest): FreightTemplateResponse {
        val template = findByCode(code)
            ?: throw BusinessException(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, "模板不存在: $code")
        request.firstWeight?.let { validatePositive(it, "首重"); template.firstWeight = it }
        request.firstWeightPrice?.let { validatePositive(it, "首重运费"); template.firstWeightPrice = it }
        request.additionalWeight?.let { validatePositive(it, "续重单位"); template.additionalWeight = it }
        request.additionalWeightPrice?.let { validateNotNegative(it, "续重运费"); template.additionalWeightPrice = it }
        return toResponse(template)
    }

    fun getByCode(code: String): FreightTemplateResponse {
        val template = findByCode(code)
            ?: throw BusinessException(BusinessException.FREIGHT_TEMPLATE_NOT_FOUND, "模板不存在: $code")
        return toResponse(template)
    }

    fun list(): List<FreightTemplateResponse> = templateMap.values.map { toResponse(it) }

    fun listByChannel(channelCode: String): List<FreightTemplateResponse> =
        templateMap.values.filter { it.channelCode == channelCode }.map { toResponse(it) }

    fun findByChannelAndZone(channelCode: String, destinationZone: String): FreightTemplate? =
        templateMap.values.find { it.channelCode == channelCode && it.destinationZone == destinationZone }

    fun findByCode(code: String): FreightTemplate? = templateMap.values.find { it.code == code }

    private fun validatePositive(value: BigDecimal, field: String) {
        if (value <= BigDecimal.ZERO) {
            throw BusinessException(
                BusinessException.FREIGHT_TEMPLATE_NOT_FOUND,
                "${field}必须大于0"
            )
        }
    }

    private fun validateNotNegative(value: BigDecimal, field: String) {
        if (value < BigDecimal.ZERO) {
            throw BusinessException(
                BusinessException.FREIGHT_TEMPLATE_NOT_FOUND,
                "${field}不能为负数"
            )
        }
    }

    fun toResponse(t: FreightTemplate): FreightTemplateResponse = FreightTemplateResponse(
        id = t.id,
        code = t.code,
        channelCode = t.channelCode,
        destinationZone = t.destinationZone,
        firstWeight = t.firstWeight,
        firstWeightPrice = t.firstWeightPrice,
        additionalWeight = t.additionalWeight,
        additionalWeightPrice = t.additionalWeightPrice
    )
}
