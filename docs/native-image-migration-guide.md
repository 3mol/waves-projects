# GraalVM Native Image 服务迁移指南

> 本文档总结了 `waves-logistics` 试点迁移至 GraalVM Native Image（Oracle GraalVM / CE 25，`-Os` 体积优先）的完整方案、共享底座、操作步骤、基准数据与踩坑记录，供后续业务服务按统一标准迁移。

---

## 1. 背景与双轨策略

项目采用 **JVM JAR + Native Image 双轨并行** 策略：

| 环境 | 运行形态 | 构建与编排文件 | 原则 |
| --- | --- | --- | --- |
| **本地开发环境** | JVM JAR | 原有 `<service>/Dockerfile`、`deploy/docker/Dockerfile.base`、`deploy/docker-compose.yml` | **严禁破坏或替换**，保持现有开发调试体验 |
| **试用 / 生产环境** | GraalVM Native Image | 独立 `deploy/docker/Dockerfile.native-base`、`<service>/Dockerfile.native`、`deploy/docker-compose.native.yml` | 独立维护，按服务渐进式切入 |

同时，在 Maven 构建中通过独立的 `-Pnative` profile 开启 AOT 与 `native-image` 编译，默认 `mvn package` / `install` 仍产出标准 Spring Boot fat JAR。

---

## 2. 迁移前后基准对比报告

### 2.1 试点单服务对比（`waves-logistics`）

以下为 `waves-logistics` 试点实测对比数据（本机与 Docker 实测）：

| 运行模式 | 二进制 / 镜像体积 | 启动耗时 | 内存占用 | 编译耗时 / 峰值内存 |
| --- | --- | --- | --- | --- |
| JVM JAR（调优 `-Xmx128m -XX:+UseSerialGC`） | 镜像 `406 MB` | `5.814 s` | RSS `447.8 MiB`（`Private_Dirty` `375.9 MiB`）；容器常驻 `~473–555 MiB` | 秒级 |
| GraalVM 21.0.8（`-Xmx64m`，无 `-Os`） | 二进制 `231 MiB` | `0.439 s` | RSS `191.1 MiB`（`Private_Dirty` `52.4 MiB`） | — |
| Oracle GraalVM 25.0.5.1（`-Os -Xmx64m`） | 二进制 `117.38 MiB` | `0.792 s` | RSS `123.8 MiB`（`Private_Dirty` `38.4 MiB`） | `1m 50s` / Peak RSS `7.63 GiB` |
| **Docker CE 25**（`waves-logistics:native`，`-Os -Xmx64m`） | 镜像 **`270 MB`** | **`0.752 s`** | 容器实测 **`59.4–68.4 MiB / 192 MiB`** | — |

**试点结论**：
- 升级到 GraalVM 25 并启用 `-Os` 后，单服务镜像体积下降约 33%，容器内存占用下降约 **85%+**（相比 JVM 容器约 473–555 MiB），启动耗时进入亚秒级。
- 编译阶段单服务峰值内存可达 **~7.6 GiB**，不建议在资源吃紧的运行中环境原地并发编译（详见第 6 节）。

### 2.2 11 服务全量迁移前后实测报告（JVM vs GraalVM CE 25 Native）

以下为试点 + 第一、第二梯队 + `waves-stats` 全部 **11 个服务** 统一迁移至 GraalVM CE 25（`-Os -Xmx128m`、`mem_limit: 256m`、容器内部统一端口 `8080`）并在本地 `deploy` Demo 栈带真实业务流量运行后的实测对比：

