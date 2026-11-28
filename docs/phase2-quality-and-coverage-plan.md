# 阶段 2：质量与覆盖率规划（稳态巩固）

> 状态：规划中（2026-11-28）
>
> 关联路线图：[`docs/roadmap.md`](roadmap.md)（阶段 0、阶段 1.1 鉴权与 RBAC、阶段 1.2 可观测性与事件可靠性均已完成；原阶段 1.3 运维基线已后置至阶段 4，随业务增量逐步完善）

## 1. 背景与目标

经过阶段 0 稳态收口与阶段 1 生产底座建设（认证鉴权 + 全链路可观测 + Outbox/DLT），Waves 的核心业务链路与基础设施已趋稳定。阶段 2 聚焦**测试分层补齐与自动化质量门禁**，在进入阶段 3（基础数据、财务成本核算与新业务域）大规模增量开发前，为全仓建立可量化、可持续的回归防线。

### 核心目标

1. **后端覆盖率可观测且有门禁**：将 JaCoCo 从当前 5 个模块推广至全部可运行业务服务及核心共享库，建立 CI 覆盖率基线并引入分阶段阻断门禁（40–50% 行覆盖起步）。
2. **薄弱业务域单测补厚**：针对当前单测数量偏少或核心 Service 尚无单测的模块（商品、物流、采购、库存、认证、订单同步、网关）补齐关键业务逻辑与边界条件单元测试。
3. **并发与事件幂等深化**：在 `waves-order` 已有并发测试基础上，将并发安全与事件乱序/重投幂等测试扩展至采购、库存、调拨、结算四条高风险链路。
4. **前端轻量纯单元测试**：严格坚持**轻量、快速、无 DOM/UI 渲染依赖**原则，仅补齐 Vitest Node 环境下的纯逻辑单元测试（Zod 响应 schema、API 参数与响应解包、工具与数据转换函数），**不做 UI 组件交互测试，也不引入 Playwright 浏览器 E2E**。

---

## 2. 现状盘点（2026-11-28 代码实测）

### 2.1 后端模块单测与 JaCoCo 覆盖现状

| 模块 | 主代码文件数 | 现有单测文件数 | 已接 JaCoCo | 当前主要缺口 |
|------|---:|---:|:---:|------|
| `waves-goods` | 45 | 4 | ❌ | 仅有批量校验、SPU 搜索选项及 2 个 Web 安全/异常测试；`CategoryService`、`AttributeDefService`、`AttributeGroupService`、`SpuService`、`SkuService`、`GoodsService` 核心业务单测缺失 |
| `waves-logistics` | 33 | 2 | ❌ | 仅有 `ShipmentServiceTest` 与 `MultiPackageShipmentServiceTest`；`LogisticsChannelService`、`FreightTemplateService`、`FreightCalculationService`（计费公式与区间边界）尚无单测 |
| `waves-purchase` | 33 | 3 | ❌ | 已有采购单/收货单/退货单基础测试；`SupplierService`、`PurchaseAnalysisService` 尚无单测，且缺并发超收/超退竞态测试 |
| `waves-inventory` | 37 | 8 | ❌ | 已有出入库单、仓库、消费者与锁适配测试；`InventoryService` 四量不变式（可用/锁定/在途/不可用）与并发锁库/扣减/释放单测待补厚 |
| `waves-order` | 24 | 7 | ❌ | 单测与并发测试（订单/履约/包裹 3 套并发测试）已较完整，仅缺 JaCoCo 接入与统计 |
| `waves-gateway` | 5 | 3 | ❌ | 已有上下文、Trace 头与鉴权 Filter 测试；缺 JaCoCo 接入及路由/限流/异常降级边界补充 |
| `waves-auth` | 26 | 2 | ✅ | 已有 `AuthServiceTest` 与 `AuthWebTest`；`IamService`（角色权限分配、动态权限树聚合、禁用/踢下线联动）尚无独立单测 |
| `waves-order-sync` | 13 | 2 | ✅ | 仅有 `MockOrderFactoryTest` 与 `SyncStatsTest`；拉单调度、去重幂等与异常容错路径待补齐 |
| `waves-settlement` | 24 | 4 | ✅ | 基础单测与事件消费测试已具备；需补厚重复事件/部分收付款/冲减边界测试 |
| `waves-transfer` | 32 | 5 | ✅ | 三聚合 Service 与消费者已有基础测试；需深化域内 10 类事件的乱序、重投幂等与取消竞态测试 |
| `waves-task` | 48 | 13 | ✅ | 单测最完善（导入/导出、预检查、异步恢复、Excel 往返），保持门禁不回退即可 |
| `waves-common` | 81 | 15 | ❌ | 核心工具/异常/基座已有 15 个单测，需补接 JaCoCo 纳入覆盖率统计 |
| `waves-eventing` | 22 | 7 | ❌ | Outbox/DLT/发布消费已有 7 个单测，需补接 JaCoCo 纳入覆盖率统计 |
| `clients/*-client`（4 个） | 10 | 4 | ❌ | 均已有 1 个契约测试（`ResponseDto.unwrapOrThrow` 与 404 语义），保持现状 |

