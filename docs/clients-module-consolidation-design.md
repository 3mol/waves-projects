# waves-*-client 收敛到 clients 模块方案

> 状态：已确认并实施（方案 A，2026-11-02）
>
> 关联提案：`waves-*-client` 模块太多，收敛到统一的 `clients` 模块下管理，同时保持松耦合、可单独升级。

## 结论摘要

已采用 **方案 A：新增 `clients/` 聚合目录，把 4 个 client 移入 `clients/<service>-client/`；每个 client 仍然是独立 Maven 模块、独立 `artifactId`、独立版本号，`clients/pom.xml` 只做聚合，不产出聚合 jar，也不作为各 client 的 parent。**

这样能减少根目录堆积、统一 client 入口和构建方式，同时保留模块级的单独构建和单独升级能力。**不建议**把所有 client 合成一个 `waves-clients` jar：单个 jar 会让所有消费方被迫引入全部契约，任何 client 变更都可能牵动全部消费方，直接违背“可单独升级、松耦合”的诉求。

> 实施记录（2026-11-02）：目录迁移、聚合 POM、BOM 清理、Dockerfile 与文档更新已完成；`settlement-client` 暂保留；消费方继续显式声明 client 版本；Phase 5 尚未实施。

## 背景与目标

迁移前，仓库把每个服务的 Feign 契约放在根目录下的独立模块：

```text
waves-goods-client/
waves-inventory-client/
waves-logistics-client/
waves-settlement-client/
```

每个模块一个 `pom.xml`，各自提供 `@FeignClient` 接口和镜像服务端 DTO。随着服务数量增加，这种“一个 client 一个根目录”的方式会持续膨胀，并且 `Dockerfile.base`、本地构建文档、模块清单都要逐项维护。

本方案要解决的是 **client 模块的组织方式和升级方式**，不是 Feign 契约本身。

### 目标

1. **统一入口**：所有 client 收敛到 `clients/` 下，新增 client 不再占用仓库根目录。
2. **独立制品**：每个 client 仍产出独立 jar，消费方按需依赖，不引入“全量 client”依赖。
3. **独立升级**：每个 client 可单独改、单独构建、单独升版本，不必整体打包；本地构建中消费方可按自己的节奏采用。Docker 下服务间版本分叉需要制品仓库，见“独立升级边界”。
4. **低迁移风险**：尽量不改 `artifactId`、Java 包名、Feign 接口和消费方代码。
5. **构建可缓存**：Docker 构建继续按 client 分层；改一个 client 只影响它及其后的层（与当前 Docker 层链行为一致），不退回单层全量安装。

### 非目标

- 不合并 Feign 接口、DTO 或 Java 包。
- 不引入 Nexus/CI 发布体系（可作为后续阶段）。
- 不调整 `waves-common` 的共享模型边界。
- 不借机修改各服务的业务代码。

## 现状盘点

> 以下是迁移前（2026-11-02）的现状快照，用于解释方案背景。

### client 模块与消费方

| 目录 | Maven 坐标 | 当前版本 | Java 包 | 消费方 | Feign 方法数 |
|------|-----------|---------|---------|--------|-------------|
| `waves-goods-client` | `cc.miaooo:waves-goods-client` | `0.0.1-SNAPSHOT` | `cc.miaooo.waves.goods.client` | `waves-inventory`、`waves-order`、`waves-purchase`、`waves-task`、`waves-order-sync` | 5 |
| `waves-inventory-client` | `cc.miaooo:waves-inventory-client` | `0.0.1-SNAPSHOT` | `cc.miaooo.waves.inventory.client` | `waves-order`、`waves-purchase`、`waves-transfer` | 8 |
| `waves-logistics-client` | `cc.miaooo:waves-logistics-client` | `0.0.1-SNAPSHOT` | `cc.miaooo.waves.logistics.client` | `waves-order`、`waves-transfer` | 2 |
| `waves-settlement-client` | `cc.miaooo:waves-settlement-client` | `0.0.1-SNAPSHOT` | `cc.miaooo.waves.settlement.client` | 无 | 1 |

