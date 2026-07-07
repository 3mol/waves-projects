# 任务模块设计（waves-task）

## 背景与目标

业务系统中越来越多的场景需要异步、批量、可追溯的任务执行能力：

- 商品中心：批量上传 SKU（xlsx）
- 库存中心：批量调整、按仓库导出快照
- 采购：导入供应商、导出采购分析
- 订单：批量取消、按平台导出
- 结算：定时的批量结算（后台任务）

如果每个业务模块各自实现"上传文件 → 解析 → 入库 → 反馈进度"这一套，会产生大量重复代码，且用户要在多个入口查任务进度。本模块提供统一的任务服务，业务方只需实现 handler 接口。

### 设计目标

- **统一入口**：导入 / 导出 / 后台任务在同一个服务里查、管、下载产物，用户和运维一处看全。
- **handler 可插拔**：业务模块实现 `Importer` / `Exporter` / `BackgroundJob` 接口注册成 bean，任务服务通过 type 路由，零侵入接入新业务。
- **失败可追溯**：导入的每一行失败都带 `field + stage + reason`，业务方下载报告后可直接排查。
- **校验/执行解耦**：导入分 `parse → validate → execute` 三阶段，"数据问题"（校验失败）和"业务失败"（执行抛错）分开记录。
- **文件标准格式**：导入/导出统一 `.xlsx`（Apache POI），存储位置由 profile 切换（本地 / S3 兼容）。

### 非目标

- 不支持 CSV / Excel 旧版 `.xls`（业务方统一用 xlsx，避免双轨维护）。
- 不实现任务编排（DAG / 子任务依赖）——后续若有需求再单独引入。
- 不实现用户级权限隔离——任务归属由调用方业务模块决定。

---

## 整体架构

```
   ┌──────────────────────────────────────────────────────────────┐
   │                      waves-task (port 8091)                  │
   │                                                              │
   │  ┌──────────────┐   ┌──────────────┐   ┌──────────────────┐  │
   │  │ TaskController│──►│  TaskService │──►│ ImportExecutor   │  │
   │  └──────────────┘   │  (lifecycle) │   │ ExportExecutor   │  │
   │                      └──────────────┘   │ BackgroundExec.  │  │
   │                              │          └──────────────────┘  │
   │                              ▼                   │            │
   │                      ┌──────────────┐            ▼            │
   │                      │TaskRepository│   ┌──────────────────┐  │
   │                      └──────────────┘   │ HandlerRegistry  │  │
   │                              │          │ (按 type 路由)    │  │
   │                              ▼          └──────────────────┘  │
   │  ┌────────────────┐  ┌──────────────┐            │            │
   │  │TaskStorage     │◄─│ XlsxReader / │            │ Feign      │
   │  │(local / s3)    │  │ XlsxWriter   │            ▼            │
   │  └────────────────┘  └──────────────┘   ┌──────────────────┐  │
   │                                          │ 业务模块 handler   │  │
   └──────────────────────────────────────────│ goods/inventory/  │──┐
                                              │ order/...         │  │
                                              └──────────────────┘  │
                                                                     ▼
                                                          (in its own service)
```

- **任务服务**：负责任务 CRUD、状态机、文件存储、handler 路由、异步执行。
- **业务模块**：实现 handler 接口（bean 注册在自身服务里），任务服务通过 Feign 调用。
- **存储**：xlsx 文件按 profile 走 local FS 或 S3；任务元数据走 `TaskRepository`（in-memory 或未来的 DB）。

---

## 任务类型与状态机

### 三类任务

| 类型 | 触发方 | 输入 | 输出 | 状态可达 |
|------|--------|------|------|---------|
| **导入任务 (IMPORT)** | 用户上传 xlsx | xlsx 文件 | 成功率统计 + 失败明细 xlsx | PENDING / RUNNING / SUCCESS / FAILED / **PARTIAL_SUCCESS** |
| **导出任务 (EXPORT)** | 用户点导出 | 查询参数 | xlsx 文件（下载链接） | PENDING / RUNNING / SUCCESS / FAILED |
| **后台任务 (BACKGROUND)** | 系统调度 / 事件触发 | JSON 参数 | JSON 结果（或无） | PENDING / RUNNING / SUCCESS / FAILED |