> 注：JaCoCo 当前已接入 5 个模块（`waves-auth`、`waves-order-sync`、`waves-settlement`、`waves-task`、`waves-transfer`）；`.github/scripts/jacoco-summary.py` 已能在 CI Job Summary 汇总 CSV，但目前仅做展示、不设失败阈值。

### 2.2 前端单元测试现状（Node-only 轻量路线）

`waves-frontend/vitest.config.ts` 默认运行在 `environment: "node"`，当前共有 **18 个测试文件**，整体偏轻量、执行快，但纯逻辑层仍有以下缺口：

| 类别 | 当前状态 | 待补齐范围（纯单测，不涉 DOM/UI） |
|------|----------|----------------------------------|
| Zod 响应 Schema（`src/lib/schemas/`） | 已测 9 个（`common` / `goods` / `iam` / `logistics` / `ops` / `order` / `purchase` / `settlement` / `sync`） | 补齐缺失的 4 个核心 Schema：`auth.ts`、`inventory.ts`、`task.ts`、`transfer.ts`（含 `.strict()` 严格字段校验与异常输入拒收） |
| 通用工具（`src/lib/utils.ts`、`search.ts`、`xlsx.ts`） | `search.ts` / `xlsx.ts` 已测 | 补齐 `src/lib/utils.ts` 及 `src/features/` 下可抽取的纯函数工具（状态映射、汇总计算、表格数据序列化/校验等） |
| API 封装层（`src/lib/api/*.ts`） | 仅 `client.ts` 已测 | 为高频业务域 API 模块补充请求路径、Query 参数构造与响应解析的纯单测（Mock `apiClient` 即可，无网络/DOM） |
| Query Key 与分页参数（`src/lib/queries/`） | 未测 | 仅针对纯参数拼接 / QueryKey 工厂函数补单测，不渲染 React Hook |
| UI 组件交互 / 浏览器 E2E | 仅保留既有 2 个最小守卫/面板测试 | **阶段 2 明确不新增** React Testing Library UI 交互测试，**不引入** Playwright |

---

## 3. 分步实施计划（建议拆分为 5 个 Issue）

参照阶段 0（#60–#63）与调拨 DDD 改造（#42–#44）的分步拆单习惯，阶段 2 建议按以下 5 步顺序推进（其中第 2、3、5 步在完成第 1 步基线后可并行推进）：

### 第 1 步：JaCoCo 全模块统一接入与 CI 覆盖率基线及门禁

