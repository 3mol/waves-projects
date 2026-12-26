package cc.miaooo.waves.ordersync.impl.mock

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.exception.BusinessException
import cc.miaooo.waves.ordersync.controller.MockSyncAdminController
import cc.miaooo.waves.ordersync.scheduler.SyncStats
import cc.miaooo.waves.ordersync.spi.LocalGoodsListingReader
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.DisplayName
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.mockito.Mockito
import java.math.BigDecimal

@Tag("order-sync")
class MockSyncAdminControllerTest {

    @Test
    @DisplayName("autoStart=false 时初始暂停，pull 返回空；start 后恢复产出")
    fun shouldHonorAutoStartAndPauseStart() {
        val props = MockOrderProperties(
            enabled = true,
            autoStart = false,
            skuPool = listOf("DEMO-PSKU-1"),
            defaultShopCode = "WAVESSHOP",
            batchSize = 2,
        )
        val state = MockSyncState(props)
        val controller = MockSyncAdminController(state, SyncStats())
        val reader = Mockito.mock(LocalGoodsListingReader::class.java)
        val sync = MockOrderSynchronizer(props, MockOrderFactory(props), PlatformSkuPoolLoader(reader, props), state)

        assertThat(controller.status().data?.running).isFalse()
        assertThat(sync.pull()).isEmpty()

        val started = controller.start().data!!
        assertThat(started.running).isTrue()
        assertThat(sync.pull()).hasSize(2)

        val paused = controller.pause().data!!
        assertThat(paused.running).isFalse()
        assertThat(sync.pull()).isEmpty()
    }

    @Test
    @DisplayName("PATCH 热更新字段即时生效")
    fun shouldPatchAllSupportedFields() {
        val props = MockOrderProperties(enabled = true, autoStart = true)
        val controller = MockSyncAdminController(MockSyncState(props), SyncStats())

        val updated = controller.update(
            MockSyncPatchRequest(
                intervalMs = 1500L,
                batchSize = 3,
                platforms = listOf(SalesPlatform.AMAZON, SalesPlatform.INDEPENDENT),
                defaultShopCode = "SHOP-A",
                priceMin = BigDecimal("20"),
                priceMax = BigDecimal("200"),
                qtyMin = 2,
                qtyMax = 6,
                itemsPerOrderMin = 1,
                itemsPerOrderMax = 2,
                skuPool = listOf(" PSKU-A ", " "),
                skuRefreshMs = 10_000L,
                codePrefix = "DEMO-",
            ),
        ).data!!

        assertThat(updated.config.intervalMs).isEqualTo(1500L)
        assertThat(updated.config.batchSize).isEqualTo(3)
        assertThat(updated.config.platforms).containsExactly(SalesPlatform.AMAZON, SalesPlatform.INDEPENDENT)
        assertThat(updated.config.defaultShopCode).isEqualTo("SHOP-A")
        assertThat(updated.config.skuPool).containsExactly("PSKU-A")
        assertThat(updated.config.codePrefix).isEqualTo("DEMO-")
    }

    @Test
    @DisplayName("PATCH 非法参数区间抛出 9201 DEMO_INVALID_CONFIG")
    fun shouldRejectInvalidPatchWith9201() {
        val props = MockOrderProperties(enabled = true, autoStart = true)
        val controller = MockSyncAdminController(MockSyncState(props), SyncStats())

        assertThatThrownBy {
            controller.update(MockSyncPatchRequest(intervalMs = 0L))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)

        assertThatThrownBy {
            controller.update(MockSyncPatchRequest(priceMin = BigDecimal("100"), priceMax = BigDecimal("50")))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)

        assertThatThrownBy {
            controller.update(MockSyncPatchRequest(qtyMin = 5, qtyMax = 2))
        }.isInstanceOf(BusinessException::class.java)
            .extracting("code").isEqualTo(BusinessException.DEMO_INVALID_CONFIG)
    }
}
