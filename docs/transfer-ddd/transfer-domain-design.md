# 调拨域 DDD 领域模型设计（主文档）

> 状态：**已落地**（按 §12 路线分三步实现：#42 基座+计划聚合、#43 调拨单聚合收口、#44 履约聚合；架构改造约束见 §6）
> 事实底稿：`waves-transfer` 现有实现（`docs/transfer-feature/` 系列设计的落地成果，贫血模型）

---

## 0. 文档定位与范围声明

| 项 | 说明 |
|---|---|
| **核心范围** | 三个聚合的完整战术设计：**调拨计划（TransferPlan）**、**调拨单（TransferOrder）**、**调拨履约单（TransferFulfillment）**——各有一份子文档（§0.1） |
| **边界外既有** | 运输子域：waves-logistics 已有 `MultiPackageShipment`（多包裹货件）承载交运与签收；本设计只消费其 `ShipmentCompleted` 事件、经 logistics-client 契约调用，不改物流域 |
| **范围外（显式排除）** | ① 跨公司/跨主体调拨（涉及结算与税务）② 多级审批流（当前为单级确认）③ 运输损耗与差异处理（默认无损耗，差异走库存调整单据）④ 运费结算（多包裹货件完成不触发结算应付，与既有单包裹运费结算口径一致）⑤ 反向调拨（须新建反向调拨单，复用本模型）⑥ 调拨单级合并/拆分（履约级「多单合并装箱 + 合并交运」已覆盖合并交运诉求，如引入须按 C1 逐单事件化，见 §13 R6） |
| **落地形态** | 在 `waves-transfer` 模块内做充血改造（实体获得行为方法、状态迁移收口聚合），不新建服务、不新建 domain 分层包——沿用仓库既有 `controller/service/entity/repository/consumer` 结构 |

### 0.1 文档导航

| 文档 | 范围 | 适用读者 |
|---|---|---|
| 本文 | 统一语言、上下文、聚合总览、聚合根抽象类、**架构改造约束**、事件总表、领域服务、仓储约定、全局不变量、错误码、落地路线 | 全体，先读 |
| `01-plan-aggregate.md` | 调拨计划聚合（全新聚合） | 实现计划侧 |
| `02-transfer-order-aggregate.md` | 调拨单聚合（既有演进，核心） | 实现调拨单侧 |
| `03-fulfillment-aggregate.md` | 调拨履约聚合（全新聚合，吸收既有 Box） | 实现履约侧 |

### 0.2 与 `docs/transfer-feature/` 的关系

`transfer-feature/` 系列是当前已投产贫血实现的**功能设计**（链路、API、库存联动），仍然有效，是本设计的事实底稿；本系列是它的 **DDD 领域模型演进设计**——聚合边界、行为收口、跨聚合事件化。两处冲突时（如调拨单状态机、Box 归属），以本设计为目标态，落地路线见 §12。

---

## 1. 统一语言（Ubiquitous Language）

### 1.1 waves 侧术语表（目标统一语言）

| 术语（统一语言） | 类/字段 | 说明 |
|---|---|---|
| **调拨计划** | `TransferPlan` / `transferPlanCode`（前缀 `TP-`） | 执行侧计划：导入分货批次形成各目的仓×SKU 额度，约束「货物必须在计划内且额度充足才能确认调拨单」 |
| **分货批次** | `QuotaBatch` / `batchCode`（`{planCode}-B{序号}`） | 计划的额度来源，一次导入一个批次；导入一次成型后续只读 |
| **额度行** | `QuotaLine`（VO） | 批次内一行：`(toWarehouseCode, skuCode, quantity)` |
| **额度流水** | `QuotaFlow` | 调拨单对计划额度的占用/减量/释放流水（**不可变值对象**，append-only，归调拨单聚合，论证见 02 文档 §4）；「当前占用」是流水的投影 |
| **调拨单** | `TransferOrder` / `transferOrderCode`（前缀 `TO-`，调用方提供） | 出库调拨指令，货物流转主单据（类名沿用现状） |
| **数量流水** | `QuantityFlow` | 货物行级 append-only 流水（**不可变值对象**；PLANNED/DISPATCHED/DELIVERED/CANCELLED 四类，携带来源引用、操作人与创建时间）；行级四量与余量均为流水投影，聚合内不再有可变数量列 |
| **流程标签** | `ProcessLabel` + `LabelSet`（VO） | 不改主状态的第二状态轴，承载幂等/防重入语义 |
| **调拨履约单** | `TransferFulfillment` / `fulfillmentCode`（前缀 `TF-`） | 多张已确认调拨单（同目的仓）合并生成的仓库执行载体：装箱 → 交运 → 签收（N 调拨单 : 1 履约单；**创建后交运前可持续并入成员**，仓库统一装箱支持混箱/按单装箱，同 SKU 跨单归属经交运归集分配落账） |
| **箱** | `Box` / `boxCode` | 装箱实体（沿用现状命名），归属从调拨单聚合**迁入**履约聚合；箱内容为 SKU 级物理事实（按单装箱可带 `packForOrderCode` 提示）；同 SKU 跨单归属由**交运归集分配**决定；交运时回填 `inboundOrderCode`（N 箱 : 1 入库单，多箱共用）；箱体度量（称重/量方）经 `measureBox` 记录（CREATED 期间可修正） |
| **一单一履约** | `TransferOrder.fulfillmentCode` 唯一承载 | 一张调拨单最多属于一张履约单，关联字段在调拨单侧，履约侧反查 |
| **出库单同号契约** | `OB-TO-{transferOrderCode}` | 既有约定保留：调拨出库单编码由调拨单编码派生（inventory 域 1-1） |
| **入库单同号契约** | `IB-MPS-{shipmentCode}` | 既有约定保留：交运时目标仓入库单编码由货件编码派生 |