| 服务 | 梯队 | JVM 镜像 → Native 镜像（变化） | Native 启动耗时 | 迁移前内存 (JVM) | 迁移后稳态内存 (Native / 256MiB) | 内存降幅 |
| --- | --- | --- | --- | --- | --- | --- |
| `waves-logistics` | 试点 | `405.7 MB` → `270.7 MB`（`-33.3%`） | `0.819 s` | `~480 MiB` *(注：切换前已为旧 `-Xmx64m` Native `159.0 MiB`)* | `88.5 MiB` (34.6%) | `~81.6%` |
| `waves-goods` | 第一 | `415.6 MB` → `273.6 MB`（`-34.2%`） | `1.199 s` | `498.1 MiB` | `92.5 MiB` (36.1%) | `-81.4%` |
| `waves-base` | 第一 | `385.8 MB` → `236.4 MB`（`-38.7%`） | `1.918 s` | `442.1 MiB` | `105.0 MiB` (41.0%) | `-76.2%` |
| `waves-purchase` | 第一 | `415.8 MB` → `274.0 MB`（`-34.1%`） | `1.262 s` | `563.4 MiB` | `93.8 MiB` (36.7%) | `-83.4%` |
| `waves-order-sync` | 第一 | `415.5 MB` → `271.0 MB`（`-34.8%`） | `1.134 s` | `468.9 MiB` | `90.9 MiB` (35.5%) | `-80.6%` |
| `waves-auth` | 第二 | `395.0 MB` → `263.9 MB`（`-33.2%`） | `1.951 s` | `491.7 MiB` | `88.1 MiB` (34.4%) | `-82.1%` |
| `waves-inventory` | 第二 | `416.2 MB` → `279.2 MB`（`-32.9%`） | `1.852 s` | `646.8 MiB` | `130.0 MiB` (50.8%) | `-79.9%` |
| `waves-order` | 第二 | `415.5 MB` → `272.6 MB`（`-34.4%`） | `0.887 s` | `489.1 MiB` | `77.2 MiB` (30.2%) | `-84.2%` |
| `waves-settlement` | 第二 | `434.2 MB` → `273.5 MB`（`-37.0%`，含 PR #125 移除 POI 叠加收益） | `1.175 s` | `592.8 MiB` | `99.4 MiB` (38.8%) | `-83.2%` |
| `waves-transfer` | 第二 | `415.7 MB` → `273.3 MB`（`-34.3%`） | `0.989 s` | `556.4 MiB` | `97.8 MiB` (38.2%) | `-82.4%` |
| `waves-stats` | 统计 | `434.9 MB` → `296.2 MB`（`-31.9%`） | `0.872 s` *(JVM `7.399 s`)* | `439.3 MiB` | `103.6 MiB` (40.5%) | `-76.4%` |

**汇总收益与验收结论**：
- **镜像总体积**：`4,559.9 MB` → **`3,004.4 MB`**（净减 **`1,555.5 MB` / `-34.1%`**）。
- **11 服务稳态总内存**：纯 JVM 约 **`~5.6 GiB`** → **`1,066.8 MiB`（`~1.04 GiB`）**（净省约 **`4.5 GiB` / `~81%`**）。
- **启动速度**：11 服务全部在 **`0.82s – 1.95s`** 内启动完毕（JVM 通常 `5–8s+`；`waves-stats` 由 `7.399s` 降至 `0.872s`，提速 **8.5x**）。
- **端到端 Demo 验证**：
  - `deploy` 栈 **14/14 服务 `healthy`**（11 个 Native + `waves-gateway` + `waves-task` + `waves-demo`），后端容器内部端口全部统一为 **`8080`**（宿主机仍映射 `8081–8092`）。
  - 网关核心路由冒烟（含 `/api/stats/overview`、`/trends`、`/inventory-valuation`、`/fulfillment`）全部 `HTTP 200`；11/11 Native 服务权限均 `attempt=1` 同步至 `waves-auth`；全量日志错误扫描 **`[CLEAN]`**（零 `MissingReflectionRegistrationError`、`ClassCastException`、`OutOfMemoryError`、`unsupported protocol: resource`、`Connection refused`）。
  - 全链路订单流实测通过：`waves-order-sync`（`sync tick: pulled=1, published=1, failed=0`）→ Kafka `PlatformOrderReceived` → `waves-order` 经 Docker DNS Feign 调用 `http://waves-goods:8080/api/goods/by-shop/WAVESSHOP?salesStatus=ON_SALE`（`200 / 2ms`）→ Demo 角色完成拣货 → `waves-inventory` 消费 `InventoryAvailableChanged`（`ORDER_LOCK`）→ `waves-order-sync` 消费 `SellableInventoryReportRequested`（均 `outcome=OK`）。

---

## 3. 共享模块已具备的 Native 底座（无需重复处理）

迁移新服务时，以下共享模块能力已就绪，业务服务只需按需补充自身专属的 `RuntimeHints`：

### 3.1 `waves-common` — `WavesCommonRuntimeHints`
位置：`waves-common/src/main/kotlin/cc/miaooo/waves/common/security/WavesCommonRuntimeHints.kt`

