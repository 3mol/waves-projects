#!/usr/bin/env bash
# waves 智能构建脚本（Gradle 9.6.1，已移除 Maven 基础镜像步骤）
#
# 用法：
#   ./scripts/docker-build.sh                     # TUI 选择服务
#   ./scripts/docker-build.sh --all               # 全部 10 个服务（9 后端 + 前端）
#   ./scripts/docker-build.sh --backend           # 全部 9 个后端服务（含按需 waves-demo）
#   ./scripts/docker-build.sh --frontend          # 仅前端
#   ./scripts/docker-build.sh waves-trade waves-supply-chain  # 指定服务
#   ./scripts/docker-build.sh --help

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

BACKEND_SERVICES=(
  waves-auth waves-base waves-trade waves-supply-chain
  waves-connector waves-stats waves-task waves-gateway waves-demo
)
ALL_SERVICES=("${BACKEND_SERVICES[@]}" waves-frontend)

# ---------- 参数解析 ----------
explicit_selection=false
selected=()

while [[ $# -gt 0 ]]; do
  case "$1" in
    -h|--help)
      sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    --no-base)    ;; # 兼容旧参数：Gradle Dockerfile 无前置 base 镜像构建
    --all)        selected=("${ALL_SERVICES[@]}");    explicit_selection=true ;;
    --backend)    selected=("${BACKEND_SERVICES[@]}"); explicit_selection=true ;;
    --frontend)   selected=(waves-frontend);          explicit_selection=true ;;
    --*)          echo "未知选项: $1" >&2; exit 2 ;;
    *)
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

docker compose -f deploy/docker-compose.yml -f deploy/docker-compose.demo.yml build "${selected[@]}"

echo
echo "✓ 完成。下一步: docker compose -f deploy/docker-compose.yml up -d"