**命名冲突消解（重要）**：waves-order 已有 `FulfillmentOrder`（销售履约单）；waves-common 已有 `FulfillmentStatus` 枚举（PENDING/PICKING/PACKED/SHIPPED/CANCELLED，定义于共享内核 `enum/` 包、仅 order 域使用）。调拨侧履约聚合命名为 **`TransferFulfillment`**、状态枚举 **`TransferFulfillmentStatus`**（独立新增，与 `FulfillmentStatus` 同包共存、靠 Transfer 前缀区分），HTTP 路由 `/api/transfer-fulfillment`（order 域占用的是 `/api/fulfillment-order`）。两套「履约」语义互不借用：销售履约=面向顾客订单的拣 pack ship；调拨履约=面向仓间调拨的合并装箱交运。

## 2. 战略设计：上下文映射

```mermaid
flowchart TB
    subgraph transfer["waves-transfer（调拨域，本设计）"]
        direction TB
        TP["TransferPlan<br/>调拨计划聚合"]
        TO["TransferOrder<br/>调拨单聚合"]
        TF["TransferFulfillment<br/>调拨履约聚合<br/>（Box / BoxItem / InboundOrderLink）"]
        TP -. "额度校验（只读额度流水投影）<br/>QuotaGuard 校验、调拨单事务内落 OCCUPY 流" .-> TO
        TO -- "TransferOrderConfirmed 事件<br/>→ 计划开始执行" --> TP
        TO -- "fulfillmentCode 关联（N:1，唯一承载）" --> TF
        TF -- "FulfillmentDispatched / Packed /<br/>Transported / Delivered / Cancelled 事件<br/>→ 推进调拨单" --> TO
        TO -- "TransferOrderCancelled 事件<br/>→ 履约评估级联取消" --> TF
    end
    INV["waves-inventory<br/>出/入库单（锁/在途）<br/>OB-TO- / IB-MPS-"]
    LOG["waves-logistics<br/>MultiPackageShipment<br/>（运输子域，范围外既有）"]
    TO <-- "Feign（ACL）：<br/>出库单建/部分确认/取消<br/>入库单创建" --> INV
    TF <-- "Feign（ACL）：交运建货件" --> LOG
    LOG -- "ShipmentCompleted（Kafka）" --> INV
    LOG -- "ShipmentCompleted（Kafka）<br/>→ 履约箱签收" --> TF
```

协作语义：

- **TransferPlan ↔ TransferOrder**：额度流水（QuotaFlow）物理上长在调拨单聚合内，计划侧校验是对额度流水投影的**跨聚合只读**（显式白名单查询，见 §9）；计划状态推进（开始执行）由 `TransferOrderConfirmed` 事件驱动。
- **TransferOrder ↔ TransferFulfillment**：N-1，关联字段 `fulfillmentCode` 在调拨单侧；履约的每次状态推进（下发/装箱完成/交运/签收/取消）都经领域事件回写到调拨单，**绝不同事务双写**（约束 C1）。
- **调拨域 ↔ inventory**：同步 Feign（出库单创建/部分确认/取消、入库单创建，编码契约 §1.1）+ 手工补偿（失败逆操作或告警人工），沿用现状模式。
- **调拨域 ↔ logistics**：交运时 Feign 创建多包裹货件；签收经 `ShipmentCompleted` 事件回流（既有链路保留，消费方从「直接改调拨单」改为「先推进履约聚合，再由履约事件推进调拨单」）。

---

## 3. 聚合总览

| 聚合根 | 聚合成员（子实体） | 值对象 | 深度 | 来源 |
|---|---|---|---|---|
| **TransferPlan 调拨计划** | QuotaBatch（额度批次） | QuotaLine | ★ 完整设计（01 文档） | 全新 |
| **TransferOrder 调拨单** | TransferItem（货物行，流水宿主）、TransferCancelDetail（取消留痕）、ProcessLabel（标签） | QuantityFlow / QuotaFlow（流水值对象，append-only）、LabelSet、Operator | ★ 完整设计（02 文档，核心） | 既有演进 |
| **TransferFulfillment 调拨履约** | Box（箱）、BoxItem（箱内行）、InboundOrderLink（入库单关联） | OrderSnapshot/ItemSnapshot（成员单快照，命令入参）、Operator | ★ 完整设计（03 文档） | 全新 + 迁入 Box |

### 3.1 类图（目标模型）

