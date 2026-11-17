# 调拨履约聚合设计（TransferFulfillment）

> 定位：调拨域三聚合之一，**全新聚合**，吸收既有的 `Box`/`BoxItem`（从调拨单聚合迁入）。多张已确认调拨单（同目的仓）合并生成的仓库执行载体：下发 → 装箱 → 交运 → 签收。**创建后、交运前可持续并入新成员**（仓库统一装箱：按单装箱或一箱混多单均可；**同 SKU 跨单混装时，箱内归属是交运时的归集分配决策，不是装箱可观察的事实**）。
> 上游文档：[主文档](transfer-domain-design.md)（架构约束 C1/C2、事件总表、错误码）。兄弟文档：[01 计划聚合](01-plan-aggregate.md)、[02 调拨单聚合](02-transfer-order-aggregate.md)。命名消解：与 waves-order 的 `FulfillmentOrder`（销售履约单）无关，见主文档 §1.1。

---

## 1. 聚合定位与标识

| 项 | 说明 |
|---|---|
| 聚合根 | `TransferFulfillment`（继承 `AggregateRoot`） |
| 领域标识 | `fulfillmentCode`，前缀 `TF-`，调用方提供，全局唯一 |
| 职责 | ① 同目的仓调拨单的合并执行（N:1，关联字段在调拨单侧，本侧持有成员单编码清单——**创建后交运前可继续并入**）② 统一装箱（Box 归属本聚合；箱内容 = **SKU 级物理事实**，按单装箱可带箱级提示 `packForOrderCode`）③ 分批交运（**归集分配**箱量至成员单 + 经 logistics-client 创建多包裹货件 + 经 inventory-client 在目标仓记在途）④ 箱签收（消费 `ShipmentCompleted`） |
| 不负责 | 调拨单状态与数量（经事件回写，02 文档消费）；运输单据本身（waves-logistics `MultiPackageShipment`，范围外既有）；库存变更（inventory 域经出/入库单驱动） |

```mermaid
classDiagram
    class TransferFulfillment {
        <<AggregateRoot>>
        -fulfillmentCode: String
        -status: TransferFulfillmentStatus
        -toWarehouseCode: String
        -channelCode: String?
        -memberOrderCodes: MutableList~String~
        -remark: String?
    }
    class Box {
        -boxCode: String
        -packForOrderCode: String?
        -status: BoxStatus
        -shipmentCode: String?
        -inboundOrderCode: String?
        -dispatchedAt: LocalDateTime?
        -deliveredAt: LocalDateTime?
        -measurements: BoxMeasurements?
        -items: MutableList~BoxItem~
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
        -confirmed: Boolean
    }
    class OrderSnapshot {
        <<ValueObject 入参，不持久化>>
        -transferOrderCode: String
        -toWarehouseCode: String
        -items: List~ItemSnapshot~
    }
    TransferFulfillment *-- "1..*" Box
    TransferFulfillment *-- "0..*" InboundOrderLink
    Box *-- "1..*" BoxItem
    Box ..> InboundOrderLink : inboundOrderCode（N 箱共用 1 单）
    Box o-- BoxMeasurements : measureBox（CREATED 期间可修正）
    TransferFulfillment ..> OrderSnapshot : 命令入参（C1-3 ②）
```

> 成员关系的双真相：本聚合持有 `memberOrderCodes`（**交运前可追加**的快照清单，装箱守卫与事件分组的依据）；调拨单侧 `fulfillmentCode` 是实时挂接真相（事件驱动异步写入）。两者短暂不一致是设计内状态（C1 的必然代价），消费器以调拨单侧守卫消化差异，对账口径见 §10。

---

## 2. 聚合成员与可变性标识

