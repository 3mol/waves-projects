# 快速开始指南

本指南用于在本地启动、调用和验证 Waves。完整架构、模块清单和设计文档见 [README.md](./README.md)，本地 `db` 切换、DLT 死信排查与完整故障处理见 [docs/runbook.md](./docs/runbook.md)。

## 📋 前置要求

| 依赖 | 版本 | 用途 |
|------|------|------|
| JDK | 25（字节码目标暂保持 21 以兼容 Kotlin 2.1.20 / Spring Boot 3.4.2） | 后端编译与运行 |
| Maven | 3.6+，或使用仓库自带 `./mvnw`（wrapper 3.9.12） | 构建后端 |
| Docker | 24+（含 Compose 插件） | 一键启动全系统 / Kafka / PostgreSQL |
| Node.js | 22 | 前端 |
| pnpm | 11 | 前端包管理 |
| curl、jq | — | 手动调用接口与排障 |

## 🏗️ 架构速览

后端按业务域拆分为 10 个可运行服务；仓库没有根聚合 POM，每个服务用自己的 POM 独立构建，client 由 `clients/pom.xml` 聚合构建。服务间同步调用走 OpenFeign（调用方只依赖 `waves-*-client` 契约模块），跨域联动走 Kafka 领域事件。`waves-frontend` 是独立的 pnpm 工程，不是 Maven 模块。

| 服务 | 端口 | 职责 |
|------|------|------|
| `waves-gateway` | 8080 | 统一入口与路由转发 |
| `waves-goods` | 8081 | 商品中心：分类、属性、SPU、SKU、平台商品 |
| `waves-order` | 8082 | 销售订单、履约单、包裹 |
| `waves-settlement` | 8083 | 结算单、结算明细、收付款 |
| `waves-purchase` | 8085 | 供应商、采购单、收货单、采购退货、成本分析 |
| `waves-inventory` | 8086 | 仓库、库存、入库单、出库单、库存流水 |
| `waves-transfer` | 8087 | 仓库间调拨单、箱、发货与签收 |
| `waves-logistics` | 8088 | 物流渠道、运费、运单、多包裹发货 |
| `waves-order-sync` | 8090 | 外部平台拉单（Mock 默认关闭） |
| `waves-task` | 8091 | 异步任务、xlsx 导入/导出 |

`waves-base` 是没有启动类的共享库（`/api/base` 路由指向 8084，仅作占位）；`waves-bom`、`waves-common`、`waves-eventing`、`clients/` 也都是支撑模块。

## 🚀 方式一：Docker Compose（推荐）

首次构建前确认 `deploy/docker/maven-settings.xml` 存在——`deploy/docker/Dockerfile.base` 会复制它，该文件被 gitignore：

```bash
mkdir -p deploy/docker
cp ~/.m2/settings.xml deploy/docker/maven-settings.xml
# 没有自定义镜像源时也可以直接生成空配置：
# echo '<settings/>' > deploy/docker/maven-settings.xml
```

构建并启动全部服务（首次约 10–15 分钟）：

```bash
./scripts/docker-build.sh --all   # 先构建 waves-base:local，再构建 11 个镜像
docker compose -f deploy/docker-compose.yml up -d
docker compose -f deploy/docker-compose.yml ps
```

入口：

| 地址 | 说明 |
|------|------|
| <http://localhost> | 前端（Nginx 托管，`/api/` 反代到网关） |
| <http://localhost:8080> | API 网关 |
| <http://localhost:3000> | Grafana（admin / admin） |
| <http://localhost:9090> | Prometheus |
| `localhost:5432` / `localhost:9092` | PostgreSQL / Kafka |

compose 下 goods、inventory、purchase、order、logistics、settlement、transfer、task、auth、base、stats 使用 `db` profile 和各自独立的 database（容器内部端口统一 `8080`，宿主机映射 `8081–8092`）；`waves-order-sync` 默认启用 Mock 拉单；网关使用 `docker` profile 连接容器网络。常用命令：

```bash
# 试用 / 生产环境叠加 GraalVM Native Image 覆盖文件（11 个服务已迁移）
docker build -f deploy/docker/Dockerfile.native-base -t waves-native-base:local .
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.native.yml up -d --build
# 详见 docs/native-image-migration-guide.md

docker compose -f deploy/docker-compose.yml logs -f waves-goods   # 查看某个服务日志
docker compose -f deploy/docker-compose.yml down                  # 停止，保留数据卷
docker compose -f deploy/docker-compose.yml down -v               # 停止并清空数据库 / Kafka / 监控数据
```

## 🚀 方式二：本地 Maven（in-memory）

前置：JDK 25、Maven 3.6+（或 `./mvnw`）。默认 `in-memory` 配置，不需要数据库。

仓库没有根 POM，先安装共享模块：

```bash
export JAVA_HOME=/path/to/jdk-25

for m in waves-bom waves-common waves-eventing clients; do
  ./mvnw -f "$m/pom.xml" install -DskipTests
done
```

按依赖顺序启动（每个服务一个终端）：

