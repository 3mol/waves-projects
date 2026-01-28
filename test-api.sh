#!/bin/bash

# Waves 微服务项目 API 测试脚本
# 使用前请确保所有服务已启动

echo "========================================="
echo "Waves 微服务 API 测试脚本"
echo "========================================="
echo ""

# 颜色定义
GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

# 检查服务是否可用
check_service() {
    local url=$1
    local name=$2
    echo -n "检查 $name ($url) ... "
    if curl -s -o /dev/null -w "%{http_code}" "$url" | grep -q "200\|404"; then
        echo -e "${GREEN}✓ 可用${NC}"
        return 0
    else
        echo -e "${RED}✗ 不可用${NC}"
        return 1
    fi
}

# 等待服务启动
wait_for_service() {
    local url=$1
    local name=$2
    local max_attempts=30
    local attempt=1

    echo -n "等待 $name 启动"
    while [ $attempt -le $max_attempts ]; do
        if curl -s -o /dev/null "$url"; then
            echo -e " ${GREEN}✓ 启动成功${NC}"
            return 0
        fi
        echo -n "."
        sleep 2
        attempt=$((attempt + 1))
    done
    echo -e " ${RED}✗ 启动超时${NC}"
    return 1
}

echo "1. 检查服务状态"
echo "----------------------------------------"
check_service "http://localhost:8080/api/goods" "Goods Service"
check_service "http://localhost:8080/api/orders" "Order Service"
check_service "http://localhost:8080/api/settlements" "Settlement Service"
echo ""

echo "2. 测试商品服务"
echo "----------------------------------------"

# 创建商品
echo "创建商品..."
GOODS_RESPONSE=$(curl -s -X POST http://localhost:8080/api/goods \
  -H "Content-Type: application/json" \
  -d '{"name":"iPhone 15 Pro","description":"最新款iPhone 15 Pro，256GB","price":8999,"stock":50}')

GOODS_ID=$(echo $GOODS_RESPONSE | grep -o '"id":[0-9]*' | cut -d: -f2)
echo "商品ID: $GOODS_ID"
echo "响应: $GOODS_RESPONSE"
echo ""

# 查看商品
echo "查看商品详情..."
curl -s http://localhost:8080/api/goods/$GOODS_ID | python3 -m json.tool 2>/dev/null || echo $GOODS_RESPONSE
echo ""

# 获取商品列表
echo "获取商品列表..."
curl -s http://localhost:8080/api/goods | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

echo "3. 测试订单服务"
echo "----------------------------------------"

# 创建订单
echo "创建订单..."
ORDER_RESPONSE=$(curl -s -X POST http://localhost:8080/api/orders \
  -H "Content-Type: application/json" \
  -d "{\"goodsId\":$GOODS_ID,\"quantity\":2}")

ORDER_ID=$(echo $ORDER_RESPONSE | grep -o '"id":[0-9]*' | cut -d: -f2)
echo "订单ID: $ORDER_ID"
echo "响应: $ORDER_RESPONSE"
echo ""

# 查询订单
echo "查询订单..."
curl -s http://localhost:8080/api/orders/$ORDER_ID | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

# 查看订单详情
echo "查看订单详情..."
curl -s http://localhost:8080/api/orders/$ORDER_ID/detail | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

# 完成订单
echo "完成订单..."
COMPLETE_RESPONSE=$(curl -s -X POST http://localhost:8080/api/orders/$ORDER_ID/complete)
echo "响应: $COMPLETE_RESPONSE"
echo ""

echo "4. 测试结算服务"
echo "----------------------------------------"

# 创建结算
echo "创建结算（待结算）..."
SETTLEMENT_RESPONSE=$(curl -s -X POST http://localhost:8080/api/settlements \
  -H "Content-Type: application/json" \
  -d "{\"orderId\":$ORDER_ID}")

SETTLEMENT_ID=$(echo $SETTLEMENT_RESPONSE | grep -o '"id":[0-9]*' | cut -d: -f2)
echo "结算ID: $SETTLEMENT_ID"
echo "响应: $SETTLEMENT_RESPONSE"
echo ""

# 查询结算
echo "查询结算记录..."
curl -s http://localhost:8080/api/settlements/$SETTLEMENT_ID | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

# 查看结算详情
echo "查看结算详情..."
curl -s http://localhost:8080/api/settlements/$SETTLEMENT_ID/detail | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

# 完成结算
echo "完成结算..."
SETTLE_RESPONSE=$(curl -s -X POST http://localhost:8080/api/settlements/$SETTLEMENT_ID/settle)
echo "响应: $SETTLE_RESPONSE"
echo ""

echo "5. 获取所有数据"
echo "----------------------------------------"

echo "所有商品:"
curl -s http://localhost:8080/api/goods | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

echo "所有订单:"
curl -s http://localhost:8080/api/orders | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

echo "所有结算记录:"
curl -s http://localhost:8080/api/settlements | python3 -m json.tool 2>/dev/null || echo "无法格式化JSON"
echo ""

echo "========================================="
echo "测试完成！"
echo "========================================="
echo ""
echo "总结:"
echo "  - 商品ID: $GOODS_ID"
echo "  - 订单ID: $ORDER_ID"
echo "  - 结算ID: $SETTLEMENT_ID"
echo ""
echo "业务流程:"
echo "  1. 创建商品 → 2. 创建订单 → 3. 完成订单 → 4. 创建结算 → 5. 完成结算"
