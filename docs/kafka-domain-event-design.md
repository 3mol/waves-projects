# Kafka 与 DomainEvent 抽象设计文档

## Context

项目当前完全同步——服务间只通过 Feign 互相调用，没有任何异步事件通道。要解锁未来的事件驱动场景（订单确认 → 库存释放、出库完成 → 订单状态回写等），需要先铺两块基础设施：

1. **抽象基类 `DomainEvent`**：所有领域事件的统一父类型，自带 `eventId` 与 `occurredAt`，便于审计、追踪、统一序列化。
2. **Kafka 基础设施**：本地可运行的 Kafka 环境 + Spring 侧的依赖与发布抽象，让服务未来"加一行依赖、注入一个端口"就能发事件。

本次范围严格限定在**基础设施 + 抽象**，不写任何具体事件类、不写监听器、不改业务代码。后续每条事件流可作为独立小 PR 推进。

---

## 设计决策

| 维度 | 选择 |
|---|---|
| 基类名 | `DomainEvent` |
| 泛型形式 | `abstract class DomainEvent<A, P> : BaseEntity()`，`A` = aggregateId 类型，`P` = payload 类型 |
| 自动赋值字段 | `eventId: String = UUID.randomUUID().toString()`、`occurredAt: LocalDateTime = LocalDateTime.now()` |
| 抽象字段 | `abstract val aggregateId: A`、`abstract val payload: P` |
| Topic 命名 | `event::class.simpleName`（如 `OrderCreatedEvent`） |
| 本地 Kafka | 仓库根 `docker-compose.yml`，单节点 KRaft（无 Zookeeper） |

### 子类示例形态（本次不实现，仅示意）

```kotlin
class OrderCreatedEvent(
    override val aggregateId: String,
    override val payload: OrderPayload
) : DomainEvent<String, OrderPayload>()
```

### ⚠️ 已知权衡：继承 BaseEntity

`BaseEntity` 现有字段 `id: Long?`、`createdAt`、`updatedAt`，为 JPA 实体设计。直接套到事件上带来语义重叠：

- `id: Long?`（数据库主键）与 `eventId: String`（UUID）共存，事件永不落库时 `id` 永远为 `null`；
- `createdAt/updatedAt` 与 `occurredAt` 三者共存，消费方需约定"事件发生时间取 `occurredAt`"。

**保留继承**（用户明确指令），但在 `DomainEvent` 上用 KDoc 注释明确标注：`id/createdAt/updatedAt` 继承自 `BaseEntity`，事件场景下消费方应只读 `eventId` 与 `occurredAt`。

---

## 实施方案

### 1. DomainEvent 抽象（waves-common）

**新增** `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/DomainEvent.kt`：

```kotlin
package cc.miaooo.waves.common.event

import cc.miaooo.waves.common.entity.BaseEntity
import java.time.LocalDateTime
import java.util.UUID

/**
 * 所有领域事件的统一基类。
 * - eventId: 事件唯一标识，构造时自动生成 UUID。
 * - occurredAt: 事件发生时间，构造时取当前时间。
 * - aggregateId: 聚合根标识，子类提供。
 * - payload: 事件业务负载，子类提供。
 *
 * 注：继承自 BaseEntity 的 id/createdAt/updatedAt 仅为兼容项目既有基类，
 * 事件场景下消费方应只读 eventId 与 occurredAt。
 */
abstract class DomainEvent<A, P> : BaseEntity() {
    val eventId: String = UUID.randomUUID().toString()
    val occurredAt: LocalDateTime = LocalDateTime.now()
    abstract val aggregateId: A
    abstract val payload: P
}
```

### 2. EventPublisher 端口（waves-common）

**新增** `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/EventPublisher.kt`：

```kotlin
package cc.miaooo.waves.common.event

interface EventPublisher {
    fun publish(event: DomainEvent<*, *>)
}
```

业务服务只依赖此接口（在 common 里），不直接耦合 Kafka。

### 3. 新模块 waves-eventing（Kafka 适配器）

#### 3.1 `waves-eventing/pom.xml`

参照 `clients/goods-client/pom.xml` 的 library 模块形态：无主类、无 `spring-boot-maven-plugin`；但保留 `kotlin-maven-plugin` + `spring` allopen 插件（`@AutoConfiguration` 类需要被 Spring 代理）。