已注册：
- 内部认证与响应模型：`AuthPrincipal`、`PrincipalType`、`PermissionMetadata`、`ResponseDto`、`PageResponse`、`WavesAuthProperties`、`PermissionReportProperties`（含构造/方法/字段反射）。
- `jackson-module-kotlin` 空集合单例：`kotlin.collections.EmptyList`、`EmptySet`、`EmptyMap`（解决 `graalvm-reachability-metadata` 覆盖旧版 `kotlin-stdlib` 导致的 `Unresolved class`）。
- Tomcat 协议栈反射：`AbstractProtocol`、`AbstractHttp11Protocol`、`AbstractHttp11JsseProtocol`、`Http11NioProtocol`。
- `kotlin-reflect` 参数名读取：`java.lang.reflect.Executable`、`java.lang.reflect.Parameter`。
- Micrometer / Actuator 连接池监控：`com.zaxxer.hikari.HikariDataSource`（`DECLARED_FIELDS`）。
- 全部共享领域事件与 Payload（`cc.miaooo.waves.common.event.*`），供 Outbox / Kafka JSON 序列化使用。
- OpenFeign 指标能力反射：`feign.Capability`、`feign.micrometer.MicrometerObservationCapability`、`feign.micrometer.MicrometerCapability`（`INVOKE_PUBLIC_METHODS`）。
- 另提供 `DynamicFeignUrlAutoConfiguration` / `DynamicFeignUrlInterceptor`（自动配置），在运行期读取 `*.service.url` / `*_SERVICE_URL` 覆盖 AOT 固化的 `@FeignClient` 目标 URL，默认走 Docker 服务域名 `:8080`、Mock 测试时可通过环境变量动态改写。

### 3.2 `waves-eventing` — `WavesEventingRuntimeHints` & `NativeSafeFlywayLocations`
位置：
- `waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/WavesEventingRuntimeHints.kt`
- `waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/EventingFlywayAutoConfiguration.kt`

已解决：
- 注册 `db/migration/waves-eventing/**` 资源以及 `OutboxProperties`、`DltArchiveProperties` 反射绑定。
- 在 `OutboxSchemaMigrator` / `DltSchemaMigrator` 中引入 `NativeSafeFlywayLocations`：当 `NativeDetector.inNativeImage()` 为 `true` 时，将已打包进镜像的 SQL 资源提取到临时目录后以 `filesystem:` 协议交由 Flyway 执行（并在 `finally` 中清理临时目录），彻底消除 Native 下 `unsupported protocol: resource` 警告。

### 3.3 `waves-logging-starter` — `WavesLoggingRuntimeHints`
位置：`waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingRuntimeHints.kt`

已注册：
- `WavesLoggingProperties` 及其嵌套类 `HttpLoggingProperties`、`KafkaLoggingProperties`。
- Kafka 监听日志后置处理器通过反射读取字段的 4 个 Spring Kafka 类：`AbstractKafkaListenerContainerFactory`、`AbstractMessageListenerContainer`、`MessagingMessageListenerAdapter`、`HandlerAdapter`。

### 3.4 `deploy/docker/Dockerfile.native-base`
基于 `ghcr.io/graalvm/native-image-community:25`（Oracle Linux 9，支持 `-Os`），按依赖顺序将 9 个共享模块（`waves-bom`、`waves-common`、`waves-logging-starter`、`waves-eventing` 及 5 个 `clients/*`）分层 `install` 到 `/root/.m2`。

各服务 `Dockerfile.native` 直接 `FROM waves-native-base:local AS build` 即可复用缓存。

---

## 4. 新服务迁移标准流程（Checklist）

迁移任意服务 `<service>` 时，按以下 6 步依次执行：

- [ ] **4.1 依赖与边界审查**
- [ ] **4.2 `<service>/pom.xml` 添加 `native` profile**
- [ ] **4.3 编写 `*NativeConfiguration.kt` + 单元测试**
- [ ] **4.4 新增 `<service>/Dockerfile.native`**
- [ ] **4.5 更新 `deploy/docker-compose.native.yml`**
- [ ] **4.6 构建与混合模式验收**

### 4.1 依赖与边界审查

在动手改配置前，先检查目标服务的依赖树是否存在对 Native 不友好的重型反射/动态字节码库：

```bash
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal
./mvnw -f <service>/pom.xml dependency:tree
```

重点排查：
- Apache POI（XMLBeans / 动态类加载）、Groovy、Javassist、动态 ScriptEngine 等。
- 若发现业务服务混入了非本域职责的重型依赖，优先做边界解耦（参考 **Issue #123 / PR #125**：将 `waves-settlement` 的 `poi-ooxml` Excel 导出迁移至 `waves-task` 统一异步导出框架，使 `waves-settlement` 彻底摆脱 POI）。

### 4.2 `<service>/pom.xml` 添加 `native` profile

