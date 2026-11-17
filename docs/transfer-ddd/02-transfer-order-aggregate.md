# 调拨单聚合设计（TransferOrder）

> 定位：调拨域**核心聚合**，在既有 `TransferOrder`/`TransferItem`（贫血实现，`waves-transfer/.../entity/TransferOrder.kt`）基础上演进为充血模型。货物流转的主单据：库存锁定、履约挂接，以及**数量流水与额度流水的拥有方**——台账类业务事实一律 append-only 流水，「当前数量/占用」是流水的投影（天然可审计、可回溯；与库存域 InventoryTransaction 流水同构）。
> 上游文档：[主文档](transfer-domain-design.md)（架构约束 C1/C2、事件总表、错误码）。兄弟文档：[01 计划聚合](01-plan-aggregate.md)、[03 履约聚合](03-fulfillment-aggregate.md)。

---

## 1. 聚合定位与标识

| 项 | 说明 |
|---|---|
| 聚合根 | `TransferOrder`（继承 `AggregateRoot`；既有类名沿用） |
| 领域标识 | `transferOrderCode`，前缀 `TO-`，调用方提供，全局唯一（既有唯一索引沿用） |
| 职责 | ① 调拨指令与货物行（数量事实以流水承载） ② 计划额度流水（QuotaFlow 归本聚合，论证见 §4）③ 与履约单的挂接（N-1，字段在本侧唯一承载）④ 出库单关联（`OB-TO-` 同号契约） |
| 不负责 | 装箱（迁至履约聚合）；库存变更（inventory 域经出/入库单驱动）；计划余量计算（01 文档） |

```mermaid
classDiagram
    class TransferOrder {
        <<AggregateRoot>>
        -transferOrderCode: String
        -transferPlanCode: String?
        -fromWarehouseCode: String
        -toWarehouseCode: String
        -status: TransferStatus
        -fulfillmentCode: String?
        -outboundOrderCode: String?
        -remark: String?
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
        +of(flows)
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
        -type: FULL / PARTIAL
        -items: List~SkuQty~
        -reason: String
        -operator: Operator
    }
    class QuotaFlow {
        <<不可变值对象 append-only>>
        -skuCode: String
        -kind: OCCUPY / REDUCE / RELEASE
    }
    class LabelSet {
        <<可变ValueObject>>
        -labels: MutableSet~ProcessLabel~
    }
    TransferOrder *-- "1..*" TransferItem
    TransferOrder *-- "0..*" TransferCancelDetail : append-only
    TransferOrder *-- "0..*" QuotaFlow : append-only
    TransferOrder o-- LabelSet
    TransferItem *-- "0..*" QuantityFlow : append-only
    TransferItem o-- QuantityBalance : flows 聚合
    QuantityBalance o-- "0..4" QtyOfKind : 同类唯一
    QuantityFlow --|> FlowRecord
    QuotaFlow --|> FlowRecord
```

---

## 2. 聚合成员与可变性标识