关键依赖：
- `cc.miaooo.waves:waves-common:0.0.1-SNAPSHOT`
- `org.springframework.kafka:spring-kafka`（version 由 Spring Boot 3.4.2 BOM 托管，不写 version）
- `org.springframework.boot:spring-boot-autoconfigure`（提供 `@AutoConfiguration` 与自动配置注册机制）
- `kotlin-reflect`、`kotlin-stdlib`、`jackson-module-kotlin`

#### 3.2 `waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/KafkaEventPublisher.kt`

纯实现类，**不带** `@Component`——由自动配置类通过 `@Bean` 注册：

```kotlin
package cc.miaooo.waves.eventing

import cc.miaooo.waves.common.event.DomainEvent
import cc.miaooo.waves.common.event.EventPublisher
import org.springframework.kafka.core.KafkaTemplate

class KafkaEventPublisher(
    private val kafkaTemplate: KafkaTemplate<String, Any>
) : EventPublisher {

    override fun publish(event: DomainEvent<*, *>) {
        val topic = event::class.simpleName
            ?: error("DomainEvent subclass must have a simple class name: ${event::class}")
        val key = event.aggregateId?.toString().orEmpty()
        kafkaTemplate.send(topic, key, event)
    }
}
```

#### 3.3 自动配置：`EventingAutoConfiguration`

业务服务的 `@SpringBootApplication` 默认只扫描启动类所在包（如 `cc.miaooo.waves.order`），不会扫到 `cc.miaooo.waves.eventing`。为了避免业务服务额外加 `@ComponentScan`，模块通过 Spring Boot 自动配置机制注册 `KafkaEventPublisher`：

```kotlin
@AutoConfiguration
@ConditionalOnClass(EventPublisher::class, KafkaTemplate::class)
@ConditionalOnBean(KafkaTemplate::class)
class EventingAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(EventPublisher::class)
    fun kafkaEventPublisher(kafkaTemplate: KafkaTemplate<String, Any>): EventPublisher =
        KafkaEventPublisher(kafkaTemplate)
}
```

保护条件含义：
- `@ConditionalOnClass` — classpath 上必须有 `EventPublisher` 与 `KafkaTemplate`；
- `@ConditionalOnBean(KafkaTemplate::class)` — 必须存在 `KafkaTemplate` bean（即业务服务已配置 Kafka producer）；
- `@ConditionalOnMissingBean(EventPublisher::class)` — 业务服务可自定义 `EventPublisher` bean 覆盖默认实现。

注册文件 `waves-eventing/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`：

```
cc.miaooo.waves.eventing.EventingAutoConfiguration
```

只要业务服务 classpath 上有 `waves-eventing`，启动时 Spring Boot 会自动加载该配置，注入 `EventPublisher` bean——**无需任何 `@ComponentScan` 或 `@Import`**。

#### 3.4 关于 KafkaTemplate

**信任 Spring Boot 的 `KafkaAutoConfiguration`**，不手写 `ProducerFactory` / `KafkaTemplate` bean。Producer 侧序列化、bootstrap-servers 等全部通过业务服务的 `spring.kafka.*` 属性配置（见 §5）。

如果未来需要在事件发送时做统一日志、追踪、MDC，再扩展 `EventingAutoConfiguration`，提供 `ProducerListener` 或 `KafkaTemplate` 后置处理。

#### 3.4 注册到 BOM

**修改** `waves-bom/pom.xml`：在 `<dependencyManagement>` 中追加：

```xml
<dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-eventing</artifactId>
    <version>${project.version}</version>
</dependency>
```

注：`waves-eventing/pom.xml` 的 `<version>` 用 `0.0.1-SNAPSHOT`（与其它模块一致）。

### 4. docker-compose.yml（仓库根新增）

**新增** `/docker-compose.yml`：单节点 Kafka KRaft 模式（无 Zookeeper）。