参考 `waves-logistics/pom.xml`：

1. 在 `<properties>` 中声明构建期固化的 Spring profile（默认 `db`）：

```xml
<properties>
    <!-- Native Image 构建期固化的 Spring profile：试用/生产默认 db；本地无库冒烟可用 -Dnative.aot.profiles=in-memory -->
    <native.aot.profiles>db</native.aot.profiles>
</properties>
```

2. 在 `<profiles>` 中新增 `native` profile（**不要改动默认 build 配置**）：

```xml
<profile>
    <id>native</id>
    <properties>
        <!-- 保留瘦 JAR 供 native-image 读取类路径（避免 fat JAR BOOT-INF/classes 导致找不到入口类） -->
        <spring-boot.repackage.skip>true</spring-boot.repackage.skip>
        <!-- 避免 JaCoCo agent 干扰 JDK 25 下的 process-aot 执行 -->
        <jacoco.skip>true</jacoco.skip>
    </properties>
    <build>
        <plugins>
            <plugin>
                <groupId>org.springframework.boot</groupId>
                <artifactId>spring-boot-maven-plugin</artifactId>
                <version>3.4.2</version>
                <executions>
                    <execution>
                        <id>process-aot</id>
                        <phase>prepare-package</phase>
                        <goals>
                            <goal>process-aot</goal>
                        </goals>
                        <configuration>
                            <jvmArguments>-Dspring.profiles.active=${native.aot.profiles}</jvmArguments>
                        </configuration>
                    </execution>
                </executions>
            </plugin>
            <plugin>
                <groupId>org.graalvm.buildtools</groupId>
                <artifactId>native-maven-plugin</artifactId>
                <version>0.10.6</version>
                <configuration>
                    <imageName>${project.artifactId}</imageName>
                    <buildArgs>
                        <buildArg>--no-fallback</buildArg>
                        <buildArg>-Os</buildArg>
                        <buildArg>-H:+ReportExceptionStackTraces</buildArg>
                    </buildArgs>
                </configuration>
                <executions>
                    <execution>
                        <id>build-native</id>
                        <phase>package</phase>
                        <goals>
                            <goal>compile-no-fork</goal>
                        </goals>
                    </execution>
                </executions>
            </plugin>
        </plugins>
    </build>
</profile>
```

> **注意**：不要添加 `-H:MissingRegistrationReportingMode=Warn`，该参数仅在 Oracle GraalVM 25.0.5 中存在，Docker 使用的 GraalVM CE 25.0.2（`ghcr.io/graalvm/native-image-community:25`）不支持该 flag，会导致构建报错。

### 4.3 编写服务专属 `*NativeConfiguration.kt` 与单元测试

参考 `waves-logistics/src/main/kotlin/cc/miaooo/waves/logistics/config/LogisticsNativeConfiguration.kt`：

```kotlin
@Configuration(proxyBeanMethods = false)
@ImportRuntimeHints(XxxRuntimeHints::class)
class XxxNativeConfiguration {

    @Bean
    fun xxxPermissionProvider(): BasePermissionProvider =
        BasePermissionProvider { XxxPermission.entries }
}

class XxxRuntimeHints : RuntimeHintsRegistrar {

    override fun registerHints(hints: RuntimeHints, classLoader: ClassLoader?) {
        val binding = BindingReflectionHintsRegistrar()
        binding.registerReflectionHints(
            hints.reflection(),
            // 1. 服务专属领域事件与 Payload（Outbox / Kafka JSON 序列化）
            // 2. 权限枚举（XxxPermission）
            // 3. 服务自定义 @ConfigurationProperties（如有嵌套类需一并注册）
            // 4. Feign / Controller 未被 Spring AOT 自动推导到的动态 DTO（如有）
        )
    }
}
```

关键说明：
- **`BasePermissionProvider`**：显式暴露服务权限枚举，避免 Native 下依赖运行时 classpath 扫描；启动时通过 `PermissionReporter` 向 `waves-auth` 上报权限。
- **业务自身 Flyway SQL**：由 `Dockerfile.native` 拷入 `/app/db/migration/<service>`，避免 `classpath:` 扫描问题。
- **必须配套单元测试**（如 `XxxNativeConfigurationTest.kt`）：验证 `BasePermissionProvider` 返回完整枚举且 `RuntimeHintsRegistrar` 注册了预期类型。**CI 有 JaCoCo 行覆盖率门禁**（参考 `waves-logging-starter` 曾经因新增 `RuntimeHints` 缺少单测导致覆盖率从阈值 93% 跌至 91.8%，补单测后回升至 95.3%）。