| 成员 | 角色 | 可变性 | 说明 |
|---|---|---|---|
| **TransferFulfillment（聚合根）** | 履约头 | **【可变实体】** | 可变字段及唯一变更入口：`status`（§6 状态机命令，`private set`）；`memberOrderCodes`（**交运前可追加、不可摘除**——`addMemberOrder` 并入，WAIT_TRANSPORT 并入即回退重装；已并入条目不因该单取消而删除，实时成员以调拨单侧反查为准）；`channelCode`（首批交运 `dispatch` 时一次性定值，此后不可变）；`remark`（`editRemark`）。**不可变**：`fulfillmentCode`、`toWarehouseCode`（创建时定——合并前置的根，后续并入成员同守卫） |
| **Box 箱** | 装箱实体（**从调拨单聚合迁入**） | **【可变实体】** | 可变字段：`status`（CREATED→DISPATCHED→DELIVERED，沿用既有 `BoxStatus`）；`shipmentCode`/`inboundOrderCode`/`dispatchedAt`（交运回填一次，`inboundOrderCode` 此后不可变）；`deliveredAt`（签收回填一次）；`measurements`（`measureBox` 称重/量方——CREATED 期间可设置/修正，交运随箱定型）。**不可变**：`boxCode`（全局唯一，跨履约）、`items`（装箱定型）。箱内容为 **SKU 级物理事实**——同 SKU 跨单的货物理不可区分，**不建模单据归属**（归属是交运时的归集分配决策，见 beginDispatch）；`packForOrderCode` 为按单装箱的**提示性**可空字段（分配策略优先遵循，非权威）；`inboundOrderCode` 指向本聚合的 InboundOrderLink——**N 箱 : 1 单，多个箱子共用一张入库单**（同批交运的箱共享 `IB-MPS-` 单） |
| **BoxItem 箱内行** | 装箱快照（**SKU 级物理事实**） | **【不可变实体】** | `(skuCode, quantity)`：仓库实际装入的货——**同 SKU 跨单时物理不可区分，归属不是装箱可观察的事实**；装箱时定型，永不修改；修正 = 删箱/重装（`removeBox`、`repack`） |
| **InboundOrderLink 入库单关联** | 目的仓在途链接（入库单注册表） | **【可变实体，仅一字段】** | 创建于每次交运（`IB-MPS-{shipmentCode}` 同号契约）；可变字段仅 `confirmed`（签收链路翻转 true）。`shipmentCode`/`inboundOrderCode` 不可变；被同批全部箱以 `inboundOrderCode` 引用——**一单多箱共用**；由履约根持有（confirmed 状态唯一归属，不做每箱一份） |

---

## 3. 值对象与命令入参

| 值对象 | 字段 | 说明 |
|---|---|---|
| `OrderSnapshot` 成员单快照 | transferOrderCode / toWarehouseCode / items[(skuCode, plannedQty, cancelledQty)] | **命令入参，不持久化**（C1-3 ②：应用层只读加载成员单，把守卫所需快照作为参数传入；聚合不做跨聚合查询） |
| `ItemSnapshot` | skuCode / quantity | 事件载荷里的行快照（复用既有 `SkuQty` 形态） |
| `BoxMeasurements` 箱体度量 | weight / length / width / height（BigDecimal，kg 与 cm） | 打包台称重与量方的**实测值**（值对象，整体替换）；「预期值」依赖商品域 SKU 尺寸主数据，本期不做，预留扩展字段 |
| `AllocationLine` 归集分配行 | transferOrderCode / skuCode / quantity | **交运分配结果**（DispatchAllocationPolicy 输出、completeDispatch 入参）：本批箱量分配到成员单的清单——事件载荷与调拨单数量流水的来源，审计可回溯 |
| `Operator` | userId / userName | 同 01 文档 §5 |

---

## 4. 边界论证

- 装箱与箱的生命周期闭合在本聚合：`addBox`/`removeBox`/`completePacking`/`repack` 只动箱族与履约头，一个事务一个聚合（C1-1）。
- **Box 为调拨单聚合迁出**：现状 `addBox` 在调拨单事务内、`dispatch` 同事务改 多调拨单 + 箱 + 远端三域（上帝事务）。装箱本质是对「履约单」的执行动作，箱的增删与履约状态强耦合（repack/取消联动）；归履约聚合后，调拨单只经事件收数量与状态，写路径单一聚合化；且同 SKU 跨单混装的归集（池级装箱守恒 + 交运分配守恒）只有能同时看到全部成员单快照的履约聚合才守卫得了——装箱归履约的又一论证。
- 运输域（MultiPackageShipment）不并入：履约与货件经 `shipmentCode` 编码关联（N 批交运 : N 货件），拆拼货件事务不跨入履约。
- 调拨单不迁入：成员单是独立生命周期单据（有自己的取消与数量流水），N:1 关联字段放调拨单侧，实时反查走仓储（02 文档 §9）。

---

## 5. 领域行为方法

