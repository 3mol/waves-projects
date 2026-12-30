# 供应链五合一（Gradle 9.6.1 + GraalVM 25 Native）试点构建与验证报告

> 报告日期：2026-12-30
>
> 分支：`migrate_gradle_supply_chain`（基于 PR #155 合入后的 `origin/main` `4f348d3`）
>
> 关联评估：[`gradle-supply-chain-consolidation-evaluation.md`](gradle-supply-chain-consolidation-evaluation.md) | [`native-image-migration-guide.md`](native-image-migration-guide.md)

---

## 一、核心结论（Go / No-Go）

**结论：建议进入全量迁移（GO）。** 本次试点在不修改任何现有 `pom.xml`、不破坏 Maven 与 CI 脚本的前提下，完成了 Gradle 9.6.1 多模块骨架与供应链五合一薄壳模块 `waves-supply-chain`（聚合 `inventory + purchase + transfer + logistics + settlement`）的真实 JVM / GraalVM 25 Native（`-Ob` 与 `-Os`）/ Docker 镜像 / PostgreSQL 16 实测验证。实测指标全面达到甚至优于此前评估文档的估算：

| 对比维度 | 原 5 个独立服务（现状基线） | 评估文档估算 | 本次试点实测 | 实际变化 |
| --- | ---: | ---: | ---: | ---: |
| **Native 镜像总体积** | `1,370.7 MB` | `~310–350 MB` | **`291 MB`** | **`-1,079.7 MB`（`-78.8%`）** |
| **运行期稳态总内存**（`mem_limit: 256m`, `-Xmx128m`） | `509.5 MiB`（5 容器） | `~160–200 MiB` | **`134.5 MiB`**（重启后 `141.6 MiB`） | **`-375.0 MiB`（`-73.6%`）** |
| **单次 `native-image` `-Os` 编译耗时**（16C） | 5 次合计 `~12–15 min` | `~2m 30s – 3m 30s` | 本机 Oracle 25 **`2m 58s – 3m 01s`** / Docker CE 25 **`2m 53s`** | 压缩为 1 次框架底噪编译 |
| **编译期峰值 RSS（`-Os`）** | `~7.63 GiB` / 次 | `~9–11 GiB` | 本机 Oracle 25 **`7.63–8.19 GiB`** / Docker CE 25 **`9.71 GB`** | 远低于估算上限 |
| **启动耗时（冷建表 / 热重启）** | 5 服务 `0.82–1.85 s` 各自启动 | — | 冷启（含 74 表建表 + 校验）**`4.609 s`** / 热重启 **`2.819 s`** | 单进程统一就绪 |
| **日常增量编译 & 单测（Gradle 9.6.1）** | Maven 无根 Reactor 串行装库 | 秒级 | 改单文件 `:waves-inventory:test` **`2.2 s`**（Gradle 报告 `1s`） | 提速显著 |

---

## 二、试点范围与关键架构适配

### 2.1 模块拓扑（14 个 Gradle 子模块，零 `pom.xml` 改动）

```text
waves-projects (Gradle 9.6.1 Wrapper, JDK 25 运行 / 字节码目标 21)
├── :waves-common
├── :waves-logging-starter
├── :waves-eventing
├── :clients:{base,goods,inventory,logistics,settlement}-client
├── :waves-inventory / :waves-purchase / :waves-transfer / :waves-logistics / :waves-settlement
└── :waves-supply-chain   # 薄壳启动模块（仅 Gradle，无 pom.xml；聚合 5 域打单一 JAR / Native）
```

### 2.2 实施的最小化兼容改造

