# 后端分页接口设计（Spring Data Page）

## Context

8 个业务服务全量切到 PostgreSQL 后，所有 list 接口仍返回 `List<T>`（拉全表）。数据量上升后会带来：

- **内存压力**：单次查询把整张表加载到 JVM 堆
- **网络开销**：HTTP 响应体线性膨胀
- **前端体验**：列表页无法翻页，渲染卡顿
- **DB 负担**：无 `LIMIT` 全表扫描

Spring Data 已经在 classpath 上（JPA 接入时引入），原生 `Page<T>` + `Pageable` 可直接用。本设计把所有 list 接口切到分页，**响应 DTO 用精简版 `PageResponse<T>`**（不直接暴露 Spring 原生 Page，前端字段更短）。

## 目标 / 非目标

### 目标
- `Repository<T, ID>` 端口加 `findAll(Pageable): Page<T>` 重载，in-memory + db 双实现
- 新增 `PageResponse<T>` DTO：`{content, total, page, size}`
- 8 个业务服务的所有列表接口切到分页版本
- happy-path 22/22 仍然通过（向后兼容验证）

### 非目标
- 多字段组合筛选 / 全文搜索（留给后续 query DSL）
- 排序参数化（先固定按 id 倒序，后续再开放）
- 游标分页（offset 分页够用）
- 前端 UI 改造（在 `frontend-missing-endpoints-design.md` 里处理）

## 已定的范围

| 决策 | 选定 | 理由 |
|---|---|---|
| 响应 DTO 形态 | 精简 `{content, total, page, size}` | 字段短，前端友好；不暴露 Spring 内部字段（number/numberOfElements/pageable/sort 等） |
| 页码基线 | **0-based** | Spring 默认，前端 TanStack Table 也是 0-based |
| API 兼容 | **硬切换**（不留 `?all=true`） | 内部项目无外部调用方；保留双路径维护成本高 |
| 默认 size | 20 | 通用值；前端可传 `?size=` 覆盖 |
| 最大 size | 100 | 防恶意拉数据（controller 层校验） |
| 排序 | 固定按 `id DESC`（首次落地） | 后续可在 `PageRequest.of(page, size, sort)` 里扩 |
| 失败行为 | page 越界 → 返回空 content + 正确 total | Spring `PageImpl` 默认行为 |

## 设计

### 1. 端口扩展

**文件**：`waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/Repository.kt`

```kotlin
package cc.miaooo.waves.common.repository

import cc.miaooo.waves.common.entity.BaseEntity
import org.springframework.data.domain.Page
import org.springframework.data.domain.Pageable

interface Repository<T : BaseEntity, ID> {

    fun save(entity: T): T

    fun findById(id: ID): T?

    fun findAll(): List<T>

    fun findAll(pageable: Pageable): Page<T>   // 新增

    fun deleteById(id: ID): Boolean
}
```

### 2. InMemory 默认实现

**文件**：`waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/InMemoryRepository.kt`

```kotlin
import org.springframework.data.domain.PageImpl
import org.springframework.data.domain.Pageable

override fun findAll(pageable: Pageable): Page<T> {
    val all = store.values.toList()
    val from = pageable.offset.toInt().coerceAtMost(all.size)
    val to = (from + pageable.pageSize).coerceAtMost(all.size)
    return PageImpl(all.subList(from, to), pageable, all.size.toLong())
}
```

> 单测 / 本地开发默认走 in-memory profile，分页行为须与 db profile 一致。

### 3. JPA 适配器

`@Profile("db")` 的 `Jpa*Repository` 内部接口已经继承 `JpaRepository` → 自带 `findAll(Pageable)`。**无需改动适配器代码**，端口新方法天然满足。

### 4. 响应 DTO

**新建**：`waves-common/src/main/kotlin/cc/miaooo/waves/common/dto/PageResponse.kt`

```kotlin
package cc.miaooo.waves.common.dto

import org.springframework.data.domain.Page

data class PageResponse<T>(
    val content: List<T>,
    val total: Long,
    val page: Int,     // 0-based
    val size: Int
)

fun <T, R> Page<T>.toResponse(mapper: (T) -> R): PageResponse<R> =
    PageResponse(
        content = content.map(mapper),
        total = totalElements,
        page = number,
        size = size
    )
```

### 5. Controller / Service 模板