```mermaid
classDiagram
    class TransferPlan {
        <<AggregateRoot>>
        -transferPlanCode: String
        -status: TransferPlanStatus
        -remark: String?
        +create(cmd)
        +importQuotaBatch(taskCode, lines, op)
        +removeQuotaBatch(batchCode, op)
        +submit(op)
        +startPerforming(op)
        +finish(op)
        +cancel(op)
        +editRemark(remark, op)
    }
    class QuotaBatch {
        <<不可变实体>>
        -batchCode: String
        -importTaskCode: String
        +lines: List~QuotaLine~
    }
    class QuotaLine {
        <<ValueObject>>
        -toWarehouseCode: String
        -skuCode: String
        -quantity: Int
    }

    class TransferOrder {
        <<AggregateRoot>>
        -transferOrderCode: String
        -transferPlanCode: String?
        -fromWarehouseCode: String
        -toWarehouseCode: String
        -status: TransferStatus
        -fulfillmentCode: String?
        -outboundOrderCode: String?
        -labels: LabelSet
        +create(cmd)
        +confirm(op)
        +cancel(reason, op)
        +cancelItems(items, reason, op)
        +joinFulfillment(code)
        +leaveFulfillment()
        +enterWarehouseProcessing()
        +markPacked()
        +applyDispatched(lines)
        +applyDelivered(lines)
        +replaceItems(cmd)
    }
    class TransferItem {
        -skuCode: String
        +flows: MutableList~QuantityFlow~
        +balance: QuantityBalance
        +quantities: Set~QtyOfKind~
    }
    class QtyOfKind {
        <<ValueObject>>
        -kind: QuantityFlowKind
        -qty: Int
    }
    class QuantityBalance {
        <<ValueObject 投影>>
        +qtyOf(kind)
        +remainingQty
        +checkAppend(flow)
    }
    class FlowRecord {
        <<abstract 值基类>>
        -qty: Int
        -sourceRef: String
        -operator: Operator
        +createdAt: LocalDateTime
    }
    class QuantityFlow {
        <<不可变值对象 append-only>>
        -kind: PLANNED / DISPATCHED / DELIVERED / CANCELLED
    }
    class TransferCancelDetail {
        <<不可变实体>>
    }
    class QuotaFlow {
        <<不可变值对象 append-only>>
        -skuCode: String
        -kind: OCCUPY / REDUCE / RELEASE
    }
    class ProcessLabel {
        <<enum>>
    }

    class TransferFulfillment {
        <<AggregateRoot>>
        -fulfillmentCode: String
        -status: TransferFulfillmentStatus
        -toWarehouseCode: String
        -channelCode: String?
        -memberOrderCodes: List~String~
        +createFrom(members, op)
        +addMemberOrder(snapshot, op)
        +dispatchToWarehouse(op)
        +addBox(box, memberSnapshots)
        +removeBox(boxCode, op)
        +completePacking(op)
        +repack(op)
        +beginDispatch(boxCodes, channel)
        +completeDispatch(shipment, boxes, ibCode)
        +applyBoxesDelivered(shipment, boxCodes)
        +cancel(cause, op)
        +evaluateCancellation(orderCode)
    }
    class Box {
        -boxCode: String
        -packForOrderCode: String?
        -status: BoxStatus ~可变~
        -shipmentCode: String? ~可变：交运回填~
        -inboundOrderCode: String? ~可变：交运回填一次~
        -measurements: BoxMeasurements? ~可变：measureBox 称重量方~
    }
    class BoxItem {
        <<不可变实体>>
        -skuCode: String
        -quantity: Int
    }
    class BoxMeasurements {
        <<ValueObject>>
        -weight: BigDecimal
        -length: BigDecimal
        -width: BigDecimal
        -height: BigDecimal
    }
    class InboundOrderLink {
        -shipmentCode: String
        -inboundOrderCode: String
        -confirmed: Boolean ~可变~
    }

    TransferPlan *-- "0..*" QuotaBatch
    QuotaBatch o-- "1..*" QuotaLine
    TransferOrder *-- "1..*" TransferItem
    TransferOrder *-- "0..*" TransferCancelDetail
    TransferOrder *-- "0..*" QuotaFlow : append-only
    TransferItem *-- "0..*" QuantityFlow : append-only
    QuantityBalance o-- "0..4" QtyOfKind : 同类唯一
    QuantityFlow --|> FlowRecord
    QuotaFlow --|> FlowRecord
    TransferFulfillment *-- "0..*" Box
    TransferFulfillment *-- "0..*" InboundOrderLink
    Box *-- "1..*" BoxItem
    Box o-- BoxMeasurements

    TransferOrder ..> TransferPlan : transferPlanCode（1-N 简化）
    TransferOrder ..> TransferFulfillment : fulfillmentCode（N-1，唯一承载）
    QuotaFlow ..> TransferPlan : transferPlanCode
    Box ..> InboundOrderLink : inboundOrderCode（N 箱共用 1 单）
```

> 成员关系的双真相：履约持有**创建时的成员单编码清单**（`memberOrderCodes`，快照、不可变，装箱守卫与事件分组依据）；调拨单侧 `fulfillmentCode` 是实时挂接真相（事件驱动异步写入）。两者短暂不一致是设计内状态，消化口径见 03 文档 §10；实时成员以调拨单侧反查为准（D5）。

### 3.2 可变性总览（详见各聚合文档 §2）

| 聚合 | 不可变值对象 | 不可变实体（创建后只读/仅增删） | 可变实体（标注可变字段与变更命令） |
|---|---|---|---|
| TransferPlan | QuotaLine | QuotaBatch（导入一次成型；仅整批增/删） | **TransferPlan（根）**：status（状态机命令）、remark（编辑） |
| TransferOrder | Operator、**QuantityFlow / QuotaFlow（流水值对象，append-only；事件幂等判重由流水唯一键承担）** | **TransferCancelDetail（取消留痕，append-only；含嵌套集合保持实体映射——值化边界例外，02 文档 §2）** | **TransferOrder（根）**：status、fulfillmentCode（并入/解挂）、outboundOrderCode（confirm 时一次性回填，之后不可变）、items（仅 DRAFT 整行替换，替换即重建该行流水）、remark、labels；**TransferItem**：无任何可变数量字段——行级数量视图为 QuantityFlow 的**投影**（`QuantityBalance`：按 kind 归一的 `Set<QtyOfKind>` + 派生余量） |
| TransferFulfillment | Operator | BoxItem（装箱定型快照，SKU 级物理事实） | **TransferFulfillment（根）**：status、memberOrderCodes（**交运前可追加**——addMemberOrder，不可摘除）、channelCode（首批交运时定，之后不可变）、remark；不可变字段：toWarehouseCode；**Box**：status、measurements（measureBox 称重/量方，CREATED 期间可修正、交运定型）、shipmentCode、inboundOrderCode、dispatchedAt/deliveredAt（各回填一次）；**InboundOrderLink**：confirmed（签收确认翻转；N 箱共用 1 单，由根持有） |

---

## 4. 聚合根抽象类（新增，waves-common）

全仓库现状：唯一实体基类是 `BaseEntity`（`waves-common/.../entity/BaseEntity.kt`），无聚合根抽象。本设计在 **waves-common** 新增 `AggregateRoot`，与 `BaseEntity`、`DomainEvent` 同级：