```kotlin
// ———— 创建与下发 ————
companion object {
    fun createFrom(snapshots: List<OrderSnapshot>, cmd: CreateFulfillmentCmd): TransferFulfillment
    // 创建（PENDING）：聚合内守卫
    //   ① snapshots 非空且编码不重复
    //   ② 同目的仓：全部 snapshot.toWarehouseCode 一致（5032，FulfillmentMergePolicy
    //     的聚合内表达；「全部 CONFIRMED / 未挂接他单」由应用层读单后在锁外校验，快照入参）
    // 效果：memberOrderCodes 定型、toWarehouseCode 取自快照；
    //   事件 TransferFulfillmentCreated（载荷 memberOrderCodes——消费器逐单调拨单 joinFulfillment，
    //   C1-4：绝不在此事务回填调拨单）；创建后交运前仍可 addMemberOrder 并入新成员（见下）
}

fun addMemberOrder(snapshot: OrderSnapshot, operator: Operator)
// 并入成员（交运前可持续并仓）：守卫
//   ① status ∈ {PENDING, WAREHOUSE_PROCESSING, WAIT_TRANSPORT}（DISPATCHING 起 5031）
//   ② 同目的仓：snapshot.toWarehouseCode == 本履约（5032，MergePolicy 与创建同守卫）
//   ③ 幂等：transferOrderCode 已在 memberOrderCodes → 跳过（重复并入/事件重投安全）
//   （成员单 CONFIRMED、未挂接他单由应用层读单校验后快照传入；调拨单侧 joinFulfillment
//     守卫 5033 双保险）
// 效果：memberOrderCodes 追加；若当前 WAIT_TRANSPORT → 回退 WAREHOUSE_PROCESSING
//   （新成员无箱，装箱完成态对它不成立；已装未交运箱保留可增删，重装语义同 repack）；
//   事件 TransferFulfillmentMemberAdded（载荷含 warehouseProcessing 标志——消费器：
//   joinFulfillment；履约已下发时补 enterWarehouseProcessing）

fun dispatchToWarehouse(operator: Operator)
// 下发仓库（PENDING→WAREHOUSE_PROCESSING）：守卫 status == PENDING（幂等：已
//   WAREHOUSE_PROCESSING 跳过）；出库单已在调拨单 confirm 时创建并锁定（无单独的「提交出库单」动作），下发即装箱就绪的纯状态推进；
//   事件 TransferFulfillmentDispatched（消费器：成员单 enterWarehouseProcessing）

// ———— 装箱 ————
fun addBox(cmd: AddBoxCmd, memberSnapshots: List<OrderSnapshot>)
// 装箱（状态不变，须 WAREHOUSE_PROCESSING）：cmd = {boxCode, items:[{skuCode,
//   quantity}], packForOrderCode?（按单装箱提示，可空）}——箱内容是物理事实，
//   不指定单据归属（同 SKU 跨单物理不可区分）。守卫
//   ① status == WAREHOUSE_PROCESSING（5031）
//   ② boxCode 全局唯一（仓储 existsBoxCode，5019——聚合内跨实例查重，由 box_code
//     全局唯一索引兜底）
//   ③ packForOrderCode（若填）∈ memberOrderCodes（5037 BOX_ORDER_NOT_IN_FULFILLMENT）
//   ④ 箱内 SKU ∈ 成员单明细并集（5035）
//   ⑤ 池级装箱守恒：按 SKU 汇总「Σ已装 + 本箱 ≤ Σ_成员单(planned − cancelled)」（对照
//     memberSnapshots 实时快照，5034；部分取消收缩池在此拦截）——(单, SKU) 维度不做
//     装箱守卫：归属延迟到交运分配（beginDispatch ④）
// 效果：追加 Box(CREATED) + BoxItem 定型（SKU 级）；事件 无（装箱是聚合内部动作，
//   完成信号走 completePacking；02 文档调拨单不跟踪已装量——它只认交运/签收）

fun removeBox(boxCode: String, operator: Operator)
// 删箱（未交运）：守卫 箱存在且 status == CREATED（5016）；status ∈
//   {WAREHOUSE_PROCESSING, WAIT_TRANSPORT}（repack 后修正箱族的入口）；效果：整箱移除

fun measureBox(boxCode: String, measurements: BoxMeasurements, operator: Operator)
// 称重/量方（打包台实测）：守卫 箱存在且 status == CREATED（5016——已交运箱的度量
//   随箱定型，修正走人工逆向流程）；效果：整体替换 measurements；事件 无
// （与 waves-order Package.weigh 同款模式：装箱域的度量动作，不改主状态）

fun completePacking(operator: Operator)
// 装箱完成（WAREHOUSE_PROCESSING→WAIT_TRANSPORT）：守卫 status == WAREHOUSE_PROCESSING
//   且有箱（≥1，5031）；事件 TransferFulfillmentPacked（载荷按成员单分组的箱与行——
//   消费器：成员单 markPacked；02 文档不校验已装量，装箱守恒已在本侧 addBox 保证）

fun repack(operator: Operator)
// 重新装箱（WAIT_TRANSPORT→WAREHOUSE_PROCESSING）：守卫 status == WAIT_TRANSPORT 且
//   全部箱 CREATED（未交运，5031）；效果：回 WAREHOUSE_PROCESSING，箱族保留可继续
//   addBox/removeBox 增删，再次 completePacking；事件 无（调拨单侧状态由后续
//   FulfillmentPacked 重新推进，markPacked 幂等跳过，回退差异见 §10 对账）

// ———— 交运（应用层 ACL 编排，聚合只收结果）————
fun beginDispatch(boxCodes: List<String>, channelCode: String): DispatchPlan
// 交运前置校验+计划（不落状态）：守卫
//   ① status ∈ {WAIT_TRANSPORT, DISPATCHING}（5031，分批交运）
//   ② 箱均属本履约且 CREATED（5016）
//   ③ 首批交运时 channelCode 定值；后续批次 channelCode 须与已定值一致（5016）
//   ④ 归集分配可行：DispatchAllocationPolicy.allocate(本批箱内容, 成员单余量快照,
//     箱级 packForOrderCode 提示) 满足每 (单, SKU)「Σ已分配(历史批次) + 本批 ≤
//     planned − cancelled」（5034）；不可行 = 成员取消收缩了池、物理超装 → 拒绝交运
//     并提示 repack 重装摘量（诚实的物理约束，不自动摘量）
// 返回 DispatchPlan（箱清单→MultiPackageShipmentBoxDto 映射 + 目的仓 + AllocationLine[]
//   分配结果 + 箱体度量汇总——MPS 请求 weight = Σ本批已称重箱重量，未度量箱不计入、
//   全未度量则可空，沿用现状 weight 可空口径）——应用层据此
//   Feign：A. createMultiPackageShipment（候选编码 MPS-{时间戳}，实际以返回为准，现状口径）
//     （混箱注意：MultiPackageShipmentBoxDto 是箱级单一 transferOrderCode 的既有契约——
//      混箱需扩展行级单号或箱级改传 fulfillmentCode，开放问题 R9（主文档 §13）；
//      ShipmentCompleted 消费不受影响：本域只按 boxCode 定位履约，归属自持）
//         B. createInboundOrder("IB-MPS-{shipmentCode}", TRANSFER)（同码重试遇 5008
//            IB_CODE_DUPLICATE 视为已建复用——幂等口径）
//   全部成功后再调 completeDispatch；任一失败本地不动、可重试（远端已建的按同号复用）

fun completeDispatch(shipmentCode: String, boxes: List<Box>, inboundOrderCode: String, allocation: List<AllocationLine>)
// 交运落账：效果（不再守卫外部结果，beginDispatch 已校验）
//   箱 → DISPATCHED + 回填 shipmentCode/inboundOrderCode/dispatchedAt（入库单引用
//     一次定值——该批全部箱共用这张 IB-MPS- 入库单）；追加 InboundOrderLink；
//   全部箱 DISPATCHED → IN_TRANSIT，否则首批判 DISPATCHING；
//   事件 TransferFulfillmentTransported（载荷 shipmentCode + 按成员单聚合的 items
//   与 allDispatched 标志——**items 来自归集分配结果**——消费器：调拨单 applyDispatched）

// ———— 签收（ShipmentCompleted 消费链）————
fun applyBoxesDelivered(shipmentCode: String, boxCodes: List<String>)
// 箱签收：守卫 箱属本履约；DISPATCHED → DELIVERED + deliveredAt（已 DELIVERED 幂等跳过，
//   消费 at-least-once 安全）；按 box.inboundOrderCode 定位 InboundOrderLink，该单
//   关联的全部箱 DELIVERED 后 confirmed = true；
//   全部箱 DELIVERED → COMPLETED（签收按箱整体到达，各单 delivered 沿用其交运分配，
//   无需再分配）；事件 TransferFulfillmentDelivered（载荷 shipmentCode +
//   按成员单聚合 items 与 allDelivered——消费器：调拨单 applyDelivered，全签收时链式
//   发布既有 TransferCompleted）

// ———— 取消 ————
fun cancel(cause: CancelCause, operator: Operator)
// 取消（MANUAL 人工 / MEMBER_CANCELLED 级联）：守卫
//   ① status ∈ {PENDING, WAREHOUSE_PROCESSING, WAIT_TRANSPORT}（5031；有箱在途即
//     DISPATCHING 起不可取消——INV-F5）
//   ② 全部箱 CREATED（无已交运，等价于 ①）
// 效果：置 CANCELLED；事件 TransferFulfillmentCancelled（载荷 cause——消费器：未取消
//   成员单 leaveFulfillment 回退 CONFIRMED，可重新组履约）

fun evaluateCancellation(cancelledOrderCode: String)
// 成员单取消评估（消费 TransferOrderCancelled）：守卫幂等（已 CANCELLED 跳过）；
//   ① 被取消成员退出后按 SKU 复核池：Σ已装(sku) ≤ Σ_剩余成员(planned − cancelled)；
//     失衡 → 不阻塞取消，告警标记「需重装」（beginDispatch ④ 分配守卫会硬拦截）——
//     物理箱不动（箱内容无归属可摘，超的是池份额），超装量由仓库 repack 摘出；
//     被取消成员必有 dispatched==0（02 文档守卫 + INV-T8），其在箱未交运货仍属池内物理量
//   ② 实时成员（findActiveByFulfillmentCode）全部终态且本履约无箱 → cancel(MEMBER_CANCELLED)
//   ③ 仍有有效成员 → 状态不变（履约继续，被取消成员的箱已清）
```