依赖关系：

```text
waves-goods-client     ← inventory / order / purchase / task / order-sync
waves-inventory-client ← order / purchase / transfer
waves-logistics-client ← order / transfer
waves-settlement-client ← （仓库内无消费方）
```

仓库内共 10 条“服务 → client”依赖边，全部集中在上面这些服务。

`waves-settlement-client` 是特例：结算模块设计文档曾计划由采购、物流、订单通过 Feign 调用结算，但当前跨模块链路走 Kafka 事件（`SettlementEventConsumer`），仓库内没有任何模块依赖它。它处于“设计预留但未接入”的状态。

### 当前构建与升级方式

- 仓库没有根 POM；每个模块独立构建。
- 每个 client 的 POM 都：
  - 导入 `waves-bom:1.0.0` 管理 Spring Cloud / Kotlin 依赖版本；
  - 显式依赖 `waves-common:0.0.1-SNAPSHOT`；
  - 复制同一套 Kotlin 编译插件配置。
- 消费方在 POM 中显式写死 `waves-*-client:0.0.1-SNAPSHOT`，并不依赖 BOM 提供 client 版本。
- `Dockerfile.base` 依次安装 `waves-bom`、`waves-common`、`waves-eventing` 和 4 个 client，每个模块独立 `COPY + RUN`，利用 Docker 层缓存。
- 本地开发文档要求先循环安装共享模块，再启动服务。
- 仓库当前没有 CI workflow，也没有 `distributionManagement` / 制品仓库发布配置。

### Feign 扫描方式

```kotlin
// inventory / order / purchase / transfer
@EnableFeignClients(basePackages = ["cc.miaooo.waves"])

// task / order-sync
@EnableFeignClients(basePackages = ["cc.miaooo.waves.goods.client"])
```

只要 Java 包名不变，client 目录怎么搬都不影响这些扫描配置。

### 现存问题

1. **根目录堆积**：4 个 client 占 4 个根目录，后续每加一个服务就多一个。
2. **POM 重复**：4 份几乎相同的 BOM 导入、依赖和 Kotlin 插件配置。
3. **版本信息失真**：`waves-bom` 中 4 个 client 条目的版本是 `${project.version}`（即 BOM 的 `1.0.0`），实际制品是 `0.0.1-SNAPSHOT`；消费方又全部显式写版本，导致 BOM 里的 client 条目实际没有被使用。
4. **“单独升级”没有形成规则**：虽然 Maven 允许不同版本共存，但当前所有 client 同版本、无发布流程，升级边界没有文档化。
5. **死代码/预留代码**：`waves-settlement-client` 无消费方，继续保留会增加维护成本。
6. **构建入口分散**：`Dockerfile.base`、README、QUICKSTART、PROJECT_SUMMARY、CLAUDE.md 都要逐个列 client。

## 设计约束

1. **坐标不变**：`artifactId` 保持 `waves-<service>-client`，Java 包名保持 `cc.miaooo.waves.<service>.client`。这样消费方 POM、`@EnableFeignClients`、import 全部不用改。
2. **制品边界不变**：每个 client 仍是独立 jar；`clients` 聚合模块不能被任何服务依赖。
3. **独立构建**：`clients/<service>-client` 必须能脱离聚合模块单独 `mvn install`。
4. **独立版本**：每个 client 自己声明 `<version>`，不继承聚合模块版本。
5. **不引入根 POM**：保持仓库现有“模块各自独立构建”的风格。
6. **保持 Docker 缓存粒度**：按 client 拆分 `COPY + RUN`，避免任何 client 变更都回到单层全量安装；同时接受 Docker 层链会重跑变更点之后的层。
7. **不跨 client 依赖**：client 只依赖 `waves-common` 和 OpenFeign，不互相依赖，也不依赖业务服务模块。

## 方案对比