| 成员 | 角色 | 可变性 | 说明 |
|---|---|---|---|
| **TransferOrder（聚合根）** | 单据头 | **【可变实体】** | 可变字段及唯一变更入口：`status`（§7 状态机命令，`private set`）；`fulfillmentCode`（`joinFulfillment` / `leaveFulfillment`）；`outboundOrderCode`（`recordOutbound`，confirm 时一次性回填后不可变）；`items`（仅 DRAFT 阶段 `replaceItems` 整行替换）；`remark`（`editRemark`）。**不可变**：`transferOrderCode`、`transferPlanCode`（create/replaceItems 时定）、`fromWarehouseCode`、`toWarehouseCode`、时间戳 |
| **TransferItem 货物行** | 行壳 + 数量流水宿主 | **【不可变实体】** | 行仅 DRAFT 阶段随 `replaceItems` 整行重建（重建即重置该行全部流水）；**无任何可变数量字段**——行级数量视图是 `QuantityBalance`（按 kind 归一的 `Set<QtyOfKind>`，`qtyOf(kind)`/`remainingQty` 取数），由 `flows` 聚合而来 |
| **QuantityFlow 数量流水** | 行级业务事实 | **【不可变值对象】** | append-only（`FlowRecord` 值基类 + 自有 kind）：kind ∈ {PLANNED, DISPATCHED, DELIVERED, CANCELLED}，qty 恒为正数（方向由 kind 区分）；`sourceRef`（交运/签收=shipmentCode；取消=取消记录标识；确认="CONFIRM"）+ `operator` + `createdAt`——**审计闭环五元组**（kind+qty 发生了什么 / sourceRef 从哪来 / operator 谁 / createdAt 何时）；宿主=货物行，集合表唯一键 `(transfer_item_id, kind, source_ref)` **兼作事件消费幂等判重兜底**（交运/签收类）；**同类可多条**（每交运/签收批次、每取消动作各一条）——流水是 List 不是 Set，Set 语义只属于投影 |
| **TransferCancelDetail 取消明细** | 留痕（人读快照） | **【不可变实体】** | append-only：每次取消（整单/部分）追加一条快照（type/items/reason/operator），永不修改、永不删除；CANCELLED 数量流水以 sourceRef 指向它，构成一次取消的完整留痕；因含嵌套集合保持实体映射——**值化边界例外**（见 Flow 共同模式） |
| **QuotaFlow 额度流水** | 额度业务事实 | **【不可变值对象】** | append-only（`FlowRecord` 值基类 + 自有 kind + `skuCode`——宿主是单根，自身必须携带 sku 维度）：kind ∈ {OCCUPY, REDUCE, RELEASE}，qty 恒为正数——OCCUPY=confirm 逐行增占用、REDUCE=部分取消本批量减、RELEASE=整单取消释放余量（按当时投影计算、同事务落账），方向由 kind 区分（与 QuantityFlow 同约定）；行永不修改删除，「当前占用」= Σ带方向流水投影；同一 sourceRef 不重复落账（幂等） |
| **LabelSet 流程标签** | 第二状态轴 | **【可变值对象】** | 经根的打标方法变更；初始标签集仅 `PARTIAL_CANCELLED`（首次部分取消打标，列表筛选用）。机制保留、按需增补：新标签 = 新枚举值 + 打标点，**不得**用标签绕过主状态机守卫 |

**Flow 共同模式（FlowRecord 值基类）**：两类 `*Flow` 同构，公共形态收敛为 `abstract class FlowRecord`（**值对象，不继承 BaseEntity**，实现 waves-common 新增的 `ValueObject` 标记接口）——`qty`（恒正，方向由 kind 决定）、`sourceRef`（来源引用）、`operator`（内嵌）、`createdAt`；`kind` 由子类各自声明（枚举类型不同，无法上提）；额度侧另带 `skuCode`（宿主是单根，自身必须携带 sku 维度）。

**持久化形态**：`@Embeddable` + 宿主 `@ElementCollection`（数量流水宿主=货物行，fetch=EAGER 随聚合加载）——**无独立 Repository、无代理主键、无 updated_at 列**；幂等兜底 = 集合表唯一索引（数量侧 `(transfer_item_id, kind, source_ref)`，额度侧 `(transfer_order_id, sku_code, kind, source_ref)`）。

**审计时间**：`createdAt` 由**构造器赋值**——JPA 生命周期回调（@PrePersist）对 ElementCollection 不生效，恰好倒逼正确语义：事实时间 = 构造时间，与业务命令同事务，仍等于业务时刻；不另设 `occurredAt`（`DomainEvent` 自含它是为了跨进程传输，流水无此问题）；**无 updatedAt**——append-only 永不更新，值没有更新语义。

**实现注意**：①流水子类**不得声明为 data class**（Kotlin data equals/hashCode 不覆盖继承字段，判等会漏 qty/sourceRef/operator）——equals/hashCode 在 FlowRecord 基于全字段实现，子类只补 kind；②Hibernate 对 ElementCollection 保存采用「全删重插」，追加一条也会重写宿主的全部流水行——每单流水条数有界（R8），waves 规模接受此代价，换取无实体生命周期、无孤儿行的纯值语义；③**值化边界**：`TransferCancelDetail` 含嵌套集合，无法 embeddable 化（JPA 不支持嵌套 ElementCollection），保持实体映射——领域语义同为不可变留痕，是值化的显式例外。

位置：FlowRecord 与子类在 waves-transfer `entity/` 包（仅当第二个域采用流水模式时再上提 waves-common）；与 inventory 域既有 `InventoryTransaction`（append-only 台账）思想同构，但跨域不共用抽象。

