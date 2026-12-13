package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import cc.miaooo.waves.common.dto.ResponseDto
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class BaseServiceMetaResponse(
    val service: String,
    val capabilities: List<String>,
)

@RestController
@RequestMapping("/api/base")
class BaseMetaController {

    @RequirePermission(BaseDomainPermission.DICT_READ)
    @GetMapping("/meta")
    fun meta(): ResponseDto<BaseServiceMetaResponse> {
        return ResponseDto.success(
            BaseServiceMetaResponse(
                service = "waves-base",
                capabilities = listOf("dict", "shop", "exchange-rate"),
            ),
        )
    }
}
