# 导入/导出框架设计（任务化 + 动态模板 + 解耦 save）

> 状态：阶段 A（P1–P5）已实现于 waves-task（`sheet/` 包 + `TemplateController`）；P6 导出与
> 外部化配置（#48）未实现。本文档承接 `docs/task-module-design.md`——任务中心、三阶段导入
> （parse → validate → execute）、失败报告、TaskStorage 等基础设施已落地；本文档在其上
> 规划"配置驱动的通用导入/导出框架"，目标是从"每个业务手写 Importer"演进为"声明一个
> bean + 一份映射配置即完成接入"。

## 1. 背景与问题

当前 `waves-task` 已有 `Importer` / `Exporter` 端口与 `goods.sku` 试点，但每接一个新业务都要：

1. **手写 parse**：逐列读单元格、手写表头校验（`GoodsSkuImporter` 里 4 个常量 + `REQUIRED_HEADERS`）；
2. **手写 execute**：硬编码调用某个 save 接口（`goodsFeignClient.createSingleSku`），导入逻辑和保存逻辑强耦合；
3. **模板靠人肉维护**：xlsx 模板是静态文件，bean 字段变了模板不会变，用户拿旧模板导入必然出错；
4. **导出同理**：每个导出手写 `query + render`。

后续商品、库存、采购、订单、结算都会有大量导入/导出需求，逐个手写不可持续。本框架要解决四件事：

| # | 需求 | 对应设计 |
|---|------|---------|
| 1 | 导入接口与 save 接口解耦，通过配置对接而非硬编码 | §3 绑定配置（Binding） |
| 2 | 导入/导出模板由 bean 动态产生；导入时校验表头与 bean 定义一致（注解实现） | §2 列注解与模板描述符 |
| 3 | 模板下载即默认模板（示例值放批注）；页面可直接弹出表格导入，下拉可通过 `/path/{keyword}` 搜索 | §4 模板下发 / §5 页面表格导入 |
| 4 | 导入失败在结果文件中新增"失败原因"列 | §6 失败回写 |
| 5 | 导出也有多模板，默认来自 bean，与 list 接口集成 | §7 导出 |

## 2. 列注解与模板描述符（动态模板的源头）

### 2.1 注解定义

一个 bean（Kotlin data class）用注解声明自己如何出现在表格里，导入导出共用：

```kotlin
/** 类级：声明该 bean 是一个可导入/可导出的表格模型。 */
@Target(AnnotationTarget.CLASS)
annotation class SheetModel(
    val type: String,          // 全局唯一，如 "goods.sku"，任务创建时引用
    val name: String,          // 人可读名，如 "SKU 导入模板"
)

/** 字段级：一列。 */
@Target(AnnotationTarget.PROPERTY)
annotation class SheetField(
    val order: Int,                     // 列顺序（模板与校验都按它排）
    val header: String,                 // 表头名（默认取属性名）
    val required: Boolean = true,       // 导入必填
    val example: String = "",           // 示例值，模板下载时写入第二行示例行
    val dataType: SheetDataType = SheetDataType.TEXT,   // TEXT / NUMBER / DATE / DICT
    /** 字典/数据源：给页面下拉与模板数据校验用。DICT 类型必填。 */
    val dataSource: String = "",        // 数据源 path，如 "/api/spu"
    /** 该字段对应 save 接口请求体里的 JSON path，默认取属性名（点路径，如 "spu.code"）。 */
    val target: String = "",
    /** 只出现在导入模板（如导入选项）；或只导出。默认双向。 */
    val direction: Direction = Direction.BOTH,
)
```

`dataSource` 指向一个**搜索型 list 接口 path**（约定 `GET {path}?keyword={kw}` 返回
`ResponseDto<PageResponse<{code, name}>>`，取 `items[].code/name`）。enum 类字段无需
`dataSource`：框架直接用 `enumValues<T>()` 生成字典。

示例：

```kotlin
@SheetModel(type = "goods.sku", name = "SKU 导入")
data class SkuSheetRow(
    @SheetField(order = 1, header = "SKU编码", example = "SKU-RED-XL")
    val skuCode: String,

    @SheetField(order = 2, header = "名称", example = "红色加厚 XL")
    val name: String,

    @SheetField(order = 3, header = "所属SPU", dataType = SheetDataType.DICT, dataSource = "/api/spu")
    val spuCode: String,          // target 默认 = "spuCode"

    @SheetField(order = 4, header = "价格", dataType = SheetDataType.NUMBER, example = "199.00")
    val price: BigDecimal,
)
```