```kotlin
// waves-common/src/main/kotlin/cc/miaooo/waves/common/entity/AggregateRoot.kt

/**
 * 聚合根抽象基类：一致性边界与事务边界的显式标记。
 *
 * 约定：
 * 1. 一个事务只加载、修改、保存一个聚合实例；跨聚合变更只能经领域事件（主文档 §6 C1）。
 * 2. 聚合内领域事件由聚合方法 registerEvent(...) 收集，应用层在事务提交后统一发布
 *    （pullDomainEvents 取走并清空），保证「事件不早于状态落库」（主文档 §6 D2）。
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
```

设计要点：

| 决策 | 说明 |
|---|---|
| 放在 waves-common | 三个聚合根都在 waves-transfer，但 waves-common 是实体基座（BaseEntity/Repository 端口所在地）；放模块内会造成第二份基类惯例。与 DomainEvent 一样属共享内核 |
| 不引入泛型/抽象标识成员 | waves 聚合用业务编码（transferOrderCode）作领域标识、Long id 作代理键，且 Inventory 之类例外存在——最小抽象，不强迫实现者提供统一标识访问器 |
| 不在基类里做发布 | 基类只收集；发布时机（事务提交后）由应用层控制，避免基类依赖 EventPublisher 端口与事务管理器 |
| `@Transient` | JPA 忽略事件列表；in-memory 仓储直接存对象图，无影响 |
| 事件丢失窗口 | 与现状（服务层方法内直接 publish、发送失败仅告警）相比，本设计消除了「事务回滚但事件已发出」的幻影事件窗口；发送失败仍只告警（`waves.event.publish.failure` 计数器），靠消费端幂等 + DLT 兜底（§6 D3） |
| 配套 `interface ValueObject` 标记接口 | 与 AggregateRoot 对偶的值语义标记（无成员，waves-common）；`FlowRecord` 实现它（02 文档 §2），普通 VO 可选实现；**用接口而非抽象类**——避免抽象类父字段不参与子类 data class 判等的坑 |

### 4.1 应用层发布模板（与 waves-eventing 协作）

`KafkaEventPublisher` 现状是立即发送、无事务感知。应用服务统一采用如下模板（先以 waves-transfer 内部工具函数落地，稳定后可下沉 waves-eventing）：

```kotlin
/** 事务提交后发布聚合收集的领域事件；无事务环境（in-memory profile）则立即发布 */
fun publishDomainEvents(root: AggregateRoot, publisher: EventPublisher) {
    val publish = { root.pullDomainEvents().forEach { runCatching { publisher.publish(it) }
        .onFailure { log.error("事件发布失败 aggregate=${it.aggregateId}", it) } } }
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization { override fun afterCommit() = publish() }
        )
    } else publish()
}
```

说明：in-memory profile 下无数据源、`@Transactional` 退化为空操作、`isSynchronizationActive()==false`，走立即发布——与现状 KafkaEventPublisher 语义一致，不引入新设施。

---

## 5. 领域事件总表

遵循仓库既有约定：事件类定义在 `waves-common/event/`（topic = 类 simpleName，消息 key = aggregateId，消费端 `trusted packages=cc.miaooo.waves.common.*`）。**事件只为「存在跨聚合/跨服务订阅方」而定义**——同聚合内的状态推进不需要事件；waves 当前无留痕/通知系统，纯观测事件不定义（`TransferCompleted` 为既有的财务/审计预留例外，保留）。

### 5.1 新增事件（10 类）

| 事件 | 发布方（聚合.命令） | 载荷字段 | 订阅方动作 |
|---|---|---|---|
| `TransferOrderConfirmed` | TransferOrder.confirm | transferOrderCode, transferPlanCode, toWarehouseCode, operator | **计划聚合** startPerforming（SUBMITTED→PERFORMING，幂等：已 PERFORMING 跳过） |
| `TransferOrderCancelled` | TransferOrder.cancel / cancelItems（余量清零且 dispatched==0 转整单） | transferOrderCode, fulfillmentCode?, reason, operator | **履约聚合** evaluateCancellation（旗下全部有效单取消 → 履约 CANCELLED） |
| `TransferPlanCancelled` | TransferPlan.cancel | transferPlanCode, operator | 下游通知/统计预留（waves 由「无活跃占用才可取消」前置守卫保证不产生悬挂占用，无需清理订阅方） |
| `TransferFulfillmentCreated` | TransferFulfillment.createFrom | fulfillmentCode, memberOrderCodes[], toWarehouseCode, operator | **调拨单聚合** joinFulfillment（逐单、幂等：已挂接同码跳过、已挂接他单拒绝并告警） |
| `TransferFulfillmentMemberAdded` | TransferFulfillment.addMemberOrder | fulfillmentCode, transferOrderCode, warehouseProcessing: Boolean, operator | **调拨单聚合** joinFulfillment（幂等三分支）；warehouseProcessing=true 时补 enterWarehouseProcessing（成员并入已下发的履约） |
| `TransferFulfillmentDispatched` | TransferFulfillment.dispatchToWarehouse | fulfillmentCode, operator | **调拨单聚合** enterWarehouseProcessing（成员单 CONFIRMED→WAREHOUSE_PROCESSING） |
| `TransferFulfillmentPacked` | TransferFulfillment.completePacking | fulfillmentCode, boxes[](boxCode, transferOrderCode, items) | **调拨单聚合** markPacked（成员单 WAREHOUSE_PROCESSING→WAIT_TRANSPORT；装箱守恒已在履约侧 addBox 保证，本命令只做状态迁移与幂等） |
| `TransferFulfillmentTransported` | TransferFulfillment.completeDispatch | fulfillmentCode, shipmentCode, orders[]（transferOrderCode, items, allDispatched） | **调拨单聚合** applyDispatched（幂等=数量流水以 (kind=DISPATCHED, sourceRef=shipmentCode) 判重；投影累加、状态推进 DISPATCHING/IN_TRANSIT） |
| `TransferFulfillmentDelivered` | 履约侧 ShipmentCompleted 消费链 | fulfillmentCode, shipmentCode, orders[]（transferOrderCode, items, allDelivered） | **调拨单聚合** applyDelivered（幂等=数量流水以 (kind=DELIVERED, sourceRef=shipmentCode) 判重；投影累加、全部签收 → COMPLETED → 发布既有 `TransferCompleted`） |
| `TransferFulfillmentCancelled` | TransferFulfillment.cancel | fulfillmentCode, cause(MEMBER_CANCELLED / MANUAL), operator | **调拨单聚合** leaveFulfillment（未取消成员单回退 CONFIRMED，可重新组履约） |