### 4.4 新增 `<service>/Dockerfile.native`

参考 `waves-logistics/Dockerfile.native`，仅需替换服务名与端口：

```dockerfile
# <service> GraalVM Native Image 镜像（试用/生产环境使用；旧版 JAR 构建见 <service>/Dockerfile）。
# 构建上下文必须是 repo 根：
#   docker build -t <service>:native -f <service>/Dockerfile.native .
# 可通过 --build-arg NATIVE_AOT_PROFILES=db 覆盖构建期固化的 Spring profile（默认 db）。

# ---------- Build stage ----------
FROM waves-native-base:local AS build
WORKDIR /src

ARG NATIVE_AOT_PROFILES=db
COPY <service> <service>
RUN ./mvnw -B -f <service>/pom.xml -Pnative -Dnative.aot.profiles=${NATIVE_AOT_PROFILES} -DskipTests clean package

# ---------- Runtime stage ----------
# 与 ghcr.io/graalvm/native-image-community:25（Oracle Linux 9）保持 glibc 一致
FROM oraclelinux:9-slim
WORKDIR /app

RUN ln -snf /usr/share/zoneinfo/Asia/Shanghai /etc/localtime && \
    echo "Asia/Shanghai" > /etc/timezone

COPY --from=build /src/<service>/target/<service> /app/<service>
COPY --from=build /src/<service>/target/*.so /app/
# Flyway 迁移脚本：每服务独立子目录，运行时读取 /app/db/migration/<service>
COPY db/migration/<service> /app/db/migration/<service>

ENV TZ=Asia/Shanghai \
    SPRING_PROFILES_ACTIVE=db \
    NATIVE_OPTS="-Xmx64m"
EXPOSE <port>
ENTRYPOINT ["sh", "-c", "exec /app/<service> $NATIVE_OPTS"]
```

要点：
- **必须拷贝 `target/*.so`**，否则运行期动态库缺失会启动失败。
- **`oraclelinux:9-slim` 已自带 `/usr/bin/curl` 与 `Asia/Shanghai` 时区数据**，无需再执行耗时的 `microdnf install`。
- **切勿在宿主机编译后直接 `COPY` 进 `oraclelinux:9-slim`**：宿主机 glibc（如 `2.44`）高于镜像 glibc（`2.34`），会直接报 `GLIBC_2.xx not found`；必须统一在 `Dockerfile.native` 内编译。

### 4.5 更新 `deploy/docker-compose.native.yml`

为新服务追加覆盖块（内存上限按服务实际压测调整，轻量服务建议从 `192m` 起步）：

```yaml
services:
  <service>:
    build:
      context: ..
      dockerfile: <service>/Dockerfile.native
      args:
        NATIVE_AOT_PROFILES: db
    image: <service>:native
    mem_limit: 192m
    healthcheck:
      test: ["CMD-SHELL", "curl -fsS http://localhost:<port>/actuator/health > /dev/null"]
      interval: 10s
      timeout: 5s
      retries: 5
      start_period: 15s
```

### 4.6 构建与验收清单

```bash
# 1. 若共享模块有变更，先重建 Native 基础镜像
docker build -f deploy/docker/Dockerfile.native-base -t waves-native-base:local .

# 2. 构建单服务 Native 镜像（注意 Docker 内如需镜像加速，提前准备 gitignored 的 deploy/docker/maven-settings.xml）
docker build -t <service>:native -f <service>/Dockerfile.native .

# 3. 混合模式验证：仅替换目标服务为 Native，其余服务保留 JVM JAR
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --no-deps <service>

# 4. 重启网关以刷新 DNS / 路由连接池（必要时）
docker compose -f deploy/docker-compose.yml restart waves-gateway

# 5. 检查健康状态、启动日志与内存
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml ps <service>
docker logs <service> 2>&1 | head -n 120
docker stats --no-stream <service>
```

**验收必查项**：
1. **启动时间与健康检查**：`Started ...` 在 1s 左右，`GET /actuator/health` 返回 `UP`。
2. **日志无 Native 常见错误**：无 `unsupported protocol: resource`、`MissingReflectionRegistrationError`、`ClassNotFoundException`、`Unresolved class`、`NoSuchMethodError`。
3. **权限上报**：`PermissionReporter` 成功向 `waves-auth` 同步权限（如 `count=N, attempt=1`）。
4. **Flyway 迁移**：业务表及 `waves-eventing` 的 Outbox / DLT 表均校验通过无异常。
5. **内存水位**：`docker stats` 常驻内存远低于 `mem_limit`（参考 `waves-logistics`：`59.4–68.4 MiB / 192 MiB`）。
6. **业务链路回归**：经过网关 `:8080` 验证至少一条写请求、一条查询请求以及 Kafka 消费/生产（若涉及事件）。
7. **JVM 轨与 CI 门禁回归**：使用 JDK 25 运行单测及 JaCoCo 覆盖率检查，确认未破坏默认 JAR 构建。