### 状态枚举

```kotlin
enum class TaskStatus {
    PENDING,             // 已建任务，等执行器拾取
    RUNNING,             // 执行器持有，processedRows 持续更新
    SUCCESS,             // 全部成功
    FAILED,              // 整任务失败（fatal 校验错、执行异常、所有行失败）
    PARTIAL_SUCCESS,     // 仅 IMPORT 可达：至少一行成功 + 至少一行失败
    CANCELLED,           // 用户取消（仅 PENDING / RUNNING 可取消）
}
```

### 状态转移

```
                                    ┌─ SUCCESS
                                    │
              ┌─── 全部成功 ────────┤
              │                     │
              │                     ├─ PARTIAL_SUCCESS  (仅 IMPORT)
              │                     │
PENDING ──► RUNNING ─── 部分失败 ───┤
              │                     │
              │                     └─ FAILED
              │
              └─── fatal/异常 ──────► FAILED

PENDING / RUNNING ── cancel ──► CANCELLED
```

- `PENDING → RUNNING`：执行器拾取时切换。
- `RUNNING → SUCCESS`：导入所有行成功；导出/后台执行完成。
- `RUNNING → PARTIAL_SUCCESS`：仅 IMPORT，存在失败行但至少一行成功。
- `RUNNING → FAILED`：fatal 校验违规；或执行异常；或所有行失败。
- 任何状态不可回退；CANCELLED 是终态。

---

## 核心抽象

### 三阶段导入

导入采用 `parse → validate → execute` 三阶段设计。校验独立于执行的核心理由：

- **关注点分离**：校验回答"数据能不能进"，执行回答"放进库时有没有冲突"。
- **失败语义清晰**：校验失败 → 改 xlsx；执行失败 → 看服务日志/重试。
- **报告更可读**：报告里 `stage` 列明确区分两种失败，业务方一眼看出该改哪。

```kotlin
interface Importer<T> {
    /** 业务类型，如 "goods.sku"。HandlerRegistry 按 type 路由。 */
    val type: String

    /**
     * 1. 解析：xlsx → 行模型列表。
     * - 文件损坏 / 空文件 / POI 解析异常应在此抛出 → 整任务 FAILED。
     * - 表头一致性建议在此隐式校验（用 expectedHeader 比对，不一致抛 IllegalArgumentException）。
     */
    fun parse(stream: InputStream): List<T>

    /**
     * 2. 校验：在 execute 之前整体校验，返回违规列表（空 = 全部通过）。
     * 适用：文件内重复行、与已有数据冲突、字段格式、跨行一致性等。
     * 失败语义见 [Violation.fatal]：
     *   - fatal=true：批级问题，整任务直接 FAILED
     *   - fatal=false：行级问题，对应行跳过 execute 但其它行继续
     */
    fun validate(rows: List<T>): List<Violation>

    /** 3. 执行：仅对校验通过的行调用，做实际服务调用。 */
    fun execute(item: T): ImportRowResult
}

interface Exporter {
    val type: String                                       // 如 "inventory.snapshot"
    fun query(params: Map<String, String>): List<Any>      // 查数据
    fun render(rows: List<Any>, out: OutputStream)         // 渲染成 xlsx
}

interface BackgroundJob {
    val type: String                                       // 如 "settlement.batch"
    fun run(params: Map<String, String>): JobResult
}
```

### Violation

```kotlin
data class Violation(
    val rowIndex: Int,            // -1 表示批级问题（无法定位到某行，如表头错）
    val field: String?,           // 出错字段名，可空（"-" 表示非字段级）
    val reason: String,           // 人可读的原因
    val fatal: Boolean,           // true=整任务 FAILED；false=仅该行跳过 execute
)
```

`fatal` 的判断原则：

| 场景 | fatal | 理由 |
|------|-------|------|
| 表头列缺失/多余 | ✓ | 解析都无法进行 |
| 文件结构损坏 | ✓ | 同上 |
| 文件内某字段全部非法（如 100 行 price 都为负） | ✓ | 极可能用错模板 |
| 文件内重复行 | ✗ | 仅保留首条，其余标记 invalid |
| 与已有数据冲突（DB 重复） | ✗ | 单行业务问题 |
| 单行字段格式错（如 price 不是数字） | ✗ | 单行问题 |
| 必填字段为空 | ✗ | 单行问题 |