---

## 6. 状态机

```mermaid
stateDiagram-v2
    [*] --> PENDING : createFrom
    PENDING --> WAREHOUSE_PROCESSING : dispatchToWarehouse 下发
    WAREHOUSE_PROCESSING --> WAIT_TRANSPORT : completePacking 装箱完成
    WAIT_TRANSPORT --> WAREHOUSE_PROCESSING : repack / addMemberOrder（并入回退重装）
    WAIT_TRANSPORT --> DISPATCHING : completeDispatch 首批交运
    DISPATCHING --> DISPATCHING : completeDispatch 分批交运
    DISPATCHING --> IN_TRANSIT : completeDispatch 全部箱交运
    DISPATCHING --> COMPLETED : applyBoxesDelivered 全部箱签收
    IN_TRANSIT --> COMPLETED : applyBoxesDelivered 全部箱签收
    PENDING --> CANCELLED : cancel（人工/级联）
    WAREHOUSE_PROCESSING --> CANCELLED : cancel
    WAIT_TRANSPORT --> CANCELLED : cancel
    COMPLETED --> [*]
    CANCELLED --> [*]
```

> 箱级状态沿用既有 `BoxStatus`：`CREATED → DISPATCHED → DELIVERED`，DISPATCHED 后不可逆（INV-G8）。不引入 packStatus/labelStatus 等子状态轴：「装箱完成」经 `completePacking` 显式命令表达，重装经 `repack` 回退，子状态职责合并进主状态机。