### 5.2 既有事件（沿用，语义微调）

| 事件 | 角色 | 变化 |
|---|---|---|
| `ShipmentCompleted`（logistics→inventory/transfer） | 入站集成事件 | transfer 消费链改为：履约消费器按 payload.boxes 定位履约聚合 → 箱 DELIVERED → 发布 `TransferFulfillmentDelivered` → 调拨单消费器推进数量与状态。inventory 侧消费不变（确认 IB-MPS- 入库单） |
| `TransferCompleted`（transfer→预留） | 调拨单终态事件 | 保留；发布点从 `refreshStatus()` 迁入调拨单聚合 `applyDelivered` 命令（经 registerEvent 收集、事务后发布），载荷不变 |

### 5.3 消费约束

- 同服务内跨聚合联动也走 Kafka（同一 EventPublisher/`@KafkaListener` 机制，groupId 均为 `waves-transfer`），**保持单一机制**——不引入进程内事件总线分支。代价是联动存在毫秒~秒级延迟与乱序可能，由消费端幂等守卫 + 重试 3 次 + DLT（`waves.eventing.consumer.enabled=true`，既有设施）兜底。
- 全部消费器必须幂等：以状态机守卫（非法迁移=已完成，跳过或告警）、编码查重与聚合内流水唯一键为幂等手段，不引入事件去重表（仓库既有口径）。
- 事件载荷**只带编码与快照数据**，消费方绝不回查发布方聚合做写路径判断（避免隐式耦合）；需要最新态时走只读查询。

---

## 6. 架构改造约束（★ 用户审查区）

> 本节是整套设计的硬约束，优先级高于任何单聚合的便利性。C1、C2 为**用户给定**；D 系列为设计衍生约定，可随评审增删。

### C1. 跨聚合修改只能通过领域事件，不得违反聚合边界

| # | 执行口径 |
|---|---|
| C1-1 | **一个事务内只允许加载、修改、保存一个聚合实例**。任何 Service/Consumer 方法不得在同一事务里 save 两个聚合根（含「读改写」形态的隐式双写）。 |
| C1-2 | 跨聚合**写**只能经领域事件：发布方在自己的事务提交后发布，订阅方在各自的事务内消费并修改自己的聚合。 |
| C1-3 | 跨聚合**读**允许，但只允许两种形态：① 只读查询方法（查询服务/仓储显式声明的跨聚合查询，如履约消费器按 boxCode 定位履约）；② 调用方将所需快照作为命令参数传入（如履约创建时传入成员调拨单的只读快照）。**读到的数据不得作为同事务写回另一聚合的依据链**。 |
| C1-4 | 履约创建**不存在「同事务回填调拨单履约号」的任何白名单**（即便以「结构性引用」为名也不行）：履约创建 → `TransferFulfillmentCreated` → 消费器逐单调 `joinFulfillment`。挂接失败（如调拨单已被取消）不回滚履约单，由消费器记录差异并告警（见 03 文档 §10 对账口径）。 |
| C1-5 | 与既有代码的关系：本约束只约束 waves-transfer（及后续按此模型新建的域）；waves-order 现状的同服务直调多聚合**不追溯改造**，但其模式不得作为本域的先例引用。 |

### C2. 导入/批量行为必须按聚合实例为单位处理

| # | 执行口径 |
|---|---|
| C2-1 | 涉及多条记录的写入行为（Excel 导入、批量操作），实现上必须**按聚合实例切分**：每个事务只处理**一个聚合实例**（如一个调拨计划的批次导入、一张履约单的装箱回传）。 |
| C2-2 | **不得**提供混合处理多个聚合的接口、批量修改聚合根的接口（如「一个事务取消 100 张调拨单」）。批量 API 的实现形态 = 服务端循环逐聚合开事务，而非大事务包裹。 |
| C2-3 | 由此**必然出现半成功半失败**：接口按行/按单返回逐条结果（成功清单 + 失败清单含错误码与原因），**不引入跨条目回滚**；失败条目的重试/修正由用户处理（重试以幂等键防重）。 |
| C2-4 | 单聚合实例内部（如一次导入写入一个计划的多个批次行）仍是原子的——聚合本身就是事务边界，这正是「按聚合维度处理」的含义：**聚合内原子、聚合间逐个**。 |
| C2-5 | 导入幂等：每次导入携带调用方生成的 `importTaskCode`，全局唯一约束 + 仓储查重（重复导入整批拒绝 5026，用户换码或确认后重提；详见 01 文档 §7） |

### D 系列. 设计衍生约定（可评审调整）