`fatal=true` 的判断可由 handler 自行定义。建议把"明显是文件级别错误"判 fatal，"可能是单次输入手误"判 non-fatal。

### ImportRowResult

```kotlin
sealed class ImportRowResult {
    data class Success(val id: String) : ImportRowResult()        // id 为业务键，便于审计
    data class Failure(val reason: String) : ImportRowResult()
}
```

`execute` 不再关心 `rowIndex` / `raw` —— 这两个由 executor 框架自动写入报告，handler 只回报"这次执行成功/失败 + 业务 id 或原因"。

---

## 导入执行流程

`ImportExecutor.run(taskCode)` 内部编排：

```
┌──────────────────────────────────────────────────────────────────────┐
│ 1. 任务状态 PENDING → RUNNING，记录 startedAt                         │
└──────────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌──────────────────────────────────────────────────────────────────────┐
│ 2. 从 TaskStorage 下载 inputFileUrl 到 InputStream                    │
│      失败 → 整任务 FAILED（写 errorMessage "文件不存在/不可读"）        │
└──────────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌──────────────────────────────────────────────────────────────────────┐
│ 3. importer.parse(stream) → rows: List<T>                            │
│      抛异常 → 整任务 FAILED（写 errorMessage + 异常摘要）              │
│      rows.isEmpty() → SUCCESS（processedRows=0）                      │
└──────────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌──────────────────────────────────────────────────────────────────────┐
│ 4. importer.validate(rows) → violations                               │
│      any(violation.fatal) → 整任务 FAILED                              │
│          violations 全部写入失败报告                                    │
│      else:                                                              │
│          invalidRowIndices = violations.filter(!fatal).map(rowIndex)   │
│          pendingRows = rows.indices - invalidRowIndices                │
└──────────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌──────────────────────────────────────────────────────────────────────┐
│ 5. for rowIndex in pendingRows:                                       │
│        result = runCatching { importer.execute(rows[rowIndex]) }       │
│            .onFailure { Failure(it.message ?: it::class.simpleName) } │
│                                                                          │
│        processedRows++                                                  │
│        result match:                                                    │
│          Success → continue                                            │
│          Failure(reason) → 写入失败报告(rowIndex, raw, stage=EXECUTE) │
│                                                                          │
│    每行后异步更新 Task.processedRows，前端可见进度                       │
└──────────────────────────────────────────────────────────────────────┘
                              │
                              ▼
┌──────────────────────────────────────────────────────────────────────┐
│ 6. 汇总：                                                                │
│      totalRows    = rows.size                                          │
│      failedRows   = (非致命 violations) + (execute Failure 次数)        │
│      status       = when {                                              │
│                       failedRows == 0                       → SUCCESS  │
│                       failedRows == totalRows              → FAILED    │
│                       else                                  → PARTIAL_SUCCESS │
│                     }                                                   │
│    生成失败报告 xlsx（若有失败行） → 上传 TaskStorage                    │
│    任务状态切换 + 记录 finishedAt                                       │
└──────────────────────────────────────────────────────────────────────┘
```

### 关键约束

- **`execute` 内部不应再做校验阶段已覆盖的检查**：通过校验的数据默认可直接落库；运行时错误（DB 约束、唯一性冲突、网络）才是 `execute` 的失败语义。
- **每行 `execute` 独立**：单行失败不阻塞后续行；失败原因进报告而非回滚整批。
- **进度可见**：每行结束后刷新 `processedRows`，前端轮询 `/api/task/{taskCode}` 可看进度条。
- **取消信号**：每行循环开始前检查 `task.status == CANCELLED`，是则停止后续处理（已处理行不变）。

---

## 任务实体

