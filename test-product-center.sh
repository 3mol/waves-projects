#!/bin/bash
# 产品中心模块 API 测试脚本
BASE="http://localhost:8081"

pass=0
fail=0

check() {
  local label="$1"
  local response="$2"
  local expect="$3"

  if echo "$response" | python3 -c "import sys,json; d=json.load(sys.stdin); sys.exit(0 if d.get('code')==$expect else 1)" 2>/dev/null; then
    echo "  PASS: $label"
    ((pass++))
  else
    echo "  FAIL: $label"
    echo "    Response: $response"
    ((fail++))
  fi
}

echo "===== 0. 创建分类 ====="
R=$(curl -s -X POST "$BASE/api/category" -H "Content-Type: application/json" \
  -d '{"code":"PHONE","name":"手机"}')
check "创建手机分类" "$R" 200

R=$(curl -s -X POST "$BASE/api/category" -H "Content-Type: application/json" \
  -d '{"code":"EARPHONE","name":"耳机"}')
check "创建耳机分类" "$R" 200

R=$(curl -s "$BASE/api/category")
check "查询所有分类" "$R" 200

R=$(curl -s "$BASE/api/category/code/PHONE")
check "按code查询分类" "$R" 200

echo ""
echo "===== 1. 创建属性定义 ====="
R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"COLOR","name":"颜色","valueType":"TEXT"}')
check "创建颜色属性" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"STORAGE","name":"存储容量","valueType":"TEXT"}')
check "创建存储容量属性" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"WEIGHT","name":"重量","valueType":"NUMBER","unit":"kg"}')
check "创建重量属性" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"LOGISTICS_TYPE","name":"物流类型","valueType":"ENUM","options":["带电","普货","液体"]}')
check "创建物流类型属性(ENUM)" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"ASIN","name":"ASIN","valueType":"TEXT"}')
check "创建ASIN属性" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"FNSKU","name":"FNSKU","valueType":"TEXT"}')
check "创建FNSKU属性" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"PARENT_ASIN","name":"父ASIN","valueType":"TEXT"}')
check "创建父ASIN属性" "$R" 200

R=$(curl -s "$BASE/api/attr-def")
check "查询所有属性定义" "$R" 200

echo ""
echo "===== 2. 创建属性组 ====="
R=$(curl -s -X POST "$BASE/api/attr-group" -H "Content-Type: application/json" \
  -d '{"groupCode":"PHONE_SPECS","name":"手机规格","items":[{"attributeCode":"COLOR","required":false},{"attributeCode":"STORAGE","required":true}]}')
check "创建手机规格属性组" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-group" -H "Content-Type: application/json" \
  -d '{"groupCode":"LOGISTICS","name":"物流属性","items":[{"attributeCode":"WEIGHT","required":true},{"attributeCode":"LOGISTICS_TYPE","required":true}]}')
check "创建物流属性组" "$R" 200

R=$(curl -s -X POST "$BASE/api/attr-group" -H "Content-Type: application/json" \
  -d '{"groupCode":"AMAZON_ATTRS","name":"Amazon平台属性","items":[{"attributeCode":"ASIN","required":true},{"attributeCode":"PARENT_ASIN","required":false},{"attributeCode":"FNSKU","required":false}]}')
check "创建Amazon平台属性组" "$R" 200

R=$(curl -s "$BASE/api/attr-group")
check "查询所有属性组" "$R" 200

echo ""
echo "===== 3. 创建 SPU ====="
R=$(curl -s -X POST "$BASE/api/spu" -H "Content-Type: application/json" \
  -d '{"spuCode":"IP15","name":"iPhone 15","description":"Apple iPhone 15","categoryCode":"PHONE","brand":"Apple","attributeGroupCodes":["PHONE_SPECS","LOGISTICS"]}')
check "创建iPhone 15 SPU" "$R" 200

R=$(curl -s -X POST "$BASE/api/spu" -H "Content-Type: application/json" \
  -d '{"spuCode":"AIRPODS-PRO","name":"AirPods Pro","categoryCode":"EARPHONE","brand":"Apple","attributeGroupCodes":["LOGISTICS"]}')
check "创建AirPods Pro SPU" "$R" 200

R=$(curl -s "$BASE/api/spu")
check "查询所有SPU" "$R" 200

R=$(curl -s "$BASE/api/spu/1")
check "查询SPU详情(含属性定义+SKU列表)" "$R" 200

echo ""
echo "===== 4. 创建单品 SKU ====="
R=$(curl -s -X POST "$BASE/api/sku/single" -H "Content-Type: application/json" \
  -d '{"spuCode":"IP15","skuCode":"IP15-BLK-128","name":"iPhone 15, 黑色, 128GB","price":5999,"attributes":[{"code":"COLOR","value":"黑色"},{"code":"STORAGE","value":"128GB"},{"code":"WEIGHT","value":"0.171"},{"code":"LOGISTICS_TYPE","value":"带电"}]}')
check "创建iPhone 15 黑色128GB SKU" "$R" 200

R=$(curl -s -X POST "$BASE/api/sku/single" -H "Content-Type: application/json" \
  -d '{"spuCode":"AIRPODS-PRO","skuCode":"AIRPODS-PRO-WHT","name":"AirPods Pro, 白色","price":1899,"attributes":[{"code":"WEIGHT","value":"0.056"},{"code":"LOGISTICS_TYPE","value":"普货"}]}')
check "创建AirPods Pro 白色 SKU" "$R" 200

R=$(curl -s "$BASE/api/sku")
check "查询所有SKU" "$R" 200