| 方案 | 做法 | 根目录收敛 | 独立制品 | 独立版本/升级 | 消费方改动 | 迁移风险 |
|------|------|-----------|---------|--------------|-----------|---------|
| **A（推荐）** | `clients/` 聚合目录 + 每个 client 独立模块 | ✅ 4 → 1 | ✅ | ✅（模块级） | 无（坐标不变） | 低 |
| B | 单个 `waves-clients` 模块/单个 jar | ✅ 4 → 1 | ❌ | ❌ | 大（依赖变全量、版本整体升） | 中高 |
| C | 保持现状，只修 BOM 版本 | ❌ | ✅ | ⚠️ 仅版本号层面 | 无 | 最低 |
| D | 每个 client 拆成独立仓库 | ✅ | ✅ | ✅✅ | 中（仓库地址、发布） | 高 |

方案 A 的“独立升级”指模块/制品级：每个 client 独立构建、独立版本、独立演进。若要让不同服务在 Docker 中同时运行不同 client 版本，还需要制品仓库，见“当前阶段的‘独立升级’边界”。

### 为什么不选 B

单个 `clients` jar 看起来最“收敛”，但会带来结构性问题：

- 消费方依赖 `waves-clients` 就会把 4 个服务的契约全部拉进 classpath，哪怕只用 goods。
- 任何 client 改一行，所有消费方都拿到新 jar；版本只能整体升，无法做到“只升 goods-client”。
- 若要避免全量引入，最终还是得拆回多个 artifact，等于绕一圈回到方案 A。
- Java 包可以分，但 Maven 的升级边界由 artifact 决定，不由包决定。

### 为什么不选 D

拆仓库能获得最强的独立发布能力，但会引入跨仓库版本协调、代码评审、CI 凭据、发布流水线等成本。当前项目是单体仓库 + Docker 构建，收益不足以覆盖成本。等真正需要多团队独立发布时再考虑。

### 为什么 C 不够

C 只修版本号，不解决根目录堆积和 POM 重复，新增 client 仍然要改一圈文档和构建文件。

## 推荐方案（A）

### 目标目录

```text
clients/
├── pom.xml                       # 聚合 POM：packaging=pom，只列 modules
├── goods-client/
│   ├── pom.xml                   # cc.miaooo:waves-goods-client:0.0.1-SNAPSHOT
│   └── src/main/kotlin/cc/miaooo/waves/goods/client/...
├── inventory-client/
│   ├── pom.xml                   # cc.miaooo:waves-inventory-client:0.0.1-SNAPSHOT
│   └── src/main/kotlin/cc/miaooo/waves/inventory/client/...
├── logistics-client/
│   ├── pom.xml                   # cc.miaooo:waves-logistics-client:0.0.1-SNAPSHOT
│   └── src/main/kotlin/cc/miaooo/waves/logistics/client/...
└── settlement-client/
    ├── pom.xml                   # cc.miaooo:waves-settlement-client:0.0.1-SNAPSHOT
    └── src/main/kotlin/cc/miaooo/waves/settlement/client/...
```

对应关系：

| 旧路径 | 新路径 | Maven 坐标 |
|--------|--------|-----------|
| `waves-goods-client/` | `clients/goods-client/` | 不变 |
| `waves-inventory-client/` | `clients/inventory-client/` | 不变 |
| `waves-logistics-client/` | `clients/logistics-client/` | 不变 |
| `waves-settlement-client/` | `clients/settlement-client/` | 不变 |

### 聚合 POM

`clients/pom.xml` 只做 reactor 聚合，不声明 `<parent>`，不声明依赖：

```xml
<project xmlns="http://maven.apache.org/POM/4.0.0"
         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
         xsi:schemaLocation="http://maven.apache.org/POM/4.0.0 https://maven.apache.org/xsd/maven-4.0.0.xsd">
    <modelVersion>4.0.0</modelVersion>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-clients</artifactId>
    <version>0.0.1-SNAPSHOT</version>
    <packaging>pom</packaging>
    <name>waves-clients</name>

    <modules>
        <module>goods-client</module>
        <module>inventory-client</module>
        <module>logistics-client</module>
        <module>settlement-client</module>
    </modules>
</project>
```