### 2.2 模板描述符（TemplateDescriptor）

注解由 `SheetModelRegistry`（启动时扫描所有 `@SheetModel` bean 定义）反射读取，编译成不可变的描述符：

```kotlin
data class TemplateDescriptor(
    val type: String,
    val name: String,
    val columns: List<ColumnDef>,     // 已按 order 排序
)

data class ColumnDef(
    val order: Int,
    val property: String,          // bean 属性名
    val header: String,
    val required: Boolean,
    val dataType: SheetDataType,
    val example: String,
    val dataSource: String?,       // null = 无下拉
    val enumValues: List<Pair<String, String>>?,  // (code, 中文名)，enum 字段直接可得
    val target: String,            // 映射到 save 请求体的 JSON path
)
```

即用户提案中的 `[{顺序位置, 表头名称, 数据源path, 示例值}, ...]`。**bean 变 → 描述符变 → 模板变**，
单一事实来源。

### 2.3 表头一致性校验（导入时）

通用 parse 阶段做的事（fatal，进入整任务 FAILED）：

- 上传文件表头集合与 `columns` 的 `header` 集合比对：缺列 → fatal；多列 → fatal（提示"疑似旧模板"）；
- **顺序校验不 fatal**：按 `header → property` 列名读取（§8.1 已定决策），顺序不一致仅警告；
- 表头通过后，逐行按 `header → property` 读值，`dataType` 决定转换器（`TEXT/NUMBER/DATE/DICT`），
  转换失败记 non-fatal Violation。

## 3. 导入与 save 接口解耦（绑定配置 Binding）

### 3.1 思路

导入框架不感知任何具体 save 接口。每个导入类型只声明一份**绑定配置**：行 bean → 目标
save 接口 + 字段映射。执行阶段由通用的 `GenericRestImporter` 按 binding 反射组包、统一
HTTP 调用，替代今天手写的 `GoodsSkuImporter.execute`。

```kotlin
/** 一个导入类型的完整绑定。 */
data class ImportBinding(
    val type: String,                 // 对应 @SheetModel.type
    /** save 接口定义：方法 + path（网关路径，如 POST /api/sku）。 */
    val endpoint: Endpoint,
    /** 多行策略：逐行调用 save，还是批量 save。默认逐行。 */
    val mode: SaveMode = SaveMode.ROW_BY_ROW,
)

data class Endpoint(
    val method: String,       // POST / PUT
    val path: String,         // "/api/sku"
)
```

字段级映射**不需要单独配**：`@SheetField.target` 已声明 bean 属性在 save 请求体中的
JSON path。组包规则：

- `target` 缺省 = 属性名；
- 点路径展开嵌套对象（`"spu.code"` → `{"spu":{"code":...}}`）；
- 页面/中间件如需改映射，不需要改代码（见 §3.3 的外部化演进）。

### 3.2 通用导入器

`GenericRestImporter` 实现现有 `Importer<T>` 端口（**三阶段编排、任务状态机、失败报告
全部复用，不动**）：

- `parse`：`SheetModelRegistry.descriptor(type)` 驱动的通用表头校验 + 逐行读值（§2.3）；
- `validate`：框架内置通用校验（必填、类型转换、enum/DICT 值合法性、文件内业务键重复）；
  复杂跨行/跨服务校验通过可选的 `ValidateHook` 扩展点注入（每类型零或一个 bean）；
- `execute`：按 `ImportBinding.endpoint` 组装请求体（`target` 映射），经统一 HTTP 调用器
  （`RestClient`，经网关；带重试与超时）调用 save 接口；`ResponseDto.code == 200` →
  `Success(业务键)`，否则/抛异常 → `Failure(message)`。

```kotlin
@Component
class GenericRestImporter(
    private val registry: SheetModelRegistry,
    private val bindings: ImportBindingRegistry,
    private val saveInvoker: RestSaveInvoker,
) : Importer<GenericSheetRow> { ... }
```

业务侧接入一个新导入 = ① 写一个 `@SheetModel` bean；② 注册一条 `ImportBinding`
（代码里一个 bean 或一条 YAML/DB 配置）。不再写 parse/validate/execute。

