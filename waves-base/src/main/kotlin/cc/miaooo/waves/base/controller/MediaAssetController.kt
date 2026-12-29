package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.dto.ConfirmUploadRequest
import cc.miaooo.waves.base.dto.MediaAssetResponse
import cc.miaooo.waves.base.dto.PresignUploadRequest
import cc.miaooo.waves.base.dto.PresignUploadResponse
import cc.miaooo.waves.base.dto.StorageRuntimeInfoResponse
import cc.miaooo.waves.base.entity.AssetBizScope
import cc.miaooo.waves.base.entity.AssetType
import cc.miaooo.waves.base.entity.AssetVisibility
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import cc.miaooo.waves.base.service.MediaAssetService
import cc.miaooo.waves.base.service.ResolvedAssetStream
import cc.miaooo.waves.common.dto.PageResponse
import cc.miaooo.waves.common.dto.ResponseDto
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.common.security.PublicEndpoint
import cc.miaooo.waves.common.storage.ByteRange
import jakarta.servlet.http.HttpServletRequest
import org.springframework.data.domain.PageRequest
import org.springframework.http.ContentDisposition
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody
import java.nio.charset.StandardCharsets

@RestController
@RequestMapping("/api/base/assets")
class MediaAssetController(
    private val mediaAssetService: MediaAssetService,
) {

    @RequirePermission(BaseDomainPermission.ASSET_READ)
    @GetMapping("/storage-info")
    fun storageInfo(): ResponseDto<StorageRuntimeInfoResponse> =
        ResponseDto.success(mediaAssetService.runtimeInfo())

    @RequirePermission(BaseDomainPermission.ASSET_WRITE)
    @PostMapping("/upload", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun upload(
        @RequestParam("file") file: MultipartFile,
        @RequestParam(defaultValue = "GENERAL") bizScope: AssetBizScope,
        @RequestParam(defaultValue = "PUBLIC") visibility: AssetVisibility,
        @RequestParam(defaultValue = "") tags: String,
        request: HttpServletRequest,
    ): ResponseDto<MediaAssetResponse> {
        val origin = extractRequestOrigin(request)
        val created = file.inputStream.use { stream ->
            mediaAssetService.upload(
                originalName = file.originalFilename,
                contentType = file.contentType,
                sizeBytes = file.size,
                inputStream = stream,
                bizScope = bizScope,
                visibility = visibility,
                tags = tags,
                requestOrigin = origin,
            )
        }
        return ResponseDto.success(created)
    }

    @RequirePermission(BaseDomainPermission.ASSET_WRITE)
    @PostMapping("/presign-upload")
    fun presignUpload(@RequestBody request: PresignUploadRequest): ResponseDto<PresignUploadResponse> =
        ResponseDto.success(mediaAssetService.presignUpload(request))

    @RequirePermission(BaseDomainPermission.ASSET_WRITE)
    @PostMapping("/confirm")
    fun confirmUpload(
        @RequestBody request: ConfirmUploadRequest,
        httpRequest: HttpServletRequest,
    ): ResponseDto<MediaAssetResponse> =
        ResponseDto.success(mediaAssetService.confirmUpload(request, extractRequestOrigin(httpRequest)))

    @RequirePermission(BaseDomainPermission.ASSET_READ)
    @GetMapping
    fun list(
        @RequestParam(defaultValue = "0") page: Int,
        @RequestParam(defaultValue = "20") size: Int,
        @RequestParam(required = false) assetType: AssetType?,
        @RequestParam(required = false) bizScope: AssetBizScope?,
        @RequestParam(required = false) visibility: AssetVisibility?,
        @RequestParam(required = false) keyword: String?,
        request: HttpServletRequest,
    ): ResponseDto<PageResponse<MediaAssetResponse>> {
        val clampedSize = size.coerceIn(1, 100)
        return ResponseDto.success(
            mediaAssetService.list(
                assetType = assetType,
                bizScope = bizScope,
                visibility = visibility,
                keyword = keyword,
                pageable = PageRequest.of(page.coerceAtLeast(0), clampedSize),
                requestOrigin = extractRequestOrigin(request),
            ),
        )
    }

    @RequirePermission(BaseDomainPermission.ASSET_READ)
    @GetMapping("/{assetCode}")
    fun getByCode(
        @PathVariable assetCode: String,
        request: HttpServletRequest,
    ): ResponseDto<MediaAssetResponse> =
        ResponseDto.success(mediaAssetService.getByCode(assetCode, extractRequestOrigin(request)))

    @RequirePermission(BaseDomainPermission.ASSET_WRITE)
    @DeleteMapping("/{assetCode}")
    fun deleteByCode(@PathVariable assetCode: String): ResponseDto<Boolean> {
        mediaAssetService.deleteByCode(assetCode)
        return ResponseDto.success(true)
    }

    @PublicEndpoint
    @GetMapping("/public/{assetCode}")
    fun readPublic(
        @PathVariable assetCode: String,
        @RequestHeader(value = HttpHeaders.RANGE, required = false) rangeHeader: String?,
    ): ResponseEntity<StreamingResponseBody> {
        val range = parseRangeHeader(rangeHeader)
        return try {
            val resolved = mediaAssetService.openPublicStream(assetCode, range)
            buildStreamResponse(
                resolved = resolved,
                cacheControl = "public, max-age=31536000, immutable",
                asAttachment = false,
            )
        } catch (ex: BusinessException) {
            if (ex.code == BusinessException.ASSET_NOT_FOUND) {
                ResponseEntity.notFound().build()
            } else {
                throw ex
            }
        }
    }

    @RequirePermission(BaseDomainPermission.ASSET_READ)
    @GetMapping("/{assetCode}/download")
    fun download(
        @PathVariable assetCode: String,
        @RequestHeader(value = HttpHeaders.RANGE, required = false) rangeHeader: String?,
    ): ResponseEntity<StreamingResponseBody> {
        val range = parseRangeHeader(rangeHeader)
        return try {
            val resolved = mediaAssetService.openDownloadStream(assetCode, range)
            buildStreamResponse(
                resolved = resolved,
                cacheControl = "private, no-store",
                asAttachment = true,
            )
        } catch (ex: BusinessException) {
            if (ex.code == BusinessException.ASSET_NOT_FOUND) {
                ResponseEntity.notFound().build()
            } else {
                throw ex
            }
        }
    }

    private fun buildStreamResponse(
        resolved: ResolvedAssetStream,
        cacheControl: String,
        asAttachment: Boolean,
    ): ResponseEntity<StreamingResponseBody> {
        val stream = resolved.stream
        val asset = resolved.asset
        val headers = HttpHeaders()
        headers.contentType = runCatching { MediaType.parseMediaType(asset.contentType) }
            .getOrDefault(MediaType.APPLICATION_OCTET_STREAM)
        headers.contentLength = stream.contentLength
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes")
        headers.set(HttpHeaders.CACHE_CONTROL, cacheControl)
        headers.set("X-Content-Type-Options", "nosniff")
        if (!stream.eTag.isNullOrBlank()) {
            headers.eTag = stream.eTag
        }
        if (asAttachment) {
            headers.contentDisposition = ContentDisposition.attachment()
                .filename(asset.originalName, StandardCharsets.UTF_8)
                .build()
        }
        val status = if (stream.partial) {
            headers.set(
                HttpHeaders.CONTENT_RANGE,
                "bytes ${stream.rangeStart}-${stream.rangeEndInclusive}/${stream.totalSize}",
            )
            HttpStatus.PARTIAL_CONTENT
        } else {
            HttpStatus.OK
        }
        val body = StreamingResponseBody { out ->
            stream.use { s ->
                s.inputStream.copyTo(out)
            }
        }
        return ResponseEntity(body, headers, status)
    }

    internal fun parseRangeHeader(header: String?): ByteRange? {
        if (header.isNullOrBlank()) return null
        val match = RANGE_REGEX.matchEntire(header.trim()) ?: return null
        val start = match.groupValues[1].toLongOrNull() ?: return null
        val end = match.groupValues[2].takeIf { it.isNotEmpty() }?.toLongOrNull()
        if (end != null && end < start) return null
        return ByteRange(start, end)
    }

    internal fun extractRequestOrigin(request: HttpServletRequest): String? {
        val proto = request.getHeader("X-Forwarded-Proto")
            ?.substringBefore(',')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: request.scheme
        val host = request.getHeader("X-Forwarded-Host")
            ?.substringBefore(',')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: request.getHeader(HttpHeaders.HOST)
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: return null
        return "$proto://$host"
    }

    private companion object {
        val RANGE_REGEX = Regex("^bytes=(\\d+)-(\\d*)$", RegexOption.IGNORE_CASE)
    }
}
