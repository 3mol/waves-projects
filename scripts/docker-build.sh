#!/usr/bin/env bash
# waves 智能构建脚本
#
# 特性：
#   - 自动 build base 镜像（Docker 分层缓存命中 <1 秒，无脑跑）
#   - TUI 多选要构建的服务（基于 fzf，支持模糊搜索 + Tab 多选）
#   - 也可通过参数直接指定，跳过 TUI
#
# 用法：
#   ./scripts/docker-build.sh                # TUI 选择服务
#   ./scripts/docker-build.sh --all          # 全部 12 个服务
#   ./scripts/docker-build.sh --backend      # 全部 11 个后端服务（不含前端）
#   ./scripts/docker-build.sh --frontend     # 仅前端
#   ./scripts/docker-build.sh waves-goods waves-order  # 指定服务
#   ./scripts/docker-build.sh --no-base      # 跳过 base 构建（极端情况下节省那 1 秒）
#   ./scripts/docker-build.sh --help

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

BACKEND_SERVICES=(
  waves-base waves-goods waves-order waves-settlement waves-purchase
  waves-inventory waves-transfer waves-logistics
  waves-stats waves-order-sync waves-task waves-auth waves-gateway waves-demo
)
ALL_SERVICES=("${BACKEND_SERVICES[@]}" waves-frontend)

# ---------- 参数解析 ----------
build_base=true
explicit_selection=false
selected=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    -h|--help)
      sed -n '2,16p' "$0" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    --no-base)    build_base=false ;;
    --all)        selected=("${ALL_SERVICES[@]}");    explicit_selection=true ;;
    --backend)    selected=("${BACKEND_SERVICES[@]}"); explicit_selection=true ;;
    --frontend)   selected=(waves-frontend);          explicit_selection=true ;;
    --*)          echo "未知选项: $1" >&2; exit 2 ;;
    *)
      # 校验是已知服务
      if [[ " ${ALL_SERVICES[*]} " != *" $1 "* ]]; then
        echo "未知服务: $1" >&2
        echo "已知: ${ALL_SERVICES[*]}" >&2
        exit 2
      fi
      selected+=("$1")
      explicit_selection=true
      ;;
  esac
  shift
done

# ---------- TUI 选择（如果没有显式指定）----------
if ! $explicit_selection; then
  if command -v fzf >/dev/null 2>&1; then
    echo "用 fzf 选择要构建的服务（Tab 多选，Enter 确认，ESC 取消）："
    # --no-sort 保持原顺序；-m 多选；header 提示
    mapfile -t selected < <(
      printf '%s\n' "${ALL_SERVICES[@]}" \
      | fzf -m \
            --height=15 \
            --reverse \
            --no-sort \
            --prompt="服务> " \
            --header="Tab: 多选 | Enter: 确认 | ESC: 取消 | 输入文字: 模糊搜索" \
            --bind='ctrl-a:select-all,ctrl-d:deselect-all'
    )
    if [[ ${#selected[@]} -eq 0 ]]; then
      echo "未选择任何服务，退出。"
      exit 0
    fi
  else
    # fallback：数字列表
    echo "fzf 不可用，使用数字列表选择。可选服务："
    for i in "${!ALL_SERVICES[@]}"; do
      printf "  [%2d] %s\n" "$((i+1))" "${ALL_SERVICES[$i]}"
    done
    echo "  [ a] 全部"
    echo
    read -r -p "输入序号（逗号或空格分隔，a=all）> " choice
    if [[ "$choice" == "a" ]]; then
      selected=("${ALL_SERVICES[@]}")
    else
      # 把逗号和空格都拆成数组
      IFS=', ' read -ra indices <<< "$choice"
      for idx in "${indices[@]}"; do
        [[ -z "$idx" ]] && continue
        if ! [[ "$idx" =~ ^[0-9]+$ ]] || (( idx < 1 || idx > ${#ALL_SERVICES[@]} )); then
          echo "无效序号: $idx" >&2
          exit 2
        fi
        selected+=("${ALL_SERVICES[$((idx-1))]}")
      done
    fi
    [[ ${#selected[@]} -eq 0 ]] && { echo "未选择任何服务"; exit 1; }
  fi
fi

# ---------- 执行 ----------
echo
echo "▶ 选中构建 ${#selected[@]} 个服务: ${selected[*]}"
echo

# 1. base（缓存命中 <1s，跑一下让 Docker 自己判断要不要重 build）
if $build_base; then
  echo "▶ [1/2] base 镜像（依赖 Docker 自动缓存）"
  docker build -f deploy/docker/Dockerfile.base -t waves-base:local .
  echo
fi

# 2. 选中的服务（compose 自己也会用缓存）
echo "▶ [2/2] 服务镜像"
docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.demo.yml build "${selected[@]}"

echo
echo "✓ 完成。下一步: docker compose -f deploy/docker-compose.yml up -d"