**现状字段对照**：`transfer_item` 的 `quantity`/`dispatched_quantity`/`delivered_quantity` 列**全部退役**（行表仅保留 SKU 标识列），存量数据回填为等值 PLANNED/DISPATCHED/DELIVERED 流水（§12）；删除现状 `refreshStatus()` 公共方法——状态推导全部收口为聚合命令（§5）。

---

## 3. 值对象

| 值对象 | 字段 | 说明 |
|---|---|---|
| `QtyOfKind` | kind: QuantityFlowKind / qty: Int | 归一化的「某类数量」二元组；集合语义 = **同类唯一**（Set 以 kind 为唯一键） |
| `QuantityBalance` | `Set<QtyOfKind>`（EnumMap 底层） | 行级数量投影：`of(flows)` 聚合、`qtyOf(kind)` 取数、`remainingQty` **派生不入集合**（没有流水会产生它）；`checkAppend(flow)` 是非负链守卫（INV-T1/T2/T3）的**唯一校验入口** |
| `SkuQty` | skuCode / quantity | (sku, qty) 二元组，**复用 waves-common 既有类型**：取消请求行（原 CancelLine 收敛于此）、事件载荷行项 |
| `LabelSet` | `MutableSet<ProcessLabel>` | 流程标签集（§2） |
| `Operator` | userId / userName | 同 01 文档 §5 |

> 二元组按语义键归一：**kind→qty**（`QtyOfKind`，投影 Set 同类唯一）／**sku→qty**（`SkuQty`，同单同 SKU 不重复）／**仓+sku→qty**（01 文档 `QuotaLine`）。边界：**投影是 Set、流水是 List**——DISPATCHED 每个交运批次一条，按 kind 去重会毁掉审计。额度侧（QuotaFlow）投影是单一净值（Σ带符号增量），不建模成 Set。

---

## 4. 边界论证：额度流水为何归调拨单聚合而非计划聚合

占用的全部写点都在**调拨单的事务链路**内：

| 写点 | 命令 | 追加的流水 |
|---|---|---|
| confirm | 确认 | QuantityFlow(PLANNED, 各行 plannedQty) + QuotaFlow(OCCUPY, 各行 plannedQty) |
| cancelItems | 部分取消 | QuantityFlow(CANCELLED, 本批量) + QuotaFlow(REDUCE, 本批量) |
| cancel | 整单取消 | QuantityFlow(CANCELLED, 余量) + QuotaFlow(RELEASE, 余量) |

计划侧对额度流水**纯只读**（PlanQuotaGuard 的余量计算、删除批次的守恒校验）。若归计划聚合：每张调拨单的确认/取消都跨聚合写计划，且计划是热点聚合（一计划挂 N 单并发确认）。归调拨单聚合后，写点全部落在拥有其生命周期的一方；代价是「Σ占用 ≤ Σ批次」成为跨聚合不变量（INV-G1），由 `PlanQuotaGuard` 在 `transferPlanCode` 粒度锁内校验串行化（D4）。

其余成员的边界：数量流水长在货物行内、额度流水与取消留痕长在根上，全部随单生灭；均无独立仓储（随根整体保存，主文档 §8）。

---

## 5. 领域行为方法

