package cc.miaooo.waves.common.entity

import cc.miaooo.waves.common.event.DomainEvent
import jakarta.persistence.MappedSuperclass
import jakarta.persistence.Transient

/**
 * 聚合根抽象基类：一致性边界与事务边界的显式标记。
 *
 * 约定（docs/transfer-ddd/transfer-domain-design.md §4）：
 * 1. 一个事务只加载、修改、保存一个聚合实例；跨聚合变更只能经领域事件（§6 C1）。
 * 2. 聚合内领域事件由聚合方法 registerEvent(...) 收集，应用层在事务提交后统一发布
 *    （pullDomainEvents 取走并清空），保证「事件不早于状态落库」（§6 D2）。
 * 3. 继承本类的实体即声明自身为聚合根；子实体继续直接继承 BaseEntity。
 */
@MappedSuperclass
abstract class AggregateRoot : BaseEntity() {

    @Transient
    private val domainEvents = mutableListOf<DomainEvent<*, *>>()

    /** 仅供聚合内部（领域行为方法）调用 */
    protected fun registerEvent(event: DomainEvent<*, *>) {
        domainEvents += event
    }

    /** 应用层在事务提交后调用：取走全部待发布事件并清空（重复调用返回空列表） */
    fun pullDomainEvents(): List<DomainEvent<*, *>> =
        domainEvents.toList().also { domainEvents.clear() }
}

/**
 * 值语义标记接口（与 AggregateRoot 对偶）：实现者声明自身为不可变值对象。
 * 用接口而非抽象类——避免抽象类父字段不参与子类 data class 判等的坑（主文档 §4）。
 */
interface ValueObject
