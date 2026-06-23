# 快速开始指南

## 📋 前置要求

- Java 21 或更高版本
- Maven 3.6+ 或使用项目自带的 Maven Wrapper (`./mvnw`)
- Docker（用于本地 Kafka，purchase / order / logistics → settlement 的异步事件流需要）
- cURL 或 Postman（用于测试API）

## 🚀 快速启动

### 1. 构建项目

```bash
# 进入项目目录
cd /Users/huyujing/IdeaProjects/waves

# 构建整个项目
./mvnw clean install

# 如果只想快速构建（跳过测试）
./mvnw clean install -DskipTests
```

### 2. 启动 Kafka（异步事件总线）

收货/退货/运单/销售订单 → 结算 的事件流需要 Kafka：

```bash
docker compose up -d kafka
# 验证
docker exec waves-kafka kafka-topics --bootstrap-server localhost:9092 --list
```

仅调用 goods/inventory 等纯同步接口时可以跳过此步骤。

### 3. 启动服务

**方式一：在不同终端中分别启动**

```bash
# 终端 1 - 启动商品服务 (端口 8081)
./mvnw -pl waves-goods spring-boot:run

# 终端 2 - 启动订单服务 (端口 8082)
./mvnw -pl waves-order spring-boot:run

# 终端 3 - 启动结算服务 (端口 8083)
./mvnw -pl waves-settlement spring-boot:run

# 终端 4 - 启动API网关 (端口 8080) - 推荐
./mvnw -pl waves-gateway spring-boot:run
```

**方式二：使用后台进程启动**

```bash
# 启动商品服务
./mvnw -pl waves-goods spring-boot:run > goods.log 2>&1 &

# 启动订单服务
./mvnw -pl waves-order spring-boot:run > order.log 2>&1 &

# 启动结算服务
./mvnw -pl waves-settlement spring-boot:run > settlement.log 2>&1 &

# 启动API网关
./mvnw -pl waves-gateway spring-boot:run > gateway.log 2>&1 &

# 查看日志
tail -f goods.log
tail -f order.log
tail -f settlement.log
tail -f gateway.log
```

**💡 网关访问方式**：
- 网关统一入口：`http://localhost:8080`
- 商品服务：`http://localhost:8080/api/goods/**`
- 订单服务：`http://localhost:8080/api/orders/**`
- 结算服务：`http://localhost:8080/api/settlements/**`
- 基础服务：`http://localhost:8080/api/base/**`

**查看网关路由信息**：
```bash
curl http://localhost:8080/actuator/gateway/routes
```

### 3. 运行测试脚本

```bash
# 运行完整的API测试（通过网关）
./test-api.sh
```

这个脚本会自动通过网关（端口 8080）执行：
1. 创建商品
2. 创建订单
3. 完成订单
4. 创建结算
5. 完成结算
6. 展示所有数据

**💡 注意**：测试脚本默认使用网关访问所有服务。如果网关未启动，可以直接访问各服务端口。

## 🧪 手动测试API

**💡 两种访问方式**：
1. **通过网关**（推荐）：`http://localhost:8080/api/{service}/**`
2. **直接访问**：`http://localhost:8081/api/goods/**` 等

### 1. 创建商品

```bash
# 通过网关（推荐）
curl -X POST http://localhost:8080/api/goods \
  -H "Content-Type: application/json" \
  -d '{
    "name": "MacBook Pro 16",
    "description": "M3 Pro芯片，32GB内存，1TB存储",
    "price": 19999,
    "stock": 20
  }'

# 直接访问（不通过网关）
curl -X POST http://localhost:8081/api/goods \
  -H "Content-Type: application/json" \
  -d '{
    "name": "MacBook Pro 16",
    "description": "M3 Pro芯片，32GB内存，1TB存储",
    "price": 19999,
    "stock": 20
  }'
```

响应示例：
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 1,
    "name": "MacBook Pro 16",
    "description": "M3 Pro芯片，32GB内存，1TB存储",
    "price": 19999,
    "stock": 20,
    "status": 1
  }
}
```

### 2. 查看商品

```bash
# 通过网关
curl http://localhost:8080/api/goods/1

# 直接访问
curl http://localhost:8081/api/goods/1
```

### 3. 创建订单（下单）

```bash
# 通过网关（推荐）
curl -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "goodsId": 1,
    "quantity": 2
  }'

# 直接访问
curl -X POST http://localhost:8082/api/orders \
  -H "Content-Type: application/json" \
  -d '{
    "goodsId": 1,
    "quantity": 2
  }'
```

响应示例：
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 1,
    "goodsId": 1,
    "goodsName": "MacBook Pro 16",
    "quantity": 2,
    "unitPrice": 19999,
    "totalPrice": 39998,
    "status": "PENDING",
    "userId": "default-user"
  }
}
```

### 4. 查询订单

```bash
# 通过网关
curl http://localhost:8080/api/orders/1

# 直接访问
curl http://localhost:8082/api/orders/1
```

### 5. 查看订单详情

```bash
# 通过网关
curl http://localhost:8080/api/orders/1/detail

# 直接访问
curl http://localhost:8082/api/orders/1/detail
```

### 6. 完成订单

```bash
# 通过网关（推荐）
curl -X POST http://localhost:8080/api/orders/1/complete

# 直接访问
curl -X POST http://localhost:8082/api/orders/1/complete
```