| # | 约定 | 说明 |
|---|---|---|
| D1 | **状态迁移唯一入口 = 聚合行为方法**。`status` 字段 Kotlin `private set`，Service/Controller 不得直写；守卫不满足抛 `BusinessException`（中文 message）。三台状态机转移数少，聚合方法内联守卫 + 转移表文档化即可，不引入状态机框架组件 | 状态守卫全部收敛在聚合方法内，编译期（private set）+ 运行期（异常）双保险 |
| D2 | **事件不早发**：领域事件一律经 `AggregateRoot.registerEvent` 收集、事务提交后统一发布（§4.1 模板） | 修复现状「事务内直发」的幻影事件窗口 |
| D3 | **at-least-once + 幂等消费 + DLT**：消费器不吞异常，交 `DefaultErrorHandler`（重试 3 次 → DLT）；幂等靠状态守卫/编码查重 | 沿用 waves-eventing 既有设施与消费惯例 |
| D4 | **锁内重读**：并发命令在服务层按聚合码 `synchronized`（锁表/锁段，仓库 #23 惯例）并在锁内重读聚合再计算写入；db profile 引入 `@Version` 乐观锁（9001 CONCURRENT_CONFLICT 可重试） | in-memory 锁段 + db 乐观锁的双形态并发契约 |
| D5 | **单据编码引用**：聚合间只用编码（transferPlanCode/fulfillmentCode/outboundOrderCode）关联，不用数据库 ID；编码前缀契约见 §1.1 | 仓库既有全局约定 |
| D6 | **单据驱动库存**：库存只经出/入库单变更；调拨域不得出现直改库存的调用 | 仓库既有全局约定 |

---

## 7. 领域服务（跨聚合协调，无状态）

| 服务 | 职责 | 形态 |
|---|---|---|
| **PlanQuotaGuard 计划额度守卫** | 调拨单确认时校验「**计划存在且状态 ∈ {SUBMITTED, PERFORMING}**（5024，DRAFT/FINISHED/CANCELLED 计划不可占用）、每条货物行命中计划批次行的 `(toWarehouseCode, skuCode)` 键，且 Σ活跃占用 + 本次量 ≤ Σ批次行量（5025）」；在 `transferPlanCode` 粒度锁内执行（防两单并发确认同一计划超占）；确认通过 → 由调拨单聚合追加 QuotaFlow(OCCUPY) 流水 | waves-transfer service 层无状态组件；锁=synchronized(planCode)（in-memory）/ 悲观读或乐观重试（db） |
| **FulfillmentMergePolicy 履约合并策略** | 纯函数：候选成员单全部 CONFIRMED、未挂接其他履约、`toWarehouseCode` 一致 → 可创建履约 | 纯函数、无状态 |
| **DispatchAllocationPolicy 交运归集分配策略** | 纯函数：把本批各箱 SKU 量分配到成员单（箱级 `packForOrderCode` 提示优先，其余按成员单确认次序 FIFO）；守卫每 (单, SKU) `Σ已分配 + 本批 ≤ planned − cancelled`（5034）；输出 `AllocationLine[]` → 事件载荷与调拨单数量流水 | 纯函数、无状态；输入 = 箱内容 + 成员单余量快照（C1-3 ② 只读传入）。**同 SKU 跨单混装的归属以此为准——装箱不产生归属事实** |

跨服务副作用一律由**应用层 ACL** 承载（领域方法只声明意图，不出现 Feign 调用）：出库单创建/部分确认/取消、入库单创建（inventory-client）；多包裹货件创建（logistics-client）。补偿模式沿用现状：同步失败即抛（本地回滚），已发生的远端副作用人工核对或逆操作。

---

## 8. 仓储接口约定

沿用仓库端口-适配器模式（`Repository<T, ID>` 端口 + `@Profile` 切换 in-memory/JPA）。三聚合各一个仓储端口（详细签名见各聚合文档）：

```kotlin
interface TransferPlanRepository : Repository<TransferPlan, Long> {
    fun findByCode(code: String): TransferPlan?
    fun existsByCode(code: String): Boolean
    fun existsByImportTaskCode(importTaskCode: String): Boolean   // 导入幂等（C2-5）
    fun findByStatuses(statuses: List<TransferPlanStatus>): List<TransferPlan>
    fun save(plan: TransferPlan): TransferPlan                   // 整体保存（根+批次）
}

interface TransferOrderRepository : Repository<TransferOrder, Long> {
    fun findByCode(code: String): TransferOrder?
    fun existsByCode(code: String): Boolean
    fun findByStatuses(statuses: List<TransferStatus>): List<TransferOrder>
    fun findActiveByFulfillmentCode(fulfillmentCode: String): List<TransferOrder>  // 排除终态
    // 跨聚合读白名单（唯一例外）：计划额度守卫汇总活跃占用（按 QuotaFlow 求和的投影查询）
    fun sumActiveOccupationByPlan(planCode: String): Map<WarehouseSkuKey, Int>
    fun save(order: TransferOrder): TransferOrder                // 整体保存（根+行+数量流水+取消留痕+额度流水+标签）
}

interface TransferFulfillmentRepository : Repository<TransferFulfillment, Long> {
    fun findByCode(code: String): TransferFulfillment?
    fun existsByCode(code: String): Boolean
    fun existsBoxCode(boxCode: String): Boolean                  // 箱号全局唯一（跨履约查询）
    fun findByBoxCodes(boxCodes: List<String>): List<TransferFulfillment>   // ShipmentCompleted 定位并加载履约
    fun findByStatuses(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment>
    fun save(fulfillment: TransferFulfillment): TransferFulfillment
}
```

| 约定 | 说明 |
|---|---|
| 只服务单聚合 | 禁止跨聚合 join 查询；跨聚合读走显式白名单（`sumActiveOccupationByPlan` 是额度守卫的声明式例外） |
| 整体保存 | `save` 持久化整个聚合（根+子实体 diff）；子实体无独立 Repository（Box 从既有独立仓储**收编**为履约聚合子实体，`BoxRepository` 删除） |
| 迁移脚本 | 新表/改表走 `db/migration/waves-transfer/V2__*.sql` 起追加（V1 不可改）；JPA `ddl-auto=validate` |

---

## 9. 全局不变量与并发契约

