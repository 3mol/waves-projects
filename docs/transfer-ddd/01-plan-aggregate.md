# 调拨计划聚合设计（TransferPlan）

> 定位：调拨域三聚合之一，**全新聚合**（现状无对应实现）。是「调拨额度」的唯一事实来源：导入分货批次形成额度，约束调拨单确认时的额度占用。
> 上游文档：[主文档](transfer-domain-design.md)（统一语言、架构约束 C1/C2、事件总表、错误码——本文不重复定义）。

---

## 1. 聚合定位与标识

| 项 | 说明 |
|---|---|
| 聚合根 | `TransferPlan`（继承 `AggregateRoot`） |
| 领域标识 | `transferPlanCode`，前缀 `TP-`，调用方提供，全局唯一（唯一索引） |
| 职责 | ① 承载额度来源（分货批次）② 约束「货物必须在计划内且额度充足才能确认调拨单」③ 计划生命周期状态机 |
| 不负责 | 额度流水的写入（在调拨单聚合内，见 02 文档 §4）；余量的实时计算（跨聚合读，INV-G1，由查询接口/PlanQuotaGuard 现算） |

聚合结构：

```mermaid
classDiagram
    class TransferPlan {
        <<AggregateRoot>>
        -transferPlanCode: String
        -status: TransferPlanStatus
        -remark: String?
        -batches: MutableList~QuotaBatch~
    }
    class QuotaBatch {
        -batchCode: String
        -importTaskCode: String
        -lines: MutableList~QuotaLine~
    }
    class QuotaLine {
        <<ValueObject>>
        -toWarehouseCode: String
        -skuCode: String
        -quantity: Int
    }
    TransferPlan *-- "0..*" QuotaBatch : 整体保存/级联删除
    QuotaBatch o-- "1..*" QuotaLine
```

---

## 2. 聚合成员与可变性标识

| 成员 | 角色 | 可变性 | 说明 |
|---|---|---|---|
| **TransferPlan（聚合根）** | 计划头 | **【可变实体】** | 可变字段：`status`（仅经状态机命令，见 §6）、`remark`（`editRemark` 命令）；`transferPlanCode`、`createdAt` 创建后不可变 |
| **QuotaBatch 分货批次** | 额度来源 | **【不可变实体】** | 导入一次成型，后续只读；仅支持整批**创建**（`importQuotaBatch`）与整批**删除**（`removeQuotaBatch`），无任何字段修改命令。`batchCode` 生成规则 `{planCode}-B{序号}`，`importTaskCode` 全局唯一（导入幂等键） |
| **QuotaLine 额度行** | 值对象 | **【不可变值对象】** | `(toWarehouseCode, skuCode, quantity)` 三元组；同批次内同键多行在导入时合并求和 |

**为什么 QuotaBatch 不可变**：批次是一次导入动作的快照（对应一份分货文件的一个分片）。允许改行会破坏「Σ批次 − Σ占用」守恒式的可审计性——修正额度的正确姿势是**追加新批次**或**删除未占用批次**，留痕天然完整。

---

## 3. 领域行为方法