| 改造项 | 涉及文件 | 说明 |
| --- | --- | --- |
| **Bean 名冲突消除** | `waves-inventory/.../AggregateLockRegistry.kt`、`waves-transfer/.../AggregateLockRegistry.kt` | 全量扫描 5 域唯一重名 Spring Bean：`@Component` → `@Component("inventoryAggregateLockRegistry")` / `@Component("transferAggregateLockRegistry")`，100% 兼容 Maven 与独立启动。 |
| **DLT 多消费组白名单** | `waves-eventing/.../dlt/DltArchiveProperties.kt`、`DltArchiveListener.kt`、`DltArchiveAutoConfiguration.kt`、`DltArchiveAndReplayTest.kt` | 新增向后兼容的 `allowedConsumerGroups: List<String>`（空时退化为仅匹配 `consumerGroup` / `spring.kafka.consumer.group-id`），支持单进程归档 `waves-inventory`、`waves-transfer`、`waves-settlement` 三个消费组死信并过滤其他域（如 `waves-order`）。 |
| **五域 Flyway 独立历史表** | `waves-supply-chain/.../SupplyChainFlywayConfiguration.kt` | 复用单 PostgreSQL 库（65 张业务表零重名、38 个 `JpaRepository` 与 `@Entity` 零重名），primary 跑 `waves-inventory`（`flyway_inventory_schema_history`），策略依次迁移 `purchase` / `transfer` / `logistics` / `settlement` 各自独立历史表（`baselineVersion=0`），`waves-eventing` 继续管理 `flyway_outbox_schema_history` 与 `flyway_dlt_schema_history`。 |
| **领域库 JAR 配置隔离** | 5 个业务域 `build.gradle.kts` | `tasks.named<Jar>("jar")` 排除 `application*.properties` / `application*.yml`，保证合并后 classpath 仅存在 `waves-supply-chain` 的单一配置源（单测已断言 `getResources("application.properties")` 数量为 1），同时不影响各域独立单测。 |
| **域内 Feign 回环调用** | `waves-supply-chain/src/main/resources/application*.properties` | `inventory.service.url` / `logistics.service.url` / `settlement.service.url` 指向 `http://127.0.0.1:${server.port}`（容器 `db` profile 为 `8080`）；外部域（`goods` / `base` / `order`）仍指向独立服务域名 `:8080`。 |
| **Gradle / Native 双轨适配** | `waves-supply-chain/build.gradle.kts`、`Dockerfile`、`Dockerfile.native` | 插件顺序固定 Kotlin 在前、`spring-boot` 与 `graalvm-native` 在后；支持 `-PnativeAotProfiles` / `-PnativeQuickBuild` / `-PnativeParallelism` / `-PnativeMaxHeap`；Dockerfile 预置 Gradle 依赖预热缓存层。 |

---

## 三、实测基准数据明细

> 宿主机环境：16 核 / 46 GiB RAM（构建期间可用约 14 GiB）/ Oracle GraalVM `25.6.5.1-graal` (`25.0.5.1`) / Gradle `9.6.1` / Docker CE `ghcr.io/graalvm/native-image-community:25` (`25.0.2+10`) + `oraclelinux:9-slim`。

### 3.1 JVM 构建与增量编译耗时

| 场景 | 命令 / 范围 | 耗时 | 产出 / 备注 |
| --- | --- | ---: | --- |
| **Gradle 冷构建（无 Daemon / 无 Cache）** | `./gradlew --no-daemon --no-build-cache clean :waves-supply-chain:bootJar` | **`63.1 s`**（Gradle `1m 2s`） | 含 `processAot`（扫描 38 个 JPA Repo），产出单一 `97 MB` fat JAR |
| **Gradle 全量 14 模块单测 + JaCoCo** | `./gradlew test jacocoTestReport` | **`65.6 s`**（Gradle `1m 5s`） | **651 / 651 通过**（0 fail / 0 err / 0 skip），全模块达标 |
| **Gradle 增量改单文件 + 单测 + `bootJar`** | 改 `WarehouseService.kt` 后跑 `:waves-inventory:test :waves-supply-chain:bootJar` | **`16.8 s`**（Gradle `16s`） | 含 `processAot` 重跑（约 `10 s`）；8 executed, 34 up-to-date |
| **Gradle 增量改单文件 + 仅单测** | 改 `WarehouseService.kt`（注释）后跑 `:waves-inventory:test` | **`2.2 s`**（Gradle `1s`） | 1 executed, 17 up-to-date |
| **Maven 串行回归基线（对比参考）** | 5 共享模块 `install -DskipTests` + `inventory` / `transfer` `test` | **`139.2 s`** | 仅跑 2 个域（168 测试），已超过 Gradle 跑完 14 模块全部 651 测试总耗时的 2 倍 |

### 3.2 14 模块单元测试与 JaCoCo 覆盖率

