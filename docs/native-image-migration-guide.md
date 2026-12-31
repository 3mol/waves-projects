# GraalVM Native Image 服务迁移指南

> 本文档总结了 Waves 后端服务迁移至 GraalVM Native Image（Oracle GraalVM / CE 25，`-Os` 体积优先）的双轨方案、共享底座、Gradle 9.6.1 标准流程、基准数据与踩坑记录。五合一模块化单体试点实测见 [`supply-chain-gradle-pilot-report.md`](supply-chain-gradle-pilot-report.md)。

---

## 1. 背景与双轨策略

项目采用 **JVM JAR + Native Image 双轨并行** 策略，构建工具已全面迁移至 **Gradle 9.6.1**：

| 环境 | 运行形态 | 构建与编排文件 | 原则 |
| --- | --- | --- | --- |
| **本地开发环境** | JVM JAR | `<service>/Dockerfile`、`deploy/docker-compose.yml` | 保持日常 `./gradlew bootJar` / `test` 不触发 `processAot` |
| **试用 / 生产环境** | GraalVM Native Image | `<service>/Dockerfile.native`、`deploy/docker-compose.native.yml` | 仅在显式传 `-Pnative` 或执行 native/Aot 任务时启用 `graalvm-native` 插件 |

根 [`build.gradle.kts`](../build.gradle.kts) 通过 `nativeServices` 统一管理 5 个常驻 Native 部署单元：`waves-auth`、`waves-base`、`waves-trade`、`waves-supply-chain`、`waves-stats`。已不再维护前置 `Dockerfile.base` / `Dockerfile.native-base` 或 Maven `pom.xml`。

---

## 2. 基准对比与实测数据

### 2.1 早期试点单服务对比（历史基线：`waves-logistics`）

以下为合并前单服务 `waves-logistics` 试点实测数据：

| 运行模式 | 二进制 / 镜像体积 | 启动耗时 | 内存占用 | 编译耗时 / 峰值内存 |
| --- | --- | --- | --- | --- |
| JVM JAR（`-Xmx128m -XX:+UseSerialGC`） | 镜像 `406 MB` | `5.814 s` | RSS `447.8 MiB`；容器常驻 `~473–555 MiB` | 秒级 |
| GraalVM 21.0.8（`-Xmx64m`，无 `-Os`） | 二进制 `231 MiB` | `0.439 s` | RSS `191.1 MiB` | — |
| Oracle GraalVM 25.0.5.1（`-Os -Xmx64m`） | 二进制 `117.38 MiB` | `0.792 s` | RSS `123.8 MiB` | `1m 50s` / Peak RSS `7.63 GiB` |
| **Docker CE 25**（`-Os -Xmx64m`） | 镜像 **`270 MB`** | **`0.752 s`** | 容器实测 **`59.4–68.4 MiB / 192 MiB`** | — |

### 2.2 合并前 11 服务迁移对比（历史基线：Maven 阶段）

以下数据记录了早期 11 个独立服务完成 GraalVM CE 25（`-Os -Xmx128m`、`mem_limit: 256m`、内部端口 `8080`）迁移时的实测收益：

