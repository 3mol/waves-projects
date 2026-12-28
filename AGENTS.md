# AGENTS.md

Guidance for all AI coding agents (Claude Code, Antigravity, Codex, Cursor, etc.). `CLAUDE.md` imports this file via `@AGENTS.md`.

## Project Snapshot

- **Stack**: JDK 25（字节码目标暂保持 21 以兼容 Kotlin 2.1.20）、Kotlin 2.1.20、Spring Boot 3.4.2、Spring Cloud 2024.0.0 (Gateway / OpenFeign)、GraalVM CE 25 Native Image（`-Os` 双轨）、Kafka (KRaft)、PostgreSQL 16 + Flyway (`db` profile)、React 19 + pnpm 11 (`waves-frontend/`)。
- **10 Runnable Services**: `waves-gateway` (8080), `waves-goods` (8081), `waves-order` (8082), `waves-settlement` (8083), `waves-purchase` (8085), `waves-inventory` (8086), `waves-transfer` (8087), `waves-logistics` (8088), `waves-order-sync` (8090), `waves-task` (8091). `waves-base` (8084) is a non-runnable shared library.
- **Support Modules**: `waves-bom`, `waves-common`, `waves-logging-starter`, `waves-eventing`, `clients/` (`goods|inventory|logistics|settlement-client`), `waves-test` (9 `@Tag("integration")` + 3 `@Tag("db-smoke")` suites), `waves-frontend/` (7 business domains + task center + Storybook 8).
- **No Root Reactor**: 根目录无 `pom.xml`；共享模块需按序 `install` 到 `~/.m2`，业务模块用 `-f <module>/pom.xml` 独立构建。
- **Profiles**: 默认 `in-memory`（`ConcurrentHashMap`，重启清空）；`db` profile 使用 PostgreSQL 16 + JPA + Flyway（`docker compose -f deploy/docker-compose.yml up -d` 默认启用）。

## Essential Commands & Pitfalls

```bash
# 1. JDK 25 必须（字节码目标版本在 waves-bom/pom.xml 中暂保持 21 以兼容 Kotlin 2.1.20）
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal

# 2. 先按序 install 共享模块，再构建/测单模块（禁止 ./mvnw clean install 或 -pl -am）
for m in waves-bom waves-common waves-logging-starter waves-eventing clients; do
  ./mvnw -f "$m/pom.xml" install -DskipTests
done
./mvnw -f waves-transfer/pom.xml install -DexcludedGroups=integration
# 改了 client 契约后必须重装对应 client；若 ~/.m2 mirrorOf=* 劫持解析，加 -nsu 或 -o

# 3. 前端校验（Node 22 + pnpm 11）
cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test
```

## Core Guardrails

1. **统一响应、解包与异常**: API 返回 `ResponseDto<T>`（分页为 `PageResponse`）；Feign 调用统一 `ResponseDto.unwrapOrThrow` 与标准 404 语义；`GlobalExceptionHandler` 自动配置在 `waves-common`；错误码按域分区（`1xxx` 商品、`2xxx` 订单、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`9001` 并发冲突）。
2. **契约与通信隔离**: 服务间同步调用仅依赖 `clients/waves-*-client`（OpenFeign）；跨域及调拨域内跨聚合联动注入 `EventPublisher` 走 Kafka，禁止直接注入 `KafkaTemplate`。
3. **单据驱动库存与编码引用**: 库存只经入库/出库单变更（履约锁库/扣减、调拨发运记目的仓 `inTransitQty`、签收转可用）；模块间只用单据编码关联，不用 DB ID。
4. **DDD 聚合边界（`waves-transfer`）**: `TransferPlan` / `TransferOrder` / `TransferFulfillment` 状态迁移收口聚合根内，跨聚合异步事件驱动，严禁同事务双写多聚合。
5. **声明式导入/导出（`waves-task`）**: 由 `@SheetModel` / `@SheetField` 单一事实源派生模板，经网关 REST 解耦调用下游 save / list / 批量校验接口。
6. **Flyway 唯一 Schema 真相**: `db` profile 统一 `ddl-auto=validate`，表结构只在 `db/migration/<service>/V*.sql` 演进；`InventoryRepository` 按 `(warehouseCode, skuCode)` 语义键存取。
7. **前端只走网关**: 一律经 `/api/*` 访问网关 `:8080`，禁止硬编码后端端口；响应 Zod schema 使用 `.strict()`。
8. **GraalVM Native 双轨与容器端口 `8080`**: 架构向 Native 演进，但本地开发严禁破坏 JVM JAR 构建、`Dockerfile`、`Dockerfile.base` 与 `docker-compose.yml`。新增/修改后端服务须同步提供 `native` profile、`*NativeConfiguration.kt` + 单元测试（满足 JaCoCo 门禁）及独立 `Dockerfile.native`；具体必避坑清单见下方专节。