```bash
./mvnw -f waves-goods/pom.xml      spring-boot:run   # 8081
./mvnw -f waves-inventory/pom.xml  spring-boot:run   # 8086
./mvnw -f waves-logistics/pom.xml  spring-boot:run   # 8088
./mvnw -f waves-purchase/pom.xml   spring-boot:run   # 8085
./mvnw -f waves-order/pom.xml      spring-boot:run   # 8082
./mvnw -f waves-transfer/pom.xml   spring-boot:run   # 8087
./mvnw -f waves-settlement/pom.xml spring-boot:run   # 8083
./mvnw -f waves-gateway/pom.xml    spring-boot:run   # 8080（可选，但建议启动）
```

`waves-task` 按需启动：

```bash
./mvnw -f waves-task/pom.xml       spring-boot:run   # 8091
```

订单同步、结算事件、调拨签收等异步链路需要 Kafka：

```bash
docker compose -f deploy/docker-compose.kafka.yml up -d
./mvnw -f waves-order-sync/pom.xml spring-boot:run   # 8090
```

健康检查：`curl http://localhost:8081/actuator/health`，其余服务同理。

本地使用 `db` profile 时可单起 `waves-postgres` 并覆盖 `spring.datasource.*` 与 `spring.flyway.locations`（默认值面向容器内路径，注意 `spring-boot:run` 的工作目录），完整命令见 [docs/runbook.md](./docs/runbook.md)；首次上手建议直接用 Docker Compose。

## 🚀 方式三：前端开发

前置：Node 22 + pnpm 11。开发服务器监听 `127.0.0.1:5173`，`/api` 代理到网关 `:8080`：

```bash
cd waves-frontend
corepack enable
pnpm install
pnpm dev
```

常用脚本：`pnpm build`、`pnpm typecheck`、`pnpm lint`、`pnpm format`、`pnpm test`。

## 🌐 网关访问

网关按路径前缀路由到后端服务：

| 路径前缀 | 服务 |
|----------|------|
| `/api/goods`、`/api/category`、`/api/spu`、`/api/sku`、`/api/attr-def`、`/api/attr-group` | goods（8081） |
| `/api/sales-order`、`/api/fulfillment-order`、`/api/package` | order（8082） |
| `/api/supplier`、`/api/purchase-order`、`/api/receive-order`、`/api/purchase-return`、`/api/purchase-analysis` | purchase（8085） |
| `/api/warehouse`、`/api/inventory`、`/api/inbound-order`、`/api/outbound-order` | inventory（8086） |
| `/api/logistics-channel`、`/api/freight-template`、`/api/freight`、`/api/shipment`、`/api/multi-package-shipment` | logistics（8088） |
| `/api/transfer-plan`、`/api/transfer-order`、`/api/transfer-fulfillment`、`/api/box` | transfer（8087） |
| `/api/settlement-order`、`/api/settlement-item`、`/api/payment` | settlement（8083） |
| `/api/sync` | order-sync（8090） |
| `/api/task` | task（8091） |
| `/api/base` | base（8084，库形式，无运行实例） |

查看已加载路由（需先开启 `--management.endpoint.gateway.access=read_only`，默认返回 404，详见 [docs/runbook.md](./docs/runbook.md)）：

```bash
curl http://localhost:8080/actuator/gateway/routes
```

前端开发态由 Vite 代理 `/api`，生产态由 Nginx 反代，业务代码不直接写死各服务端口。

## ✅ 验证

集成测试与冒烟测试统一位于 `waves-test`，默认被 `pom.xml` 的 `excludedGroups` 排除；它们通过真实 HTTP 调用各服务（支持在 `db` profile 下幂等反复运行）：

```bash
# 先启动全栈 compose（E2E / 冒烟推荐叠加 deploy/docker-compose.e2e.yml 关闭 Mock 定时拉单）或本地按序启动服务与 Kafka
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml up -d --wait \
  kafka waves-postgres waves-goods waves-inventory waves-logistics waves-transfer \
  waves-order waves-settlement waves-purchase waves-order-sync waves-task waves-gateway

# 1. 网关冒烟（GatewayRoutingE2ETest + GatewayHappyPathE2ETest）
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke

# 2. db profile 冒烟（Flyway 8 库历史 + Kafka DLT 净度 + 持久化读写）
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke

# 2b. 跨容器重启持久化两段式复读校验（与 .github/workflows/e2e.yml 一致）
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke \
  -Dtest=DatabaseFlywaySmokeTest,PersistenceVerifySmokeTest -Dsmoke.phase=seed -Dsmoke.seed.code=local-1
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.e2e.yml restart \
  waves-goods waves-inventory waves-order waves-gateway
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=db-smoke \
  -Dtest=PersistenceVerifySmokeTest,KafkaDltSmokeTest -Dsmoke.phase=verify -Dsmoke.seed.code=local-1

# 3. 全量 9 组 E2E 集成测试
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration

# 4. 经网关 :8080 统一调用全部业务域
./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=integration -Duse.gateway=true
```

服务地址与数据库连接可用系统属性覆盖：`-Dgoods.url=... -Dpg.port=... -Dkafka.bootstrap.servers=...`（详见 `waves-test/src/test/kotlin/.../ServiceUrls.kt` 与 `SmokeConfig.kt`）。