**Controller**：
```kotlin
@GetMapping
fun list(
    @RequestParam(defaultValue = "0") page: Int,
    @RequestParam(defaultValue = "20") size: Int
): ResponseDto<PageResponse<SpuResponse>> {
    require(size in 1..100) { "size must be between 1 and 100" }
    return ResponseDto.ok(spuService.list(PageRequest.of(page, size)))
}
```

**Service**：
```kotlin
fun list(pageable: Pageable): PageResponse<SpuResponse> =
    spuRepository.findAll(pageable).toResponse(::toResponse)
```

> 旧的 `list(): List<XxxResponse>` 若仅被 Controller 调用 → 直接替换。若被其它服务 Feign 调用 → 保留无参版本，仅 Controller 切到分页（后续按需逐个迁移 Feign）。

## 影响的接口清单

按模块统计（每个接口都要改 Controller + Service）：

| 模块 | 实体 list 接口 | 数量 |
|---|---|---|
| waves-goods | Spu, Sku, Category, Brand, Supplier, AttributeDef, AttributeGroup | 7 |
| waves-inventory | Inventory, Warehouse, InventoryTransaction | 3 |
| waves-order | SalesOrder, FulfillmentOrder, Package | 3 |
| waves-settlement | Settlement | 1 |
| waves-purchase | PurchaseOrder | 1 |
| waves-logistics | LogisticsChannel, Shipment | 2 |
| waves-transfer | TransferOrder | 1 |
| waves-task | Task | 1 |
| **合计** | | **19** |

## 实施阶段

### Phase A：基础设施（~0.5 天）
- `Repository.kt` 加 `findAll(Pageable)` 抽象方法
- `InMemoryRepository.kt` 加默认实现
- 新建 `PageResponse.kt` + `toResponse` 扩展
- `./mvnw -pl waves-common clean install`

### Phase B：各服务接口切换（~1.5 天）
- 按上表 19 个接口依次改 Controller + Service
- 每改完一个模块跑一次该模块的单测
- 改完全量启动 + happy-path 验证

> 单 PR 完成 Phase A + B，原子可验收。

## 关键文件

- `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/Repository.kt`
- `waves-common/src/main/kotlin/cc/miaooo/waves/common/repository/InMemoryRepository.kt`
- `waves-common/src/main/kotlin/cc/miaooo/waves/common/dto/PageResponse.kt`（新建）
- 8 个业务模块的 `controller/*.kt` + `service/*Service.kt`

## 验证

### 单元测试
- `waves-common` 加 `InMemoryRepositoryTest`：构造 25 条数据，`findAll(PageRequest.of(0, 10))` 返回 10 条 + total=25 + page=0
- 边界：page 越界（page=99）→ content=[]，total 仍正确

### 端到端
1. `export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/21.0.8-graal`
2. `./mvnw clean install -DskipTests`
3. `docker compose up -d`
4. `./scripts/happy-path.sh` —— **22/22 必须通过**（验证 list 接口改造没破坏现有链路）

### 手动验证分页
```bash
curl 'http://localhost:8080/api/goods/spus?page=0&size=5' | jq
# 期望：{ "code":200, "data": { "content":[...], "total":N, "page":0, "size":5 } }

curl 'http://localhost:8080/api/goods/spus?page=99&size=5' | jq
# 期望：content=[], total 不变

curl 'http://localhost:8080/api/goods/spus?page=0&size=200' | jq
# 期望：400 错误（size 超过 100）
```

## 已知权衡

- **不暴露 sort 参数**：第一版只接受 page/size，排序固定 id DESC。代价是前端不能自定义排序，但商品列表基本是按创建时间倒序看，满足 80% 场景。
- **不引入 query DSL**：复杂筛选（按状态/时间/编码模糊）不在本次范围。后续若有需求，可以单独加 `GET /search` 接口配 `@Spec` 注解或 Querydsl。
- **硬切换不留兼容**：所有内部调用方一次性改完，不留 `?all=true` 兜底。代价是切换 PR 必须同步改前端（但前端 list 都在用 TanStack Query，传 `page`/`size` 参数即可）。
- **size 上限 100**：超过返 400。防止恶意拉数据，对正常使用无影响。

## 不在本次范围

- 前端分页 UI（在 `frontend-missing-endpoints-design.md` 里处理）
- 多字段筛选 / 全文搜索
- 游标分页（deep pagination 性能问题）
- 排序参数化
