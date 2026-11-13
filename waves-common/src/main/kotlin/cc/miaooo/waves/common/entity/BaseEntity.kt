package cc.miaooo.waves.common.entity

import jakarta.persistence.Column
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.MappedSuperclass
import jakarta.persistence.PrePersist
import jakarta.persistence.PreUpdate
import java.time.LocalDateTime

@MappedSuperclass
abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null

    @Column(name = "created_at", nullable = false, updatable = false)
    var createdAt: LocalDateTime = LocalDateTime.now()

    @Column(name = "updated_at", nullable = false)
    var updatedAt: LocalDateTime = LocalDateTime.now()

    /**
     * JPA persist 前回调：兜底初始化时间戳（实体可能经反射/反序列化创建）。
     * in-memory profile 下由 [cc.miaooo.waves.common.repository.InMemoryRepository.save]
     * 在首次落库时显式调用同一方法——两个 profile 共用一套时间戳语义。
     */
    @PrePersist
    fun prePersist() {
        val now = LocalDateTime.now()
        createdAt = now
        updatedAt = now
    }

    /**
     * JPA update 前回调：刷新 updatedAt。
     * db(JPA) 模式此前没有任何机制维护该字段（永远停在创建时刻，且被 DTO 透出到 API），
     * in-memory 模式则由仓储手工刷新——双 profile 语义漂移，见 #23。
     * 现统一为：本回调负责刷新，in-memory 仓储在同一时点显式调用它。
     */
    @PreUpdate
    fun preUpdate() {
        updatedAt = LocalDateTime.now()
    }
}