每个子模块保留自己的 `pom.xml`，坐标、BOM 导入、`waves-common` 依赖都不变；各自的 `<version>` 仍显式声明，不继承聚合模块。子模块**不**继承 `waves-clients`，所以：

```bash
# 单独构建一个 client，不依赖聚合模块先安装
./mvnw -f clients/goods-client/pom.xml install -DskipTests

# 一次构建全部 client
./mvnw -f clients/pom.xml install -DskipTests

# 只构建 reactor 中的一个
./mvnw -f clients/pom.xml -pl goods-client install -DskipTests
```

### 关于 parent POM

可以进一步把 4 份重复的 Kotlin 插件配置抽到 `clients/pom.xml` 作为 parent，减少 POM 重复。但这会让“单独构建一个 client”依赖 parent 已安装：

```bash
./mvnw -f clients/pom.xml install -N -DskipTests   # 先装 parent
./mvnw -f clients/goods-client/pom.xml install -DskipTests
```

本方案**第一阶段不引入 parent**，优先保证“任意 client 目录拿出来就能构建”的松耦合。若后续 POM 重复成为实际痛点，再单独评估 parent 化。

### 版本与独立升级

#### 版本规则

- 每个 client 在自己的 POM 中显式写 `<version>`，不继承聚合模块，不使用 `${revision}` 统一版本。
- 初始迁移保持 `0.0.1-SNAPSHOT`，不制造无意义的版本跳变。
- 后续按 client 独立演进，例如：
  - `waves-goods-client:0.0.1-SNAPSHOT` → `0.0.2-SNAPSHOT`（新增字段/接口，向后兼容）
  - `waves-goods-client:0.1.0`（契约稳定，准备被多服务采用）
  - `waves-goods-client:1.0.0`（首次正式发布）
- 破坏性变更（删字段、改字段类型、改 URL）升主版本，并在服务端保留旧接口一个过渡周期。

#### 消费方如何“单独升级”

消费方 POM 继续显式 pin 版本（当前就是这样）：

```xml
<dependency>
    <groupId>cc.miaooo</groupId>
    <artifactId>waves-goods-client</artifactId>
    <version>0.0.2-SNAPSHOT</version>
</dependency>
```

在本地 Maven 构建中，于是：

- `waves-order` 可以先升到 `0.0.2-SNAPSHOT`；
- `waves-task` 仍留在 `0.0.1-SNAPSHOT`；
- 两个版本可以同时存在于本地 `.m2`，被不同服务解析；
- 升级某个 client 不需要发聚合模块，也不需要改其他 client。

#### 当前阶段的“独立升级”边界

需要区分三个层次：

| 层次 | 当前/方案 A 第一阶段 | 说明 |
|------|---------------------|------|
| 模块级 | ✅ | 改一个 client 不需要动其他 client 的源码或 POM，也不需要发聚合模块 |
| 本地构建级 | ✅ | 本地 `.m2` 可同时存在多个版本，服务可以各自 pin |
| Docker/部署级 | ⚠️ 需制品仓库 | 所有服务共享 `waves-base:local`，base 里每个 client 只有源码中的一个版本；base 重建后，pin 旧版本的服务会解析失败 |

也就是说，**“各 client 可以独立演进、不必整体打包”在 Phase 1 就能做到；但“不同服务同时运行不同 client 版本”在 Docker 下做不到**，因为共享 base 镜像每个 client 只能装一个版本。

如果“单独升级”指的是后者，Phase 5 的制品仓库是前置条件，而不是可选增强：

1. 给每个 client 配置 `distributionManagement`，发布到内部 Nexus；
2. 增加按 client 路径触发的 CI，独立发布版本；
3. 服务镜像改为从仓库拉取指定版本，而不是从源码安装；
4. 可选：base 镜像只装共享模块，client 由各服务在构建时按 pin 的版本拉取。

如果 Phase 1 不引入仓库，建议所有服务随 base 同步升级；独立升级体现为“改一个 client 不用碰其他 client”，而不是“服务间版本分叉”。