```kotlin
class Task : BaseEntity() {
    var taskCode: String              // 业务编码，幂等键
    var type: String                  // handler type，路由到具体业务实现
    var category: TaskCategory        // IMPORT / EXPORT / BACKGROUND
    var status: TaskStatus            // PENDING / RUNNING / ... / CANCELLED
    var inputFileUrl: String?         // 上传的 xlsx（IMPORT）
    var outputFileUrl: String?        // 产物 xlsx（EXPORT）或失败报告（IMPORT 失败时）
    var paramsJson: String            // 业务参数（EXPORT/BACKGROUND 用）
    var totalRows: Int                // 总行数（IMPORT/EXPORT），BACKGROUND = 0
    var processedRows: Int            // 已处理行数（IMPORT 每行 +1）
    var failedRows: Int               // 失败行数
    var startedAt: LocalDateTime?
    var finishedAt: LocalDateTime?
    var errorMessage: String?         // FAILED 时记录异常摘要
    var cancelledBy: String?          // CANCELLED 时记录取消人
}
```

### 字段语义对照

| 字段 | IMPORT | EXPORT | BACKGROUND |
|------|--------|--------|------------|
| `inputFileUrl` | 用户上传的 xlsx | - | - |
| `outputFileUrl` | 失败报告（PARTIAL_SUCCESS / FAILED-with-violations） | 产物 xlsx | - |
| `paramsJson` | （可选）导入选项 | 查询参数 | 任务参数 |
| `totalRows` | parse 后填 | query 后填 | 0 |
| `processedRows` | execute 进度 | render 进度 | - |
| `failedRows` | 非致命 violation + execute 失败 | - | - |

---

## API 设计

| 方法 | 路径 | 说明 |
|------|------|------|
| POST | `/api/task/import` | 上传 xlsx 创建导入任务（multipart/form-data），body 含 `type` 必填 + 可选 `paramsJson` |
| POST | `/api/task/export` | 创建导出任务，body 含 `type` + `paramsJson`（查询参数） |
| POST | `/api/task/background` | 创建后台任务，body 含 `type` + `paramsJson` |
| GET | `/api/task/{taskCode}` | 查任务详情（状态、进度、文件 URL） |
| GET | `/api/task` | 按类型/状态列表查询：`?category=&status=&page=&size=` |
| GET | `/api/task/{taskCode}/result` | 下载产物 xlsx（EXPORT SUCCESS）或失败报告（IMPORT PARTIAL_SUCCESS/FAILED） |
| POST | `/api/task/{taskCode}/cancel` | 取消（仅 PENDING / RUNNING 可取消） |
| DELETE | `/api/task/{taskCode}` | 删除（仅终态可删，连带清理存储里的文件） |

### 请求/响应示例

**创建导入**：

```http
POST /api/task/import
Content-Type: multipart/form-data; boundary=...

------boundary
Content-Disposition: form-data; name="type"

goods.sku
------boundary
Content-Disposition: form-data; name="file"; filename="skus.xlsx"
Content-Type: application/vnd.openxmlformats-officedocument.spreadsheetml.sheet

<xlsx bytes>
------boundary--
```

```json
{
  "code": 200,
  "message": "success",
  "data": {
    "taskCode": "TASK-20260706-0001",
    "status": "PENDING",
    "inputFileUrl": "file:///data/task-files/TASK-20260706-0001-input.xlsx"
  }
}
```

**轮询进度**：

```http
GET /api/task/TASK-20260706-0001
```

```json
{
  "code": 200,
  "data": {
    "taskCode": "TASK-20260706-0001",
    "category": "IMPORT",
    "status": "RUNNING",
    "totalRows": 1000,
    "processedRows": 623,
    "failedRows": 12,
    "startedAt": "2026-07-06T10:30:00"
  }
}
```

---

## 失败报告

只要存在违规或执行失败就生成报告 xlsx，独立于产物。结构：

| rowIndex | field | stage | raw | reason |
|----------|--------|-------|-----|--------|
| -1 | header | VALIDATE | - | 缺少必填列：skuCode |
| 5 | skuCode | VALIDATE | {"skuCode":"SKU-X","name":"","price":100} | 文件内重复：SKU-X 已出现在第 3 行 |
| 12 | price | VALIDATE | {"skuCode":"SKU-Y","name":"Foo","price":-5} | price 必须大于 0 |
| 18 | - | EXECUTE | {"skuCode":"SKU-Z","name":"Bar","price":50} | DB 唯一性冲突：SKU-Z 已存在 |

字段说明：