| 模块 | 测试数（Gradle） | 行覆盖 | 分支覆盖 | CI 门禁 |
| --- | ---: | ---: | ---: | :--- |
| `clients/base-client` | 8 | 94.6% (35/37) | - | — |
| `clients/goods-client` | 6 | 90.0% (18/20) | - | — |
| `clients/inventory-client` | 8 | 94.1% (64/68) | - | — |
| `clients/logistics-client` | 5 | 65.7% (23/35) | - | — |
| `clients/settlement-client` | 5 | 96.3% (26/27) | - | — |
| `waves-common` | 94 | 74.6% (1619/2170) | 64.1% (588/918) | ✅ 达标 (≥57%) |
| `waves-logging-starter` | 24 | 95.3% (655/687) | 68.8% (377/548) | ✅ 达标 (≥93%) |
| `waves-eventing` *(含新增 Kafka Serde Hint 后)* | 32 | 88.5% (862/974) | 56.1% (240/428) | ✅ 达标 (≥85%) |
| `waves-inventory` | 118 | 84.8% (5455/6434) | 64.9% (1549/2387) | ✅ 达标 (≥76%) |
| `waves-purchase` | 214 | 93.6% (2252/2407) | 88.5% (605/684) | ✅ 达标 (≥78%) |
| `waves-transfer` | 50 | 77.5% (1381/1782) | 54.7% (347/634) | ✅ 达标 (≥74%) |
| `waves-logistics` | 62 | 86.9% (794/914) | 76.2% (192/252) | ✅ 达标 (≥82%) |
| `waves-settlement` | 20 | 83.0% (1337/1610) | 53.3% (290/544) | ✅ 达标 (≥73%) |
| `waves-supply-chain` *(含新增 `java.sql.Types` Hint 后)* | 5 | 92.5% (49/53) | 66.7% (4/6) | — |
| **合计** | **651 / 651** | — | — | **全部达标** |

### 3.3 GraalVM 25 Native 编译对比（`-Ob` vs `-Os` vs Docker CE 25）

| 构建形态 | 工具链 | Gradle 总耗时 | `native-image` 耗时 | 峰值 RSS | CPU Load | 二进制 / 镜像体积 | Code Area / Image Heap |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| **本机 `-Ob`（Quick Build）** | Oracle GraalVM 25.0.5.1 | `3m 14s` | `2m 43s` | **`8.68 GiB`** | 9.64 | 可执行 **`157.19 MiB`** *(+~4.1 MiB `.so`)* | `74.93 MiB` / `81.31 MiB` |
| **本机 `-Os`（首轮）** | Oracle GraalVM 25.0.5.1 | `3m 09s` | `2m 58s` | **`7.63 GiB`** | 10.20 | 可执行 **`125.38 MiB`** *(+~4.1 MiB `.so`)* | `48.85 MiB` / `75.56 MiB` |
| **本机 `-Os`（含 `java.sql.Types` 提示）** | Oracle GraalVM 25.0.5.1 | — | `3m 01s` | **`8.19 GiB`** | 9.88 | 可执行 **`125.38 MiB`** | — |
| **Docker `-Os`（最终镜像）** | GraalVM CE 25.0.2+10 | `587.03 s` *(含无 BuildKit 首次拉包)* | **`2m 53s`** | **`9.71 GB`** | 9.93 | **镜像 `291 MB`** *(198.09 MB total image / 183.05 MB file)* | `82.27 MB` / `100.27 MB` |

> **实测发现：`-Ob` 并非必选项**。在 16 核机器上，五合一场景下 `-Ob` 仅比 `-Os` 快 **`15 秒`**（`2m 43s` vs `2m 58s`，主要差在 `[6/8] Compiling methods`：`34.9s` vs `48.7s`），却使可执行文件增大 **`+31.8 MiB`**（`+25.4%`）、峰值 RSS 增加 **`+1.05 GiB`**。因此无论生产还是本地调试，均建议默认使用 **`-Os`**。

### 3.4 Docker + PostgreSQL 16 实运行验证（`mem_limit: 256m`, `NATIVE_OPTS="-Xmx128m"`）

