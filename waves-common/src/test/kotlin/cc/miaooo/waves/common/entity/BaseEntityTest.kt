package cc.miaooo.waves.common.entity

import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDateTime

/**
 * BaseEntity 生命周期回调单测（#23）：双 profile 共用的时间戳语义。
 * 直接调用回调方法断言行为（JPA 侧由容器在同一时点触发，in-memory 侧由仓储显式调用）。
 */
class BaseEntityTest {

    private class DemoEntity : BaseEntity()

    @Test
    fun `prePersist stamps both createdAt and updatedAt at persist moment`() {
        val entity = DemoEntity()
        // 构造后人为拨回旧值，模拟「构造与落库之间有时间差」
        val stale = LocalDateTime.now().minusHours(1)
        entity.createdAt = stale
        entity.updatedAt = stale

        val before = LocalDateTime.now()
        entity.prePersist()

        assertThat(entity.createdAt).isAfter(stale)
        assertThat(entity.updatedAt).isAfter(stale)
        assertThat(entity.createdAt).isAfterOrEqualTo(before)
        assertThat(entity.updatedAt).isAfterOrEqualTo(before)
        // persist 时两点对齐（后续更新只推进 updatedAt）
        assertThat(entity.createdAt).isEqualTo(entity.updatedAt)
    }

    @Test
    fun `preUpdate advances updatedAt but keeps createdAt`() {
        val entity = DemoEntity()
        entity.prePersist()
        val createdAtAfterPersist = entity.createdAt

        // 更新前人为拨回旧值，排除时钟粒度影响后断言「必然前进」
        entity.updatedAt = LocalDateTime.now().minusHours(1)

        entity.preUpdate()

        assertThat(entity.updatedAt).isAfter(LocalDateTime.now().minusHours(1))
        assertThat(entity.createdAt).isEqualTo(createdAtAfterPersist)
    }

    @Test
    fun `callbacks carry JPA lifecycle annotations`() {
        // 守住「双 profile 同一套语义」的 JPA 侧接线：注解丢失会让 db 模式悄悄退化回 #23 的漂移
        val prePersist = BaseEntity::class.java.getMethod("prePersist")
        val preUpdate = BaseEntity::class.java.getMethod("preUpdate")

        assertThat(prePersist.getAnnotation(PrePersist::class.java)).isNotNull
        assertThat(preUpdate.getAnnotation(PreUpdate::class.java)).isNotNull
    }
}