```kotlin
// ———— 生命周期 ————
companion object {
    fun create(cmd: CreateTransferOrderCmd): TransferOrder
    // 创建（DRAFT）：守卫 from ≠ to（5017）、items 非空且 qty ≥ 1、同单 SKU 不重复；
    //   cmd.transferPlanCode 可空（灰度期，主文档 §12 步骤 4 起必填）；
    //   仓库存在性/SKU 存在性由应用层 Feign 校验后传入（C1-3 ②，沿用现状做法）；
    //   事件 无
}

fun replaceItems(cmd: ReplaceItemsCmd)
// 整行替换（仅 DRAFT）：含 transferPlanCode 可改；守卫同 create；效果：items 整体重建；
//   已有 outboundOrderCode / fulfillmentCode 必为 null（DRAFT 必然成立）；事件 无

fun confirm(operator: Operator, quotaGuardResult: PlanQuotaCheckResult)
// 确认（DRAFT→CONFIRMED）：聚合内守卫
//   ① status == DRAFT（5016）
//   ② transferPlanCode 非空（灰度后；为空走旧路径，主文档 §12）
//   ③ quotaGuardResult.passed（应用层在 planCode 锁内已校验：计划存在且状态 ∈
//     {SUBMITTED, PERFORMING}（5024）、每行命中批次键、Σ活跃占用+本次 ≤ Σ批次行量（5025））——
//     聚合据其为每行追加 QuantityFlow(PLANNED, plannedQty) 与根级 QuotaFlow(OCCUPY, plannedQty)
// 效果：置 CONFIRMED + confirmedAt；事件 TransferOrderConfirmed
// 出库单（应用层 ACL 编排，聚合外）：
//   Feign createOutboundOrder("OB-TO-{code}", sourceType=TRANSFER, sourceCode=code)
//   → 成功后 aggregate.recordOutbound(obCode) 回填 → save → afterCommit 发布事件；
//   失败透传上游码（本地不落 CONFIRMED，避免「已确认未锁库存」——沿用现状口径）；
//   超时疑似已建时按 OB-TO- 同号查询复用（INV-G3 同号契约使复用可行，order 域 -R1 先例）
// 注意：现状 confirm 的「逐 item 预查可用库存」删除——锁库与不足校验是 inventory 出库单
//   创建的职责（单一事实来源），5004 由上游透传

fun recordOutbound(outboundOrderCode: String)
// 回填出库单编码：仅 confirm 链路调用一次；之后不可变（5016）

// ———— 取消（两形态）————
fun cancel(reason: String, operator: Operator)
// 整单取消（→CANCELLED）：聚合内守卫
//   ① status ∈ {DRAFT, CONFIRMED, WAREHOUSE_PROCESSING, WAIT_TRANSPORT}（5016）
//   ② dispatchedQty 全行为 0（已交运部分不可逆，INV-G8；有交运量时只能 cancelItems
//     减未交运余量或走反向调拨）
// 效果：追加 TransferCancelDetail(FULL) 与各行 QuantityFlow(CANCELLED, 余量)、
//   QuotaFlow(RELEASE, 余量) 流水（投影自动对齐）、置 CANCELLED + cancelledAt；
//   事件 TransferOrderCancelled（履约侧评估级联，主文档 §5.1）
// 出库单（应用层 ACL）：CONFIRMED 后取消需 Feign cancelOutboundOrder 释放锁定——
//   失败透传，整单取消可重试；重试遇 5013（OB 已取消）视为成功继续（幂等口径，优于
//   现状「warn 后继续」留下的孤儿锁定，主文档 §13 R3 关联）

fun cancelItems(items: List<SkuQty>, reason: String, operator: Operator)
// 部分取消（状态不变或转 CANCELLED）：聚合内守卫
//   ① status ∈ {CONFIRMED, WAREHOUSE_PROCESSING, WAIT_TRANSPORT, DISPATCHING}（5016）
//   ② 每行 cancel ≤ planned − dispatched − cancelled（QuantityBalance.checkAppend
//     统一校验后追加 CANCELLED 流，
//     5036 TRANSFER_CANCEL_QTY_EXCEED）
//   ③ 若任一成员箱已装该 SKU 超出新余量 → 拒绝（该守卫在履约侧装箱时反向保证；
//     本侧不读箱，见 03 文档 §5 addBox）
// 效果：追加 TransferCancelDetail(PARTIAL)、各行 QuantityFlow(CANCELLED, 本批量) 与
//   QuotaFlow(REDUCE, 本批量) 流水、打标 PARTIAL_CANCELLED；全部行余量归零时的**终态二分**（INV-T8）：
//   · dispatched == 0 → 整单 CANCELLED + 事件 TransferOrderCancelled
//   · dispatched > 0  → 保持 DISPATCHING（已交运部分不可逆、待签收；全部箱签收后以
//     COMPLETED 收尾，终态守恒 dispatched = planned − cancelled 成立；部分取消历史留在
//     留痕与标签，不发取消事件——履约照常走完签收链）
//   未清零 → 状态不变（同样不发取消事件）
// 出库单（应用层 ACL，开放问题 R3）：减的是「未交运余量」，inventory 侧两选一——
//   A. cancelOutboundOrder（全量释放未确认锁定）+ 按剩余量重建 OB-TO-{code}-R1（order 域先例）
//   B. inventory 新增出库单减量接口（preferred，落地时与 inventory 域对齐后定稿）

// ———— 履约挂接（全部事件驱动，消费 TransferFulfillment* 事件）————
fun joinFulfillment(fulfillmentCode: String)
// 守卫（幂等三分支）：fulfillmentCode == 传入码 → 幂等返回（事件重投安全）；
//   fulfillmentCode 为他码 → 5033（message 携带已挂接编码，供消费器告警定位）；
//   status == CONFIRMED 且未挂接 → 挂接。效果 fulfillmentCode = code；事件 无

fun leaveFulfillment()
// 守卫 fulfillmentCode != null 且 status ∈ {CONFIRMED, WAREHOUSE_PROCESSING, WAIT_TRANSPORT}
//   （已解挂——fulfillmentCode == null 且 status == CONFIRMED——视为幂等跳过，良性重投不上抛）；
// 效果 回退 CONFIRMED、fulfillmentCode = null（可重新组履约）；事件 无
// 触发：TransferFulfillmentCancelled 消费器（履约取消，成员单未取消的回退）

fun enterWarehouseProcessing()
// 守卫 fulfillmentCode != null；CONFIRMED→WAREHOUSE_PROCESSING；已 WAREHOUSE_PROCESSING
//   幂等跳过；事件 无。触发：TransferFulfillmentDispatched 消费器；或
//   TransferFulfillmentMemberAdded（warehouseProcessing=true——成员并入已下发的履约）

fun markPacked()
// 守卫 fulfillmentCode != null；WAREHOUSE_PROCESSING→WAIT_TRANSPORT；已 WAIT_TRANSPORT
//   幂等跳过；事件 无。触发：TransferFulfillmentPacked 消费器

// ———— 数量回写（履约事件驱动；幂等判重 = 流水唯一键）————
fun applyDispatched(shipmentCode: String, lines: List<SkuQty>, allDispatched: Boolean)
// 守卫 ① 该 (sku, DISPATCHED, shipmentCode) 流水不存在（幂等判重即流水唯一键，防
//     at-least-once 重复累计；存在则整单跳过）
//   ② status ∈ {WAIT_TRANSPORT, DISPATCHING, IN_TRANSIT}（5016）
//   ③ 守恒：balance.checkAppend 统一校验（ΣDISPATCHED + 本次 ≤ planned − cancelled，5036）
// 效果：追加各行 QuantityFlow(DISPATCHED, qty, sourceRef=shipmentCode)——投影自动累加；
//   WAIT_TRANSPORT→DISPATCHING；allDispatched=true 时 →IN_TRANSIT；事件 无
// 触发：TransferFulfillmentTransported 消费器（载荷按单聚合出 items 与 allDispatched）

fun applyDelivered(shipmentCode: String, lines: List<SkuQty>, allDelivered: Boolean)
// 守卫 ① 该 (sku, DELIVERED, shipmentCode) 流水不存在（幂等判重即流水唯一键；与交运流
//     天然分账——kind 不同，同一 shipmentCode 先交运后签收互不干扰）
//   ② status ∈ {DISPATCHING, IN_TRANSIT}：COMPLETED 幂等跳过；其余状态（如 CANCELLED——
//     INV-T8 保证 CANCELLED 单必有 dispatched==0、不会收到签收事件）幂等跳过并告警，不上抛
//   ③ 守恒：balance.checkAppend 统一校验（ΣDELIVERED + 本次 ≤ ΣDISPATCHED）
// 效果：追加各行 QuantityFlow(DELIVERED, qty, sourceRef=shipmentCode)；
//   allDelivered=true 时 →COMPLETED + completedAt + 事件 TransferCompleted（既有事件，
//   载荷不变：transferOrderCode/from/to/items 投影快照）；发布经 registerEvent 事务后统一发出
// 触发：TransferFulfillmentDelivered 消费器（其上游是 ShipmentCompleted 消费链，主文档 §5.2）
```

