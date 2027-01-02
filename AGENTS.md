# AGENTS.md

Guidance for all AI coding agents (Claude Code, Antigravity, Codex, Cursor, etc.). `CLAUDE.md` imports this file via `@AGENTS.md`.

## Project Snapshot

- **Stack**: JDK 25（字节码目标保持 21 以兼容 Kotlin 2.1.20）、Kotlin 2.1.20、Spring Boot 3.4.2、Spring Cloud 2024.0.0 (Gateway / OpenFeign)、Gradle 9.6.1、GraalVM CE 25 Native Image（`-Os` 双轨）、Kafka (KRaft)、PostgreSQL 16 + Flyway (`db` profile)、React 19 + pnpm 11 (`waves-frontend/`)。
- **8 Persistent Backend Units (5 Native + 3 JVM) + 1 On-Demand**:
  - **JVM JAR**: `waves-gateway` (8080), `waves-task` (8091/8080), `waves-connector` (8090/8080，原 `waves-order-sync`，含 `sync-spi` / `sync-platform-{medusa,mock,amazon}` / `sync-app`), `waves-demo` (8093, on-demand).
  - **GraalVM Native + JVM Dual-Track**: `waves-auth` (8092/8080), `waves-base` (8084/8080), `waves-trade` (8094/8080，薄壳聚合嵌套子模块 `waves-trade/{goods,order}`), `waves-supply-chain` (8095/8080，薄壳聚合嵌套子模块 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`), `waves-stats` (8089/8080).
- **29 Gradle Subprojects**: 根 `settings.gradle.kts` 统一聚合全部模块（共享层 `waves-common`、`waves-logging-starter`、`waves-eventing`、`clients/{base,goods,inventory,logistics,settlement}-client`、7 个嵌套领域库 `waves-trade/{goods,order}` 与 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`、5 个连接器子模块、9 个启动模块及 `waves-test`）。Maven（`pom.xml` / `mvnw`）已全面退役。
- **Profiles**: 默认 `in-memory`（`ConcurrentHashMap`，重启清空）；`db` profile 使用 PostgreSQL 16 + JPA + Flyway（7 个独立 database：`waves_auth`、`waves_base`、`waves_trade`、`waves_supply_chain`、`waves_connector`、`waves_stats`、`waves_task`）。

## Essential Commands & Pitfalls

```bash
# 1. JDK 25 必须（字节码目标版本在根 build.gradle.kts 中保持 21 以兼容 Kotlin 2.1.20）
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal

# 2. Gradle 构建 / 单测 / JaCoCo（日常 JVM bootJar 不触发 processAot）
./gradlew test jacocoTestReport :waves-test:testClasses
./gradlew :waves-trade:test :waves-supply-chain:bootJar
python3 .github/scripts/jacoco-summary.py

# 3. Native Image 构建（显式传 -Pnative 才挂载 graalvm-native 与 processAot）
./gradlew :waves-trade:nativeCompile -Pnative -PnativeAotProfiles=db

# 4. E2E 与 db-smoke（先启动 Compose）
./gradlew :waves-test:test -PtestTags=smoke
./gradlew :waves-test:test -PtestTags=db-smoke -Dsmoke.phase=all
./gradlew :waves-test:test -PtestTags=integration -Duse.gateway=true

# 5. 前端校验（Node 22 + pnpm 11）
cd waves-frontend && pnpm typecheck && pnpm lint && pnpm test
```

## Core Guardrails

1. **统一响应、解包与异常**: API 返回 `ResponseDto<T>`（分页为 `PageResponse`）；Feign 调用统一 `ResponseDto.unwrapOrThrow` 与标准 404 语义；`GlobalExceptionHandler` 自动配置在 `waves-common`；错误码按域分区（`1xxx` 商品、`2xxx` 订单、`3xxx` 结算、`4xxx` 采购、`5xxx` 库存/调拨、`6xxx` 物流、`7xxx` 任务、`9001` 并发冲突）。
2. **契约与通信隔离**: 服务间同步调用仅依赖 `clients/waves-*-client`（OpenFeign；`@FeignClient(name=...)` 保持域服务名不变以便 `DynamicFeignUrlInterceptor` 覆盖，默认回退 URL 指向 `waves-trade:8080` / `waves-supply-chain:8080`）；跨域及调拨域内跨聚合联动注入 `EventPublisher` 走 Kafka，禁止直接注入 `KafkaTemplate`。
3. **模块化单体边界**: 领域模块（`waves-trade/{goods,order}` 与 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}`）的 `jar` 任务排除 `application*.properties`/`yml`，仅由薄壳启动模块（`waves-trade` / `waves-supply-chain`）持有单一配置与多流 Flyway（各自独立 `flyway_<domain>_schema_history`；迁移 SQL 路径仍保留 `db/migration/waves-<domain>/`）。
4. **DDD 聚合边界（`waves-transfer`）**: `TransferPlan` / `TransferOrder` / `TransferFulfillment` 状态迁移收口聚合根内，跨聚合异步事件驱动，严禁同事务双写多聚合。
5. **声明式导入/导出（`waves-task`）**: 由 `@SheetModel` / `@SheetField` 单一事实源派生模板，经网关 REST 解耦调用下游 save / list / 批量校验接口。
6. **Flyway 唯一 Schema 真相与 PostgreSQL JPQL 避坑**: `db` profile 统一 `ddl-auto=validate`，表结构只在 `db/migration/<domain>/V*.sql` 演进；`InventoryRepository` 按 `(warehouseCode, skuCode)` 语义键存取；**PostgreSQL + Hibernate 6 严禁在 JPQL 的 `LIKE` / `CONCAT` / `LOWER` / `UPPER` 等字符串表达式中使用可空 `String?` 参数**（如 `:keyword IS NULL OR ... LIKE CONCAT('%', :keyword, '%')`），否则传入 `null` 时会被绑定为 `bytea` 并报 `operator does not exist: text ~~ bytea`——所有可选字符串筛选参数一律声明为非空 `String`、以空串 `''` 作为哨兵（`:keyword = '' OR LOWER(...) LIKE LOWER(CONCAT('%', :keyword, '%'))`），并在 Repository Adapter 中使用 `.orEmpty()` 归一化。
7. **前端只走网关**: 一律经 `/api/*` 访问网关 `:8080`，禁止硬编码后端端口；响应 Zod schema 使用 `.strict()`。
8. **GraalVM Native 双轨与差异化发布（方案二）**: 5 个 Native 服务同时保留 `Dockerfile`（JVM）与 `Dockerfile.native`（GraalVM `-Os`，容器端口 `8080`）；`release-images.yml` 按 tag 差异仅重建受影响镜像，并通过 `merge-helm-image-tags.py` 在 Helm `values.yaml` 中按服务锁定 `image.tag`（`waves.podLabels` 确保未变更服务 PodTemplate 零变化）。

## GraalVM Native Image Pitfalls（编码必避坑）

1. **Kotlin Spring Bean 避免多构造函数（防 `KotlinReflectionInternalError: member = null`）**: Spring AOT 仅给选中的单个构造函数生成反射元数据，运行期 `KotlinReflectionParameterNameDiscoverer` 会扫描全部构造函数；首选单一主构造函数，否则在 `*NativeConfiguration.kt` 显式注册 `INVOKE_DECLARED_CONSTRUCTORS` 与 `INTROSPECT_DECLARED_CONSTRUCTORS`。
2. **运行期开关禁止 `@ConditionalOnProperty`**: AOT 构建期会固化条件分支；一律始终注册 Bean（构造函数禁止网络 I/O），运行期通过属性动态门控。
3. **循环依赖禁止 `@Lazy` + `@Transactional`**: 统一改用 `ObjectProvider<T>` 延迟获取。
4. **反射与多态序列化必须显式注册 `RuntimeHints` + 配套单测**: `java.sql.Types` 字段反射与 Hibernate ORM / Validator 的 JBoss Logging `*$logger` / `*$bundle` 实现类已无条件统一收口至 `WavesCommonRuntimeHints`；基础 Kafka Serde（`String`/`ByteArray`）已无条件收口至 `WavesEventingRuntimeHints`；新增共享 `DomainEvent`/Payload、多态 DTO、`@ConfigurationProperties` 等同步补注册与单测。
5. **Flyway 禁走 Native `classpath:` 扫描**: 业务 SQL 由 `Dockerfile.native` 拷入 `/app/db/migration/<domain>` 走 `filesystem:`，classpath 内嵌 SQL 复用 `NativeSafeFlywayLocations`。
6. **OpenFeign 地址与容器端口 `8080`**: 单体内回环 Feign 指向 `http://127.0.0.1:${server.port}` / `http://127.0.0.1:8080`，运行期覆盖经 `DynamicFeignUrlInterceptor` 实现。
7. **构建与镜像**: 根 `build.gradle.kts` 仅在 `-Pnative` 或执行 native/Aot 任务时挂载 `graalvm-native` 与 `processAot`；禁止设置 `java.toolchain.languageVersion = 21`（Docker GraalVM 镜像仅含 JDK 25）；禁加 `-H:MissingRegistrationReportingMode=Warn`；`Dockerfile.native` 必须拷贝 `*.so` 并在同系 Oracle Linux 9 容器内编译。

## Topic Rules（按需读取 `.agents/rules/`）

| 场景 | 规则文件 |
|------|----------|
| 后端 Gradle 构建、启动顺序、单测/E2E 与 CI 差异测试 | [`.agents/rules/backend-build-testing.md`](.agents/rules/backend-build-testing.md) |
| 错误码、Repository/JPA/Flyway、Kafka 事件、网关路由与模块化单体 | [`.agents/rules/backend-architecture.md`](.agents/rules/backend-architecture.md) |
| Service Dockerfile、Compose 编排、`waves-connector` 与 Native 双轨 | [`.agents/rules/docker-compose.md`](.agents/rules/docker-compose.md) |
| `waves-frontend/` 环境、pnpm 脚本、Zod 与路由/分页约定 | [`.agents/rules/frontend.md`](.agents/rules/frontend.md) |

## Authoritative References

- 评估与试点报告：[`docs/gradle-supply-chain-consolidation-evaluation.md`](docs/gradle-supply-chain-consolidation-evaluation.md)、[`docs/supply-chain-gradle-pilot-report.md`](docs/supply-chain-gradle-pilot-report.md)
- GraalVM Native Image 迁移规范：[`docs/native-image-migration-guide.md`](docs/native-image-migration-guide.md)
- 运维与排障手册：[`docs/runbook.md`](docs/runbook.md)
- 网关路由全集：[`waves-gateway/src/main/resources/application.yml`](waves-gateway/src/main/resources/application.yml)
- 依赖版本目录：[`gradle/libs.versions.toml`](gradle/libs.versions.toml)、[`waves-frontend/package.json`](waves-frontend/package.json)
