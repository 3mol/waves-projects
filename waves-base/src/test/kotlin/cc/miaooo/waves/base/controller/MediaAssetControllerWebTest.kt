package cc.miaooo.waves.base.controller

import cc.miaooo.waves.base.WavesBaseApplication
import cc.miaooo.waves.base.security.BaseDomainPermission
import cc.miaooo.waves.base.security.RequirePermission
import cc.miaooo.waves.common.security.PublicEndpoint
import com.jayway.jsonpath.JsonPath
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.http.HttpHeaders
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.header
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status

@SpringBootTest(
    classes = [WavesBaseApplication::class],
    properties = [
        "waves.auth.enforce=false",
        "waves.auth.permission-report.enabled=false",
        "waves.storage.provider=local",
        "waves.storage.local.dir=\${java.io.tmpdir}/waves-base-asset-web-test",
    ],
)
@AutoConfigureMockMvc
@Tag("media-asset")
class MediaAssetControllerWebTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @Test
    @DisplayName("公开视频上传后支持 Range 206 流式读取、X-Forwarded-Host 拼装绝对 URL 及删除")
    fun uploadPublicStreamRangeAndDelete() {
        val bytes = "0123456789ABCDEF".toByteArray()
        val file = MockMultipartFile("file", "demo.mp4", "video/mp4", bytes)

        val uploaded = mockMvc.perform(
            multipart("/api/base/assets/upload")
                .file(file)
                .param("bizScope", "GOODS")
                .param("visibility", "PUBLIC")
                .param("tags", "demo")
                .header("X-Forwarded-Proto", "http")
                .header("X-Forwarded-Host", "work-pc:30080"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andExpect(jsonPath("$.data.assetType").value("VIDEO"))
            .andExpect(jsonPath("$.data.visibility").value("PUBLIC"))
            .andReturn()

        val code = JsonPath.read<String>(uploaded.response.contentAsString, "$.data.assetCode")
        val accessUrl = JsonPath.read<String>(uploaded.response.contentAsString, "$.data.accessUrl")
        assertThat(accessUrl).isEqualTo("http://work-pc:30080/api/base/assets/public/$code")

        mockMvc.perform(get("/api/base/assets/storage-info"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.provider").value("local"))

        mockMvc.perform(get("/api/base/assets").param("assetType", "VIDEO").param("keyword", "demo"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data.total").value(1))

        val partial = mockMvc.perform(
            get("/api/base/assets/public/$code")
                .header(HttpHeaders.RANGE, "bytes=4-7"),
        )
            .andExpect(status().isPartialContent)
            .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
            .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 4-7/16"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andReturn()

        assertThat(partial.response.contentAsString).isEqualTo("4567")

        mockMvc.perform(delete("/api/base/assets/$code"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.data").value(true))

        mockMvc.perform(get("/api/base/assets/public/$code"))
            .andExpect(status().isNotFound)
    }

    @Test
    @DisplayName("私有文件禁止经 /public 访问，须走 /download 鉴权下载")
    fun privateAssetBlockedFromPublicEndpoint() {
        val bytes = "private-pdf-content".toByteArray()
        val file = MockMultipartFile("file", "secret.pdf", "application/pdf", bytes)

        val uploaded = mockMvc.perform(
            multipart("/api/base/assets/upload")
                .file(file)
                .param("bizScope", "GENERAL")
                .param("visibility", "PRIVATE"),
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.code").value(200))
            .andReturn()

        val code = JsonPath.read<String>(uploaded.response.contentAsString, "$.data.assetCode")

        mockMvc.perform(get("/api/base/assets/public/$code"))
            .andExpect(status().isNotFound)

        val downloaded = mockMvc.perform(get("/api/base/assets/$code/download"))
            .andExpect(status().isOk)
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.containsString("attachment")))
            .andReturn()

        assertThat(downloaded.response.contentAsString).isEqualTo("private-pdf-content")
    }

    @Test
    @DisplayName("素材中心全部端点显式声明权限注解或 @PublicEndpoint")
    fun endpointsDeclareExpectedPermissions() {
        val methods = MediaAssetController::class.java.declaredMethods
            .filterNot { it.isSynthetic }
            .associateBy { it.name }

        assertThat(methods["storageInfo"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_READ)
        assertThat(methods["list"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_READ)
        assertThat(methods["getByCode"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_READ)
        assertThat(methods["download"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_READ)
        assertThat(methods["upload"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_WRITE)
        assertThat(methods["presignUpload"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_WRITE)
        assertThat(methods["confirmUpload"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_WRITE)
        assertThat(methods["deleteByCode"]?.getAnnotation(RequirePermission::class.java)?.value?.toList())
            .containsExactly(BaseDomainPermission.ASSET_WRITE)
        assertThat(methods["readPublic"]?.getAnnotation(PublicEndpoint::class.java)).isNotNull
    }
}
