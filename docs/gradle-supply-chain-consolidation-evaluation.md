# Gradle 迁移与供应链服务合并（模块化单体）可行性评估

> 评估日期：2026-12-29
>
> 定位：架构与构建性能优化可行性评估（粗略估算与技术路线研判，暂不含实施变更）
>
> 关联参考：[`native-image-migration-guide.md`](native-image-migration-guide.md) | [`roadmap.md`](roadmap.md)

---

## 一、核心结论速览

| 议题 | 结论 | 核心依据 |
| --- | --- | --- |
| **Maven 迁移 Gradle** | **强烈推荐（针对日常开发与 JVM 构建）** | 常驻 Daemon + Kotlin 增量编译（IC）+ Build Cache + 子模块 `project(":...")` 直连，日常编译、单测、打 JAR 可提速 **2x–4x**（增量可达秒级）；但对**单个** GraalVM Native Image 的编译几乎不提速（主要耗时在 `native-image` 阶段）。 |
| **合并供应链服务（采购 + 调拨 + 库存）打单个 Native 镜像** | **可行，投入产出比高** | 本机（16 核 / 62 GiB RAM）使用 GraalVM CE 25 `-Os` 预计 **`2m 15s – 3m 00s`** 内可打出单个 Native 镜像；将原来 3 次合计 **~7–9 分钟**的构建时间压成 1 次，并同步减少镜像总体积与运行期总内存。 |
| **GraalVM 25 Layered Native Images（底座复用）** | **暂不建议生产落地** | 虽与 Docker 分层理念一致（`-H:LayerCreate` / `-H:LayerUse`），但仍属重度实验性特性，Spring Boot 3.4 / Hibernate / OpenFeign / Kotlin 生态尚未打通，踩坑成本远高于合并服务。 |

---

## 二、当前构建瓶颈诊断（基于仓库实测数据）

### 2.1 日常编译 / 普通 JAR 打包慢的根因

1. **无根 Reactor 聚合**：根目录没有 `pom.xml`，修改共享模块（`waves-bom`、`waves-common`、`waves-logging-starter`、`waves-eventing`、`clients/*`）后，本地需循环冷启动 `./mvnw -f "$m/pom.xml" install -DskipTests` 安装到 `~/.m2`（CI 已用 `.ci/pom.xml` + `mvnd` 缓解，但本地仍受限于多独立 POM）。
2. **`kotlin-maven-plugin` 增量能力弱**：缺乏 Gradle 级别的细粒度增量编译（IC）、任务输出缓存（Build Cache）和跨子模块依赖直连，容易触发不必要的全量编译与重新打包。

### 2.2 Native Image 构建慢的根因

根据 [`native-image-migration-guide.md`](native-image-migration-guide.md) 的实测记录：

- 试点服务 `waves-logistics` 仅 **40 个 `.kt` 文件 / 3,496 行**，在 Oracle GraalVM 25.0.5.1 `-Os` 下单次 `native-image` 编译仍耗时 **`1m 50s`**、峰值 RSS 达 **`7.63 GiB`**；叠加 Docker 构建链路（Maven 编译 + AOT + `native-image`），单服务构建总耗时通常在 **~2.5–3 分钟**。
- **核心规律：GraalVM Native 编译耗时主要由“框架固定底噪”决定，而不是业务代码行数。**
  当前各业务服务几乎 100% 共享同一套重量级依赖栈：Spring Boot Web + Tomcat + Hibernate/JPA + PostgreSQL + Flyway + Kafka / `waves-eventing` + OpenFeign + Jackson + `kotlin-reflect`。拆成 3 个独立服务意味着这套框架底噪要被静态分析与 `-Os` 编译**重复执行 3 遍**。

### 2.3 供应链三模块代码规模实测

> 注：统计口径为各模块 `src/` 下全部 `.kt` 文件（含测试代码，仓库内无 `.java` 文件）。

| 模块 | `.kt` 文件数 | 总行数（含测试） | 现状 Native 镜像体积 | 现状稳态内存（/256MiB） |
| --- | ---: | ---: | ---: | ---: |
| `waves-inventory` | 168 | 18,715 | `279.2 MB` | `130.0 MiB` |
| `waves-purchase` | 81 | 11,641 | `274.0 MB` | `93.8 MiB` |
| `waves-transfer` | 40 | 5,897 | `273.3 MB` | `97.8 MiB` |
| **三者合计** | **289** | **36,253** | **`826.5 MB`** | **`321.6 MiB`** |