| # | 不变量/契约 |
|---|---|
| INV-G1 | **计划额度守恒（跨聚合）**：`余量(planCode, toWarehouse, sku) = Σ批次行量 − Σ活跃额度`（活跃额度 = QuotaFlow 流水投影），实时计算不落库；确认守卫 `本次量 ≤ 余量`；守卫点 = PlanQuotaGuard，planCode 粒度锁串行化（D4） |
| INV-G2 | **一单一履约**：`fulfillmentCode` 在调拨单侧唯一承载；履约合并前置（MergePolicy）保证成员同目的仓 |
| INV-G3 | **出/入库单同号契约**：`OB-TO-{transferOrderCode}`、`IB-MPS-{shipmentCode}`（inventory 域 1-1 隐式约定，既有保留） |
| INV-G4 | **状态迁移唯一入口**（D1）：三单据状态只能经各自聚合行为方法改变 |
| INV-G5 | **锁内重读**（D4）：命令在聚合码粒度锁内重读聚合后再计算写入 |
| INV-G6 | **事件不早发**（D2）：领域事件在事务提交后发布；失败仅告警，消费端幂等 + DLT 兜底 |
| INV-G7 | **数量流水非负链**：`cancelled ≤ planned − dispatched`，`dispatched ≤ planned − cancelled`，`delivered ≤ dispatched`——全部经 QuantityBalance.checkAppend 唯一入口校验（02 文档 §3/§8） |
| INV-G8 | **交运不可逆**：Box 一经 DISPATCHED 不可撤销（waves 既有决策）；已交运量的变更只能走反向调拨（范围外） |
| INV-G9 | **流水投影一致性**：行级四量、余量、当前额度占用均为 append-only 流水的计算投影；聚合内**不存在**与流水并列的可变数量列（禁止双写）——审计与回溯以流水为准 |

---

## 10. 错误码扩展（waves-common，5xxx 调拨段顺延）

既有 5014-5021 保留（5014-5020 见 `docs/transfer-feature/00-contracts.md`；5021 INSUFFICIENT_IN_TRANSIT 为库存域既有码，见 `BusinessException.kt`），新增：

| 码 | 常量 | 含义 |
|---|---|---|
| 5022 | TRANSFER_PLAN_NOT_FOUND | 调拨计划不存在 |
| 5023 | TRANSFER_PLAN_CODE_DUPLICATE | 调拨计划编码重复 |
| 5024 | TRANSFER_PLAN_STATUS_INVALID | 调拨计划状态不允许此操作 |
| 5025 | TRANSFER_PLAN_QUOTA_INSUFFICIENT | 计划额度不足（含货物未命中计划批次键） |
| 5026 | QUOTA_BATCH_IMPORT_DUPLICATE | 分货批次导入幂等冲突（importTaskCode 已存在） |
| 5027 | QUOTA_BATCH_NOT_FOUND | 分货批次不存在 |
| 5028 | TRANSFER_PLAN_HAS_ACTIVE_OCCUPATION | 计划存在活跃占用（删除批次/取消计划的前置守卫） |
| 5029 | TRANSFER_FULFILLMENT_NOT_FOUND | 调拨履约单不存在 |
| 5030 | TRANSFER_FULFILLMENT_CODE_DUPLICATE | 履约单编码重复 |
| 5031 | TRANSFER_FULFILLMENT_STATUS_INVALID | 履约单状态不允许此操作 |
| 5032 | FULFILLMENT_MERGE_POLICY_VIOLATION | 履约合并前置不满足（状态/目的仓/已挂接） |
| 5033 | ORDER_ALREADY_IN_FULFILLMENT | 调拨单已归属履约单（一单一履约） |
| 5034 | BOX_QTY_EXCEED | 装箱量超出可装量（期望−取消−已装） |
| 5035 | BOX_SKU_NOT_IN_MEMBER_ORDERS | 箱内 SKU 不在成员调拨单明细内 |
| 5036 | TRANSFER_CANCEL_QTY_EXCEED | 取消/交运数量超出守恒余量 |
| 5037 | BOX_ORDER_NOT_IN_FULFILLMENT | 装箱指定的调拨单不是本履约成员 |

---

## 11. 模块结构（目标态）

```text
waves-transfer/src/main/kotlin/cc/miaooo/waves/transfer/
├── controller/
│   ├── TransferPlanController.kt          # /api/transfer-plan（新）
│   ├── TransferOrderController.kt         # /api/transfer-order（既有，端点调整）
│   └── TransferFulfillmentController.kt   # /api/transfer-fulfillment（新）；/api/box 查询并入
├── service/
│   ├── TransferPlanService.kt             # 应用服务：加载聚合→调命令→保存→发布事件
│   ├── TransferOrderService.kt            # 同上（瘦身：状态推导逻辑下沉聚合）
│   ├── TransferFulfillmentService.kt      # 同上 + 交运 ACL（logistics/inventory Feign）
│   ├── PlanQuotaGuard.kt                  # 领域服务（§7）
│   ├── FulfillmentMergePolicy.kt          # 纯函数策略（§7）
│   └── DomainEventPublisherSupport.kt     # §4.1 发布模板
├── entity/
│   ├── TransferPlan.kt                    # 聚合根 + QuotaBatch
│   ├── TransferOrder.kt                   # 聚合根 + TransferItem/QuantityFlow/TransferCancelDetail/QuotaFlow
│   └── TransferFulfillment.kt             # 聚合根 + Box/BoxItem/InboundOrderLink
├── repository/                            # 三端口 + InMemory×3 + jpa/×3（BoxRepository 删除）
├── consumer/
│   ├── TransferShipmentConsumer.kt        # ShipmentCompleted → 履约箱签收（改造）
│   ├── TransferDomainEventConsumer.kt     # 自域事件：Fulfillment*/OrderConfirmed/OrderCancelled → 对端聚合
│   └── DltAlertingListener.kt             # （可选）DLT 告警
└── dto/                                   # 请求/响应 + 导入的逐条结果结构（C2-3）

waves-common 新增：entity/AggregateRoot.kt、event/ 下 10 个事件类与 payload、
enum/{TransferPlanStatus, TransferFulfillmentStatus, ProcessLabel}.kt、
exception/BusinessException.kt 追加 5022-5037（与既有 FulfillmentStatus 同包、靠 Transfer 前缀区分）
```

