package cc.miaooo.waves.auth.controller

import cc.miaooo.waves.auth.dto.PermissionSyncRequest
import cc.miaooo.waves.auth.dto.PermissionSyncResponse
import cc.miaooo.waves.auth.service.IamService
import cc.miaooo.waves.common.dto.ResponseDto
import jakarta.validation.Valid
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/iam/internal")
class IamInternalController(
    private val iamService: IamService,
) {

    @PostMapping("/permissions/sync")
    fun syncPermissions(@Valid @RequestBody request: PermissionSyncRequest): ResponseDto<PermissionSyncResponse> =
        ResponseDto.success(iamService.syncPermissions(request))
}
