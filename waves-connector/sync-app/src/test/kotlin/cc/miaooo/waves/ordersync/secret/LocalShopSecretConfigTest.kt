package cc.miaooo.waves.ordersync.secret

import cc.miaooo.waves.common.enum.SalesPlatform
import cc.miaooo.waves.common.event.ShopSecretConfigChanged
import cc.miaooo.waves.common.event.ShopSecretConfigChangedPayload
import cc.miaooo.waves.common.secret.MedusaPlatformSecret
import cc.miaooo.waves.common.secret.ShopSecretConfig
import cc.miaooo.waves.ordersync.impl.medusa.MedusaShopConfigResolver
import cc.miaooo.waves.ordersync.impl.medusa.MedusaSyncProperties
import cc.miaooo.waves.ordersync.secret.entity.LocalShopSecretConfig
import cc.miaooo.waves.ordersync.secret.repository.InMemoryLocalShopSecretConfigRepository
import cc.miaooo.waves.ordersync.secret.repository.jpa.JpaLocalShopSecretConfigRepositoryAdapter
import cc.miaooo.waves.ordersync.secret.repository.jpa.JpaLocalShopSecretConfigRepositoryInner
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.PageRequest
import java.util.Optional

class LocalShopSecretConfigTest {

    @Test
    fun `consumer syncs Kafka events to local mirror and hot-toggles Medusa authorization`() {
        val repo = InMemoryLocalShopSecretConfigRepository()
        val service = LocalShopSecretConfigService(repo, jacksonObjectMapper())
        val consumer = ShopSecretConfigChangedConsumer(service)
        val props = MedusaSyncProperties().apply {
            enabled = false
            baseUrl = "http://default-medusa:9000"
            apiKey = ""
        }
        val resolver = MedusaShopConfigResolver(props, service)

        // 1. 初始无授权
        assertThat(resolver.activeShopCodes()).isEmpty()
        assertThat(resolver.isAdapterEnabled()).isFalse()

        // 2. 开启授权并配置 Medusa Secret API Key -> 立即生效
        consumer.onShopSecretConfigChanged(
            ShopSecretConfigChanged(
                aggregateId = "MEDUSA",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "medusa",
                    shopName = "Medusa 主店",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(
                        authorized = true,
                        secret = MedusaPlatformSecret("sk_live_001", "http://medusa-1:9000"),
                    ),
                ),
            ),
        )
        assertThat(resolver.activeShopCodes()).containsExactly("MEDUSA")
        assertThat(resolver.isAdapterEnabled()).isTrue()
        assertThat(resolver.resolveConnection("MEDUSA")?.apiKey).isEqualTo("sk_live_001")
        assertThat(resolver.resolveConnection("MEDUSA")?.baseUrl).isEqualTo("http://medusa-1:9000")