| 服务（合并前） | 梯队 | JVM 镜像 → Native 镜像（变化） | Native 启动耗时 | 迁移前内存 (JVM) | 迁移后稳态内存 (Native / 256MiB) | 内存降幅 |
| --- | --- | --- | --- | --- | --- | --- |
| `waves-logistics` | 试点 | `405.7 MB` → `270.7 MB`（`-33.3%`） | `0.819 s` | `~480 MiB` | `88.5 MiB` (34.6%) | `~81.6%` |
| `waves-goods` | 第一 | `415.6 MB` → `273.6 MB`（`-34.2%`） | `1.199 s` | `498.1 MiB` | `92.5 MiB` (36.1%) | `-81.4%` |
| `waves-base` | 第一 | `385.8 MB` → `236.4 MB`（`-38.7%`） | `1.918 s` | `442.1 MiB` | `105.0 MiB` (41.0%) | `-76.2%` |
| `waves-purchase` | 第一 | `415.8 MB` → `274.0 MB`（`-34.1%`） | `1.262 s` | `563.4 MiB` | `93.8 MiB` (36.7%) | `-83.4%` |
| `waves-order-sync` | 第一 | `415.5 MB` → `271.0 MB`（`-34.8%`） | `1.134 s` | `468.9 MiB` | `90.9 MiB` (35.5%) | `-80.6%` |
| `waves-auth` | 第二 | `395.0 MB` → `263.9 MB`（`-33.2%`） | `1.951 s` | `491.7 MiB` | `88.1 MiB` (34.4%) | `-82.1%` |
| `waves-inventory` | 第二 | `416.2 MB` → `279.2 MB`（`-32.9%`） | `1.852 s` | `646.8 MiB` | `130.0 MiB` (50.8%) | `-79.9%` |
| `waves-order` | 第二 | `415.5 MB` → `272.6 MB`（`-34.4%`） | `0.887 s` | `489.1 MiB` | `77.2 MiB` (30.2%) | `-84.2%` |
| `waves-settlement` | 第二 | `434.2 MB` → `273.5 MB`（`-37.0%`） | `1.175 s` | `592.8 MiB` | `99.4 MiB` (38.8%) | `-83.2%` |
| `waves-transfer` | 第二 | `415.7 MB` → `273.3 MB`（`-34.3%`） | `0.989 s` | `556.4 MiB` | `97.8 MiB` (38.2%) | `-82.4%` |
| `waves-stats` | 统计 | `434.9 MB` → `296.2 MB`（`-31.9%`） | `0.872 s` | `439.3 MiB` | `103.6 MiB` (40.5%) | `-76.4%` |

合并前汇总：镜像总体积 `4,559.9 MB` → `3,004.4 MB`（`-34.1%`）；稳态总内存 `~5.6 GiB` → `1,066.8 MiB`（`-81%`）。

### 2.3 模块化单体合并后现状（5 个常驻 Native 服务）

将 `goods + order` 聚合为 `waves-trade`、将 `inventory + purchase + transfer + logistics + settlement` 聚合为 `waves-supply-chain`，并将连接器重命名为 `waves-connector`（回退 JVM JAR，便于插件化扩展）后，Native 构建目标从 11 个收敛为 **5 个**。五合一试点（`waves-supply-chain`）在 Docker GraalVM CE 25 `-Os` 下实测：镜像 **`291 MB`**、冷启动 **`4.61s`**（热重启 **`2.82s`**）、稳态内存 **`134.5–141.6 MiB / 256 MiB`**（完整数据见 [`supply-chain-gradle-pilot-report.md`](supply-chain-gradle-pilot-report.md)）。

---

## 3. 共享模块已具备的 Native 底座（无需重复处理）