- **数据库迁移与 Schema 校验**：
  - `information_schema.tables` 共 **`74` 张 `public` 表**（65 张五域业务表 + `outbox_event` + `dead_letter_event` + 7 张 `flyway_*_schema_history`）。
  - 各流成功记录与最高版本：`inventory` `8/v8`、`purchase` `4/v3`（含 baseline 0）、`transfer` `6/v5`、`logistics` `3/v2`、`settlement` `4/v3`、`outbox` `2/v1`、`dlt` `2/v1`。
  - Hibernate `6.6.5.Final` `ddl-auto=validate` 一次通过，`Initialized JPA EntityManagerFactory for persistence unit 'default'`。
- **启动速度与健康检查**：
  - 首次冷启动（含执行全部 23 个 SQL 迁移 + JPA 校验）：**`4.609 s`**（容器 6s 内 health `200 UP`）。
  - 容器热重启（7 条 Flyway 流全部 `executed=0`，幂等校验通过）：**`2.819 s`**（4s 内 health `200 UP`）。
- **五域端到端 HTTP + 进程内回环 Feign 冒烟（11/11 全过）**：
  - Inventory：`POST /api/warehouse`（`WH-PILOT-FROM`、`WH-PILOT-TO`）+ `GET /api/warehouse` → 均 `HTTP=200, code=200`
  - Purchase：`POST /api/supplier`（`SUP-PILOT-1`）+ `GET /api/supplier` → 均 `HTTP=200, code=200`
  - Transfer：`POST /api/transfer-plan`（`TP-PILOT-1`）+ **`POST /api/transfer-order`（`TO-PILOT-1`，实触发 `InventoryFeignClient.getWarehouseByCode` 回环调用 `http://127.0.0.1:8080/api/warehouse/code/*` 两次）** → 均 `HTTP=200, code=200`
  - Logistics：`POST /api/logistics-channel`（`CH-PILOT-1`）+ `GET /api/logistics-channel` → 均 `HTTP=200, code=200`
  - Settlement：`GET /api/settlement-order` + `GET /api/settlement-item` → 均 `HTTP=200, code=200`
- **稳态内存与日志扫描**：
  - 冒烟请求后：`134.5 MiB / 256 MiB`（`52.55%`，CPU `0.35%`，29 PIDs）
  - 重启后：`141.6 MiB / 256 MiB`（`55.33%`，CPU `0.37%`，29 PIDs）
  - 全量日志关键词扫描（`MissingReflectionRegistrationError`、`KotlinReflectionInternalError`、`ClassCastException`、`OutOfMemoryError`、`unsupported protocol: resource`、`ClassNotFoundException`、`ERROR`、`Exception:`）：**`[CLEAN]` 零严重错误**。

### 3.5 Maven 与 CI 脚本非回归验证

- `.github/scripts/tests/test_affected_modules.py`：**全部场景通过**。
- `.github/scripts/tests/test_jacoco_summary.py`：**全部场景通过**。
- Maven 回归（安装 5 个共享模块后执行单测）：
  - `waves-bom` (`0.43s`)、`waves-common` (`22.08s`)、`waves-logging-starter` (`13.61s`)、`waves-eventing` (`16.02s`；含测试 `install` 为 `27.36s`，**32/32 通过**)、`clients` (`12.83s`)
  - `waves-inventory` `test -DexcludedGroups=integration`：`37.64s`（**118/118 通过**）
  - `waves-transfer` `test -DexcludedGroups=integration`：`28.37s`（**50/50 通过**）

---

## 四、试点踩坑与全量迁移建议优化项