```kotlin
// ———— 生命周期 ————
companion object {
    fun create(cmd: CreateTransferPlanCmd): TransferPlan
    // 创建（DRAFT）：守卫 编码非空（应用层查重 5023）；事件 无（无跨聚合订阅方）
}

fun editRemark(remark: String?, operator: Operator)
// 编辑备注：守卫 status ∉ {FINISHED, CANCELLED}（5024）；事件 无

// ———— 额度导入（架构约束 C2 的样板实现，见 §7）————
fun importQuotaBatch(importTaskCode: String, lines: List<QuotaLine>, operator: Operator)
// 导入一个分货批次：守卫
//   ① status ∈ {DRAFT, SUBMITTED}（5024，PERFORMING 起禁导入——扩容走新计划）
//   ② importTaskCode 未被使用过（聚合内查重 + 仓储 existsByImportTaskCode 兜底 → 5026，
//     重复导入整批拒绝，由用户决定是否换码重试，C2-5）
//   ③ 行内 quantity ≥ 1、skuCode/toWarehouseCode 非空；同键多行合并求和
// 效果：追加 QuotaBatch（batchCode = "{planCode}-B{序号}"）；事件 无（无跨聚合订阅方）

fun removeQuotaBatch(batchCode: String, operator: Operator)
// 删除批次：守卫
//   ① 批次存在（5027）
//   ② 删除守恒：对每个键，Σ活跃占用 ≤ Σ(其余批次行量)——应用层先以
//     sumActiveOccupationByPlan 算好冲突清单传入；存在冲突 → 5028 整批拒绝并返回冲突明细
// 效果：整批移除（级联删行）；事件 无

// ———— 状态推进 ————
fun submit(operator: Operator)
// 提交（DRAFT→SUBMITTED）：守卫 已存在至少一个批次（5024，INV-P1）；事件 无

fun startPerforming(operator: Operator)
// 开始执行（SUBMITTED→PERFORMING）：由 TransferOrderConfirmed 事件消费触发（主文档 §5.1）；
// 幂等：status == PERFORMING 直接跳过（事件 at-least-once 重投安全）；事件 无

fun finish(operator: Operator)
// 完结（SUBMITTED|PERFORMING→FINISHED，人工）：旗下调拨单自然走完，不强制清零；
// 完结后 confirm 调拨单会被计划状态守卫拒绝（5025/5024）；事件 无

fun cancel(operator: Operator)
// 取消（DRAFT|SUBMITTED→CANCELLED）：守卫
//   ① status ∈ {DRAFT, SUBMITTED}（5024）
//   ② 无活跃占用：sumActiveOccupationByPlan 全为 0（5028，提示先取消旗下调拨单）
//      ——不产生悬挂占用、无需清理订阅方（比事件清理关联更强的事前保证）
// 效果：置 CANCELLED；事件 TransferPlanCancelled（载荷 transferPlanCode + operator，
//   当前无清理型订阅方，为通知/统计预留）
```

方法签名中的 `Operator` 为值对象（§5）；所有守卫失败抛 `BusinessException`（错误码见主文档 §10）。

---

## 4. 边界论证（为何这些成员同属一个聚合）

- `importQuotaBatch` 一个事务写 计划头状态相关校验 + 批次 + 行——三类数据在导入事务内闭合。
- `removeQuotaBatch` 一个事务级联删 批次 + 行。
- 状态推进（submit/startPerforming/finish/cancel）只改计划头。
- **额度流水（QuotaFlow）不在本聚合**：它的全部写点发生在调拨单的事务里（确认=OCCUPY、部分取消=REDUCE、取消=RELEASE），若归计划聚合，每张调拨单的确认都要跨聚合写计划、且计划是热点聚合（一计划挂 N 单并发确认）。归属论证详见 02 文档 §4。代价是「Σ占用 ≤ Σ批次」成为跨聚合不变量（INV-G1），由 PlanQuotaGuard 在 planCode 粒度锁内校验。

---

## 5. 值对象

| 值对象 | 字段 | 说明 |
|---|---|---|
| `QuotaLine` | toWarehouseCode / skuCode / quantity | 额度行；持久化为 `quota_batch_line` 子表（无独立 Repository，随根级联） |
| `Operator` | userId: String（默认 `"system"`）/ userName: String（默认 `"系统"`） | 审计属性，贯穿命令与事件载荷；waves 当前无鉴权（roadmap 阶段 1），先以默认值落形，鉴权接入后由应用层从上下文填充 |

---

## 6. 状态机