三者合计约 3.6 万行（主代码量更小），相对于 Spring + Hibernate + Kafka 的字节码体量，新增业务类对 `native-image` 的边际开销很低。

---

## 三、方案评估：Gradle 化与供应链服务合并

### 3.1 Gradle 迁移的收益与边界

- **显著提速的部分（JVM 开发链路）**：
  - 常驻 Gradle Daemon 消除每次命令的 JVM 冷启动开销。
  - Kotlin 增量编译 + Local/Remote Build Cache，单文件改动编译与单测反馈降至**秒级**。
  - 子模块间直接依赖 `project(":waves-common")` / `project(":clients:inventory-client")`，不再依赖本地 `~/.m2` 的 `install` 顺序。
  - 全仓 JVM 打包与测试并行调度通常可快 **2x–4x**。
- **几乎不提速的部分（单个 Native 构建）**：
  - Maven（`native-maven-plugin`）与 Gradle（`org.graalvm.buildtools.native`）最终调用的是同一个 GraalVM `native-image` 编译器。
  - 换 Gradle 顶多省去前面 Maven/AOT 准备阶段的 ~15–30 秒，无法压缩 `native-image` 本体 ~1m 50s 的静态分析与代码生成耗时。

### 3.2 合并供应链服务对比估算（本机 16 核 / 62 GiB RAM）

合并后框架底噪只需编译 **1 遍**，多出的几十个 Entity / Controller / Service 通常仅让单次 `native-image` 耗时比单服务增加 **15%–35%（约 +20–45 秒）**。

| 维度 | 拆 3 个服务（现状） | 合并为 1 个供应链服务（粗略估算） |
| --- | --- | --- |
| **总 Native 构建耗时（顺序）** | ~7–9 分钟（3 次） | **`~2m 15s – 3m 00s`（1 次）** |
| **Native 镜像总体积** | `826.5 MB`（~275 MB × 3） | **`~300–330 MB`** |
| **运行期稳态总内存** | `321.6 MiB`（3 个容器） | **`~130–160 MiB`**（1 个容器） |
| **编译期峰值内存** | ~7.6 GiB / 次 | **`~9–11 GiB`** |

> [!NOTE]
> **本机 vs CI 环境差异**：
> - **本机开发环境**（16 核 / 62 GiB RAM）：峰值 ~9–11 GiB 完全无内存压力，预计可稳定压在 3 分钟左右。
> - **GitHub Actions `ubuntu-latest`**（4 核 / 16 GiB RAM）：CPU 核心较少且内存上限紧，合并后单次 Native 编译预计 **`4–6 分钟`**，需重点关注峰值内存是否逼近 16 GiB 红线（必要时配置 `-J-Xmx` 并限制 `native-image` 并行度）。

---

## 四、为什么暂不采用 GraalVM Layered Native Images（底座复用）

### 4.1 传统 Native Image 为何无法像 Docker 一样复用底座

- Docker 镜像分层是**文件系统级叠加**，只要下层文件不变即可直接命中缓存。
- 传统 GraalVM Native Image 基于**封闭世界假设（Closed-World Assumption）**进行全局静态分析与优化：编译器必须同时看到“框架底座 + 业务代码”的全部字节码，才能决定类裁剪、方法内联与去虚化决策。改动哪怕一行业务代码，全局可达性图也可能变化，因此无法直接切出可复用的静态二进制底座。

### 4.2 GraalVM 25 的实验性方案：Layered Native Images

GraalVM 25 引入了分层原生镜像（思路与 Docker 层类似）：

1. **底座层（`-H:LayerCreate=base.nil,...`）**：对 JDK 与公共依赖执行开放世界分析，预编译为 `.nil` 共享层。
2. **业务层（`-H:LayerUse=base.nil`）**：导入底座层，仅增量分析与编译业务代码生成最终产物。

### 4.3 现阶段不建议直接落地的 3 个原因

