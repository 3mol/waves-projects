#!/usr/bin/env bash
# 一键启动 Kafka + 4 个微服务（goods/inventory/logistics/transfer），跑调拨 E2E 测试，结束清理。
# 链路（DDD 改造后，#44）：计划 → 调拨单确认 → 履约创建/下发/装箱/交运 → 签收 → COMPLETED。
#
# 使用：
#   ./transfer-test.sh             # 默认行为：起服务、跑测试、清理
#   ./transfer-test.sh --no-clean  # 跑完不清理（方便手动复测）
#   ./transfer-test.sh --build-only # 只编译不跑测试
#
# 前置：
#   - docker（用于 Kafka）
#   - JDK 21（自动探测 sdkman 目录，或通过 JAVA_HOME 显式指定）
set -euo pipefail

GREEN='\033[0;32m'
RED='\033[0;31m'
YELLOW='\033[1;33m'
NC='\033[0m'

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
MVNW="$ROOT_DIR/mvnw"
SERVICES_PIDS=()
DOCKER_STARTED=0
CLEANUP_ENABLED=1
BUILD_ONLY=0

# 解析参数
for arg in "$@"; do
  case "$arg" in
    --no-clean) CLEANUP_ENABLED=0 ;;
    --build-only) BUILD_ONLY=1 ;;
    *) echo "Unknown arg: $arg"; exit 1 ;;
  esac
done

# 选择 JDK 21：优先尊重 JAVA_HOME，但需要校验它确实是 21；否则回退到常见路径。
java_version() {
  local home="$1"
  [[ -x "$home/bin/java" ]] || return 1
  # 输出主版本号：JDK 9+ 是 "21.0.8"，JDK 8 是 "1.8.0_xxx"
  "$home/bin/java" -version 2>&1 \
    | awk -F\" '/version "/ {print $2; exit}' \
    | awk -F. '{ if ($1 == "1") print $2; else print $1 }'
}

JAVA21_HOME=""
if [[ -n "${JAVA_HOME:-}" ]] && [[ "$(java_version "$JAVA_HOME" 2>/dev/null || echo 0)" == "21" ]]; then
  JAVA21_HOME="$JAVA_HOME"
else
  for cand in \
    /home/huyujing/.sdkman/candidates/java/21.0.8-graal \
    /usr/lib/jvm/java-21-openjdk \
    /opt/java/21; do
    if [[ "$(java_version "$cand" 2>/dev/null || echo 0)" == "21" ]]; then
      JAVA21_HOME="$cand"; break
    fi
  done
fi
if [[ -z "$JAVA21_HOME" ]]; then
  echo -e "${RED}✗ 找不到 JDK 21，请通过 JAVA_HOME 显式指定${NC}" >&2
  exit 1
fi
export JAVA_HOME="$JAVA21_HOME"
export PATH="$JAVA_HOME/bin:$PATH"
echo -e "${YELLOW}使用 JAVA_HOME=$JAVA_HOME ($("$JAVA_HOME/bin/java" -version 2>&1 | head -1))${NC}"

log()  { echo -e "${GREEN}[$(date +%H:%M:%S)]${NC} $*"; }
warn() { echo -e "${YELLOW}[$(date +%H:%M:%S)]${NC} $*"; }
err()  { echo -e "${RED}[$(date +%H:%M:%S)]${NC} $*" >&2; }