```mermaid
stateDiagram-v2
    [*] --> DRAFT : create
    DRAFT --> SUBMITTED : submit（须已有额度批次）
    SUBMITTED --> PERFORMING : startPerforming（首张调拨单确认，事件驱动）
    SUBMITTED --> FINISHED : finish（人工）
    PERFORMING --> FINISHED : finish（人工）
    DRAFT --> CANCELLED : cancel（无活跃占用）
    SUBMITTED --> CANCELLED : cancel（无活跃占用）
    FINISHED --> [*]
    CANCELLED --> [*]
```

转移表（守卫与触发方）：

| from | to | 命令 | 守卫 | 事件 | 触发方 |
|---|---|---|---|---|---|
| ∅ | DRAFT | create | 编码唯一（5023） | — | API |
| DRAFT | SUBMITTED | submit | 有批次（INV-P1） | — | API |
| SUBMITTED | PERFORMING | startPerforming | —（幂等跳过） | — | `TransferOrderConfirmed` 消费器 |
| SUBMITTED / PERFORMING | FINISHED | finish | 人工 | — | API |
| DRAFT / SUBMITTED | CANCELLED | cancel | 无活跃占用（5028） | `TransferPlanCancelled` | API |

状态对导入/删除的约束：`DRAFT/SUBMITTED` 可导入批次与删除批次；`PERFORMING` 起禁导入（删除仍可，受删除守恒守卫约束）；`FINISHED/CANCELLED` 为终态。

---

## 7. 导入行为设计（架构约束 C2 落地样板）

场景：一份 Excel 含多个计划的分货行。**实现上必须按聚合实例切分**：

```mermaid
flowchart LR
    A["POST /api/transfer-plan/import-batches<br/>body: items[]（每项 = 一个计划的一批行）"] --> B["应用层按 transferPlanCode 分组"]
    B --> C["逐计划开独立事务：<br/>加载计划 → importQuotaBatch → save"]
    C --> D["逐条收集结果（成功/失败互不影响）"]
    D --> E["响应：succeeded[] + failed[]<br/>（失败项带错误码与原因，C2-3）"]
```

- **聚合内原子、聚合间逐个**（C2-4）：一个计划的一批行导入是原子的（守卫失败整批不入）；计划 A 成功、计划 B 失败是合法的半成功状态，由用户对照 `failed[]` 修正后重提（`importTaskCode` 防重）。
- 单计划单批导入走 `POST /api/transfer-plan/code/{code}/quota-batches`（单聚合原子接口）；批量入口只是服务端循环，**不存在**大事务形态（C2-2）。

---

## 8. 聚合不变量

| # | 不变量 |
|---|---|
| INV-P1 | 提交必须有额度批次（submit 守卫） |
| INV-P2 | 删除守恒：批次删除后，每个键 `Σ活跃占用 ≤ Σ剩余批次行量`，否则整批拒绝并返回冲突清单 |
| INV-P3 | 取消前置：仅 DRAFT/SUBMITTED 且无任何活跃占用（事前杜绝悬挂占用，无需事件清理） |
| INV-P4 | 导入幂等：`importTaskCode` 全局唯一，重复导入整批拒绝（5026） |
| INV-P5 | 批次不可变：无任何修改行的命令；修正=追加新批次/删除未占用批次 |
| INV-P6 | 余量是跨聚合实时计算值 `Σ批次行 − Σ活跃占用`，不落库、不设预留列（INV-G1） |

---

## 9. 仓储接口

```kotlin
interface TransferPlanRepository : Repository<TransferPlan, Long> {
    fun findByCode(code: String): TransferPlan?
    fun existsByCode(code: String): Boolean
    fun existsByImportTaskCode(importTaskCode: String): Boolean   // INV-P4 幂等（DB 唯一索引兜底）
    fun findByStatuses(statuses: List<TransferPlanStatus>): List<TransferPlan>
    override fun save(plan: TransferPlan): TransferPlan           // 整体保存（根 + 批次 + 行级联）
}
```