1. **重度实验性状态（Experimental）**：必须启用 `-H:+UnlockExperimentalVMOptions`，CLI 参数语法与构建工具插件（Gradle/Maven）DSL 仍在快速演进（如环境 OS/arch/JDK 版本须严格一一对应，且 Gradle Configuration Cache 等集成仍有兼容性问题）。
2. **Spring Boot 生态尚未正式打通**：当前项目栈包含 Spring Boot 3.4 + Kotlin 2.1.20 + Hibernate/JPA + OpenFeign + Kafka + `kotlin-reflect`，高度依赖封闭世界下的 Spring AOT 与 `Feature` 钩子。硬拆为“开放世界底座 + 封闭世界业务层”极易引发编译期冲突或运行期 `MissingReflectionRegistrationError`、类初始化顺序异常。
3. **体积与内存收益不如合并服务**：为支持上层业务任意调用，底座层无法激进裁剪；同时若仍拆成 3 个独立容器运行，运行期依旧存在 3 份进程、数据库连接池、Kafka 客户端与监控组件开销。

> [!TIP]
> **本地自测提速小技巧**：在非正式发版的本地 Native 逻辑验证场景，可将构建参数临时从 `-Os` 切换为 **`-Ob`（Quick Build 模式）**，关闭激进优化通常能让单次 `native-image` 编译再快 **30%–50%**（代价是二进制体积更大，不用于正式发布镜像）。

---

## 五、推荐落地形态与关键改造点

### 5.1 推荐结构：Gradle 模块化单体（Modular Monolith）

不建议把代码粗暴揉进同一个目录，而是采用**逻辑拆分、物理合并**的模块化单体：

```text
waves-supply-chain (Gradle 多模块)
├── :supply-chain:inventory   # 库存域库模块（保留领域边界与独立单测）
├── :supply-chain:purchase    # 采购域库模块（保留领域边界与独立单测）
├── :supply-chain:transfer    # 调拨域库模块（保留 DDD 三聚合边界与独立单测）
├── :supply-chain:logistics   # 物流域库模块（保留领域边界与独立单测）
├── :supply-chain:settlement  # 结算域库模块（保留领域边界与独立单测）
└── :waves-supply-chain-app   # 薄壳启动模块（聚合装配、打单一 JAR / Native 镜像）
```

该结构同时保留了三个优势：
- **领域边界清晰**：各业务域仍为独立子模块，防止无序耦合，未来如有需要可低成本重新拆回独立服务。
- **增量编译高效**：改单一子模块时 Gradle 仅重编受影响子模块与薄壳入口。
- **构建/运行去重**：最终只产出 1 个 JAR / 1 个 Native 镜像，只编译 1 遍框架底噪。

### 5.2 四大关键改造点与风险对策

| 改造点 | 风险 / 现状 | 建议对策 |
| --- | --- | --- |
| **1. Flyway 迁移与数据库隔离** | 三个服务各自维护 `db/migration/<service>/V1__...`，直接合并会导致版本号与历史表冲突；`waves-eventing` 的 Outbox / DLT 表目前每服务一份。 | 方案 A：独立 PostgreSQL schema（如 `purchase` / `inventory` / `transfer`）+ 各自 `Flyway` 实例与独立 `flyway_schema_history`；方案 B：统一合流重排版本号并明确 Outbox/DLT 表共库或分 schema。 |
| **2. Spring 配置 / 权限 / 路由收口** | `application*.yml`、`BasePermissionProvider`、Kafka `group-id`、`*NativeConfiguration` 及 `waves-gateway` 路由均按 3 个独立服务配置。 | 统一汇总到 `:waves-supply-chain-app`（合并各域 `RuntimeHints` 与权限枚举、保持各域 Kafka 消费组独立或按约定规范命名），更新 `waves-gateway` 将采购/库存/调拨路由指向同一容器 `:8080`。 |
| **3. 域内跨模块同步调用** | `transfer -> inventory`、`purchase -> inventory` 现状经由 `clients/inventory-client` 走 OpenFeign HTTP 调用。 | 初期可保留 Feign（最小改动，指向本地回环地址），后续再按需演进为进程内接口调用以消除序列化与网络开销。 |
| **4. Gradle / JDK 25 / Kotlin 工具链** | 当前 [`waves-bom/pom.xml`](../waves-bom/pom.xml) 要求 JDK 25 运行、字节码目标保持 21 以兼容 Kotlin 2.1.20，并需配合 GraalVM CE 25 构建 Native。 | 试点验证 Gradle 9.x + Kotlin 2.1.20 + Java Toolchain（字节码目标 21 + GraalVM 25 Native）及 `org.graalvm.buildtools.native` 插件兼容性；同步确认 [`deploy/docker/Dockerfile.native-base`](../deploy/docker/Dockerfile.native-base) 的缓存策略迁移。 |