> 现状 `refreshStatus()`（`TransferOrderService.kt:318`，按箱推导状态与数量的公共方法）**删除**：推导职责拆入 `applyDispatched` / `applyDelivered`（事件携带聚合结果，聚合不再反查箱）。`TransferCompleted` 的发布点随之从 refreshStatus 迁入 `applyDelivered`。

---

## 6. 流程标签（ProcessLabel）

第二状态轴，承载「不改主状态但需要防重入/筛选」的语义。**初始标签集只有一个**：

| 标签 | 打标点 | 用途 |
|---|---|---|
| `PARTIAL_CANCELLED` | cancelItems 首次成功 | 列表筛选「发生过部分取消的单」；提示剩余量以流水投影为准 |

增补纪律：新标签 = 新枚举值 + 在唯一命令点打标 + 文档登记；标签**不得**成为绕过主状态机守卫的旁路（任何「标签满足则允许」的规则必须同时满足状态守卫）。waves 无多系统回调防重场景，标签按需再扩。

---

## 7. 状态机

```mermaid
stateDiagram-v2
    [*] --> DRAFT : create
    DRAFT --> CONFIRMED : confirm（锁库存+占额度）
    CONFIRMED --> WAREHOUSE_PROCESSING : enterWarehouseProcessing（履约下发，事件驱动）
    WAREHOUSE_PROCESSING --> WAIT_TRANSPORT : markPacked（履约装箱完成，事件驱动）
    WAIT_TRANSPORT --> DISPATCHING : applyDispatched（首批交运，事件驱动）
    DISPATCHING --> IN_TRANSIT : applyDispatched（全部箱交运）
    IN_TRANSIT --> COMPLETED : applyDelivered（全部箱签收）
    WAREHOUSE_PROCESSING --> CONFIRMED : leaveFulfillment（履约取消，事件驱动）
    WAIT_TRANSPORT --> CONFIRMED : leaveFulfillment（履约取消，事件驱动）
    DRAFT --> CANCELLED : cancel / cancelItems 清零（dispatched==0）
    CONFIRMED --> CANCELLED : cancel（释放锁定+释放额度）
    WAREHOUSE_PROCESSING --> CANCELLED : cancel
    WAIT_TRANSPORT --> CANCELLED : cancel
    DISPATCHING --> COMPLETED : applyDelivered（清零余量后照常签收收尾）
    COMPLETED --> [*]
    CANCELLED --> [*]
```