### 手动调用示例

以下示例通过网关创建一个最小商品中心链路（需要 goods 和 gateway 服务）：

```bash
GW=http://localhost:8080

# 分类、SPU → 单品 SKU
curl -s -X POST "$GW/api/category" -H 'Content-Type: application/json' \
  -d '{"code":"CAT-PHONE","name":"手机"}'
curl -s -X POST "$GW/api/spu" -H 'Content-Type: application/json' \
  -d '{"spuCode":"SPU-001","name":"测试手机","categoryCode":"CAT-PHONE","brand":"HUAWEI"}'
curl -s -X POST "$GW/api/sku/single" -H 'Content-Type: application/json' \
  -d '{"spuCode":"SPU-001","skuCode":"SKU-001","name":"P60 Pro 256G 黑色","price":99.99}'

# 平台商品：创建（DRAFT）→ 关联产品 SKU → 上架
GOODS_ID=$(curl -s -X POST "$GW/api/goods" -H 'Content-Type: application/json' \
  -d '{"platformSku":"PSKU-001","salesId":"AMZ-12345","name":"P60 Pro 平台刊登","salesPlatform":"AMAZON"}' \
  | jq -r '.data.id')
curl -s -X PUT "$GW/api/goods/$GOODS_ID/link-sku" -H 'Content-Type: application/json' \
  -d '{"relatedSkuCode":"SKU-001"}'
curl -s -X PUT "$GW/api/goods/$GOODS_ID/status" -H 'Content-Type: application/json' \
  -d '{"salesStatus":"ON_SALE"}'

# 查询
curl -s "$GW/api/spu"
curl -s "$GW/api/goods?page=0&size=20"
```

所有接口返回统一的 `ResponseDto<T>`：

```json
{
  "code": 200,
  "message": "success",
  "data": {}
}
```

完整的采购、入库、履约和出库链路请运行 `./mvnw -f waves-test/pom.xml test -DexcludedGroups= -Dgroups=smoke`；结算链路和事件设计参考 `docs/settlement-module-design.md`、`docs/kafka-domain-event-design.md`。

## 🔍 故障排查

> 更完整的故障速查表、本地 `db` 切换、`waves-task` 出网地址与 Kafka DLT 死信排查清理请见 [docs/runbook.md](./docs/runbook.md)。

### 1. 端口被占用

各服务端口见上方架构表。修改对应模块的 `src/main/resources/application.properties` 中的 `server.port`；使用 compose 时还要同步修改 `deploy/docker-compose.yml` 的端口映射。

### 2. 服务间调用失败

- 按启动顺序先启动被依赖的服务：goods → inventory → logistics → purchase / order / transfer → settlement → gateway。
- 检查 Feign 目标地址配置：`goods.service.url`、`inventory.service.url`、`logistics.service.url`、`order.service.url`。
- 修改了 `clients/<service>-client` 的 DTO 或接口后，先重新 `install` 对应 client 模块，业务模块才能看到新版本。

### 3. Kafka 连接失败

不是所有接口都需要 Kafka：商品、库存等纯同步接口可以独立运行；但采购入库/退货、订单发货、运费结算、调拨签收、平台订单同步等链路需要 Kafka：

```bash
docker compose -f deploy/docker-compose.kafka.yml up -d
docker compose -f deploy/docker-compose.kafka.yml ps
```

本地服务默认连 `localhost:9092`；compose 内部通过 `SPRING_KAFKA_BOOTSTRAP_SERVERS=kafka:29092` 连接。

### 4. 数据重复 / 编码已存在

默认 `in-memory` 数据存在 JVM 堆内，重启服务即清空；compose 默认启用 `db` profile 持久化到 PostgreSQL，清空数据可执行 `docker compose -f deploy/docker-compose.yml down -v`。`waves-test` 所有 E2E 用例均通过 `TestFixture.code(...)` 添加 `runId` 后缀，支持在持久化 `db` profile 下连续重复运行。

### 5. 网关 404 / 503

- 确认请求路径使用了上表中的前缀。
- 确认目标服务已启动，且网关路由配置与实际服务地址一致。
- compose 中重建了被网关直连的后端容器后，执行 `docker compose -f deploy/docker-compose.yml restart waves-gateway` 刷新缓存的容器 IP。

### 6. 查看日志

```bash
docker compose -f deploy/docker-compose.yml logs -f waves-goods    # 容器日志
```

本地 Maven 方式下，日志直接输出在对应 `spring-boot:run` 的终端。

## 📝 下一步

- 阅读 [docs/runbook.md](./docs/runbook.md) 掌握启动顺序、本地 `db` 切换、DLT 死信排查清理与全量 E2E 复跑。
- 阅读 [README.md](./README.md) 了解完整架构、网关路由和开发约定。
- 阅读 [docs/](./docs) 下的模块设计、持久化和 Kafka 事件设计。
- 前端结构见 [docs/frontend-architecture-design.md](./docs/frontend-architecture-design.md)。

---

如有问题，请查看 [README.md](./README.md) 或提交 Issue。