---

## 六、已确认的全站服务分区与双轨形态规划

在前述评估基础上，结合各服务依赖拓扑、变动频率与生态特性，已确认以下全站服务分区与 JVM JAR / GraalVM Native 双轨形态规划。

### 6.1 最终部署拓扑总表

| 部署单元 | 端口 | 包含模块 | 运行形态 | 定位与决策依据 |
| --- | :---: | --- | :---: | --- |
| `waves-gateway` | 8080 | 网关 | **JAR** | API 网关、路由转发与统一会话鉴权（WebFlux/Netty，保持 JAR 最稳） |
| `waves-task` | 8091 | 异步任务 / 导入导出 | **JAR** | 承载 `poi-ooxml` 与 `@SheetModel` 重反射，保持 JAR |
| `waves-connector` *(原 `waves-order-sync`)* | 8090 | 第三方外部平台连接器（`sync-spi` + `medusa` / `amazon` / `mock`） | **JAR** | 面向第三方外部平台的 SPI 插件化适配器；高频扩展且涉及多平台 SDK/JSONB，跑 JAR 迭代成本最低 |
| `waves-auth` | 8092 | 认证与 RBAC 权限中心 | **Native** | 独立部署、改动极低频，保持 Native 可省 ~400 MiB 常驻内存（~88 MiB vs ~492 MiB） |
| `waves-base` | 8084 | 基础主数据（字典、多店铺、汇率） | **Native** | 独立部署、零业务依赖、极低频变动，避免被业务发版/重启牵连；保持 Native |
| `waves-trade` *(新合并)* | 待定 | `waves-goods` + `waves-order`（109 `.kt` / 11,172 行） | **Native** | 交易核心；商品与订单履约高频内聚，本机 `-Os` 预计 **`~2m 00s – 2m 30s`** |
| `waves-supply-chain` *(新合并)* | 待定 | `waves-inventory` + `waves-purchase` + `waves-transfer` + `waves-logistics` + `waves-settlement`（384 `.kt` / 44,710 行） | **Native** | 供应链与业财核心；5 个同构服务合一消除 4 份框架底噪，本机 `-Os` 预计 **`~2m 30s – 3m 30s`** |
| `waves-stats` | 8089 | 经营统计读模型 | **Native** | 独立 CQRS 读模型（Kafka + PG + Redis），与交易写库隔离，本机 `-Os` 预计 **`~2m 00s`** |
| `waves-demo` | 8093 | 演示与全链路压测器 | **JAR（按需启停）** | 独立叠加编排，不参与核心发版 |

### 6.2 合并前后收益总览

- **常驻后端服务数**：`13` → **`8`**；**Native 镜像总数**：`11` → **`5`**。
  其中 `waves-auth` 与 `waves-base` 极低频变动、CI/Docker 层常年命中缓存，日常高频重编的 Native 服务仅剩 `waves-trade`、`waves-supply-chain`、`waves-stats` **3 个**。
- **供应链五合一（`inv + pur + trans + logis + settlement`）**：
  - 镜像总体积：`1,370.7 MB` → 预计 **`~310–350 MB`**（净省 **~1 GB**）。
  - 稳态总内存：`509.5 MiB` → 预计 **`~160–200 MiB`**。
- **交易二合一（`goods + order`）**：
  - 镜像总体积：`546.2 MB` → 预计 **`~285–310 MB`**。
  - 稳态总内存：`169.7 MiB` → 预计 **`~120–140 MiB`**。

### 6.3 `waves-order-sync` 更名结论

当前 `waves-order-sync` 已演进为多平台 SPI 架构（拉单、刊登、库存上报、回写履约），已拍板更名为 **`waves-connector`**。候选比对留档如下：