> 注：整单 CANCELLED 的前提是 `dispatched == 0`（cancel 守卫 + cancelItems 终态二分 INV-T8），因此 **DISPATCHING 不存在到 CANCELLED 的转移**——DISPATCHING 必有交运量，部分取消清零余量后保持 DISPATCHING，已交运部分不可逆（INV-G8），全部箱签收后以 COMPLETED 收尾。

转移表：

| from | to | 命令 | 守卫要点 | 事件 | 触发方 |
|---|---|---|---|---|---|
| ∅ | DRAFT | create | 编码唯一/仓库校验（应用层） | — | API |
| DRAFT | CONFIRMED | confirm | 计划余量（PlanQuotaGuard 锁内，5025） | TransferOrderConfirmed | API |
| CONFIRMED | WAREHOUSE_PROCESSING | enterWarehouseProcessing | 已挂履约；幂等跳过 | — | FulfillmentDispatched 消费器 |
| WAREHOUSE_PROCESSING | WAIT_TRANSPORT | markPacked | 已挂履约；幂等跳过 | — | FulfillmentPacked 消费器 |
| WAIT_TRANSPORT | DISPATCHING | applyDispatched | shipmentCode 未消费；守恒 | — | FulfillmentTransported 消费器 |
| DISPATCHING | IN_TRANSIT | applyDispatched | allDispatched=true | — | 同上 |
| IN_TRANSIT | COMPLETED | applyDelivered | allDelivered=true | **TransferCompleted** | FulfillmentDelivered 消费器 |
| WAREHOUSE_PROCESSING / WAIT_TRANSPORT | CONFIRMED | leaveFulfillment | 履约取消且本单未取消 | — | FulfillmentCancelled 消费器 |
| DRAFT / CONFIRMED / WAREHOUSE_PROCESSING / WAIT_TRANSPORT | CANCELLED | cancel / cancelItems（清零且 dispatched==0） | dispatched==0；守恒（5036） | TransferOrderCancelled | API |
| DISPATCHING | （无转移，保持至签收） | cancelItems（清零余量） | 守恒（5036）；INV-T8 终态二分 | —（不发取消事件，待签收以 COMPLETED 收尾） | API |
| 任意非终态（数量层） | —（状态不变） | cancelItems | cancel ≤ 余量 | —（部分取消不发取消事件） | API |

与现状状态机的差异：新增 `WAREHOUSE_PROCESSING`、`WAIT_TRANSPORT` 两值（`TransferStatus` 枚举增补）；`CONFIRMED→DISPATCHING` 的直接转移**取消**（中间必经履约链路，灰度期旧路径除外）。