```yaml
services:
  kafka:
    image: confluentinc/cp-kafka:7.7.0
    container_name: waves-kafka
    ports:
      - "9092:9092"
    environment:
      KAFKA_NODE_ID: 1
      KAFKA_PROCESS_ROLES: broker,controller
      KAFKA_CONTROLLER_QUORUM_VOTERS: 1@kafka:29093
      KAFKA_LISTENERS: PLAINTEXT://0.0.0.0:9092,CONTROLLER://0.0.0.0:29093
      KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://localhost:9092
      KAFKA_CONTROLLER_LISTENER_NAMES: CONTROLLER
      KAFKA_LISTENER_SECURITY_PROTOCOL_MAP: CONTROLLER:PLAINTEXT,PLAINTEXT:PLAINTEXT
      KAFKA_INTER_BROKER_LISTENER_NAME: PLAINTEXT
      KAFKA_OFFSETS_TOPIC_REPLICATION_FACTOR: 1
      KAFKA_TRANSACTION_STATE_LOG_REPLICATION_FACTOR: 1
      KAFKA_TRANSACTION_STATE_LOG_MIN_ISR: 1
      KAFKA_GROUP_INITIAL_REBALANCE_DELAY_MS: 0
      CLUSTER_ID: MkU3OEVGRkIyMzVERTNGNDk=
    volumes:
      - kafka-data:/var/lib/kafka/data

volumes:
  kafka-data:
```

要点：
- `confluentinc/cp-kafka:7.7.x` 自带 KRaft；
- `CLUSTER_ID` 是 base64 的 22 字符串，KRaft 首启必需；
- 单节点必须把 offsets/transaction 的副本因子降到 1；
- volume 持久化避免重启丢 cluster id 与消息。

### 5. 服务接入约定（仅文档，本次不应用）

业务服务未来要发布事件需做的三步：

1. `pom.xml` 加 `waves-eventing` 依赖；
2. `application.properties` 配置：
   ```properties
   spring.kafka.bootstrap-servers=localhost:9092
   spring.kafka.producer.value-serializer=org.springframework.kafka.support.serializer.JsonSerializer
   spring.kafka.producer.key-serializer=org.apache.kafka.common.serialization.StringSerializer
   ```
3. 业务代码注入 `EventPublisher`（**不要**注入 `KafkaTemplate`），调用 `publisher.publish(event)`。

**无需任何 `@ComponentScan` 或 `@Import`**——`waves-eventing` 通过 Spring Boot 自动配置机制注册 `EventPublisher` bean（见 §3.3），classpath 上有该模块即自动生效。

---

## 待修改/新增文件清单

| 操作 | 路径 |
|---|---|
| 新增 | `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/DomainEvent.kt` |
| 新增 | `waves-common/src/main/kotlin/cc/miaooo/waves/common/event/EventPublisher.kt` |
| 新增 | `waves-eventing/pom.xml` |
| 新增 | `waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/KafkaEventPublisher.kt` |
| 新增 | `waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/EventingAutoConfiguration.kt` |
| 新增 | `waves-eventing/src/main/resources/META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports` |
| 修改 | `waves-bom/pom.xml`（dependencyManagement 追加 waves-eventing） |
| 新增 | `docker-compose.yml`（仓库根） |
| 修改 | `CLAUDE.md`（追加 Event Publishing 接入说明小节） |

---

## Verification

1. **编译验证**：从仓库根执行
   ```bash
   ./mvnw -pl waves-common clean install -DskipTests
   ./mvnw -pl waves-eventing -am clean install -DskipTests
   ```
   两个模块都能产出 jar。

2. **现有服务无回归**：
   ```bash
   ./mvnw -pl waves-order -am clean compile -DskipTests
   ```
   waves-order 编译通过（验证 common 没破坏既有 API）。

3. **Kafka 环境验证**：
   ```bash
   docker compose up -d
   docker compose ps              # 应看到 waves-kafka 健康
   docker exec -it waves-kafka kafka-topics --bootstrap-server localhost:9092 --list
   ```
   最后一条命令能连上 broker（返回空 topic 列表）。

4. **抽象类冒烟（可选）**：在 `waves-eventing/src/test/kotlin/.../DomainEventTest.kt` 写最小测试，构造一个测试用 `DomainEvent<String, String>` 子类，断言 `eventId` 非空、`occurredAt` 距当前时间 < 1s。验证基类的"构造即赋默认值"行为。

---

## 不在本次范围内（后续 PR）

- 任何具体领域事件类（`OrderCreatedEvent` 等）
- 任何 `@KafkaListener` 消费者
- 任何业务代码改动
- 消费侧反序列化约定（JsonDeserializer 的 trusted packages、type mapping）—— 等第一条事件流落地时再定