```bash
export JAVA_HOME=/home/huyujing/.sdkman/candidates/java/25.6.5.1-graal
./mvnw -f <service>/pom.xml verify -DexcludedGroups=integration
```

---

## 5. 其余服务迁移优先级与风险评估

以下按 `deploy/docker-compose.yml` 中的服务给出建议迁移顺序：

| 梯队 | 服务 | 特征与迁移建议 |
| --- | --- | --- |
| **已完成试点** | `waves-logistics` (8088) | 已完成 PR #126 试点与混合 Demo 验收，作为标准参考模板 |
| **已完成迁移（第一梯队）** | `waves-goods` (8081)、`waves-base` (8084)、`waves-purchase` (8085)、`waves-order-sync` (8090) | 已完成 `native` profile、`*NativeConfiguration` + 单测、`Dockerfile.native` 与 `docker-compose.native.yml`；`waves-order-sync` 注册了 `MockOrderProperties` 与 `InventoryReportProperties`（含嵌套类） |
| **已完成迁移（第二梯队）** | `waves-auth` (8092)、`waves-inventory` (8086)、`waves-order` (8082)、`waves-settlement` (8083)、`waves-transfer` (8087) | 已完成 `native` profile、`*NativeConfiguration` + 单测、`Dockerfile.native` 与 `docker-compose.native.yml`；`WavesCommonRuntimeHints` 已统一注册全部共享 `DomainEvent` 与 Payload；`waves-auth` 额外注册了 `SessionRecord` / `UserAuthzSnapshot` / `UserStatus` 与会话/启动配置属性；`waves-inventory` 注册了 `ChannelInventoryProperties`（含嵌套类） |
| **已完成迁移（统计服务）** | `waves-stats` (8089) | 已补全 `native` profile、`StatsNativeConfiguration`（注册 `StatsPermission`、`StatsFactEvent` 事实模型、Redis 读模型 DTO 与 `Array<LocalDate>`）+ 单测、`Dockerfile.native` 与 `docker-compose.native.yml` |
| **第三梯队（暂缓/单独评估）** | `waves-gateway` (8080) | 基于 Spring Cloud Gateway（Reactive Netty / WebFlux），路由 predicates/filters 与反射模型与 Servlet 服务不同，需单独验证 |
| **建议保留 JVM** | `waves-task` (8091) | 承载 Apache POI Excel 读写、模板解析与异步导入/导出框架（`@SheetModel` / `@SheetField`），反射与 XML 解析极重，建议短期保留 JVM JAR |

> 注：`waves-frontend` 为静态前端（Nginx），`waves-postgres` / `waves-redis` / `waves-task-data` 为基础设施/数据组件，不在 Native 迁移范围内。

---

## 6. 常见问题与踩坑速查表