- `rowIndex`：原 xlsx 的行号（数据起始行=2，表头=1）；批级问题=-1。
- `field`：出错字段名，批级问题为 `-`。
- `stage`：`VALIDATE`（校验阶段）或 `EXECUTE`（执行阶段）。
- `raw`：原始行数据的 JSON 序列化（便于复制粘贴重试）；批级问题为 `-`。
- `reason`：人可读的错误描述。

### 何时生成报告

| 任务最终状态 | 是否生成报告 |
|--------------|--------------|
| SUCCESS | 不生成 |
| PARTIAL_SUCCESS | 生成（仅失败行） |
| FAILED（有 violations） | 生成（含 fatal + non-fatal violations） |
| FAILED（执行异常，无 violations） | 不生成 |
| CANCELLED | 不生成 |

---

## 文件存储抽象

```kotlin
interface TaskStorage {
    fun upload(inputStream: InputStream, key: String): String   // 返回可访问 URL
    fun download(key: String): InputStream
    fun delete(key: String)
    fun generateKey(taskCode: String, suffix: String): String   // 如 "TASK-xxx-input.xlsx"
}
```

通过 profile 切换：

### `local`（默认，开发期）

- 实现：`LocalTaskStorage`，写到 `./data/task-files/`
- URL：`file:///absolute/path/to/file.xlsx`
- 启动时自动创建目录

### `s3`（生产期）

- 实现：`S3TaskStorage`，上传到 S3 兼容对象存储（MinIO / OSS / AWS S3）
- URL：上传后生成预签名 URL（默认有效期 1 小时），通过 `presignedUrl` 字段返回
- 长期归档：上传后保留对象 key，每次访问按需重新签发预签名 URL

```properties
# local profile
waves.task.storage.profile=local
waves.task.storage.local.dir=./data/task-files

# s3 profile
waves.task.storage.profile=s3
waves.task.storage.s3.endpoint=http://minio:9000
waves.task.storage.s3.bucket=waves-task
waves.task.storage.s3.access-key=...
waves.task.storage.s3.secret-key=...
waves.task.storage.s3.presigned-url-ttl=3600
```

---

## handler 注册与路由

```kotlin
@Component
class HandlerRegistry(
    private val importers: List<Importer<*>>,
    private val exporters: List<Exporter>,
    private val jobs: List<BackgroundJob>,
) {
    private val importerByType = importers.associateBy { it.type }
    private val exporterByType = exporters.associateBy { it.type }
    private val jobByType = jobs.associateBy { it.type }

    fun importer(type: String) = importerByType[type]
        ?: error("Importer not registered: $type")
    fun exporter(type: String) = exporterByType[type]
        ?: error("Exporter not registered: $type")
    fun job(type: String) = jobByType[type]
        ?: error("BackgroundJob not registered: $type")
}
```

业务模块在自身服务实现接口并通过 `@FeignClient` 暴露给 waves-task 调用。例如 goods 服务实现 `SkuImporter`，对应 `POST /internal/importer/goods.sku/{method}`（method = parse/validate/execute）。

> **简化方案（首期）**：把 handler 直接作为 bean 注册在 waves-task 内部，避免 Feign 调用——以耦合换取简单。后续若业务模块各自隔离部署，再切 Feign。

---

## 异步执行模型

```kotlin
@Configuration
@EnableAsync
class TaskAsyncConfig {
    @Bean("taskExecutor")
    fun taskExecutor(): ThreadPoolTaskExecutor = ThreadPoolTaskExecutor().apply {
        corePoolSize = 4
        maxPoolSize = 8
        queueCapacity = 32
        threadNamePrefix = "task-exec-"
        setRejectedExecutionHandler(ThreadPoolExecutor.CallerRunsPolicy())
    }
}
```

- 任务创建后立即 `taskExecutor.submit { executor.run(taskCode) }`。
- 限制 maxPoolSize=8 防止单实例并发跑太多 xlsx 解析（POI 内存大）。
- 任务量大时切换到 Kafka 由后台 worker 消费（保留 executor 接口，只换触发源）。

---

## 文件结构