转移表：

| from | to | 命令 | 守卫要点 | 事件 | 触发方 |
|---|---|---|---|---|---|
| ∅ | PENDING | createFrom | 成员同目的仓（5032）；状态/未挂接校验在应用层 | TransferFulfillmentCreated | API |
| PENDING | WAREHOUSE_PROCESSING | dispatchToWarehouse | 幂等跳过 | TransferFulfillmentDispatched | API |
| WAREHOUSE_PROCESSING | WAIT_TRANSPORT | completePacking | 有箱（5031） | TransferFulfillmentPacked | API |
| WAIT_TRANSPORT | WAREHOUSE_PROCESSING | repack / addMemberOrder（并入回退） | repack：全部箱 CREATED；addMemberOrder：新成员无箱 | TransferFulfillmentMemberAdded（并入时） | API |
| PENDING / WAREHOUSE_PROCESSING | （状态不变） | addMemberOrder | 同目的仓（5032）；幂等跳过；DISPATCHING 起禁并入（5031） | TransferFulfillmentMemberAdded | API |
| WAIT_TRANSPORT / DISPATCHING | DISPATCHING / IN_TRANSIT | beginDispatch + completeDispatch | 箱 CREATED；渠道一致 | TransferFulfillmentTransported | API（Feign ACL 后） |
| DISPATCHING / IN_TRANSIT | COMPLETED | applyBoxesDelivered | 全部箱 DELIVERED | TransferFulfillmentDelivered | ShipmentCompleted 消费器 |
| PENDING / WAREHOUSE_PROCESSING / WAIT_TRANSPORT | CANCELLED | cancel / evaluateCancellation | 无已交运箱（5031） | TransferFulfillmentCancelled | API / TransferOrderCancelled 消费器 |