| 现象 / 报错 | 根因 | 解决方案 |
| --- | --- | --- |
| `Main entry point class not found` | `spring-boot:repackage` 在 `native:compile-no-fork` 之前执行，生成了 `BOOT-INF/classes` 结构的 fat JAR | 在 `native` profile 中设置 `<spring-boot.repackage.skip>true</spring-boot.repackage.skip>` |
| `Unsupported class file major version 69` | JDK 25 的 `process-aot` 会输出 class version 69，增量 `package` 不 `clean` 会导致旧字节码与工具冲突 | Native 构建统一使用 `clean package`；且在 `native` profile 中设置 `<jacoco.skip>true</jacoco.skip>` |
| GraalVM 21 不识别 `-Os` | `-Os` 体积优化参数仅在 GraalVM 22+ 支持 | 使用 GraalVM 25（本机 `25.6.5.1-graal` 或 Docker `ghcr.io/graalvm/native-image-community:25`） |
| `Unrecognized option: -H:MissingRegistrationReportingMode=Warn` | 该 flag 仅 Oracle GraalVM 25.0.5 提供，CE 25.0.2 不支持 | 不要在 `pom.xml` 中硬编码该 flag，保证与 Docker CE 25 兼容 |
| 容器启动报 `GLIBC_2.xx not found` | 宿主机 glibc（如 `2.44`）高于 `oraclelinux:9-slim`（`2.34`） | 禁止跨环境拷宿主机二进制进镜像；统一通过 `Dockerfile.native` 在同系容器内编译 |
| `Unable to scan location: /db/migration/waves-eventing/... (unsupported protocol: resource)` | Native Image 下 Flyway `ClassPathScanner` 不支持 `resource://` 协议 | 已在 `waves-eventing` 的 `NativeSafeFlywayLocations` 修复（自动提取到临时目录后用 `filesystem:`）；若新服务引入其他 classpath 扫描型 SQL，可复用相同思路 |
| `Unresolved class: kotlin.collections.EmptyList` 等 | `jackson-module-kotlin` 经 `kotlin-reflect` 检查单例集合，可达性元数据版本较旧 | 已在 `WavesCommonRuntimeHints` 统一注册 `EmptyList` / `EmptySet` / `EmptyMap` |
| Docker 内 Maven 下载超时 / 大 JAR 断流 | 内网镜像不可达或直连 Maven Central 丢包 | 在本地准备 **gitignored** 的 `deploy/docker/maven-settings.xml`（如配置阿里云镜像 `https://maven.aliyun.com/repository/public`），勿提交进 Git；宿主机调试若 `~/.m2/settings.xml` 的 mirror 超时，可用空 `<settings/>` |
| CI 报错 `行覆盖 xx%，低于阈值 yy%` | 新增 `*NativeConfiguration.kt` / `*RuntimeHints.kt` 未配单元测试，拉低 JaCoCo 行覆盖率 | 每次新增 `RuntimeHints` 必须同步补充对应 `*Test.kt`，验证覆盖率达标 |
| 本机边跑 Demo 边构建 Native 导致其他容器 `Killed`（如 `waves-order-sync` 重启且 Mock 下单器暂停） | `native-image` 编译峰值内存达 `~7.6 GiB`，叠加多容器运行易触发内存压力 / OOM Killer | 尽量在 CI 构建机或暂停非必要容器后编译；若混合测试后发现 `waves-order-sync` 重启，注意其默认 `WAVES_SYNC_MOCK_AUTO_START=false`，需重新调用 `POST /api/sync/mock/start` 恢复 |
| `OutOfMemoryError: Garbage-collected heap size exceeded`（启动期创建 JPA Repository） | `-Xmx64m` 对 GraalVM CE 25 + Spring Data JPA + OpenTelemetry SDK 启动堆峰值偏小 | 统一将 `Dockerfile.native` 与 `deploy/docker-compose.native.yml` 的默认 `NATIVE_OPTS` 设为 `"-Xmx128m"`、`mem_limit: 256m` |
| `MissingReflectionRegistrationError: ... feign.micrometer.MicrometerObservationCapability.enrich(feign.Client)` | `feign.Capability.invoke` 会通过 `getClass().getMethods()` 反射调用 `enrich(...)` | 已在 `WavesCommonRuntimeHints` 统一注册 `feign.Capability`、`feign.micrometer.MicrometerObservationCapability`、`feign.micrometer.MicrometerCapability`（`INVOKE_PUBLIC_METHODS`） |
| `AopConfigException` / `ClassCastException` at `...$$SpringCGLIB$$0.setCallbacks` | Spring AOT 下 `@Lazy` 构造注入与 `@Transactional` 叠加生成的懒加载 CGLIB 代理回调不兼容 | 将 `@Lazy` 构造参数改为 `ObjectProvider<T>`（若保留接受 `T` 的非 `@Autowired` 副构造器兼容单测，必须在 `*NativeConfiguration.kt` 中为该类显式注册 `INVOKE_DECLARED_CONSTRUCTORS` 与 `INTROSPECT_DECLARED_CONSTRUCTORS`，否则 Native 启动会抛 `KotlinReflectionInternalError`），参考 `PaymentService`、`SalesOrderService`、`PackageService` |
| `KotlinReflectionInternalError: Could not compute caller for function: public constructor ... (member = null)` | Spring AOT 仅给选中的单个 `@Autowired` 构造函数生成反射元数据，但运行期 `KotlinReflectionParameterNameDiscoverer` 经 `kotlin-reflect` 扫描类上**全部**构造函数，命中未注册的次构造函数即崩溃 | **首选收敛为单一主构造函数**（参考 `LocalShopSecretConfigService`）；若为兼容单测确需保留副构造器，必须在服务 `*NativeConfiguration.kt` 中显式注册 `MemberCategory.INVOKE_DECLARED_CONSTRUCTORS` 与 `MemberCategory.INTROSPECT_DECLARED_CONSTRUCTORS` |
| 运行期开启环境变量（如 `WAVES_SYNC_MOCK_ENABLED=true`）但 Native 中 Bean 未生效 | Spring AOT 在构建期固化 `@ConditionalOnProperty` 分支，运行期环境变量无法重新激活被排除的 Bean | 像 `MockOrderSynchronizer` 改为始终注册 Bean + 运行期 `enabled` 属性门控（`SyncSchedulingConfig` 按 `sync.enabled` 过滤注册）；`waves-auth` 默认 `NATIVE_AOT_PROFILES=db`，`application-db.yml` 已默认 `waves.auth.session.store=redis`（固化为 `RedisSessionStore`） |
| OpenFeign 调用报 `Connection refused http://localhost:808x` | Spring Cloud OpenFeign 在 AOT 构建期将 `@FeignClient(url = ...)` 固化进 BeanDefinition | 容器 / `db` profile 统一内部端口为 **`8080`**，Feign 默认统一走 Docker 服务域名 + `:8080`（如 `http://waves-goods:8080`）；并由 `waves-common` 的 `DynamicFeignUrlInterceptor` 在运行期读取 `*.service.url` / `*_SERVICE_URL` 动态覆盖目标地址以支持 Mock 测试 |
| `MissingReflectionRegistrationError: Cannot reflectively instantiate the array class 'java.time.LocalDate[]'` | Hibernate `MultiIdEntityLoaderArrayParam` 会为非基础 `@Id` 类型（如 `LocalDate`）反射创建对应类型数组 | 在服务 `RuntimeHintsRegistrar` 中显式注册 `hints.reflection().registerType(Array<LocalDate>::class.java)`（参考 `StatsRuntimeHints`） |