### BOM 处理

现状是 `waves-bom` 里 client 条目版本为 `1.0.0`，与实际 `0.0.1-SNAPSHOT` 不一致，且没有消费方依赖这些条目。推荐：

- **删除 `waves-bom` 中 4 个 client 的 `dependencyManagement` 条目**；
- 保留 client 对 `waves-bom` 的导入（用于 Spring Cloud / Kotlin 依赖版本）；
- client 版本继续由消费方显式声明。

这样 BOM 不再维护一份失真的 client 版本，client 升级也不需要发 BOM。

如果团队更希望“BOM 提供默认版本”，替代做法是：

```xml
<properties>
    <waves-goods-client.version>0.0.1-SNAPSHOT</waves-goods-client.version>
    <waves-inventory-client.version>0.0.1-SNAPSHOT</waves-inventory-client.version>
    <waves-logistics-client.version>0.0.1-SNAPSHOT</waves-logistics-client.version>
    <waves-settlement-client.version>0.0.1-SNAPSHOT</waves-settlement-client.version>
</properties>
```

并让消费方省略 `<version>`。代价是每次 client 升级都要发一次 BOM，或者由消费方覆盖版本；与“单独升级”相比多了一层协调。两种方式都可行，第一阶段推荐前者（显式版本）。

### Feign 扫描

Java 包名保持不变，因此：

- `@EnableFeignClients(basePackages = ["cc.miaooo.waves"])` 的服务不需要改；
- `@EnableFeignClients(basePackages = ["cc.miaooo.waves.goods.client"])` 的 `waves-task`、`waves-order-sync` 也不需要改；
- 消费方的 `import cc.miaooo.waves.goods.client...` 全部不变。

**迁移时不要顺手改包名。** 一旦改成 `cc.miaooo.waves.clients.goods`，就要同步修改所有消费方的 import、`waves-task` / `waves-order-sync` 两处精确扫描配置和测试桩，收益为零、风险显著增加。

### Docker 构建

`Dockerfile.base` 从：

```dockerfile
COPY waves-goods-client waves-goods-client
RUN cd waves-goods-client && mvn -B -q -DskipTests install

COPY waves-inventory-client waves-inventory-client
RUN cd waves-inventory-client && mvn -B -q -DskipTests install
# ...
```

改为：

```dockerfile
COPY clients/goods-client clients/goods-client
RUN cd clients/goods-client && mvn -B -q -DskipTests install

COPY clients/inventory-client clients/inventory-client
RUN cd clients/inventory-client && mvn -B -q -DskipTests install
# ...
```

要点：

- 不需要 COPY `clients/pom.xml`，因为子模块不继承聚合 POM；少一次无意义的缓存失效。
- 保持每个 client 独立的 `COPY + RUN`。Docker 的层缓存是链式的：改动靠前的 client 会重跑它自己的层以及它后面的所有层；改动最后一个 client 只重跑最后一层。因此按“变更频率低 → 高”排列 client，把变动最频繁的放在最后，可以减少重建范围。
- 如果未来 client 数量明显增加，再评估“一个 client 一个 base 镜像”或 BuildKit cache mount；当前 4 个 client 不值得引入额外复杂度。
- 聚合 POM 只在开发/CI 里用于“一次构建全部”，不进入 base 镜像。

### 新增一个 client 的流程（收敛后）

1. 新建 `clients/<service>-client/`，复制现有 client 的 POM 骨架；
2. `pom.xml` 写独立坐标和版本，导入 `waves-bom`，依赖 `waves-common` + OpenFeign；
3. 在 `clients/pom.xml` 的 `<modules>` 增加一行；
4. 在需要的服务 POM 中增加依赖；
5. 按需在 `Dockerfile.base` 增加一个 `COPY + RUN` 层；
6. 更新文档中的模块清单。

根目录不再新增 `waves-*-client/`。

## 迁移步骤

### Phase 0：决策记录（已确认）

1. 采用方案 A（聚合目录 + 独立模块），不采用单个 `clients` jar；
2. `waves-settlement-client` 暂保留，未删除。