---

## 8. 聚合不变量

| # | 不变量 |
|---|---|
| INV-T1 | 取消守恒：每行 `cancelled ≤ planned − dispatched`（QuantityBalance.checkAppend 唯一入口校验） |
| INV-T2 | 交运守恒：`dispatched ≤ planned − cancelled`；交运量只能来自履约事件（本聚合不产生交运） |
| INV-T3 | 签收守恒：`delivered ≤ dispatched` |
| INV-T4 | 状态守卫：全部状态迁移仅经 §5 命令（`status` 为 `private set`）；事件消费命令全部幂等（状态守卫或流水 sourceRef 判重） |
| INV-T5 | 一单一履约：`fulfillmentCode` 唯一承载，join 守卫已挂接即拒（5033） |
| INV-T6 | 额度流水守恒：OCCUPY 只随 confirm 追加、REDUCE/RELEASE 只随取消追加；`Σ活跃占用 = Σ(planned − cancelled)`（DRAFT 后）——**投影恒等式**，无独立可变列即无漂移 |
| INV-T9 | 流水投影一致性：行级四量、余量、当前额度占用均为 append-only 流水的计算投影；聚合内不存在与流水并列的可变数量列（禁止双写）——审计与回溯以流水为准 |
| INV-T7 | 交运不可逆：dispatched > 0 时禁整单 cancel（INV-G8 的聚合内表达） |
| INV-T8 | 余量清零终态二分：dispatched == 0 → CANCELLED；dispatched > 0 → 保持交运态至全部箱签收，以 COMPLETED 收尾（终态守恒 `dispatched = planned − cancelled`；保证 CANCELLED 单必有 dispatched==0、不会收到签收事件——03 文档 evaluateCancellation 依赖此推论） |

---

## 9. 仓储接口

```kotlin
interface TransferOrderRepository : Repository<TransferOrder, Long> {
    fun findByCode(code: String): TransferOrder?
    fun existsByCode(code: String): Boolean
    fun findByStatuses(statuses: List<TransferStatus>): List<TransferOrder>
    fun findActiveByFulfillmentCode(fulfillmentCode: String): List<TransferOrder>
        // 履约侧反查成员单（排除 CANCELLED/COMPLETED；C1-3 ① 显式跨聚合读）
    fun sumActiveOccupationByPlan(planCode: String): Map<WarehouseSkuKey, Int>
        // 跨聚合读白名单：PlanQuotaGuard 余量校验 / 删除批次守恒（主文档 §8）
    override fun save(order: TransferOrder): TransferOrder
        // 整体保存：根 + items（含数量流水）+ cancelDetails + quotaFlows + labels（幂等判重由流水唯一键承担）
}
```

并发（D4）：命令在 `transferOrderCode` 粒度锁内执行（in-memory `synchronized` 锁段，仓库 #23 惯例；db profile 聚合根加 `@Version`，冲突抛 9001 可重试）。`confirm` 另需 `transferPlanCode` 粒度锁（PlanQuotaGuard，01 文档 §10）。

---

## 10. 跨聚合协作（事件流）

```mermaid
sequenceDiagram
    participant U as 用户/API
    participant S as 应用服务（单事务）
    participant TO as TransferOrder 聚合
    participant K as Kafka
    participant FC as 履约/计划消费器

    U->>S: confirm
    S->>TO: 锁内加载 → confirm（追加占用流水、置状态、registerEvent）
    S->>S: Feign 建出库单 OB-TO- → recordOutbound → save
    S->>K: afterCommit: TransferOrderConfirmed
    K->>FC: 计划 startPerforming（01 文档）

    U->>S: cancel
    S->>TO: cancel（留痕、释放额度/出库单、registerEvent）
    S->>K: afterCommit: TransferOrderCancelled
    K->>FC: 履约 evaluateCancellation（03 文档）

    K-->>S: FulfillmentDispatched / Packed / Transported / Delivered / Cancelled
    S->>TO: 对应命令（幂等）→ save
    Note over TO: applyDelivered 全签收时 registerEvent(TransferCompleted)
```

---

## 11. API 设计（`/api/transfer-order`，既有调整）

