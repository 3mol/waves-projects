package cc.miaooo.waves.transfer.service

import cc.miaooo.waves.common.enum.BoxStatus
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.transfer.entity.Box
import cc.miaooo.waves.transfer.repository.BoxRepository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Service
@Transactional
class BoxService(private val boxRepository: BoxRepository) {

    fun save(box: Box): Box = boxRepository.save(box)

    fun findByCode(code: String): Box? = boxRepository.findByCode(code)

    fun getByCode(code: String): Box = findByCode(code)
        ?: throw BusinessException(BusinessException.BOX_NOT_FOUND, "箱子不存在: $code")

    fun markDispatched(box: Box, shipmentCode: String) {
        box.status = BoxStatus.DISPATCHED
        box.shipmentCode = shipmentCode
        box.dispatchedAt = LocalDateTime.now()
        save(box)
    }

    fun markDelivered(boxCode: String): Box {
        val box = getByCode(boxCode)
        box.status = BoxStatus.DELIVERED
        box.deliveredAt = LocalDateTime.now()
        return save(box)
    }

    fun listAll(): List<Box> = boxRepository.findAll()
}