R=$(curl -s "$BASE/api/sku/by-spu/IP15")
check "按spuCode查询SKU" "$R" 200

echo ""
echo "===== 5. 创建组合品 SKU ====="
R=$(curl -s -X POST "$BASE/api/sku/bundle" -H "Content-Type: application/json" \
  -d '{"spuCode":"IP15","skuCode":"IP15-BUNDLE-1","name":"iPhone 15 + AirPods Pro 套装","price":6999,"components":[{"componentSkuId":1,"quantity":1},{"componentSkuId":2,"quantity":1}]}')
check "创建组合品SKU(套装)" "$R" 200

R=$(curl -s "$BASE/api/sku/3")
check "查询组合品SKU详情" "$R" 200

echo ""
echo "===== 6. 创建平台上架商品(Goods) ====="
R=$(curl -s -X POST "$BASE/api/goods" -H "Content-Type: application/json" \
  -d '{"platformSku":"AMZ-IP15-BLK-128-001","relatedSkuCode":"IP15-BLK-128","salesId":"SELL-001","name":"Apple iPhone 15, 128GB, Black","salesPlatform":"AMAZON","productAttributeGroupCodes":["PHONE_SPECS"],"productAttributes":[{"code":"COLOR","value":"Black"},{"code":"STORAGE","value":"128GB"}],"platformAttributeGroupCodes":["AMAZON_ATTRS"],"platformAttributes":[{"code":"ASIN","value":"B0CJ1K8XYZ"},{"code":"FNSKU","value":"X001ABCDEF"}]}')
check "创建平台上架商品(关联SKU)" "$R" 200

R=$(curl -s -X POST "$BASE/api/goods" -H "Content-Type: application/json" \
  -d '{"platformSku":"AMZ-NEW-001","salesId":"SELL-002","name":"New Product TBD","salesPlatform":"AMAZON","productAttributeGroupCodes":["LOGISTICS"],"productAttributes":[{"code":"WEIGHT","value":"0.5"},{"code":"LOGISTICS_TYPE","value":"普货"}],"platformAttributeGroupCodes":["AMAZON_ATTRS"],"platformAttributes":[{"code":"ASIN","value":"B0NEW001"}]}')
check "创建平台上架商品(未关联SKU)" "$R" 200

R=$(curl -s "$BASE/api/goods")
check "查询所有商品" "$R" 200

R=$(curl -s "$BASE/api/goods/1")
check "查询商品详情(含双属性)" "$R" 200

R=$(curl -s "$BASE/api/goods/by-sku/IP15-BLK-128")
check "按SKU编码查询商品" "$R" 200

echo ""
echo "===== 7. 关联SKU & 更新状态 ====="
R=$(curl -s -X PUT "$BASE/api/goods/2/link-sku" -H "Content-Type: application/json" \
  -d '{"relatedSkuCode":"IP15-BLK-128"}')
check "关联产品SKU" "$R" 200
echo "  商品2详情: $(curl -s $BASE/api/goods/2 | python3 -c "import sys,json; d=json.load(sys.stdin)['data']; print(f'relatedSku={d[\"relatedSkuCode\"]}, status={d[\"salesStatus\"]}')" 2>/dev/null)"

R=$(curl -s -X PUT "$BASE/api/goods/1/status" -H "Content-Type: application/json" \
  -d '{"salesStatus":"ON_SALE"}')
check "更新销售状态为在售" "$R" 200

echo ""
echo "===== 8. 异常场景测试 ====="
R=$(curl -s -X POST "$BASE/api/category" -H "Content-Type: application/json" \
  -d '{"code":"PHONE","name":"重复手机"}')
check "重复分类code应失败(1017)" "$R" 1017

R=$(curl -s -X POST "$BASE/api/attr-def" -H "Content-Type: application/json" \
  -d '{"code":"COLOR","name":"重复颜色"}')
check "重复属性code应失败(1011)" "$R" 1011

R=$(curl -s -X POST "$BASE/api/attr-group" -H "Content-Type: application/json" \
  -d '{"groupCode":"PHONE_SPECS","name":"重复","items":[]}')
check "重复属性组code应失败(1013)" "$R" 1013

R=$(curl -s -X POST "$BASE/api/spu" -H "Content-Type: application/json" \
  -d '{"spuCode":"IP15","name":"重复","categoryCode":"PHONE","brand":"Test"}')
check "重复SPU code应失败(1005)" "$R" 1005

R=$(curl -s -X POST "$BASE/api/spu" -H "Content-Type: application/json" \
  -d '{"spuCode":"X1","name":"测试","categoryCode":"NOT_EXIST","brand":"Test","attributeGroupCodes":[]}')
check "不存在的分类应失败(1016)" "$R" 1016

R=$(curl -s -X POST "$BASE/api/sku/single" -H "Content-Type: application/json" \
  -d '{"spuCode":"IP15","skuCode":"IP15-BLK-128","name":"重复","price":100}')
check "重复SKU code应失败(1006)" "$R" 1006

R=$(curl -s -X POST "$BASE/api/goods" -H "Content-Type: application/json" \
  -d '{"platformSku":"AMZ-IP15-BLK-128-001","salesId":"S3","name":"重复","salesPlatform":"AMAZON"}')
check "重复平台SKU应失败(1002)" "$R" 1002

echo ""
echo "===== 结果 ====="
echo "PASS: $pass"
echo "FAIL: $fail"
echo "TOTAL: $((pass + fail))"
[ $fail -eq 0 ] && echo "ALL TESTS PASSED" || echo "SOME TESTS FAILED"