实际执行时 settlement-client 暂时保留在 `clients/settlement-client/`。

### Phase 1：移动目录并建立聚合

```bash
mkdir clients
git mv waves-goods-client     clients/goods-client
git mv waves-inventory-client clients/inventory-client
git mv waves-logistics-client clients/logistics-client
git mv waves-settlement-client clients/settlement-client
```

新增 `clients/pom.xml`（见上）。子模块 POM 内容不变（坐标、依赖、包名都不动）。

验证：

```bash
./mvnw -f clients/goods-client/pom.xml install -DskipTests
./mvnw -f clients/inventory-client/pom.xml install -DskipTests
./mvnw -f clients/logistics-client/pom.xml install -DskipTests
./mvnw -f clients/settlement-client/pom.xml install -DskipTests
./mvnw -f clients/pom.xml install -DskipTests
```

### Phase 2：清理版本元数据

- 删除 `waves-bom/pom.xml` 中 4 个 client 的条目（或按“BOM 处理”一节的替代方案改成属性）。
- 保持消费方 POM 不动；它们本来就显式写版本。
- 如果决定删除 `settlement-client`，在本阶段单独提交删除，便于回滚。

### Phase 3：更新构建与文档

- `Dockerfile.base`：路径改为 `clients/<service>-client`，保持分层顺序。
- `README.md`：模块树、本地构建循环、开发约定第 2 条、设计文档表。
- `QUICKSTART.md`：本地构建循环。
- `PROJECT_SUMMARY.md`：模块树。
- `CLAUDE.md`：`Dockerfile.base` 说明与 client 路径示例（该文件其余模块概览为旧版，未在本次范围内重写）。
- `transfer-test.sh`：共享模块安装列表。
- `docs/` 下引用旧路径的设计文档（见“影响文件清单”）。

### Phase 4：验证

见下一节。

### Phase 5（可选，服务间版本分叉的前置条件）：发布与 CI

- 为每个 client 配置独立的 `distributionManagement`；
- 增加按路径过滤的 CI：只构建/发布变更的 client；
- 服务镜像改为从制品仓库解析 client 版本。

如果只需要模块级独立，本阶段可以不做；如果需要不同服务在 Docker 中各自 pin 不同版本，本阶段必须先做。

### 回滚

- 目录移动和 POM 清理都是纯结构改动，`git revert` 即可恢复；
- Maven 坐标不变，消费方 POM 不需要跟着回滚；
- 若已发布新版本，按版本号回退消费方依赖即可。

## 验证清单

### 构建

```bash
# 全部 client
./mvnw -f clients/pom.xml install -DskipTests

# 单个 client 脱离聚合独立构建
./mvnw -f clients/goods-client/pom.xml install -DskipTests

# 消费方编译/测试（至少覆盖依赖了 client 的 6 个服务）
./mvnw -f waves-order/pom.xml test
./mvnw -f waves-inventory/pom.xml test
./mvnw -f waves-purchase/pom.xml test
./mvnw -f waves-transfer/pom.xml test
./mvnw -f waves-task/pom.xml test
./mvnw -f waves-order-sync/pom.xml test
```

### 依赖解析

```bash
./mvnw -f waves-order/pom.xml dependency:tree | grep -E 'waves-(goods|inventory|logistics)-client'
```

确认解析到的仍是 `0.0.1-SNAPSHOT`，且没有引入 `waves-clients` 聚合模块。

### Docker

```bash
./scripts/docker-build.sh waves-order
```

再单独修改最后一个 client（如 `clients/settlement-client`）中的一行注释，重跑：

```bash
./scripts/docker-build.sh waves-order
```

确认只重跑 settlement-client 这一层，前面的 bom/common/eventing/其他 client 均命中缓存；再改 `clients/goods-client`，确认 goods-client 及其后层重建、bom/common/eventing 命中缓存。这是 Docker 层链的预期行为，不是回归。

### 代码与文档一致性