---

## 7. 聚合不变量

| # | 不变量 |
|---|---|
| INV-F1 | 可更新守卫：`DISPATCHING/IN_TRANSIT/COMPLETED/CANCELLED` 禁止结构性更新（装箱/删箱/重装/取消/换渠道）；数量与状态推进命令（completeDispatch/applyBoxesDelivered）除外 |
| INV-F2 | 合并前置：成员单全部 CONFIRMED（应用层）、同目的仓（聚合内 5032）、未挂接其他履约（应用层 + 调拨单侧 join 守卫 5033 双保险）；**创建后并入（addMemberOrder）同守卫**，交运前可重复发生 |
| INV-F3 | 池级装箱守恒：按 SKU `Σ已装 ≤ Σ_成员单(planned − cancelled)`（对照成员单实时快照，5034）；箱号全局唯一（5019）；箱内容为 SKU 级物理事实，不携带单据归属 |
| INV-F4 | 终态按箱判定：全部箱 DELIVERED 才 COMPLETED（与调拨单侧 allDelivered 事件标志一致） |
| INV-F5 | 已交运禁逆：任一箱 DISPATCHED 后禁 cancel/repack/删箱（箱 DISPATCHED 本身不可逆，INV-G8） |
| INV-F6 | 成员清单**交运前可追加、不可摘除**：addMemberOrder 仅限 DISPATCHING 之前（WAIT_TRANSPORT 并入即回退重装）；成员退出只能经成员单自身取消（事件评估，池级复核见 evaluateCancellation），不提供摘除接口 |
| INV-F8 | 归集分配守恒：交运时每 (成员单, SKU) `Σ已分配(各批次) ≤ planned − cancelled`（5034）；分配由 DispatchAllocationPolicy 确定性产出（箱级 packForOrderCode 提示优先、其余按成员单确认次序 FIFO），结果随事件载荷与数量流水留档可回溯；**同 SKU 跨单的归属以此为准——装箱不产生归属事实** |
| INV-F7 | 箱-入库单关联：每箱经 `inboundOrderCode` 关联至多一张入库单（交运回填、一次定值）；一单可被同批多箱共用；`confirmed` 状态唯一归属 InboundOrderLink（履约根持有），箱只读引用 |

---

## 8. 仓储接口

```kotlin
interface TransferFulfillmentRepository : Repository<TransferFulfillment, Long> {
    fun findByCode(code: String): TransferFulfillment?
    fun existsByCode(code: String): Boolean
    fun existsBoxCode(boxCode: String): Boolean              // INV-F3 箱号全局唯一（跨履约）
    fun findByBoxCodes(boxCodes: List<String>): List<TransferFulfillment>  // ShipmentCompleted 定位
    fun findByStatuses(statuses: List<TransferFulfillmentStatus>): List<TransferFulfillment>
    override fun save(fulfillment: TransferFulfillment): TransferFulfillment
        // 整体保存：根 + boxes + boxItems + inboundLinks（BoxRepository 删除，Box 不再有独立仓储）
}
```

并发（D4）：命令在 `fulfillmentCode` 粒度锁内执行；`existsBoxCode` 的「查重-写入」窗口由 `box_code` 全局唯一索引兜底（DB 层兜底撞约束翻译为 5019）。

---

## 9. 跨聚合协作（事件流全景）