        // 3. 轮换密钥 -> 热生效
        consumer.onShopSecretConfigChanged(
            ShopSecretConfigChanged(
                aggregateId = "MEDUSA",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "MEDUSA",
                    shopName = "Medusa 主店",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(
                        authorized = true,
                        secret = MedusaPlatformSecret("sk_live_002", null),
                    ),
                ),
            ),
        )
        assertThat(resolver.resolveConnection("MEDUSA")?.apiKey).isEqualTo("sk_live_002")
        assertThat(resolver.resolveConnection("MEDUSA")?.baseUrl).isEqualTo("http://default-medusa:9000")

        // 4. 模拟服务重启：新 Service 实例从持久化 repo 懒加载恢复凭证
        val reloadedService = LocalShopSecretConfigService(repo, jacksonObjectMapper())
        val reloadedResolver = MedusaShopConfigResolver(props, reloadedService)
        assertThat(reloadedResolver.activeShopCodes()).containsExactly("MEDUSA")
        assertThat(reloadedResolver.resolveConnection("MEDUSA")?.apiKey).isEqualTo("sk_live_002")

        // 5. 关闭授权 -> 同步立即停止
        consumer.onShopSecretConfigChanged(
            ShopSecretConfigChanged(
                aggregateId = "MEDUSA",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "MEDUSA",
                    shopName = "Medusa 主店",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(
                        authorized = false,
                        secret = MedusaPlatformSecret("sk_live_002", null),
                    ),
                ),
            ),
        )
        assertThat(resolver.activeShopCodes()).isEmpty()
        assertThat(resolver.isAdapterEnabled()).isFalse()
        assertThat(resolver.resolveConnection("MEDUSA")).isNull()

        // 6. 忽略空白 shopCode；清空凭证后记录保留为未授权
        consumer.onShopSecretConfigChanged(
            ShopSecretConfigChanged(
                aggregateId = " ",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "   ",
                    shopName = "Invalid",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                ),
            ),
        )
        assertThat(service.listAll()).hasSize(1)
        assertThat(service.findByShopCode("  ")).isNull()

        consumer.onShopSecretConfigChanged(
            ShopSecretConfigChanged(
                aggregateId = "MEDUSA",
                payload = ShopSecretConfigChangedPayload(
                    shopCode = "MEDUSA",
                    shopName = "Medusa 主店",
                    salesPlatform = SalesPlatform.INDEPENDENT,
                    status = 1,
                    secretConfig = ShopSecretConfig(authorized = false, secret = null),
                ),
            ),
        )
        assertThat(repo.findByShopCode("MEDUSA")?.secretConfigJson).isNull()
        service.refreshNow()
        assertThat(service.findByShopCode("MEDUSA")?.secretConfig?.secret).isNull()
    }

    @Test
    fun `handles corrupted persisted json safely and covers repository adapters`() {
        val inMemoryRepo = InMemoryLocalShopSecretConfigRepository()
        val broken = inMemoryRepo.save(
            LocalShopSecretConfig().apply {
                shopCode = "broken"
                shopName = "Broken Shop"
                salesPlatform = SalesPlatform.INDEPENDENT
                status = 1
                authorized = true
                secretConfigJson = "{not-json"
            },
        )
        assertThat(broken.id).isNotNull()
        assertThat(inMemoryRepo.findById(broken.id!!)).isEqualTo(broken)
        assertThat(inMemoryRepo.findAll(PageRequest.of(0, 10)).totalElements).isEqualTo(1L)

        val service = LocalShopSecretConfigService(inMemoryRepo, jacksonObjectMapper())
        val snap = service.findByShopCode("BROKEN")!!
        assertThat(snap.secretConfig.authorized).isFalse()
        assertThat(snap.secretConfig.secret).isNull()

        assertThat(inMemoryRepo.deleteById(broken.id!!)).isTrue()
        assertThat(inMemoryRepo.deleteById(999L)).isFalse()
        inMemoryRepo.clear()
        assertThat(inMemoryRepo.findAll()).isEmpty()

        // JPA adapter delegation test (no H2 dependency in sync-app)
        val inner = mock(JpaLocalShopSecretConfigRepositoryInner::class.java)
        val adapter = JpaLocalShopSecretConfigRepositoryAdapter(inner)
        val entity = LocalShopSecretConfig().apply {
            id = 1L
            shopCode = "MEDUSA"
            shopName = "Medusa"
        }
        val pageable = PageRequest.of(0, 10)
        `when`(inner.save(entity)).thenReturn(entity)
        `when`(inner.findById(1L)).thenReturn(Optional.of(entity))
        `when`(inner.findAll()).thenReturn(listOf(entity))
        `when`(inner.findAll(pageable)).thenReturn(PageImpl(listOf(entity), pageable, 1))
        `when`(inner.existsById(1L)).thenReturn(true)
        `when`(inner.existsById(2L)).thenReturn(false)
        `when`(inner.findByShopCode("MEDUSA")).thenReturn(entity)

        assertThat(adapter.save(entity)).isSameAs(entity)
        assertThat(adapter.findById(1L)).isSameAs(entity)
        assertThat(adapter.findAll()).containsExactly(entity)
        assertThat(adapter.findAll(pageable).totalElements).isEqualTo(1L)
        assertThat(adapter.deleteById(1L)).isTrue()
        assertThat(adapter.deleteById(2L)).isFalse()
        assertThat(adapter.findByShopCode("medusa")).isSameAs(entity)
        adapter.clear()
        verify(inner).deleteById(1L)
        verify(inner).deleteAllInBatch()
    }
}