### 3.1 `waves-common` — `WavesCommonRuntimeHints`
位置：[`waves-common/src/main/kotlin/cc/miaooo/waves/common/security/WavesCommonRuntimeHints.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/security/WavesCommonRuntimeHints.kt)

已无条件统一注册：
- 内部认证与响应模型：`AuthPrincipal`、`PrincipalType`、`PermissionMetadata`、`ResponseDto`、`PageResponse`、`WavesAuthProperties`、`PermissionReportProperties`。
- `jackson-module-kotlin` 空集合单例：`kotlin.collections.EmptyList`、`EmptySet`、`EmptyMap`。
- Tomcat 协议栈反射：`AbstractProtocol`、`AbstractHttp11Protocol`、`AbstractHttp11JsseProtocol`、`Http11NioProtocol`。
- `kotlin-reflect` 参数名读取：`java.lang.reflect.Executable`、`java.lang.reflect.Parameter`。
- Micrometer / Actuator 连接池监控：`com.zaxxer.hikari.HikariDataSource`。
- `java.sql.Types` 字段反射与 Hibernate ORM / Validator 的 JBoss Logging `*$logger` / `*$bundle` 实现类。
- 全部共享领域事件与 Payload（`cc.miaooo.waves.common.event.*`）。
- OpenFeign 指标能力反射：`feign.Capability`、`feign.micrometer.MicrometerObservationCapability`、`feign.micrometer.MicrometerCapability`。
- 另提供 `DynamicFeignUrlAutoConfiguration` / `DynamicFeignUrlInterceptor`，在运行期读取 `*.service.url` / `*_SERVICE_URL` 覆盖 AOT 固化的 `@FeignClient` 目标 URL。

### 3.2 `waves-eventing` — `WavesEventingRuntimeHints` & `NativeSafeFlywayLocations`
位置：[`waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/WavesEventingRuntimeHints.kt`](../waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/WavesEventingRuntimeHints.kt)

已解决：
- 注册 `db/migration/waves-eventing/**` 资源以及 `OutboxProperties`、`DltArchiveProperties`。
- 无条件注册基础 Kafka Serde（`String` / `ByteArray`）。
- 通过 `NativeSafeFlywayLocations` 在 Native 下将 classpath SQL 提取至临时目录后走 `filesystem:`，消除 `unsupported protocol: resource`。

### 3.3 `waves-logging-starter` — `WavesLoggingRuntimeHints`
位置：[`waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingRuntimeHints.kt`](../waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingRuntimeHints.kt)

已注册 `WavesLoggingProperties` 及其嵌套类，以及 Kafka 监听日志后置处理器反射所需的 4 个 Spring Kafka 类。

### 3.4 Docker 依赖预热层（取代旧 `Dockerfile.native-base`）
所有服务 `Dockerfile.native` 直接 `FROM ghcr.io/graalvm/native-image-community:25 AS build`（Oracle Linux 9），以仓库根为 build context，先预拷贝 `gradlew`、`gradle/`、`settings.gradle.kts`、`build.gradle.kts` 以及目标服务依赖子项目的 `build.gradle.kts`，执行 `:svc:dependencies` 缓存依赖层，再拷贝源码并执行 `./gradlew :svc:nativeCompile -Pnative`。

---

## 4. 新服务 Native 迁移标准流程（Gradle 9.6.1）

1. **依赖审查**：排查 Apache POI、Groovy、Javassist 等重反射依赖，优先解耦至 `waves-task` 等 JVM 服务。
2. **在根 `build.gradle.kts` 注册 `nativeServices`**：
   将新服务名加入 `val nativeServices = setOf(...)`。根脚本会在传入 `-Pnative` 或执行 `nativeCompile`/`processAot` 时自动挂载 `org.graalvm.buildtools.native` 并配置 `--no-fallback`、`-Os`、`-H:+ReportExceptionStackTraces`。
   - 本地编译命令：`./gradlew :<service>:nativeCompile -Pnative -PnativeAotProfiles=db`
   - 可选参数：`-PnativeQuickBuild=true`（`-Ob`）、`-PnativeParallelism=4`、`-PnativeMaxHeap=10g`
   - **严禁**设置 `java.toolchain.languageVersion = 21`（Docker GraalVM 镜像仅含 JDK 25）；字节码目标已在根脚本通过 `options.release.set(21)` 与 `JvmTarget.JVM_21` 保持 21。
   - **严禁**添加 `-H:MissingRegistrationReportingMode=Warn`（GraalVM CE 25 不支持）。
3. **编写 `*NativeConfiguration.kt` + 单元测试**：
   在服务启动壳或子模块中注册专属 `RuntimeHints` 与 `BasePermissionProvider`（参见 [`waves-trade/.../TradeNativeConfiguration.kt`](../waves-trade/src/main/kotlin/cc/miaooo/waves/trade/config/TradeNativeConfiguration.kt) 与 [`waves-supply-chain/.../SupplyChainNativeConfiguration.kt`](../waves-supply-chain/src/main/kotlin/cc/miaooo/waves/supplychain/config/SupplyChainNativeConfiguration.kt)），并同步补齐单元测试满足 JaCoCo 行覆盖门禁。
4. **新增 `<service>/Dockerfile.native`**：
   参考 [`waves-trade/Dockerfile.native`](../waves-trade/Dockerfile.native) 或 [`waves-supply-chain/Dockerfile.native`](../waves-supply-chain/Dockerfile.native)：
   - 编译产物位于 `/src/<service>/build/native/nativeCompile/<service>` 与 `*.so`。
   - **必须拷贝 `*.so`** 到 `/app/`。
   - 业务 SQL 拷入 `/app/db/migration/waves-<domain>` 走 `filesystem:`。
   - 运行阶段使用 `oraclelinux:9-slim` 与编译镜像保持 glibc 一致，`NATIVE_OPTS="-Xmx128m"`，暴露 `8080`。
5. **更新 `deploy/docker-compose.native.yml`**：追加覆盖块（`mem_limit: 256m`，使用 `curl` 健康检查）。
6. **验证**：
   ```bash
   docker build -t <service>:native -f <service>/Dockerfile.native .
   docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --no-deps <service>
   docker compose -f deploy/docker-compose.yml restart waves-gateway
   docker logs <service> 2>&1 | head -n 120
   docker stats --no-stream <service>
   ```
   验收要点：健康检查 `UP`、日志零 `MissingReflectionRegistrationError` / `KotlinReflectionInternalError` / `unsupported protocol: resource`、权限上报 `attempt=1`、Flyway 与 `ddl-auto=validate` 通过、稳态内存远低于 `256m`。

---

## 5. 当前部署单元运行形态总览

| 运行形态 | 部署单元 | 聚合子模块 / 说明 |
| --- | --- | --- |
| **Native + JVM 双轨（5 个）** | `waves-auth` (8092/8080) | 认证与 RBAC，默认 `waves.auth.session.store=redis` |
| | `waves-base` (8084/8080) | 字典、店铺、多态 `SecretConfig`、汇率、素材中心 |
| | `waves-trade` (8094/8080) | 薄壳聚合 `waves-trade/{goods,order}` |
| | `waves-supply-chain` (8095/8080) | 薄壳聚合 `waves-supply-chain/{inventory,purchase,transfer,logistics,settlement}` |
| | `waves-stats` (8089/8080) | 实时投影看板（已注册 `Array<LocalDate>` 等 hints） |
| **JVM JAR（3 常驻 + 1 按需）** | `waves-gateway` (8080/8080) | Spring Cloud Gateway（WebFlux / Netty），暂保持 JVM |
| | `waves-task` (8091/8080) | 承载 Apache POI Excel 读写，保留 JVM |
| | `waves-connector` (8090/8080) | 原 `waves-order-sync`，插件化渠道连接中心（`sync-spi` / `sync-platform-*` / `sync-app`） |
| | `waves-demo` (8093/8093，按需) | Demo 场景编排器 |

---

## 6. 常见问题与踩坑速查表

| 现象 / 报错 | 根因 | 解决方案 |
| --- | --- | --- |
| Gradle Native 构建提示找不到 JDK 21 | 在 Gradle 中误配了 `java.toolchain.languageVersion = 21` | 移除 toolchain 配置；Docker 镜像仅含 JDK 25，字节码目标由 `options.release.set(21)` 与 `JvmTarget.JVM_21` 控制 |
| `Unrecognized option: -H:MissingRegistrationReportingMode=Warn` | 该 flag 仅 Oracle GraalVM 25.0.5 支持，CE 25.0.2 不支持 | 禁止在构建参数中添加该 flag |
| 容器启动报 `GLIBC_2.xx not found` | 宿主机 glibc 高于 `oraclelinux:9-slim` | 禁止把宿主机二进制拷入容器；统一在 `Dockerfile.native` 内编译 |
| `Unable to scan location: ... (unsupported protocol: resource)` | Native 下 Flyway `ClassPathScanner` 不支持 `resource://` | 业务 SQL 走 `filesystem:/app/db/migration/...`；classpath SQL 复用 `NativeSafeFlywayLocations` |
| `Unresolved class: kotlin.collections.EmptyList` 等 | `jackson-module-kotlin` 检查单例集合 | 已在 `WavesCommonRuntimeHints` 统一注册 |
| Docker 内下载依赖超时 | 直连 Maven Central 慢或丢包 | 构建时传 `--build-arg WAVES_MAVEN_MIRROR=<镜像URL>` |
| CI 覆盖率门禁失败 | 新增 `*NativeConfiguration.kt` 未配单元测试 | 同步补充 `*Test.kt` 验证 `RuntimeHintsRegistrar` 与 `BasePermissionProvider` |
| 本机并发构建 Native 触发 OOM | 五合一 / 二合一编译峰值 `~8–10 GiB` | 串行构建；CI 中设 `NATIVE_PARALLELISM=4`、`NATIVE_MAX_HEAP=10g` |
| `OutOfMemoryError: Garbage-collected heap size exceeded` | `-Xmx64m` 对 JPA + OTel 偏小 | 统一 `NATIVE_OPTS="-Xmx128m"`、`mem_limit: 256m` |
| `AopConfigException` / `ClassCastException` at `...$$SpringCGLIB$$0.setCallbacks` | `@Lazy` + `@Transactional` 在 AOT 下不兼容 | 改用 `ObjectProvider<T>` 延迟获取 |
| `KotlinReflectionInternalError: ... (member = null)` | Kotlin Bean 多构造函数，AOT 只注册了一个，但运行期 `kotlin-reflect` 扫描全部 | 首选收敛为单一主构造函数；确需副构造器时显式注册 `INVOKE_DECLARED_CONSTRUCTORS` 与 `INTROSPECT_DECLARED_CONSTRUCTORS` |
| 运行期开关环境变量不生效 | `@ConditionalOnProperty` 在 AOT 构建期被固化 | 始终注册 Bean（构造函数禁做网络 I/O），运行期通过属性门控 |
| OpenFeign 报 `Connection refused` | AOT 固化 `@FeignClient(url = ...)` | 单体内回环指向 `http://127.0.0.1:8080`，跨服务指向 Docker 服务名 `:8080`，动态覆盖经 `DynamicFeignUrlInterceptor` |
| `Cannot reflectively instantiate ... 'java.time.LocalDate[]'` | Hibernate `MultiIdEntityLoaderArrayParam` 反射创建数组 | 显式注册 `Array<LocalDate>::class.java`（见 `StatsRuntimeHints`） |

---

## 7. CI 差异化发布与参考文件

- **自动发布工作流**：[`.github/workflows/release-images.yml`](../.github/workflows/release-images.yml)
  - 推送 `v*` 标签或手动 `workflow_dispatch` 触发，按 tag 差异仅重建受影响镜像（5 个 Native + 3 个 JVM + 前端）并推送至 `ghcr.io/<owner>/waves-<svc>:<tag>`。
  - 通过 [`.github/scripts/merge-helm-image-tags.py`](../.github/scripts/merge-helm-image-tags.py) 合并上一版 OCI Chart 基线并按服务锁定 `image.tag`（`waves.podLabels` 确保未变更服务零扰动）。
  - 可配合 [`.github/workflows/sync-images-acr.yml`](../.github/workflows/sync-images-acr.yml) 自动同步至阿里云 ACR。
- **核心参考文件**：
  - [`build.gradle.kts`](../build.gradle.kts)（`nativeServices` 与按需门控）
  - [`supply-chain-gradle-pilot-report.md`](supply-chain-gradle-pilot-report.md)（五合一试点报告）
  - [`waves-common/src/main/kotlin/cc/miaooo/waves/common/security/WavesCommonRuntimeHints.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/security/WavesCommonRuntimeHints.kt)
  - [`waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/WavesEventingRuntimeHints.kt`](../waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/WavesEventingRuntimeHints.kt)
  - [`waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingRuntimeHints.kt`](../waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingRuntimeHints.kt)
  - [`waves-trade/Dockerfile.native`](../waves-trade/Dockerfile.native)、[`waves-supply-chain/Dockerfile.native`](../waves-supply-chain/Dockerfile.native)
  - [`waves-supply-chain/logistics/src/main/kotlin/cc/miaooo/waves/logistics/config/LogisticsNativeConfiguration.kt`](../waves-supply-chain/logistics/src/main/kotlin/cc/miaooo/waves/logistics/config/LogisticsNativeConfiguration.kt)
  - [`deploy/docker-compose.native.yml`](../deploy/docker-compose.native.yml)
