package cc.miaooo.waves.logistics.service

import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.toResponse
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.logistics.dto.CreateLogisticsChannelRequest
import cc.miaooo.waves.logistics.dto.LogisticsChannelResponse
import cc.miaooo.waves.logistics.dto.UpdateLogisticsChannelRequest
import cc.miaooo.waves.logistics.entity.LogisticsChannel
import cc.miaooo.waves.logistics.repository.LogisticsChannelRepository
import org.springframework.data.domain.Pageable
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
@Transactional
class LogisticsChannelService(private val logisticsChannelRepository: LogisticsChannelRepository) {

    fun create(request: CreateLogisticsChannelRequest): LogisticsChannelResponse {
        if (logisticsChannelRepository.existsByCode(request.code)) {
            throw BusinessException(
                BusinessException.CHANNEL_CODE_DUPLICATE,
                "渠道编码已存在: ${request.code}"
            )
        }
        val channel = LogisticsChannel().apply {
            code = request.code
            name = request.name
            carrier = request.carrier
            type = request.type
            supportedLogisticsAttributes = request.supportedLogisticsAttributes.toMutableList()
            enabled = request.enabled
        }
        logisticsChannelRepository.save(channel)
        return toResponse(channel)
    }

    fun update(code: String, request: UpdateLogisticsChannelRequest): LogisticsChannelResponse {
        val channel = findByCode(code)
            ?: throw BusinessException(BusinessException.CHANNEL_NOT_FOUND, "渠道不存在: $code")
        request.name?.let { channel.name = it }
        request.carrier?.let { channel.carrier = it }
        request.type?.let { channel.type = it }
        request.supportedLogisticsAttributes?.let { channel.supportedLogisticsAttributes = it.toMutableList() }
        request.enabled?.let { channel.enabled = it }
        return toResponse(channel)
    }

    fun getByCode(code: String): LogisticsChannelResponse {
        val channel = findByCode(code)
            ?: throw BusinessException(BusinessException.CHANNEL_NOT_FOUND, "渠道不存在: $code")
        return toResponse(channel)
    }

    fun list(pageable: Pageable): PageResponse<LogisticsChannelResponse> =
        logisticsChannelRepository.findAll(pageable).toResponse(::toResponse)

    fun findByCode(code: String): LogisticsChannel? =
        logisticsChannelRepository.findByCode(code)

    fun toResponse(channel: LogisticsChannel): LogisticsChannelResponse = LogisticsChannelResponse(
        id = channel.id,
        code = channel.code,
        name = channel.name,
        carrier = channel.carrier,
        type = channel.type,
        supportedLogisticsAttributes = channel.supportedLogisticsAttributes.toList(),
        enabled = channel.enabled,
        createdAt = channel.createdAt,
        updatedAt = channel.updatedAt,
    )
}