```
waves-task/
├── pom.xml
└── src/main/
    ├── kotlin/cc/miaooo/waves/task/
    │   ├── WavesTaskApplication.kt
    │   ├── entity/Task.kt
    │   ├── enum/
    │   │   ├── TaskCategory.kt
    │   │   └── TaskStatus.kt
    │   ├── dto/
    │   │   ├── TaskDto.kt                       # 响应
    │   │   ├── CreateImportTaskRequest.kt       # 请求
    │   │   ├── CreateExportTaskRequest.kt
    │   │   └── CreateBackgroundTaskRequest.kt
    │   ├── repository/
    │   │   ├── TaskRepository.kt
    │   │   └── InMemoryTaskRepository.kt        # @Profile("in-memory")
    │   ├── handler/
    │   │   ├── Importer.kt                      # 端口
    │   │   ├── Exporter.kt
    │   │   ├── BackgroundJob.kt
    │   │   ├── Violation.kt
    │   │   ├── ImportRowResult.kt
    │   │   └── HandlerRegistry.kt              # 按 type 路由
    │   ├── storage/
    │   │   ├── TaskStorage.kt                   # 端口
    │   │   ├── LocalTaskStorage.kt              # @Profile("!s3")
    │   │   └── S3TaskStorage.kt                 # @Profile("s3")
    │   ├── excel/
    │   │   ├── XlsxReader.kt                    # POI streaming read
    │   │   ├── XlsxWriter.kt                    # POI SXSSF streaming write
    │   │   └── FailureReportWriter.kt           # 失败报告专用 writer
    │   ├── service/
    │   │   ├── TaskService.kt                   # 生命周期 + 状态机
    │   │   ├── ImportExecutor.kt                # 三阶段编排
    │   │   ├── ExportExecutor.kt
    │   │   └── BackgroundExecutor.kt
    │   ├── consumer/
    │   │   └── EventTriggeredJobConsumer.kt     # 可选：监听领域事件触发后台任务
    │   └── controller/
    │       └── TaskController.kt
    └── resources/
        └── application.properties
```

### application.properties（核心）

```properties
server.port=8091
spring.application.name=waves-task
spring.profiles.active=in-memory

# 异步线程池
waves.task.executor.core=4
waves.task.executor.max=8
waves.task.executor.queue=32

# 文件存储
waves.task.storage.profile=local
waves.task.storage.local.dir=./data/task-files

# Kafka（可选，事件触发后台任务用）
spring.kafka.bootstrap-servers=localhost:9092
spring.kafka.consumer.group-id=waves-task
waves.eventing.consumer.enabled=true
```

---

## 关键设计决策

| 决策 | 选择 | 理由 |
|------|------|------|
| 集中服务 vs 库 + 各服务自治 | 集中服务（waves-task） | 用户一处看所有任务；handler 通过 Feign 回调业务模块 |
| 文件格式 | `.xlsx`（OOXML） | 业务方常用；POI 生态成熟；CSV 不支持类型/公式 |
| 失败行存储 | 独立 xlsx 报告 | 比起 JSON 易分享；比改原文件不破坏原始数据 |
| `PARTIAL_SUCCESS` 仅 IMPORT | 是 | EXPORT/BACKGROUND 无"部分失败"语义——要么出文件要么不出 |
| 导入分阶段 | parse → validate → execute | 校验是 contract 闸门；校验失败与执行失败分开记录，报告更可读 |
| 校验 fatal/non-fatal | `Violation.fatal: Boolean` | 表头/结构错是批级 fatal；单行重复/格式错是 non-fatal |
| 异步执行模型 | `@Async + ThreadPoolTaskExecutor` | 任务量级不大；将来切 Kafka 由 worker 消费 |
| 大文件 | 流式 POI（SXSSF） | 单文件超 ~10k 行切换，避免 OOM |
| handler 初期同进程 | 是 | 避免引入 Feign 内部通信复杂度；模块独立部署时再切 Feign |
| 进度刷新粒度 | 每行 | 简单；后续可改成每 N 行批量刷新减轻存储压力 |

---

## 实施阶段

### Phase 1 — 核心端口与实体

- `waves-common`：无改动（任务实体放 waves-task 内）
- `waves-task` 新模块：pom + Application + Task 实体 + 枚举 + DTO + InMemoryTaskRepository
- 验收：模块可启动，无 handler 注册时不报错