### 3.3 映射配置的归属与演进

用户提案"集成交给页面或系统集成的中间件，读取配置即可对应上"。分两期：

- **Phase A（代码内配置）**：binding 与 `@SheetModel` 都在代码里，随服务演进、有编译期保障；
- **Phase B（外部化配置）**：`ImportBinding` 落库（`task_import_binding` 表：type、endpoint、
  字段映射 JSON 覆盖项），提供管理页面编辑。`target` 映射可被外部配置覆盖（覆盖项优先于注解默认值），
  实现"改配置不改代码"的重对接。框架读取顺序：DB 覆盖 > 注解默认。

> save 接口契约约定：参与导入的 save 接口必须返回统一 `ResponseDto<T>` 且**幂等或可重试**
  （建议以业务编码为幂等键）。这与本仓库既有规范一致。

## 4. 模板下发 API

| 方法 | 路径 | 说明 |
|------|------|------|
| GET | `/api/task/template` | 列出全部可用模板（type、name、列数、支持方向） |
| GET | `/api/task/template/{type}` | 返回 `TemplateDescriptor` JSON——页面表格导入直接消费（§5） |
| GET | `/api/task/template/{type}/file` | 下载 xlsx 模板 |

xlsx 模板生成规则（`TemplateXlsxWriter`，SXSSF 流式）：

- 第 1 行表头（按 `order`），加粗 + 冻结首行；
- `example` 写到**第二行示例行**（按 §8.2 决策：不用批注，示例值直接放表头下一行；
  导出模板同样第二行为示例行）；
- DICT/enum 列写 Excel 数据校验（data validation）下拉：enum 直接列全部值；`dataSource`
  列不预拉全量（可能很大），仅写提示性批注"此列支持下拉搜索，建议使用页面导入"；
- 第 3 行起留空（第 2 行为示例行，parse 时跳过）。

## 5. 页面表格导入（方式2）

用户不下载模板、不线下填文件，直接在页面弹出的表格里录入：

```
前端                                   waves-task
 │ GET /api/task/template/{type}        │   ← 描述符驱动渲染表格列
 │                                      │
 │ 用户录入；DICT 列输入关键字           │
 │ GET /api/task/datasource?path=/api/spu&keyword=红
 │                                      │   ← 数据源搜索代理（透传 + 归一化为 {code,name}[]）
 │                                      │
 │ 提交行数据（JSON，非文件）            │
 │ POST /api/task/import-rows           │
 │   { type, rows: [{...}, ...] }       │   ← 跳过 xlsx parse，直接进 validate → execute
 │                                      │
 │ 轮询 GET /api/task/{taskCode}        │
 │ GET /api/task/{taskCode}/result      │   ← 结果 xlsx（含失败原因列，可再导入前先下载）
```

设计要点：

- **同一任务管线**：`import-rows` 与文件导入只差"行数据来源"，后续 validate / execute /
  状态机 / 结果文件完全复用。前端表格校验（必填、类型、下拉）只是体验层，服务端仍全量校验；
- **数据源搜索代理**：新增 `GET /api/task/datasource?path=...&keyword=...`。由 waves-task
  服务端代理调用目标 list 接口而非前端直连，好处：① 统一鉴权出口（网关无鉴权期间可控）；
  ② 响应归一化（任意 list 接口 → `[{code, name}]`）；③ `path` 白名单来自已注册描述符的
  `dataSource`，防止 SSRF 式滥用；
- 前端表格组件选型（Univer / Luckysheet / 自研 Grid）不在本方案范围，接口契约以描述符为准。

## 6. 失败结果：新增"失败原因"列

现状失败报告是独立的 5 列明细（rowIndex/field/stage/raw/reason）。改为**结果文件 = 原始
表 + 追加列**，更贴近用户"在原表上看到哪行为什么失败"的直觉：

- 结构：原模板全部列（按 `order`）+ 追加 `失败原因` 列（末列，红字）；
- 失败行：原值回写 + `失败原因` = `[{field}: {reason}；{stage}]`（一行多错合并）；
- 成功行：原值回写 + `失败原因` 为空；
- 批级 fatal（如表头不符）：文件只写一行说明（沿用 errorMessage，任务 FAILED）；
- 现有 `FailureReportWriter` 保留为调试明细（可后续移除），用户可见产物统一为"原表+原因列"。