| 方法 | 路径 | 变化 |
|---|---|---|
| POST | `/api/transfer-order` | body 增 `transferPlanCode?`（步骤 4 起必填） |
| GET | `/api/transfer-order` / `/code/{code}` | 响应增 `transferPlanCode`、`fulfillmentCode`（各量为流水投影，含 cancelledQuantity）；另有 `GET /code/{code}/flows` 数量流水查询（审计/回溯） |
| PUT | `/code/{code}/confirm` | 语义增强（额度校验+锁库存）；出库单失败码透传不变 |
| PUT | `/code/{code}/cancel` | 守卫扩展（dispatched==0；WAREHOUSE_PROCESSING/WAIT_TRANSPORT 可取消） |
| PUT | `/code/{code}/items` | **新增**：DRAFT 整行替换（replaceItems） |
| PUT | `/code/{code}/cancel-items` | **新增**：部分取消（cancelItems，body `{items:[{skuCode,quantity}], reason}`） |
| POST | `/code/{code}/boxes`、`/dispatch` | **移除**（迁履约聚合，主文档 §12 步骤 3/4；灰度期保留至删除） |
| GET | `/code/{code}/boxes` | 保留（改为按 fulfillmentCode 反查履约箱，只读） |

---

## 12. 数据迁移与既有代码映射

| 现状 | 目标 | 迁移口径 |
|---|---|---|
| `transfer_item.quantity` 列 | 退役 | V4 迁移脚本按存量列回填一条等值 PLANNED 数量流水 |
| `dispatched_quantity` / `delivered_quantity` 列 | 退役 | 同上，回填等值 DISPATCHED/DELIVERED 流水；行表仅保留 SKU 标识列 |
| —（新列） | `transfer_order.transfer_plan_code`、`fulfillment_code`、集合表 `transfer_item_quantity_flow`（列：transfer_item_id/qty/kind/source_ref/operator_*/created_at，唯一键 `(transfer_item_id, kind, source_ref)`）、实体表 `transfer_cancel_detail`、集合表 `transfer_order_quota_flow`（额外列 sku_code，唯一键 `(transfer_order_id, sku_code, kind, source_ref)`）、`transfer_order_label` | Flyway `V4__transfer_order_domain_columns.sql`（步骤 4；V1 不可改；不再有独立幂等账表）。两张流水**集合表无 id/updated_at 列**（值语义）；created_at 由领域构造器赋值后随集合落库 |
| `TransferOrderService.refreshStatus()` | 删除；推导进 `applyDispatched`/`applyDelivered` | 步骤 4 |
| `TransferOrderService.dispatch()` | 迁至履约聚合 `dispatch`（03 文档 §5） | 步骤 3，旧端点灰度保留 |
| `publishTransferCompleted()` | `applyDelivered` 内 registerEvent + afterCommit | 步骤 4 |
| `confirm` 预查库存（getInventory 循环） | 删除，靠出库单创建校验透传 5004 | 步骤 4 |

---

## 13. 验收清单

- [ ] confirm：计划余量不足拒绝（5025）且不留任何流水；成功时 OCCUPY/PLANNED 流水=各行 plannedQty 且投影一致
- [ ] 两单并发 confirm 同一计划不超占（planCode 锁，并发单测）
- [ ] 出库单创建失败：单据停留 DRAFT，无「已确认未锁库存」；同码重试可复用已建出库单
- [ ] cancel：CONFIRMED 取消后 RELEASE 流水落账、占用投影归零、出库单已取消（幂等重试遇 5013 视为成功）；有交运量时拒绝（5016）
- [ ] cancelItems：守恒越界拒绝（5036）；部分取消后余量、标签、占用减量、取消留痕正确；清零转整单取消
- [ ] 五个履约事件命令全部幂等（同 shipmentCode 重投不重复累计数量——流水 (kind, sourceRef) 唯一键判重；状态已推进跳过）
- [ ] INV-T8 终态二分：DISPATCHING 中 cancelItems 清零余量 → 保持 DISPATCHING，全部箱签收后 COMPLETED 且 dispatched = planned − cancelled；清零且未交运 → CANCELLED
- [ ] 全部箱签收 → COMPLETED 且 TransferCompleted 恰好发布一次（沿用既有单测场景改写）
- [ ] 状态字段无任何 Service 直写路径（`private set` 编译期保证）
- [ ] 投影一致性：任意时点各行 planned/dispatched/delivered/cancelled = Σ对应流水；取消/交运越界追加被拒（5036）
