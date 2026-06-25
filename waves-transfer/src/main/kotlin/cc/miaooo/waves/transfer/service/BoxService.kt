package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.transfer.entity.Box
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@Service
class BoxService {

    private val boxMap = ConcurrentHashMap<Long, Box>()
    private val idGenerator = AtomicLong(1)

    fun save(box: Box): Box {
        if (box.id == null) {
            box.id = idGenerator.getAndIncrement()
        }
        boxMap[box.id!!] = box
        return box
    }

    fun findByCode(code: String): Box? =
        boxMap.values.find { it.boxCode == code }

    fun getByCode(code: String): Box = findByCode(code)
        ?: throw BusinessException(BusinessException.BOX_NOT_FOUND, "箱子不存在: $code")

    fun markDispatched(box: Box, shipmentCode: String) {
        box.status = BoxStatus.DISPATCHED
        box.shipmentCode = shipmentCode
        box.dispatchedAt = LocalDateTime.now()
        save(box)
    }

    fun markDelivered(boxCode: String) {
        val box = getByCode(boxCode)
        box.status = BoxStatus.DELIVERED
        box.deliveredAt = LocalDateTime.now()
        save(box)
    }

    fun listAll(): List<Box> = boxMap.values.toList()
}