响应示例：
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 1,
    "goodsId": 1,
    "goodsName": "MacBook Pro 16",
    "quantity": 2,
    "unitPrice": 19999,
    "totalPrice": 39998,
    "status": "COMPLETED",
    "userId": "default-user"
  }
}
```

### 7. 创建结算（待结算）

```bash
# 通过网关（推荐）
curl -X POST http://localhost:8080/api/settlements \
  -H "Content-Type: application/json" \
  -d '{
    "orderId": 1
  }'

# 直接访问
curl -X POST http://localhost:8083/api/settlements \
  -H "Content-Type: application/json" \
  -d '{
    "orderId": 1
  }'
```

响应示例：
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 1,
    "orderId": 1,
    "orderNo": "ORDER-1",
    "amount": 39998,
    "status": "PENDING",
    "userId": "default-user"
  }
}
```

### 8. 完成结算

```bash
# 通过网关（推荐）
curl -X POST http://localhost:8080/api/settlements/1/settle

# 直接访问
curl -X POST http://localhost:8083/api/settlements/1/settle
```

响应示例：
```json
{
  "code": 200,
  "message": "success",
  "data": {
    "id": 1,
    "orderId": 1,
    "orderNo": "ORDER-1",
    "amount": 39998,
    "status": "SETTLED",
    "userId": "default-user"
  }
}
```

## 📊 查看所有数据

### 查看所有商品

```bash
# 通过网关
curl http://localhost:8080/api/goods | python3 -m json.tool

# 直接访问
curl http://localhost:8081/api/goods | python3 -m json.tool
```

### 查看所有订单

```bash
# 通过网关
curl http://localhost:8080/api/orders | python3 -m json.tool

# 直接访问
curl http://localhost:8082/api/orders | python3 -m json.tool
```

### 查看所有结算记录

```bash
# 通过网关
curl http://localhost:8080/api/settlements | python3 -m json.tool

# 直接访问
curl http://localhost:8083/api/settlements | python3 -m json.tool
```

## 🔍 故障排查

### 1. 端口被占用

如果端口被占用，修改对应服务的 `application.properties`：

```bash
# waves-gateway/src/main/resources/application.properties
server.port=8080

# waves-goods/src/main/resources/application.properties
server.port=8081

# waves-order/src/main/resources/application.properties
server.port=8082

# waves-settlement/src/main/resources/application.properties
server.port=8083

# waves-base/src/main/resources/application.properties
server.port=8084
```

**💡 注意**：如果修改了网关端口，需要同步更新网关的路由配置（`waves-gateway/src/main/resources/application.properties`）。

### 2. 服务间调用失败

检查服务间调用的URL配置：

```bash
# waves-order/src/main/resources/application.properties
goods.service.url=http://localhost:8081

# waves-settlement/src/main/resources/application.properties
order.service.url=http://localhost:8082
```

### 3. 查看日志

```bash
# 查看商品服务日志
tail -f waves-goods/target/spring.log

# 查看订单服务日志
tail -f waves-order/target/spring.log

# 查看结算服务日志
tail -f waves-settlement/target/spring.log
```

### 4. 常见错误

**错误：`Connection refused`**
- 原因：依赖的服务未启动
- 解决：确保先启动被依赖的服务（goods → order → settlement）

**错误：`404 Not Found`**
- 原因：URL路径错误或服务未启动
- 解决：检查URL和端口，确认服务已启动

**错误：`500 Internal Server Error`**
- 原因：业务逻辑错误
- 解决：查看服务日志获取详细错误信息

## 🎯 完整业务流程示例

```bash
# 1. 创建商品
GOODS_ID=$(curl -s -X POST http://localhost:8081/api/goods \
  -H "Content-Type: application/json" \
  -d '{"name":"测试商品","description":"这是一个测试商品","price":100,"stock":10}' \
  | grep -o '"id":[0-9]*' | cut -d: -f2)

echo "商品ID: $GOODS_ID"

# 2. 创建订单
ORDER_ID=$(curl -s -X POST http://localhost:8082/api/orders \
  -H "Content-Type: application/json" \
  -d "{\"goodsId\":$GOODS_ID,\"quantity\":2}" \
  | grep -o '"id":[0-9]*' | cut -d: -f2)

echo "订单ID: $ORDER_ID"

# 3. 完成订单
curl -s -X POST http://localhost:8082/api/orders/$ORDER_ID/complete

# 4. 创建结算
SETTLEMENT_ID=$(curl -s -X POST http://localhost:8083/api/settlements \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":$ORDER_ID}" \
  | grep -o '"id":[0-9]*' | cut -d: -f2)

echo "结算ID: $SETTLEMENT_ID"

# 5. 完成结算
curl -s -X POST http://localhost:8083/api/settlements/$SETTLEMENT_ID/settle

echo "流程完成！"
```

## 📝 下一步

- 阅读 [README.md](./README.md) 了解项目架构
- 查看 [waves-common](./waves-common) 模块了解公共代码
- 查看各服务模块的源码学习实现细节
- 根据需求扩展功能

## 💡 提示

1. **开发时**：可以使用 IDE（IntelliJ IDEA）导入项目，支持热部署
2. **测试时**：使用 `./test-api.sh` 脚本快速验证（需要先启动网关）
3. **部署时**：可以使用 Docker 容器化部署
4. **生产环境**：建议集成数据库、缓存、消息队列等中间件

---

如有问题，请查看 [README.md](./README.md) 或提交 Issue。
