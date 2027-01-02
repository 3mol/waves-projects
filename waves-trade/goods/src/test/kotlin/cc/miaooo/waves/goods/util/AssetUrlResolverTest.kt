package cc.miaooo.waves.goods.util

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.mock.web.MockHttpServletRequest

class AssetUrlResolverTest {

    @Test
    fun `extractRequestOrigin prefers forwarded headers and falls back to Host`() {
        val forwarded = MockHttpServletRequest().apply {
            scheme = "http"
            addHeader("X-Forwarded-Proto", "https, http")
            addHeader("X-Forwarded-Host", "dev.waves.example:30081, proxy.local")
            addHeader("Host", "waves-trade:8080")
        }
        assertThat(AssetUrlResolver.extractRequestOrigin(forwarded)).isEqualTo("https://dev.waves.example:30081")

        val hostOnly = MockHttpServletRequest().apply {
            scheme = "http"
            addHeader("Host", "localhost:8080")
        }
        assertThat(AssetUrlResolver.extractRequestOrigin(hostOnly)).isEqualTo("http://localhost:8080")

        val noHost = MockHttpServletRequest()
        assertThat(AssetUrlResolver.extractRequestOrigin(noHost)).isNull()
        assertThat(AssetUrlResolver.extractRequestOrigin(null)).isNull()
    }

    @Test
    fun `resolveToAbsoluteUrl resolves relative asset paths and preserves absolute or invalid values`() {
        val origin = "http://dev.waves.local:30081/"
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("/storage/waves-dev-public/a.png", origin))
            .isEqualTo("http://dev.waves.local:30081/storage/waves-dev-public/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("https://cdn.example.com/a.png", origin))
            .isEqualTo("https://cdn.example.com/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("http://cdn.example.com/a.png", origin))
            .isEqualTo("http://cdn.example.com/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("//evil.example/a.png", origin))
            .isEqualTo("//evil.example/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("/bad path/a.png", origin))
            .isEqualTo("/bad path/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("ftp://example.com/a.png", origin))
            .isEqualTo("ftp://example.com/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("/storage/a.png", null))
            .isEqualTo("/storage/a.png")
        assertThat(AssetUrlResolver.resolveToAbsoluteUrl("   ", origin)).isEmpty()
    }

    @Test
    fun `resolveCommaSeparatedUrls normalizes and joins valid entries`() {
        val raw = " /storage/a.png , , https://cdn.example.com/b.png , /api/base/assets/public/AST-1 "
        assertThat(AssetUrlResolver.resolveCommaSeparatedUrls(raw, "http://waves.local:30081"))
            .isEqualTo(
                "http://waves.local:30081/storage/a.png,https://cdn.example.com/b.png,http://waves.local:30081/api/base/assets/public/AST-1",
            )
    }
}