### Phase 2 — 文件存储 + POI 基础

- `TaskStorage` 端口 + `LocalTaskStorage` 实现
- `XlsxReader` / `XlsxWriter` / `FailureReportWriter` 封装
- 单元测试覆盖流式读写
- 验收：本地目录能上传/下载 xlsx，大文件（1 万行）不 OOM

### Phase 3 — 三阶段 executor

- `Importer` / `Exporter` / `BackgroundJob` 接口 + `Violation` / `ImportRowResult`
- `HandlerRegistry`
- `ImportExecutor`（六步编排）+ `ExportExecutor` + `BackgroundExecutor`
- `TaskService` 状态机
- 单元测试：mock handler 覆盖 SUCCESS / PARTIAL_SUCCESS / FAILED（fatal+non-fatal）/ CANCELLED 路径
- 验收：跑通核心流程，状态正确

### Phase 4 — REST API

- `TaskController` 7 个端点
- gateway 追加 `/api/task/**` → 8091 路由
- 验收：curl 上传 xlsx → 轮询 → 下载报告全流程跑通

### Phase 5 — 第一个业务 handler 试点

- 选 `goods.sku` 作为首批 Importer 实现（业务简单、字段少）
- 实现 `parse`（按表头读 skuCode/name/price/categoryCode）+ `validate`（必填、文件内重复、价格 >0）+ `execute`（调 goods 服务创建 SKU）
- 验收：上传一个混合正确/错误行的 xlsx，下载报告核对失败明细

### Phase 6 — S3 存储 + 扩展 Exporter(暂不实现)

- `S3TaskStorage` 实现（MinIO 联调）
- 加一个 `inventory.snapshot` Exporter（按仓库导出库存）
- 验收：MinIO 模式跑通上传/下载/预签名 URL

---

## 测试策略

| 层级 | 范围 | 工具 |
|------|------|------|
| 单元 | `Violation` / `ImportRowResult` / `HandlerRegistry` | JUnit5 + AssertJ |
| 单元 | `ImportExecutor` 状态机（mock handler） | JUnit5 + MockK |
| 单元 | `XlsxReader/Writer` 大文件不 OOM | JUnit5 + 内存断言 |
| 集成 | 完整流程（REST → 存储 → executor → 报告） | SpringBootTest + 本地存储 |
| 集成 | 业务 handler（如 `goods.sku`）端到端 | SpringBootTest + 真实 goods 服务 |
| 压力 | 100 并发任务、单文件 5 万行 | JMeter / 手写并发测试 |

### 测试用例覆盖矩阵（ImportExecutor）

| 用例 | 输入 | 期望状态 | 期望 failedRows |
|------|------|----------|-----------------|
| 空文件 | 0 行 | SUCCESS | 0 |
| 全部成功 | 10 行全合法 | SUCCESS | 0 |
| 全部失败 | 10 行 execute 全 Failure | FAILED | 10 |
| 部分失败 | 10 行中 3 行 execute Failure | PARTIAL_SUCCESS | 3 |
| fatal 校验 | 表头错 | FAILED | 0（不进入 execute） |
| non-fatal 校验 | 10 行中 2 行重复 | PARTIAL_SUCCESS | 2 |
| execute 抛异常 | 第 5 行抛 RuntimeException | PARTIAL_SUCCESS | 1（+异常原因） |
| 取消 | 第 5 行时收到 cancel | CANCELLED | （不变） |

---

## 与现有模块的关系

- **waves-common**：复用 `BaseEntity` / `ResponseDto` / `BusinessException`；不引入新事件（任务模块自身不发领域事件，可选消费）。
- **waves-eventing**：可选——若需"事件触发后台任务"模式，任务服务监听相关 topic 调 `BackgroundJob.run`。
- **业务模块（goods/inventory/order/...）**：实现 `Importer` / `Exporter` / `BackgroundJob` 注册为 bean。Phase 5 起按需接入。
- **waves-gateway**：追加 `/api/task/**` → `localhost:8091` 路由。
- **waves-frontend**：未来加「任务中心」页面（上传 xlsx / 看进度条 / 下载报告），该功能需要添加到路线规格中。