```mermaid
sequenceDiagram
    participant U as 用户/API
    participant FS as 履约应用服务（单事务）
    participant TF as TransferFulfillment 聚合
    participant K as Kafka
    participant LOG as waves-logistics
    participant INV as waves-inventory
    participant OC as 调拨单消费器

    U->>FS: createFrom（成员快照只读加载）
    FS->>TF: createFrom → save
    FS->>K: TransferFulfillmentCreated
    K->>OC: 成员单逐个 joinFulfillment（幂等；失败告警不回滚履约，C1-4）

    U->>FS: addMemberOrder（交运前并入）
    FS->>TF: addMemberOrder → save（WAIT_TRANSPORT 则回退重装）
    FS->>K: TransferFulfillmentMemberAdded
    K->>OC: joinFulfillment（履约已下发则补 enterWarehouseProcessing）

    U->>FS: dispatchToWarehouse / addBox / completePacking
    FS->>K: FulfillmentDispatched / FulfillmentPacked
    K->>OC: enterWarehouseProcessing / markPacked

    U->>FS: dispatch（beginDispatch 校验）
    FS->>LOG: Feign createMultiPackageShipment
    FS->>INV: Feign createInboundOrder（IB-MPS-）
    FS->>TF: completeDispatch（箱 DISPATCHED、记 InboundOrderLink、落归集分配）→ save
    FS->>K: TransferFulfillmentTransported
    K->>OC: applyDispatched（dispatchedQty 累加、DISPATCHING/IN_TRANSIT）

    LOG->>K: ShipmentCompleted（货件全部箱签收，既有事件）
    K->>FS: 履约消费器：applyBoxesDelivered → save
    FS->>K: TransferFulfillmentDelivered
    K->>OC: applyDelivered（deliveredQty 累加；全签收 → COMPLETED + TransferCompleted）
    Note over INV: inventory 自己的 ShipmentCompleted 消费组<br/>确认 IB-MPS- 入库单（既有，不变）
```

取消链（反向）：`TransferOrder.cancel → TransferOrderCancelled → evaluateCancellation（删未交运箱 / 级联取消）→ TransferFulfillmentCancelled → 未取消成员 leaveFulfillment 回退 CONFIRMED`。两类取消（人工 MANUAL / 级联 MEMBER_CANCELLED）合并为一个事件 + `cause` 字段：两类取消的下游动作相同（成员单解挂回退），单事件 + cause 字段即可区分来源。

---

## 10. 一致性对账口径（C1 的代价管理）

事件驱动挂接/推进存在短暂不一致窗口，消化手段：

| 不一致场景 | 口径 |
|---|---|
| `TransferFulfillmentCreated` 消费时成员单已取消/已挂他单 | 消费器逐单告警并留差异记录（不回滚履约）；履约提供 `GET /code/{code}/orders` 比对 memberOrderCodes 与实时挂接，人工决断（重发事件或取消履约） |
| repack 后调拨单已 WAIT_TRANSPORT | markPacked 幂等跳过，调拨单状态不回退；下次 FulfillmentPacked 重新推进。差异经对账查询暴露（调拨单 WAIT_TRANSPORT 而履约 WAREHOUSE_PROCESSING → 提示重装中）；addMemberOrder 并入回退同此口径 |
| 事件消费失败 | 重试 3 次 → DLT（既有设施）+ 告警；02 文档数量流水的 (kind, sourceRef) 唯一键保证重投不重复计数 |

---

## 11. API 设计（`/api/transfer-fulfillment`，新增；网关路由同步追加）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/transfer-fulfillment` | 创建：body `{fulfillmentCode, memberOrderCodes[], remark?}` |
| POST | `/code/{code}/members` | **新增**：并入成员（交运前）：`{transferOrderCode}` |
| GET | `/api/transfer-fulfillment` / `/code/{code}` | 列表 / 查询（含箱、入库单关联） |
| GET | `/code/{code}/orders` | 成员单反查（挂接对账视图，§10） |
| PUT | `/code/{code}/dispatch-to-warehouse` | 下发 |
| POST | `/code/{code}/boxes` | 装箱：`{boxCode, packForOrderCode?, items:[{skuCode, quantity}]}`（SKU 级物理事实；单据归属交运时分配） |
| DELETE | `/code/{code}/boxes/{boxCode}` | 删箱（未交运） |
| PUT | `/code/{code}/boxes/{boxCode}/measurements` | **新增**：称重/量方（CREATED）：`{weight?, length?, width?, height?}` |
| PUT | `/code/{code}/complete-packing` | 装箱完成 |
| PUT | `/code/{code}/repack` | 重新装箱 |
| POST | `/code/{code}/dispatch` | 交运：`{boxCodes[], channelCode, 目的/物流属性}` → `{shipmentCode, trackingNo}`（weight 由箱体度量汇总，不再入参） |
| PUT | `/code/{code}/cancel` | 取消（cause=MANUAL） |
| GET | `/api/box/code/{boxCode}` | 箱查询（既有路由保留，改为经履约仓储） |

> 装箱结果批量回传：按 C2 处理——API 按履约单切分逐单调用；「整单重装」= `repack` + 逐箱 `addBox`，不提供跨履约批量装箱接口。

---

## 12. 数据迁移与既有代码映射（主文档 §12 步骤 3）