cleanup() {
  if [[ "$CLEANUP_ENABLED" -ne 1 ]]; then
    warn "跳过清理（--no-clean）"
    return
  fi
  log "清理后台服务..."
  for pid in "${SERVICES_PIDS[@]:-}"; do
    # Kill whole process group (setsid created new session). Fall back to plain kill.
    kill -- -"$pid" 2>/dev/null || kill "$pid" 2>/dev/null || true
  done
  if [[ ${#SERVICES_PIDS[@]} -gt 0 ]]; then
    sleep 3
    for pid in "${SERVICES_PIDS[@]}"; do
      kill -9 -- -"$pid" 2>/dev/null || kill -9 "$pid" 2>/dev/null || true
    done
  fi
  # Best-effort sweep for any orphaned spring-boot:run JVMs started by this script
  pkill -f "waves-(goods|inventory|logistics|transfer).*spring-boot:run" 2>/dev/null || true
  if [[ "$DOCKER_STARTED" -eq 1 ]]; then
    log "停止 docker compose..."
    docker compose -f "$ROOT_DIR/docker-compose.yml" down -v 2>/dev/null || true
  fi
}
trap cleanup EXIT INT TERM

wait_for_port() {
  local port="$1" name="$2" max="${3:-60}"
  local attempt=1
  while (( attempt <= max )); do
    if curl -fsS -o /dev/null "http://localhost:$port/actuator/health" 2>/dev/null \
       || (echo > /dev/tcp/127.0.0.1/$port) 2>/dev/null; then
      log "$name 就绪 (port $port)"
      return 0
    fi
    attempt=$((attempt + 1))
    sleep 2
  done
  err "$name 启动超时 (port $port)"
  return 1
}

# 本仓库没有 parent pom，每个模块各自独立构建。
# 按依赖顺序逐模块 install：底层先于上层。
BUILD_ORDER=(
  waves-bom
  waves-common
  waves-eventing
  clients
  waves-goods
  waves-inventory
  waves-logistics
  waves-transfer
  waves-test
)

# 1. 启动 Kafka
log "启动 Kafka (docker compose)..."
if ! docker compose -f "$ROOT_DIR/docker-compose.yml" up -d kafka >/dev/null 2>&1; then
  err "docker compose 启动 Kafka 失败"
  exit 1
fi
DOCKER_STARTED=1
wait_for_port 9092 "Kafka" 60 || exit 1

# 2. 编译依赖模块（按依赖顺序）
log "编译 ${BUILD_ORDER[*]}..."
for mod in "${BUILD_ORDER[@]}"; do
  log "  → mvn install $mod"
  if ! (cd "$ROOT_DIR/$mod" && "$MVNW" -q install -DskipTests 2>&1 | tail -20); then
    err "$mod 编译失败"
    exit 1
  fi
done
log "编译完成"

if [[ "$BUILD_ONLY" -eq 1 ]]; then
  log "--build-only 模式，跳过启动服务与测试"
  CLEANUP_ENABLED=1
  exit 0
fi

# 3. 启动 4 个服务
# 用 setsid 把每个服务放进独立进程组，$! 捕获的就是组长 PID，
# 清理时 `kill -- -$pid` 即可带走整个 mvnw + JVM 进程树。
start_service() {
  local module="$1" port="$2" name="$3"
  log "启动 $name (module=$module, port=$port)..."
  setsid bash -c "cd '$ROOT_DIR/$module' && exec '$MVNW' -q spring-boot:run" \
    > "/tmp/waves-$module.log" 2>&1 &
  SERVICES_PIDS+=("$!")
  wait_for_port "$port" "$name" 90 || {
    err "$name 启动失败，日志：/tmp/waves-$module.log"
    tail -40 "/tmp/waves-$module.log" || true
    exit 1
  }
}

start_service waves-goods      8081 "Goods Service"
start_service waves-inventory  8086 "Inventory Service"
start_service waves-logistics  8088 "Logistics Service"
start_service waves-transfer   8087 "Transfer Service"

# 4. 跑集成测试
log "运行 TransferE2ETest (waves-test, integration tag)..."
if (cd "$ROOT_DIR/waves-test" && "$MVNW" -q test \
    -DexcludedGroups= \
    -Dgroups=integration \
    -Dtest=TransferE2ETest 2>&1 | tee /tmp/waves-transfer-test.log); then
  log "===== 测试通过 ====="
  exit_code=0
else
  err "===== 测试失败 ====="
  exit_code=1
fi

exit "$exit_code"