- **范围**：
  - 将 `jacoco-maven-plugin` 推广至剩余 8 个后端模块：`waves-common`、`waves-eventing`、`waves-gateway`、`waves-goods`、`waves-inventory`、`waves-logistics`、`waves-order`、`waves-purchase`（版本号统一收口在 `waves-bom/pom.xml`）。
  - 在 `.github/scripts/jacoco-summary.py`（或 Maven `jacoco:check`）中支持按模块读取覆盖率阈值并在低于门禁时返回非零退出码；同时保留 Job Summary 表格输出与达标状态标记。
  - 首轮先记录全仓各模块真实覆盖率基线，设立初始保守门禁（已达标模块锁底防回退；待补厚模块在第 2–3 步完成后上调至 ≥ 40–50% 行覆盖）。
- **验收标准**：
  - 全部 13 个后端业务与共享模块在 `./mvnw -f <module>/pom.xml verify -DexcludedGroups=integration` 后均生成 `target/site/jacoco/jacoco.csv`。
  - `.github/workflows/ci.yml` Job Summary 完整展示受影响模块覆盖率及门禁判定结果；故意低于阈值时 CI 正确失败。

### 第 2 步：薄弱核心业务域单测补厚（`waves-goods`、`waves-logistics`、`waves-purchase`）

- **范围**：
  - **`waves-goods`**：补齐 `CategoryService`（层级与删改约束）、`AttributeDefService` / `AttributeGroupService`、`SpuService`、`SkuService`（单品/组合 SKU 校验、启停用、编码唯一性）、`GoodsService` 核心 Service 单测。
  - **`waves-logistics`**：补齐 `LogisticsChannelService`、`FreightTemplateService`、`FreightCalculationService`（首重/续重、分区/目的国匹配、异常参数与边界精度）单测。
  - **`waves-purchase`**：补齐 `SupplierService`、`PurchaseAnalysisService` 单测，并补充 `PurchaseOrderService` / `ReceiveOrderService` / `PurchaseReturnService` 状态迁移与异常边界用例。
- **验收标准**：
  - 三个模块行覆盖率均达到 **≥ 45%**（核心 Service 类 ≥ 60%），并在 CI 门禁配置中锁定。

### 第 3 步：库存、认证、订单同步与网关单测补齐（`waves-inventory`、`waves-auth`、`waves-order-sync`、`waves-gateway`）

- **范围**：
  - **`waves-inventory`**：补齐 `InventoryService` 四量不变式（可用/锁定/在途/不可用加减边界、负库存防线、按 `(warehouseCode, skuCode)` 语义键存取）及异常回滚单测。
  - **`waves-auth`**：补齐 `IamService`（用户/角色 CRUD、权限绑定、动态权限树聚合、用户禁用与在线会话踢下线联动）单测。
  - **`waves-order-sync`**：补齐同步调度器与同步器单测（去重幂等、部分订单失败不阻断批次、游标/状态更新）。
  - **`waves-gateway`**：补齐鉴权白名单/非法签名/透传头清洗与异常响应单测，验证 JaCoCo 统计正常。
- **验收标准**：
  - 上述模块核心 Service / Filter 关键分支均有单测覆盖，行覆盖率均达到 **≥ 45%** 并锁定 CI 门禁。

### 第 4 步：并发安全与事件乱序/重投幂等测试深化

- **范围**：
  - **`waves-purchase` 并发**：多线程并发收货防超收、并发采购退货防超退、乐观锁/并发冲突错误码 `9001` 验证。
  - **`waves-inventory` 并发**：多线程并发锁库（防超锁）、并发扣减与释放竞态、同一出库单重复确认幂等。
  - **`waves-transfer` 事件乱序与重投幂等**：调拨三聚合（`TransferPlan` / `TransferOrder` / `TransferFulfillment`）域内事件重复消费、乱序到达（如提前到达的签收/取消事件）与终态保护测试。
  - **`waves-settlement` 幂等**：重复消费应收/应付/运费结算事件时的去重与状态机保护测试。