```bash
# 不应再有旧路径（历史文档/变更记录除外）
git grep -nE 'waves-(goods|inventory|logistics|settlement)-client/' -- ':!docs/clients-module-consolidation-design.md'

# 确认没有误改包名
git grep -n 'cc.miaooo.waves.clients' || true
```

### 运行时冒烟

```bash
docker compose up -d
./scripts/happy-path.sh
```

覆盖 goods → inventory → order → logistics 的 Feign 链路；调拨链路可用 `transfer-test.sh` 补充验证。

## 风险与回滚

| 风险 | 影响 | 应对 |
|------|------|------|
| 本地 `.m2` 里旧 client 未更新 | 消费方编译到旧契约 | 迁移后先按 Phase 1 顺序 install，再构建服务 |
| Docker 缓存失效一次 | 首次 base 构建变慢 | 预期内；之后按 client 分层恢复 |
| 共享 base 只装一个 client 版本 | 服务无法各自 pin 不同版本 | Phase 1 接受统一版本；需要分叉时先做 Phase 5 |
| 误改 Java 包名 | Feign 扫描不到、大量 import 编译失败 | 明确禁止改包名；用 `git grep` 校验 |
| `settlement-client` 被外部使用 | 删除会破坏未知消费方 | 当前暂保留，确认后再删 |
| BOM 条目删除影响外部使用 | 外部若依赖 BOM 默认版本会失败 | 仓库内无使用；如担心，改用属性法定版本 |
| 文档路径遗漏 | 开发者按旧路径构建失败 | 用 `git grep` 清单逐项更新，CI 可选加链接检查 |
| 聚合 POM 被误当成 parent/依赖 | 破坏独立构建 | 文档明确禁止；聚合 POM 不声明 dependencies |

## 已确认决策

1. **结构选择**：采用方案 A（`clients/` 聚合目录 + 每个 client 独立模块/独立 jar），不采用单个 `clients` jar。
2. **settlement-client**：暂保留（当前无消费方），后续再决定接入或删除。
3. **版本策略**：第一阶段保持消费方显式版本；`waves-bom` 中 4 个失真的 client 条目已移除。
4. **服务间版本分叉**：当前不需要；若后续需要不同服务在 Docker 中各自 pin 不同 client 版本，先实施 Phase 5 的 Nexus 发布 + 按 client CI。

## 影响文件清单

相关文件（目录路径引用已更新；仅引用 artifactId 的文档保持不变）：

| 类别 | 文件 |
|------|------|
| 目录 | `waves-goods-client/` → `clients/goods-client/`；其余 3 个同理 |
| 新增 | `clients/pom.xml` |
| 构建 | `Dockerfile.base` |
| 版本 | `waves-bom/pom.xml` |
| 根文档 | `README.md`、`QUICKSTART.md`、`PROJECT_SUMMARY.md`、`CLAUDE.md` |
| 设计文档（路径已更新） | `docs/settlement-module-design.md`、`docs/kafka-domain-event-design.md`、`docs/transfer-feature/00-contracts.md` |
| 设计文档（仅引用 artifactId，保持不变） | `docs/order-sync-design.md`、`docs/persistence-design.md`、`docs/postgresql-jpa-flyway-design.md`、`docs/frontend-architecture-design.md`、`docs/transfer-feature/01-inventory.md`、`docs/transfer-feature/03-transfer.md`、`docs/roadmap.md` |
| 脚本 | `transfer-test.sh` |
| 消费方 POM | 无需改动（坐标和版本都不变） |
| 业务代码 | 无需改动（包名不变） |

## 附：迁移后的依赖关系

```text
clients/
├── goods-client      ← inventory / order / purchase / task / order-sync
├── inventory-client  ← order / purchase / transfer
├── logistics-client  ← order / transfer
└── settlement-client ← （待定：保留 / 删除）

每个 client 只依赖：
  waves-common
  spring-cloud-starter-openfeign
  kotlin-stdlib / kotlin-reflect
```

`clients` 聚合模块本身不被任何服务依赖，只用于批量构建。