| 现状 | 目标 | 迁移口径 |
|---|---|---|
| `Box`/`BoxItem`（调拨单聚合子实体，`box.transfer_order_id` FK） | 履约聚合子实体 | Flyway `V3__transfer_fulfillment.sql`：新建 `transfer_fulfillment`/`inbound_order_link`；`box` 表 FK `transfer_order_id → fulfillment_id`，`transfer_order_code` 列退役（箱内容不携带归属；新增可空列 `pack_for_order_code` 装箱提示），新增 `inbound_order_code` 列（箱-入库单关联）；`box_item` 无需归属列，另增 `weight/length/width/height` 度量列（NUMERIC(18,4)，可空=未度量） |
| `TransferOrderService.addBox`/`dispatch`（上帝事务：多单+箱+远端） | 履约聚合 `addBox`/`beginDispatch+completeDispatch` | 拆分：状态与箱归聚合，Feign 编排归应用服务；旧端点灰度期保留 |
| `BoxService`/`BoxRepository`/`InMemoryBoxRepository`/`JpaBoxRepository` | 删除（Box 收编为履约子实体） | 步骤 3 |
| `TransferShipmentConsumer`（直接 markDelivered + refreshStatus） | 履约消费器：`applyBoxesDelivered` → 事件 → 调拨单消费器 `applyDelivered` | 两跳链路（§9），逐箱失败仍上抛重试/DLT 的既有策略保留 |
| 存量进行中的调拨单（已装箱未交运，db 卷数据） | 不回填履约，走旧 dispatch 路径自然终结 | 双路径灰度（主文档 §12 灰度原则）；全部终态后删旧代码 |
| `MPS-{时间戳}` 候选编码 / `IB-MPS-{shipmentCode}` | 沿用 | 既有契约（INV-G3） |

---

## 13. 验收清单

- [ ] 成员单目的仓不一致时创建拒绝（5032）；已挂接他单的成员被应用层拦截
- [ ] 交运前并入：目的仓不一致拒绝（5032）；重复并入幂等；DISPATCHING 起拒绝（5031）；WAIT_TRANSPORT 并入回退 WAREHOUSE_PROCESSING、重装后照常交运；并入已下发履约时成员单被补推进 WAREHOUSE_PROCESSING
- [ ] 同 SKU 跨单混装：装箱只记 SKU 级物理量（池级守恒 5034 拦截超装）；交运归集分配把箱量正确分到成员单（提示优先/确认次序 FIFO），每 (单, SKU) 分配 ≤ 余量，分配不可行拒绝交运并提示重装；按单装箱场景 packForOrderCode 提示被优先遵循
- [ ] 成员取消后池失衡：取消不被阻塞、告警标记需重装；dispatch 分配守卫硬拦截超装直至 repack 摘量
- [ ] 箱-入库单：交运后各箱正确回填 inboundOrderCode 且同批共用一张入库单；该单关联全部箱 DELIVERED 后 link.confirmed=true
- [ ] 箱体度量：CREATED 期间可设置/修正（measureBox），DISPATCHED 后拒绝（5016）；交运 MPS weight = Σ已称重箱重量、未度量箱不计入 |
- [ ] createFrom 事务内不写任何调拨单；消费器逐单 joinFulfillment，重投幂等，成员已取消时告警留痕不阻断（C1）
- [ ] 箱号跨履约全局唯一（5019）；箱内只记 SKU 级物理量；SKU 不在成员明细并集拒绝（5035）
- [ ] 装箱守恒：超 `planned − cancelled` 拒绝（5034）；部分取消后余量收紧生效
- [ ] 交运失败（任一 Feign 失败）本地箱状态不变、可整批重试；同号 IB/MPS 复用不重建
- [ ] 分批交运：首批 DISPATCHING、末批 IN_TRANSIT；渠道与首批不一致拒绝（5016）
- [ ] 任一箱 DISPATCHED 后 cancel/repack/删箱全部拒绝（5031/5016）
- [ ] ShipmentCompleted 重投：箱 DELIVERED 幂等；调拨单数量不重复累计（数量流水唯一键判重）
- [ ] 成员单整单取消：其未交运箱被删、其余成员正常；全员取消 → 履约 CANCELLED → 未取消成员（无）或人工取消路径下成员回退 CONFIRMED 可重新组履约
- [ ] 全链路 E2E：计划 → 调拨单确认 → 履约创建/下发/装箱/交运 → 分箱签收 → 调拨单 COMPLETED + TransferCompleted + 目的仓库存回写（inventory 既有消费不回归）