| 候选名称 | 状态 | 特点与适配度 |
| --- | :---: | --- |
| **`waves-connector`** | **已选定** | 突出第三方外部平台连接器/适配器定位，边界清晰 |
| `waves-channel-hub` | 未采纳 | 与 [`phase3-step5-channel-hub-plan.md`](phase3-step5-channel-hub-plan.md) 术语一致，偏“集成中枢”语义 |
| `waves-channel` | 未采纳 | 命名简短，与 `waves-goods` / `waves-order` / `waves-trade` 域命名风格统一 |
| `waves-integration` | 未采纳 | 偏企业集成层语义，略偏通用 |

---

## 七、已确认的差异化发布方案（CI/CD + Helm GitOps）

### 7.1 现状问题

当前 [`.github/workflows/release-images.yml`](../.github/workflows/release-images.yml) 在推送 `v*` tag 时会无条件全量构建全部服务。根本原因在于 Helm Chart 通过统一的 `global.image.tag` 绑定了所有服务的镜像版本——哪怕只修改了一个服务，若不重打其余服务，部署时就会因缺失新 tag 出现 `ImagePullBackOff`。

### 7.2 选定方案（方案二：差异构建 + Helm 按服务锁定版本）

采用最彻底的 GitOps 差异发布模式：

1. **差异计算**：在 tag 发布流程中复用现有 [`.github/scripts/affected-modules.py`](../.github/scripts/affected-modules.py)，以“上一个正式 tag → 当前 tag”为区间计算真正受影响的服务集合（含共享模块传递依赖闭包）。
2. **按需构建与推送**：仅对受影响的服务执行 `docker build` 与 `docker push`（打当前版本 tag 或产出精确 digest）；未改动的服务完全跳过编译，也不推送冗余 tag。
3. **Helm Chart 版本合并**：打包 Helm Chart 时，以**上一版已发布 Chart 的 `values.yaml`** 为基线，仅覆盖更新本次有改动服务的 `services.<svc>.image.tag`（或 `@sha256:...` digest），未改动服务保留原有版本。
4. **核心收益**：CI 仅编译改动服务（配合合并后 8 个常驻单元大幅削减耗时与 Runner 消耗）；Flux CD 升级 k3s 时未改动服务的 Deployment Spec 保持不变，**不会触发无关 Pod 滚动重启**。

### 7.3 必防边界与兜底机制

1. **非源码改动纳入触发**：除业务源码与共享模块（`waves-bom`、`waves-common`、`waves-logging-starter`、`waves-eventing`、`clients/*`）外，差异检测必须覆盖 `db/migration/<svc>/`（被 `Dockerfile.native` 直接 `COPY` 进镜像）、`<svc>/Dockerfile*` 与 `deploy/docker/Dockerfile.*base`。
2. **保守全量回退**：首次发布、找不到上一个成功发布的基准 tag、或拉取上一版 Chart 基线失败时，自动回退为全量构建，防止发布残缺版本。
3. **手动全量重建开关**：在 `workflow_dispatch` 中新增 `force_rebuild_all: true` 参数，用于底层基础镜像（`oraclelinux:9-slim` / JDK / GraalVM）安全更新时的周期性全量刷新。

---

## 八、建议的渐进验证路径（Next Steps）

在不影响现有 Maven 与双轨构建的前提下，建议按 4 步做最小试点验证：

1. **Gradle 最小骨架验证**：挑选共享模块 + 1 个业务服务搭建 Gradle 9.x 多模块原型，确认 JDK 25 + Kotlin 2.1.20（target 21）+ Spring Boot 3.4.2 + JaCoCo 兼容，实测冷构建与改单文件的增量编译耗时。
2. **三合一薄壳 Native 实测**：在隔离分支组装 `purchase + inventory + transfer` 启动壳，分别实测本机（16C/62G）与 CI 环境在 **`-Os`** 与 **`-Ob`** 下的真实编译耗时、峰值 RSS 与产出镜像体积，核验是否稳定落在 **3 分钟内**。
3. **制定正式迁入方案**：实测收益达标后，再细化 Flyway/DB 隔离策略、Kafka 消费组、网关路由切流、`waves-order-sync` → `waves-connector` 重命名及回滚预案。
4. **差异化发布流水线改造**：调整 Helm `values.yaml` 支持按服务独立锁定 `image.tag` / digest，并在 `release-images.yml` 接入基于 `affected-modules.py` 的差异构建、上一版 Chart 基线合并脚本与全量回退兜底。