## 7. 导出

### 7.1 绑定

```kotlin
data class ExportBinding(
    val type: String,              // 对应 @SheetModel.type（direction 含 EXPORT）
    val listEndpoint: Endpoint,    // 复用既有 list 接口，如 GET /api/sku?keyword=&page=
    val paramMapping: Map<String, String>,  // 导出请求参数 → list 接口查询参数（可空）
    val defaultFilters: Map<String, String> = mapOf(),  // 服务端固定附加过滤
)
```

- 导出**不新做查询接口**，一律集成既有 list 接口：`ExportExecutor` 按 `listEndpoint` 分页拉取
  （循环 page 直到取满 totalRows），响应 items 的 JSON 字段按 `ColumnDef.header/target` 反向
  映射成单元格（`target` 在导出方向即"响应体字段路径"）；
- 查询参数由前端导出弹框按 list 接口原样传入，存 `paramsJson`，任务化异步执行；
- 大结果集流式写（SXSSF + 分页游标，每页 flush）；DICT/enum 列导出时把 code 反解成中文名。

### 7.2 模板

导出模板 = 同一个 `TemplateDescriptor`（direction 过滤）。"多模板"= 同一 type 允许注册
列子集（`ExportBinding.columnSubset: List<String>?`，null = 全列），首期只做默认全列模板。

## 8. 已定决策（2026-11-18 评审确认）

1. **表头顺序不一致**：按列名读取 + 顺序不一致仅警告（用户手动调整列顺序很常见），
   缺列/多列必须 fatal。
2. **示例值**：模板（含导出模板）第二行放示例值（示例行），不用批注。
3. **页面表格组件选型**（Univer vs Luckysheet vs 自研）：前端单独评审，接口契约以描述符为准。
4. **批量 save 模式**（`SaveMode.BATCH`）：首期只做逐行，批量待具体 save 接口出现批量契约后再加。
5. **映射外部化（Phase B）**：不在本方案范围内实施，单独立 Issue 跟踪，Phase A 试用后再安排
   （表结构与管理页设计届时定）。

## 9. 实施阶段

| 阶段 | 内容 | 验收 |
|------|------|------|
| P1 注解 + 描述符 | `@SheetModel`/`@SheetField`、`SheetModelRegistry`、`TemplateDescriptor` | goods.sku bean 声明化，描述符单测 |
| P2 通用导入 | `GenericRestImporter`（descriptor 驱动 parse/validate + `RestSaveInvoker`）、`ImportBinding`（代码内） | goods.sku 导入不再手写 Importer；现有 ImportExecutorTest 场景全绿 |
| P3 模板 API | `GET /template`、`/template/{type}`、`/template/{type}/file`（第二行示例值 + 下拉） | curl 下载模板、改 bean 后模板随之变化 |
| P4 失败原因列 | 结果文件改为原表+失败原因列 | 混合成败文件导入，核对回写 |
| P5 页面导入 | `POST /import-rows`、`GET /datasource` 搜索代理 | 页面表格录入 → 任务 → 结果，全链路 |
| P6 导出 | `ExportBinding` + 分页拉取 + 流式写 | goods.sku 按 list 接口导出 xlsx |
| ~~P7 外部化配置~~ | 移出本方案，单独立 Issue 跟踪（Phase A 试用后再安排） | — |

P1–P4 为核心闭环（文件导入全流程声明化），P5–P6 补页面导入与导出；映射外部化（原 P7）
按 §8.5 决策移至独立 Issue。

## 10. 与现有实现的关系

- `Importer`/`Exporter` 端口、`HandlerRegistry`、三阶段 `ImportExecutor`、任务状态机、
  `TaskStorage`、`/api/task/*` REST —— **全部保留**；本方案是把"业务 handler 手写"替换为
  "descriptor + binding 驱动的通用 handler"；
- `GoodsSkuImporter` 在 P2 完成后由声明式 bean + binding 替换并删除，作为方案的首个回归用例；
- `FailureReportWriter` 降级为内部调试明细（§6）；
- 网关无需新增路由（全部在 `/api/task/**` 下）；
- 错误码：沿用 7xxx 任务域分段，新增"模板不存在 / 表头不一致 / binding 未注册"等错误码。