---

## 12. 落地路线（增量式，每步可独立验收）

| 步骤 | 内容 | 验收口径 |
|---|---|---|
| **1. 基座** | waves-common：`AggregateRoot`、新枚举（TransferPlanStatus/TransferFulfillmentStatus/ProcessLabel + TransferStatus 增补 WAREHOUSE_PROCESSING、WAIT_TRANSPORT 两值）、错误码 5022-5037、10 个事件类；§4.1 发布模板入 waves-transfer | 全模块 `install -DexcludedGroups=integration` 绿；既有测试不回归 |
| **2. 计划聚合** | TransferPlan 聚合 + PlanQuotaGuard + `/api/transfer-plan` + Flyway V2（transfer_plan/quota_batch 表）；调拨单增加 `transferPlanCode` 字段并在 confirm 接入额度校验（**未命中计划时暂允许走旧路径：planCode 为空 = 不受计划约束**，灰度开关） | 计划导入幂等（重复 importTaskCode 拒绝）；两单并发确认同一计划不超占（并发单测） |
| **3. 履约聚合** | TransferFulfillment 聚合（Box 迁入）+ `/api/transfer-fulfillment` + Flyway V3（box 表迁移：transfer_order_id → fulfillment_id）；装箱/下发/装箱完成链路切换；`TransferShipmentConsumer` 改走履约 | 既有 E2E 调拨链路在新路径全绿（装箱经履约）；箱号全局唯一约束生效 |
| **4. 调拨单聚合收口** | 状态机方法化（status private set）、数量列退役为 QuantityFlow 流水+投影（存量列回填等值流水）、取消两形态、标签轴；移除灰度开关（confirm 必须命中计划）；交运入口从 `TransferOrderService.dispatch` 移除，仅留履约 dispatch | 旧 dispatch 端点删除后 E2E 更新全绿；`refreshStatus` 公共方法删除（推导逻辑全部进聚合命令） |
| **5. 收尾** | README/roadmap 文档索引更新；`transfer-test.sh` 重写为新链路；waves-test E2E 用例补「计划约束」「半成功导入」「履约取消回退」 | 全部 E2E + 单测绿；脚本可重复执行 |

灰度原则：步骤 2-4 期间新旧路径并存以保持 main 可发布；每步合并前旧路径不删，下一步验证后再删。

---

## 13. 风险与开放问题

| # | 风险/问题 | 应对 |
|---|---|---|
| R1 | **自域事件消费延迟**：履约→调拨单联动经 Kafka，存在毫秒~秒级窗口（如下发仓库后调拨单状态短暂滞后） | 依赖状态的命令容忍瞬时旧态或消费重试；关键链路提供「按履约反查成员单状态」的对账查询；DLT 告警 |
| R2 | **挂接失败的一致性**：`TransferFulfillmentCreated` 消费时成员单已取消/已挂他单 → 履约成员缺失 | 消费器逐单告警并留差异记录；`addBox`/`completePacking` 的成员守卫是第二道闸口（非成员单不可装箱、空箱不可完成装箱）；不做自动回滚履约 |
| R3 | **部分取消与 inventory 的对齐**：DISPATCHING 中减量需释放「未交运部分」的锁定；现状出库单取消是全量释放未确认部分，减量需「取消旧 OB + 按剩余量重建」或 inventory 新增减量接口 | 开放问题，落地步骤 4 时与 inventory 域对齐；设计上已把选项收敛为二选一（02 文档 §5 cancelItems） |
| R4 | **db profile 并发**：synchronized 仅 in-memory 有效；db 下需 @Version/悲观锁 | 步骤 2 起为三聚合根实体加 @Version（9001 可重试）；与 Inventory 乐观锁模式一致 |
| R5 | **E2E/脚本破坏面**：状态机插入新状态、dispatch 端点迁移，破坏既有 8 个 E2E 与 transfer-test.sh | 步骤 5 集中更新；期间旧端点保留 |
| R6 | **调拨单级合并/拆分**本期不做 | 履约级合并装箱已覆盖合并交运诉求；若引入，必须按 C1 拆为「新建单 + N 张原单各自事件化作废」，禁止工厂式批量 |
| R7 | **waves-common 事件膨胀**：10 个新事件类进共享内核 | 仓库既有口径（事件一律 waves-common/event/，消费端 trusted packages 限定）；事件类保持薄（编码+快照） |
| R8 | **流水读放大**：行级四量/当前占用为 Σ流水投影，聚合加载需带全部流水并求和 | 每单每 SKU 流水条数有界（确认 1 条 + 每取消批次 1 条 + 每交运/签收批次各 1 条），waves 规模无虞；若未来单据流水暴涨，演进预案=同事务冗余读列 + Σ 校验（当前明确不做，保持单一事实来源） |
| R9 | **混箱与 logistics 契约**：`MultiPackageShipmentBoxDto` 是箱级单一 transferOrderCode 的既有假设，混箱交运无法用箱级单号表达归属（一箱的分配结果可跨多单） | 与 logistics 域对齐二选一：A. 扩展契约支持行级单号（preferred：items 增 transferOrderCode，箱级字段可空）；B. 混箱箱级传 fulfillmentCode 仅作展示。`ShipmentCompleted` 消费不受影响（本域按 boxCode 定位履约、归属自持） |

---

*子文档：[01 调拨计划聚合](01-plan-aggregate.md) · [02 调拨单聚合](02-transfer-order-aggregate.md) · [03 调拨履约聚合](03-fulfillment-aggregate.md)*
