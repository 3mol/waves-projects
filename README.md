# Waves 微服务项目

一个基于 Spring Boot + Kotlin 的微服务项目，采用 Maven 多模块架构。

## 📁 项目结构

```
waves/
├── pom.xml                          # 父POM配置
├── waves-common/                    # 公共模块（实体类、DTO、枚举、异常）
├── waves-base/                      # 基础服务模块（端口: 8084）
├── waves-goods/                     # 商品服务模块（端口: 8081）
├── waves-order/                     # 订单服务模块（端口: 8082）
├── waves-settlement/                # 结算服务模块（端口: 8083）
└── waves-gateway/                   # API网关模块（端口: 8080）
```

## 🏗️ 技术栈

- **Java**: 21
- **Kotlin**: 2.0.21
- **Spring Boot**: 3.3.6
- **Spring Cloud**: 2024.0.0
- **构建工具**: Maven

## 📦 模块说明

### waves-common (公共模块)
提供所有服务共享的代码：
- `BaseEntity` - JPA实体基类（ID、创建时间、更新时间）
- `OrderStatus` - 订单状态枚举（待支付、已支付、已完成、已取消）
- `SettlementStatus` - 结算状态枚举（待结算、已结算、结算失败）
- `ResponseDto` - 统一响应格式
- `BusinessException` - 业务异常类

### waves-gateway (API网关模块)
Spring Cloud Gateway 网关服务，提供统一的API入口：

| 服务 | 网关路径 | 目标服务 |
|------|----------|----------|
| 商品服务 | `/api/goods/**` | http://localhost:8081 |
| 订单服务 | `/api/orders/**` | http://localhost:8082 |
| 结算服务 | `/api/settlements/**` | http://localhost:8083 |
| 基础服务 | `/api/base/**` | http://localhost:8084 |

**网关特性**：
- 统一入口：所有请求通过网关访问
- 路由转发：自动转发到对应的服务
- 路径重写：移除 `/api/{service}` 前缀
- 监控端点：`/actuator/gateway` 查看路由信息

### waves-base (基础服务模块)
基础服务，提供：
- Actuator 监控端点
- 基础配置管理
- 端口: 8084

### waves-goods (商品服务模块)
商品管理服务，提供以下API：

| API | 方法 | 说明 |
|-----|------|------|
| `/api/goods` | POST | 创建商品 |
| `/api/goods/{id}` | GET | 查看商品详情 |
| `/api/goods` | GET | 获取商品列表 |
| `/api/goods/reduce-stock` | POST | 扣减库存 |
| `/api/goods/add-stock` | POST | 增加库存 |

**请求示例**：
```bash
# 创建商品（通过网关）
curl -X POST http://localhost:8080/api/goods \
  -H "Content-Type: application/json" \
  -d '{"name":"iPhone 15","description":"最新款iPhone","price":6999,"stock":100}'

# 查看商品（通过网关）
curl http://localhost:8080/api/goods/1

# 获取商品列表（通过网关）
curl http://localhost:8080/api/goods

# 直接访问（不通过网关）
curl http://localhost:8081/api/goods
```

### waves-order (订单服务模块)
订单管理服务，提供以下API：

| API | 方法 | 说明 |
|-----|------|------|
| `/api/orders` | POST | 创建订单 |
| `/api/orders/{id}` | GET | 查询订单 |
| `/api/orders/{id}/detail` | GET | 查看订单详情 |
| `/api/orders` | GET | 获取订单列表 |
| `/api/orders/{id}/complete` | POST | 完成订单 |

**请求示例**：
```bash
# 创建订单（下单，通过网关）
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{"goodsId":1,"quantity":2}'

# 查询订单（通过网关）
curl http://localhost:8080/api/orders/1

# 查看订单详情（通过网关）
curl http://localhost:8080/api/orders/1/detail

# 完成订单（通过网关）
curl -X POST http://localhost:8080/api/orders/1/complete

# 直接访问（不通过网关）
curl http://localhost:8082/api/orders
```

### waves-settlement (结算服务模块)
结算管理服务，提供以下API：

| API | 方法 | 说明 |
|-----|------|------|
| `/api/settlements` | POST | 创建结算（待结算） |
| `/api/settlements/{id}` | GET | 查询结算记录 |
| `/api/settlements/{id}/detail` | GET | 查看结算详情 |
| `/api/settlements` | GET | 获取结算列表 |
| `/api/settlements/{id}/settle` | POST | 完成结算 |

**请求示例**：
```bash
# 创建结算（订单完成后生成待结算，通过网关）
curl -X POST http://localhost:8080/api/settlements \
  -H "Content-Type: application/json" \
  -d '{"orderId":1}'

# 查询结算记录（通过网关）
curl http://localhost:8080/api/settlements/1

# 完成结算（通过网关）
curl -X POST http://localhost:8080/api/settlements/1/settle

# 直接访问（不通过网关）
curl http://localhost:8083/api/settlements
```

## 🔄 业务流程

### 1. 完整下单流程

```
1. 创建商品 (Goods Service)
   POST /api/goods
   → 返回商品ID

2. 创建订单 (Order Service)
   POST /api/orders
   → 调用 Goods Service 获取商品信息
   → 调用 Goods Service 扣减库存
   → 生成订单，状态为 PENDING

3. 完成订单 (Order Service)
   POST /api/orders/{id}/complete
   → 订单状态变更为 COMPLETED

4. 创建结算 (Settlement Service)
   POST /api/settlements
   → 调用 Order Service 获取订单信息
   → 验证订单状态为 COMPLETED
   → 生成待结算记录，状态为 PENDING

5. 完成结算 (Settlement Service)
   POST /api/settlements/{id}/settle
   → 结算状态变更为 SETTLED
```

