#!/usr/bin/env python3
"""汇总各模块的 JaCoCo CSV 报告，生成写入 GitHub Actions Job Summary 的 Markdown 表格，
并按模块行覆盖率门禁判定：低于阈值的模块收集明细输出到 stderr 并以非零码退出，使 CI 失败。

只统计生成了 target/site/jacoco/jacoco.csv 的模块；没有单元测试的模块不会产生报告。
差分 CI 下未受影响的模块本就无 csv，不进表格、也不判定门禁——门禁只对「本次构建
真的跑了单测并产出报告」的模块生效。

注意：JaCoCo prepare-agent 经 ${argLine} 属性向 surefire 注入 agent，任何模块若在
surefire 里显式配置 <argLine> 会覆盖注入导致覆盖率静默归零（当前全仓无此配置）。
"""

import csv
import glob
import os
import sys

# 行覆盖门禁阈值（百分数整数），键为模块目录名。
# 维护规则：初始值 = 全量基线锁底（floor(基线%) - 2，留 2pp 缓冲吸收测试增删的正常波动）；
# 待补厚模块在第 2-3 步完成后逐模块上调至 ≥ 40-50%（docs/phase2-quality-and-coverage-plan.md）。
# 改本表 = 改 CI 脚本 = 自动触发 affected-modules.py 的全量构建路径，属预期副作用。
# 2026-11-30 按最新全量基线锁底（max(原门禁, floor(基线%) - 2)），
# 同步拉齐此前停留在旧版起步/规划值的 waves-base / waves-goods / waves-logistics / waves-settlement 等模块。
LINE_THRESHOLD: dict[str, int] = {
    "waves-auth": 75,        # 基线 77.7%
    "waves-base": 85,        # 基线 87.4%（原起步门禁 50%）
    "waves-common": 57,      # 基线 59.4%
    "waves-eventing": 85,    # 基线 87.2%
    "waves-gateway": 79,     # 基线 81.0%
    "waves-goods": 82,       # 基线 84.1%（原规划达标线 45%）
    "waves-inventory": 76,   # 基线 78.5%（原 73%）
    "waves-logging-starter": 93,  # 基线 95.2%
    "waves-logistics": 82,   # 基线 84.8%（原规划达标线 45%）
    "waves-order": 62,       # 基线 64.1%
    "waves-order-sync/sync-spi": 85,
    "waves-order-sync/sync-platform-medusa": 85,
    "waves-order-sync/sync-platform-mock": 85,
    "waves-order-sync/sync-platform-amazon": 85,
    "waves-order-sync/sync-app": 91,  # 沿用原 waves-order-sync 门禁
    "waves-purchase": 78,    # 基线 79.8%（保持不回退）
    "waves-settlement": 73,  # 基线 75.5%（原待补厚门禁 23%）
    "waves-stats": 75,       # 阶段 3 第 4 站 1/4 新增底座
    "waves-task": 71,        # 基线 73.1%（原 70%）
    "waves-transfer": 74,    # 基线 76.6%
}


def coverage_totals(csv_path: str) -> tuple[int, int, int, int]:
    line_missed = line_covered = branch_missed = branch_covered = 0
    with open(csv_path, newline="", encoding="utf-8") as handle:
        for row in csv.DictReader(handle):
            line_missed += int(row["LINE_MISSED"])
            line_covered += int(row["LINE_COVERED"])
            branch_missed += int(row["BRANCH_MISSED"])
            branch_covered += int(row["BRANCH_COVERED"])
    return line_missed, line_covered, branch_missed, branch_covered


def percent(covered: int, total: int) -> str:
    return f"{covered / total * 100:.1f}%" if total else "-"


def meets_threshold(line_covered: int, line_total: int, threshold: int) -> bool:
    """整数交叉相乘判定 covered/total >= threshold/100，规避浮点边界误差（恰好等于阈值算达标）。

    Python int 任意精度无溢出；line_total == 0 视为无数据，不判定。
    """
    return line_total > 0 and line_covered * 100 >= threshold * line_total


def gate_column(module: str, line_covered: int, line_total: int) -> tuple[str, str | None]:
    """返回 (门禁列 Markdown, 失败明细或 None)。

    - 模块未配置阈值或 line_total == 0 → ("—", None)，不判定
    - 达标 → (✅, None)；未达标 → (❌, 明细)
    """
    threshold = LINE_THRESHOLD.get(module)
    if threshold is None or line_total == 0:
        return "—", None
    if meets_threshold(line_covered, line_total, threshold):
        return f"✅ 达标 (≥{threshold}%)", None
    detail = (
        f"{module}: 行覆盖 {percent(line_covered, line_total)} "
        f"({line_covered}/{line_total})，低于阈值 {threshold}%"
    )
    return f"❌ 未达标 (≥{threshold}%)", detail


def main() -> int:
    rows = []
    csv_paths = sorted(
        set(glob.glob("waves-*/target/site/jacoco/jacoco.csv"))
        | set(glob.glob("waves-*/*/target/site/jacoco/jacoco.csv"))
    )
    for csv_path in csv_paths:
        module = csv_path.rsplit(os.sep + "target" + os.sep, 1)[0]
        line_missed, line_covered, branch_missed, branch_covered = coverage_totals(csv_path)
        rows.append(
            (
                module,
                line_covered,
                line_missed + line_covered,
                branch_covered,
                branch_missed + branch_covered,
            )
        )

    print("## 单元测试覆盖率（JaCoCo）\n")
    if not rows:
        print("没有生成覆盖率数据（当前提交没有可统计的单元测试）。")
        return 0

    print("| 模块 | 行覆盖 | 分支覆盖 | 门禁 |")
    print("| --- | ---: | ---: | :--- |")
    total_line_covered = total_line = total_branch_covered = total_branch = 0
    failures: list[str] = []
    for module, line_covered, line_total, branch_covered, branch_total in rows:
        gate, detail = gate_column(module, line_covered, line_total)
        print(
            f"| `{module}` | {percent(line_covered, line_total)} "
            f"({line_covered}/{line_total}) | {percent(branch_covered, branch_total)} "
            f"({branch_covered}/{branch_total}) | {gate} |"
        )
        if detail:
            failures.append(detail)
        total_line_covered += line_covered
        total_line += line_total
        total_branch_covered += branch_covered
        total_branch += branch_total

    # 合计行不参与门禁判定（跨模块稀释会掩盖单模块回退）。
    print(
        f"| **合计** | **{percent(total_line_covered, total_line)}** "
        f"({total_line_covered}/{total_line}) | **{percent(total_branch_covered, total_branch)}** "
        f"({total_branch_covered}/{total_branch}) | — |"
    )
    print("\n完整 HTML/XML 报告见本次运行页面的 `jacoco-coverage` artifact。")

    # 表格已完整写入 stdout（CI 重定向到 $GITHUB_STEP_SUMMARY）后，失败明细走 stderr
    # 并以非零码退出，让 Coverage summary 步骤失败、CI 红灯。
    if failures:
        print(f"覆盖率门禁未通过（{len(failures)} 个模块）:", file=sys.stderr)
        for detail in failures:
            print(f"  {detail}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