- **验收标准**：
  - 新增并发与事件幂等测试均在标准单元测试阶段（无需外部 Docker/DB，排除 `@Tag("integration")`）稳定通过，连续运行无偶发 flaky 失败。

### 第 5 步：前端轻量纯单元测试补齐（Node-only Vitest，无 UI 测试）

- **范围**：
  - **补齐 4 个缺失的 Zod Schema 单测**：`src/lib/schemas/auth.test.ts`、`inventory.test.ts`、`task.test.ts`、`transfer.test.ts`（覆盖合法响应、缺字段/类型错误、`.strict()` 多余字段拒收）。
  - **补齐纯工具与 API 层单测**：`src/lib/utils.test.ts` 以及核心业务域 `src/lib/api/*.test.ts`（Mock `apiClient`，验证 URL 拼接、查询参数过滤、请求体转换与响应解析）。
  - **补齐业务纯逻辑 helper 单测**：对表单校验转换、状态枚举映射、导入导出数据预处理等无 DOM 依赖的纯函数补充单测。
  - **轻量化约束**：保持 `vitest.config.ts` 默认 `environment: "node"`，**不新增** Testing Library DOM/组件渲染测试，**不引入** Playwright；可在 `package.json` 按需补充 `test:coverage` 脚本（仅统计 `src/lib/**` 纯逻辑层，不强制重型门禁）。
- **验收标准**：
  - `src/lib/schemas/` 下 13 个 schema 文件 **100% 有对应单测**。
  - `cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test` 全部通过，单测总耗时保持在数秒级。

---

## 4. 建议的 GitHub Issues 拆单清单

确认本规划后，可通过 `gh issue create` 按以下清单建单并逐步推进：

| 序号 | 建议 Issue 标题 | 建议标签 | 前置依赖 |
|---:|---|---|---|
| 1 | `阶段 2 · 第 1 步：JaCoCo 全模块统一接入与 CI 覆盖率基线/门禁` | `enhancement` | 无 |
| 2 | `阶段 2 · 第 2 步：补厚 waves-goods / waves-logistics / waves-purchase 核心 Service 单测` | `enhancement` | 第 1 步 |
| 3 | `阶段 2 · 第 3 步：补齐 waves-inventory / waves-auth / waves-order-sync / waves-gateway 单测` | `enhancement` | 第 1 步 |
| 4 | `阶段 2 · 第 4 步：深化采购/库存并发安全与调拨/结算事件乱序重投幂等测试` | `enhancement` | 第 2、3 步 |
| 5 | `阶段 2 · 第 5 步：前端轻量纯单元测试补齐（补全 Zod Schema、工具与 API 层 Vitest 单测）` | `enhancement` | 无（可并行） |

---

## 5. 出口标准与验收命令

阶段 2 完成需同时满足以下条件：

1. **后端覆盖率闭环**：全部 11 个可运行业务服务及 `waves-common`、`waves-eventing` 均已接入 JaCoCo 并纳入 CI Job Summary 与覆盖率门禁（起步 40–50%，核心模块逐项锁定不回退）。
2. **高风险链路加固**：采购、库存、订单、调拨、结算五条核心业务链路均具备并发安全或事件乱序/重投幂等单元测试，CI 稳定绿灯。
3. **前端纯逻辑单测完备**：`waves-frontend/src/lib/schemas/` 全量覆盖，核心工具与 API 封装层具备轻量 Node-only Vitest 单测，且不引入重型 UI/浏览器测试负担。

标准验证命令：

```bash
# 后端：按序安装共享模块并验证目标模块单测 + JaCoCo 报告
for m in waves-bom waves-common waves-eventing clients; do
  ./mvnw -f "$m/pom.xml" install -DskipTests
done
./mvnw -f <target-module>/pom.xml verify -DexcludedGroups=integration
python3 .github/scripts/jacoco-summary.py

# 前端：类型检查 + Lint + 轻量纯单元测试
cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test
```