### 2. 状态流转

```
商品状态:
  上架(1) ↔ 下架(0)

订单状态:
  待支付(PENDING) → 已支付(PAID) → 已完成(COMPLETED)
  ↓
  已取消(CANCELLED)

结算状态:
  待结算(PENDING) → 已结算(SETTLED)
  ↓
  结算失败(FAILED)
```

## 🚀 快速开始

### 1. 构建项目

```bash
# 构建整个项目
./mvnw clean install

# 或者只构建特定模块
./mvnw clean install -pl waves-common
```

### 2. 启动服务

**建议按以下顺序启动**：

```bash
# 1. 启动商品服务 (8081)
./mvnw -pl waves-goods spring-boot:run

# 2. 启动订单服务 (8082)
./mvnw -pl waves-order spring-boot:run

# 3. 启动结算服务 (8083)
./mvnw -pl waves-settlement spring-boot:run

# 4. 启动基础服务 (8084) - 可选
./mvnw -pl waves-base spring-boot:run

# 5. 启动API网关 (8080) - 推荐
./mvnw -pl waves-gateway spring-boot:run
```

**通过网关访问**：
启动网关后，所有服务都可以通过网关统一访问：
- 网关地址：http://localhost:8080
- 商品服务：http://localhost:8080/api/goods/**
- 订单服务：http://localhost:8080/api/orders/**
- 结算服务：http://localhost:8080/api/settlements/**
- 基础服务：http://localhost:8080/api/base/**

**查看网关路由信息**：
```bash
curl http://localhost:8080/actuator/gateway/routes
```

### 3. 使用 Docker（可选）

创建 `docker-compose.yml`：

```yaml
version: '3.8'
services:
  goods:
    build:
      context: .
      dockerfile: waves-goods/Dockerfile
    ports:
      - "8081:8081"
    environment:
      - SPRING_PROFILES_ACTIVE=prod

  order:
    build:
      context: .
      dockerfile: waves-order/Dockerfile
    ports:
      - "8082:8082"
    environment:
      - SPRING_PROFILES_ACTIVE=prod
      - GOODS_SERVICE_URL=http://goods:8081
    depends_on:
      - goods

  settlement:
    build:
      context: .
      dockerfile: waves-settlement/Dockerfile
    ports:
      - "8083:8083"
    environment:
      - SPRING_PROFILES_ACTIVE=prod
      - ORDER_SERVICE_URL=http://order:8082
    depends_on:
      - order
```

## 📊 端口配置

| 服务 | 端口 | 应用名称 |
|------|------|---------|
| waves-gateway | 8080 | waves-gateway |
| waves-goods | 8081 | waves-goods |
| waves-order | 8082 | waves-order |
| waves-settlement | 8083 | waves-settlement |
| waves-base | 8084 | waves-base |

## 🔧 配置说明

### 服务间调用配置

**Order Service** (`waves-order/src/main/resources/application.properties`):
```properties
# Goods service URL
goods.service.url=http://localhost:8081
```

**Settlement Service** (`waves-settlement/src/main/resources/application.properties`):
```properties
# Order service URL
order.service.url=http://localhost:8082
```

## 🎯 核心特性

### 1. 统一响应格式
所有API返回统一的 `ResponseDto` 格式：
```json
{
  "code": 200,
  "message": "success",
  "data": {...}
}
```

### 2. 统一异常处理
使用 `BusinessException` 处理业务异常：
- `1001` - 商品不存在
- `1002` - 库存不足
- `2001` - 订单不存在
- `2002` - 订单状态异常
- `3001` - 结算记录不存在

### 3. 参数验证
使用 `@Valid` 和 `jakarta.validation` 进行参数校验：
```kotlin
@PostMapping
fun createGoods(@Valid @RequestBody request: CreateGoodsRequest): ResponseDto<GoodsResponse>
```

### 4. 并发安全
使用 `ConcurrentHashMap` 和 `AtomicLong` 保证线程安全：
```kotlin
private val goodsMap = ConcurrentHashMap<Long, Goods>()
private val idGenerator = AtomicLong(1)
```

### 5. 内存存储
当前使用内存存储（`ConcurrentHashMap`），便于快速开发和测试。

## 📝 开发注意事项

1. **服务启动顺序**：依赖的服务必须先启动
   - Order Service 依赖 Goods Service
   - Settlement Service 依赖 Order Service

2. **端口冲突**：确保各服务端口不冲突

3. **服务间调用**：使用 `RestTemplate` 进行同步调用

4. **数据持久化**：当前使用内存存储，生产环境建议集成数据库（MySQL/PostgreSQL）

## 🔄 未来扩展

### 1. 数据库集成
- 集成 JPA + MySQL/PostgreSQL
- 添加数据迁移工具（Flyway/Liquibase）

### 2. 服务治理
- ✅ 集成 Spring Cloud Gateway（API网关）- 已完成
- 集成 Eureka/Nacos（服务注册与发现）
- 集成 FeignClient（声明式HTTP客户端）

### 3. 分布式事务
- 集成 Seata 处理分布式事务

### 4. 配置中心
- 集成 Spring Cloud Config 或 Nacos Config

### 5. 监控与日志
- 集成 Prometheus + Grafana
- 集成 ELK/EFK 日志系统

### 6. 缓存
- 集成 Redis 缓存

### 7. 消息队列
- 集成 RabbitMQ/Kafka 处理异步消息

## 📄 许可证

MIT License

## 📞 联系方式

- 项目地址: https://github.com/your-username/waves
- 问题反馈: https://github.com/your-username/waves/issues
