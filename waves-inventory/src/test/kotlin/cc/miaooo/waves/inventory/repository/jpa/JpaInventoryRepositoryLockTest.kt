package cc.miaooo.waves.inventory.repository.jpa

import jakarta.persistence.LockModeType
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * db profile 行锁回归守卫（#23）：findByWarehouseCodeAndSkuCode 必须带
 * PESSIMISTIC_WRITE——注解被悄悄移除时，synchronized 在 db 下的失效会
 * 重新出现且无任何测试报警。锁的实际生效依赖真实数据库，无法在单测中验证，
 * 这里守住「接线仍在」。
 */
class JpaInventoryRepositoryLockTest {

    @Test
    fun `findByWarehouseCodeAndSkuCode is guarded by a pessimistic write lock`() {
        val method = JpaInventoryRepositoryInner::class.java
            .getMethod("findByWarehouseCodeAndSkuCode", String::class.java, String::class.java)
        val lock = method.getAnnotation(org.springframework.data.jpa.repository.Lock::class.java)

        assertThat(lock).isNotNull
        assertThat(lock!!.value).isEqualTo(LockModeType.PESSIMISTIC_WRITE)
    }
}