## GraalVM Native Image Pitfalls（编码必避坑）

1. **Kotlin Spring Bean 避免多构造函数（防 `KotlinReflectionInternalError: member = null`）**: Spring AOT 仅给选中的单个 `@Autowired` 构造函数生成反射元数据，运行期 `KotlinReflectionParameterNameDiscoverer` 会经 `kotlin-reflect` 扫描类上**全部**构造函数，未注册的次构造函数会直接崩溃。**首选单一主构造函数**；若为兼容单测确需保留副构造器，必须在服务 `*NativeConfiguration.kt` 中为该 Bean 类显式注册 `MemberCategory.INVOKE_DECLARED_CONSTRUCTORS` 与 `MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS`。
2. **运行期开关禁止 `@ConditionalOnProperty`**: AOT 构建期会固化条件分支，运行期修改环境变量无法激活被排除的 Bean；一律始终注册 Bean（构造函数禁止网络 I/O），在运行期通过属性或动态配置门控。
3. **循环依赖禁止 `@Lazy` + `@Transactional`**: AOT 下懒加载 CGLIB 代理会抛 `AopConfigException` / `ClassCastException`，统一改用 `ObjectProvider<T>` 延迟获取。
4. **反射与多态序列化必须显式注册 `RuntimeHints` + 配套单测**: 新增共享 `DomainEvent`/Payload、`@JsonTypeInfo`/`@JsonSubTypes` 多态模型、`@ConfigurationProperties`（含嵌套类）、非基础 `@Id` 数组类型（如 `Array<LocalDate>`）或未被 AOT 自动推导的 DTO/实体，必须同步注册至 `WavesCommonRuntimeHints` 或 `*NativeConfiguration.kt` 并补单元测试（避免拉低 JaCoCo 覆盖率门禁）。
5. **Flyway 禁走 Native `classpath:` 扫描**: Native Image 下 `ClassPathScanner` 不支持 `resource://` 协议；业务 SQL 由 `Dockerfile.native` 拷入 `/app/db/migration/<service>` 走 `filesystem:`，classpath 内嵌 SQL 复用 `NativeSafeFlywayLocations` 提取到临时目录后执行。
6. **OpenFeign 地址与容器端口 `8080`**: `@FeignClient(url = ...)` 在 AOT 期固化，容器/`db` profile 内部端口统一 `8080`、默认走 Docker 服务域名 `:8080`，运行期覆盖经 `DynamicFeignUrlInterceptor` 实现。
7. **构建、镜像与提交前验证**: Native 编译统一 `clean package`（避免 JDK 25 `process-aot` class version 69 增量冲突），`native` profile 必须保留 `spring-boot.repackage.skip=true` 与 `jacoco.skip=true`、禁加 Oracle 独占的 `-H:MissingRegistrationReportingMode=Warn`、`Dockerfile.native` 必须拷贝 `target/*.so` 并在同系容器内编译（防 glibc 版本不匹配）、默认 `-Xmx128m`；**改动 Spring Bean 构造/依赖注入、多态 Jackson 序列化或反射提示时，建议本地跑 `-Pnative -Dnative.aot.profiles=db` 实编并冒烟启动**（详表见 [`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md) 第 6 节）。

## Topic Rules（按需读取 `.agents/rules/`）

| 场景 | 规则文件 |
|------|----------|
| 后端构建、启动顺序、单测/E2E/脚本与 CI 差异测试 | [`.agents/rules/backend-build-testing.md`](.agents/rules/backend-build-testing.md) |
| 错误码、Repository/JPA/Flyway、Kafka 事件、网关路由与专项域 | [`.agents/rules/backend-architecture.md`](.agents/rules/backend-architecture.md) |
| `deploy/docker/Dockerfile.base`、服务镜像构建、`deploy/docker-compose*.yml` 与混合调试 | [`.agents/rules/docker-compose.md`](.agents/rules/docker-compose.md) |
| `waves-frontend/` 环境、pnpm 脚本、Zod 与路由/分页约定 | [`.agents/rules/frontend.md`](.agents/rules/frontend.md) |

## Authoritative References

- 项目总览与快速开始：[`README.md`](README.md)、[`QUICKSTART.md`](QUICKSTART.md)
- 运维与排障手册（启动顺序、本地 `db`、DLT、故障速查与 E2E）：[`docs/runbook.md`](docs/runbook.md)
- 当前现状、阶段优先级与暂缓事项：[`docs/roadmap.md`](docs/roadmap.md)
- GraalVM Native Image 迁移规范与 11 服务对比报告：[`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md)
- 网关路由全集（33 条 YAML）：[`waves-gateway/src/main/resources/application.yml`](waves-gateway/src/main/resources/application.yml)
- 版本与依赖清单：[`waves-bom/pom.xml`](waves-bom/pom.xml)、[`waves-frontend/package.json`](waves-frontend/package.json)