1. **`-Xjsr305=strict` 与 Maven BOM 的隐性差异**：`waves-bom/pom.xml` 把 `-Xjsr305=strict` 放在 `<pluginManagement>` 中，下游通过 `<scope>import</scope>` 并不继承，故 Maven 实际未开启严格 JSR-305；Gradle 若全局打开，会导致 Spring Kafka `ConsumerProperties.groupId`（`@Nullable` getter + `@NonNullApi` setter）被推导为只读 `val`。本次已在根 `build.gradle.kts` 去除 `-Xjsr305=strict` 与 Maven 实际行为对齐。
2. **Gradle 9 测试运行器显式依赖**：Gradle 9 要求 `useJUnitPlatform()` 显式声明 `testRuntimeOnly("org.junit.platform:junit-platform-launcher")`，且 `waves-logging-starter` 单测需显式声明 `testImplementation(libs.spring.kafka)`。
3. **GraalVM Reachability Metadata `1.0.23`（`native-gradle-plugin:1.1.21`）两处缺失/条件问题**：
   - `hibernate-core 6.6.0.Final` 元数据缺少 `java.sql.Types` 字段反射，已补入 `SupplyChainRuntimeHints`（全量迁移时建议下沉至 `WavesCommonRuntimeHints` 或共享 JPA 配置，惠及 `waves-trade` 与 `waves-stats`）。
   - `kafka-clients 4.2.1` 元数据将 `StringSerializer`、`StringDeserializer`、`ByteArraySerializer`、`ByteArrayDeserializer` 挂在 `typeReached: KafkaConsumer/Utils` 条件下，导致 GraalVM CE 25.0.2 在启动绑定 `KafkaProperties` 时抛 `ClassNotFoundException`。已无条件补入 `WavesEventingRuntimeHints`（带单测），全站所有 Kafka 服务均受益。
4. **AOT 阶段 `@ConditionalOnProperty` 固化提醒**：实测在无 Kafka 的纯 DB 探测中传入 `WAVES_EVENTING_DLT_ARCHIVE_ENABLED=false` 时，`dlt-archiver-waves-supply-chain` 容器仍会启动（因为 `db` profile 构建期固化为 `true`），符合 `AGENTS.md` Pitfall #2 预期；若未来需运行期开关 DLT 归档，应在 `DltArchiveListenerLifecycle` 内部门控而非仅靠 `@ConditionalOnProperty`。
5. **建议全量迁移时将 `graalvm-native` / `processAot` 门控到 `-Pnative`**：试点发现 `bootJar` 会默认触发 `processAot`（额外增加约 `10 s`）。全量迁移时可将 `processAot` 仅在 `-Pnative` 时挂载，预计日常增量 `bootJar` 可从 **`16.8 s` 压到 `~4–6 s`**。
6. **GitHub Actions `ubuntu-latest`（4C / 16 GiB）内存余量评估**：五合一在 Docker CE 25 `-Os` 下峰值 RSS 为 **`9.71 GB`**（默认 16 线程 / 28.45 GB 可见内存）。在 16 GiB Runner 上虽未越线，但建议 CI 中显式配置 `-PnativeMaxHeap=10g -PnativeParallelism=4`，并启用 BuildKit 缓存挂载或 `gradle/actions/setup-gradle` 缓存，消除冷构建下载开销。
7. **Spring `native-image.properties` 废弃参数警告**：GraalVM 25 下 `native-image` 会打印 12 条关于 `--no-fallback`、`--report-unsupported-elements-at-runtime`、`--install-exit-handlers`、`--enable-http/https` 的废弃警告（均来自 Spring 3.4.2 / Spring AOT 上游），不影响构建与运行，待未来升级 Spring Boot 3.5+/4.0 时自然消除。

---

## 五、待用户确认的全量迁移后续清单

待确认本报告后，可按以下顺序推进全量迁移：

1. **Gradle 全仓接入**：补齐 `waves-auth`、`waves-base`、`waves-goods`、`waves-order`、`waves-gateway`、`waves-task`、`waves-stats`、`waves-demo`、`waves-test` 及 `waves-order-sync`（同步执行更名 **`waves-connector`**）的 `build.gradle.kts`；将 `java.sql.Types` 反射提示下沉共享层，并将 `processAot` 门控至 `-Pnative`。
2. **交易二合一 `waves-trade`**：按本次 `waves-supply-chain` 同款薄壳模式合并 `waves-goods + waves-order`（预估镜像 `~280 MB`、内存 `~110–130 MiB`）。
3. **网关路由、数据库建库与 Compose/Helm 切流**：更新 `waves-gateway` 路由指向 `waves-supply-chain:8080` 与 `waves-trade:8080`，更新 `db/init/`、`deploy/docker-compose*.yml` 与 Helm Chart。
4. **CI 与差异化发布流水线切换**：切换 `.github/workflows/ci.yml` 到 Gradle（或双轨过渡期并行校验），并按评估文档方案二改造 `.github/workflows/release-images.yml` 与 Helm Chart 按服务锁定 `image.tag` / digest。