实现按仓库惯例：`InMemoryTransferPlanRepository`（`@Profile("in-memory")`）+ `repository/jpa/JpaTransferOrderRepository` 同构的 JPA 适配（`@Profile("db")`）。跨聚合读 `sumActiveOccupationByPlan` 定义在 `TransferOrderRepository`（占用的拥有方，主文档 §8）。

---

## 10. 跨聚合协作（事件流）

唯一的入站联动（同服务 Kafka 自消费，主文档 §5.3）：

```mermaid
sequenceDiagram
    participant API as 调拨单 confirm（用例）
    participant K as Kafka
    participant C as TransferDomainEventConsumer
    participant P as TransferPlan 聚合
    API->>K: TransferOrderConfirmed(transferPlanCode)
    K->>C: at-least-once 投递
    C->>P: 锁内加载(planCode) → startPerforming()
    Note over P: SUBMITTED→PERFORMING；已 PERFORMING 则幂等跳过
```

出站：`TransferPlanCancelled`（预留）。额度校验（PlanQuotaGuard）不是事件——它发生在调拨单确认事务内的**跨聚合只读 + 调拨单事务内写占用**（C1-3、02 文档 §5 confirm）。

---

## 11. API 设计（`/api/transfer-plan`，新增）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/transfer-plan` | 创建（DRAFT）：body `{transferPlanCode, remark?}` |
| GET | `/api/transfer-plan?page&size` | 分页列表 |
| GET | `/api/transfer-plan/code/{code}` | 查询（含批次清单） |
| GET | `/api/transfer-plan/code/{code}/remaining` | 余量查询（读模型现算：Σ批次行 − Σ活跃占用，按键分组） |
| PUT | `/api/transfer-plan/code/{code}/submit` | 提交 |
| PUT | `/api/transfer-plan/code/{code}/finish` | 完结 |
| PUT | `/api/transfer-plan/code/{code}/cancel` | 取消 |
| POST | `/api/transfer-plan/code/{code}/quota-batches` | 导入一个批次（单聚合原子）：`{importTaskCode, lines[]}` |
| POST | `/api/transfer-plan/import-batches` | 批量导入入口（§7，逐条结果响应） |
| DELETE | `/api/transfer-plan/code/{code}/quota-batches/{batchCode}` | 删除批次（守恒守卫） |

网关：`routes` 追加 `/api/transfer-plan/**` → waves-transfer（8087），RewritePath 保留前缀。

---

## 12. 落地清单（全新，无存量迁移）

| # | 项 |
|---|---|
| 1 | waves-common：`TransferPlanStatus` 枚举、错误码 5022-5028 |
| 2 | `entity/TransferPlan.kt`（根 + QuotaBatch + QuotaLine）+ 仓储端口/两实现 |
| 3 | `service/TransferPlanService.kt`（应用服务）+ `PlanQuotaGuard`（与 02 文档共用） |
| 4 | Flyway `db/migration/waves-transfer/V2__transfer_plan.sql`：`transfer_plan`、`quota_batch`（`import_task_code` 唯一索引）、`quota_batch_line` |
| 5 | Controller + 网关路由 + 单测（导入幂等 / 删除守恒 / 状态机 / 并发确认不超占） |

---

## 13. 验收清单

- [ ] 重复 `importTaskCode` 导入被整批拒绝（5026），已有批次不受影响
- [ ] 删除被占用批次被拒绝（5028）且返回冲突键清单；删除未占用批次成功并级联删行
- [ ] 无批次计划不可提交（5024）
- [ ] 存在活跃占用时取消计划被拒绝（5028）；占用清零后可取消
- [ ] 两张调拨单并发确认同一计划不超占（planCode 锁内校验，并发单测）
- [ ] 一份多计划导入文件返回逐条成败结果，失败计划不影响成功计划（C2）
- [ ] `TransferOrderConfirmed` 重投时 `startPerforming` 幂等（计划不重复推进、无异常上抛进 DLT）