---

## 7. CI 自动发布（Tag 触发 GHCR）与参考文件

- **自动发布工作流**：[`.github/workflows/release-images.yml`](../.github/workflows/release-images.yml)
  - **触发条件**：推送 `v*` 标签（如 `git tag v1.0.0 && git push origin v1.0.0`），或手动 `workflow_dispatch`。日常 PR 与 `main` push 不触发 Native 构建。
  - **产物**：先构建并缓存 `waves-native-base:local`，再通过 matrix 并行构建并推送 **11 个 Native 服务镜像** 与 `waves-gateway` / `waves-task` / `waves-frontend` 至 `ghcr.io/<owner>/waves-<svc>:<tag>`（`vX.Y.Z` 正式版同步更新 `:latest`）。
  - **认证**：使用工作流内置 `GITHUB_TOKEN`（`packages: write`），无需额外注册账号或配置 Secret；首次推送后如需免登录拉取，在 GitHub 仓库右侧 **Packages** 中将包设为 Public。

- 试点 PR：**PR #126**（`graalvm_native_image_support` 分支）
- 边界解耦参考：**Issue #123 / PR #125**（将 `waves-settlement` POI 导出迁移至 `waves-task`）
- 共享底座：
  - [`waves-common/.../WavesCommonRuntimeHints.kt`](../waves-common/src/main/kotlin/cc/miaooo/waves/common/security/WavesCommonRuntimeHints.kt)
  - [`waves-eventing/.../WavesEventingRuntimeHints.kt`](../waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/WavesEventingRuntimeHints.kt)
  - [`waves-eventing/.../EventingFlywayAutoConfiguration.kt`](../waves-eventing/src/main/kotlin/cc/miaooo/waves/eventing/flyway/EventingFlywayAutoConfiguration.kt)
  - [`waves-logging-starter/.../WavesLoggingRuntimeHints.kt`](../waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingRuntimeHints.kt)
- 试点服务样本：
  - [`waves-logistics/pom.xml`](../waves-logistics/pom.xml)
  - [`waves-logistics/Dockerfile.native`](../waves-logistics/Dockerfile.native)
  - [`waves-logistics/.../LogisticsNativeConfiguration.kt`](../waves-logistics/src/main/kotlin/cc/miaooo/waves/logistics/config/LogisticsNativeConfiguration.kt)
- Docker 基础与覆盖编排：
  - [`deploy/docker/Dockerfile.native-base`](../deploy/docker/Dockerfile.native-base)
  - [`deploy/docker-compose.native.yml`](../deploy/docker-compose.native.yml)
