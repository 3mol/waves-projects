package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.BusinessException
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class MockSyncStateTest {

    @Test
    fun `start pause and update validate constraints cleanly`() {
        val disabled = MockSyncState(MockOrderProperties(enabled = false))
        assertThat(disabled.isAvailable()).isFalse()
        assertThat(disabled.isRunning()).isFalse()
        assertThatThrownBy { disabled.start() }.isInstanceOf(BusinessException::class.java)

        val state = MockSyncState(MockOrderProperties(enabled = true, autoStart = false))
        assertThat(state.isAvailable()).isTrue()
        state.start()
        assertThat(state.isRunning()).isTrue()
        state.pause()
        assertThat(state.isRunning()).isFalse()

        val updated = state.update(
            MockSyncPatchRequest(
                intervalMs = 3000L,
                initialDelayMs = 100L,
                batchSize = 2,
                platforms = listOf(SalesPlatform.AMAZON),
                defaultShopCode = " AMZ ",
                skuPool = listOf(" SKU-1 ", ""),
                skuRefreshMs = 10_000L,
                priceMin = BigDecimal("5"),
                priceMax = BigDecimal("20"),
                qtyMin = 1,
                qtyMax = 3,
                itemsPerOrderMin = 1,
                itemsPerOrderMax = 2,
                codePrefix = "TST-",
            ),
        )
        assertThat(updated.intervalMs).isEqualTo(3000L)
        assertThat(updated.defaultShopCode).isEqualTo("AMZ")
        assertThat(updated.skuPool).containsExactly("SKU-1")

        assertThatThrownBy { state.update(MockSyncPatchRequest(intervalMs = 0L)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(initialDelayMs = -1L)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(batchSize = 0)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(platforms = emptyList())) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(defaultShopCode = "  ")) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(skuRefreshMs = 0L)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(priceMin = BigDecimal("-1"))) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(priceMin = BigDecimal("100"), priceMax = BigDecimal("10"))) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(qtyMin = 0)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(qtyMin = 5, qtyMax = 2)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(itemsPerOrderMin = 0)) }.isInstanceOf(BusinessException::class.java)
        assertThatThrownBy { state.update(MockSyncPatchRequest(itemsPerOrderMin = 4, itemsPerOrderMax = 2)) }.isInstanceOf(BusinessException::class.java)
    }
}
