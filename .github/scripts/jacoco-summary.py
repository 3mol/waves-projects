#!/usr/bin/env python3
"""汇总各 Gradle 模块的 JaCoCo CSV 报告，生成写入 GitHub Actions Job Summary 的 Markdown 表格，
并按模块行覆盖率门禁判定：低于阈值的模块收集明细输出到 stderr 并以非零码退出，使 CI 失败。

只统计生成了 build/reports/jacoco/test/jacocoTestReport.csv 的模块；
差分 CI 下未受影响的模块无 CSV，不进表格、也不判定门禁。
"""

import csv
import glob
import os
import sys

# 行覆盖门禁阈值（百分数整数），键为模块目录名。
LINE_THRESHOLD: dict[str, int] = {
    "waves-auth": 75,
    "waves-base": 85,
    "waves-common": 57,
    "waves-eventing": 85,
    "waves-gateway": 79,
    "waves-logging-starter": 93,
    "waves-connector/sync-spi": 85,
    "waves-connector/sync-platform-medusa": 85,
    "waves-connector/sync-platform-mock": 85,
    "waves-connector/sync-platform-amazon": 85,
    "waves-connector/sync-app": 91,
    "waves-stats": 75,
    "waves-supply-chain": 80,
    "waves-supply-chain/inventory": 76,
    "waves-supply-chain/logistics": 82,
    "waves-supply-chain/purchase": 78,
    "waves-supply-chain/settlement": 73,
    "waves-supply-chain/transfer": 74,
    "waves-task": 71,
    "waves-trade": 80,
    "waves-trade/goods": 82,
    "waves-trade/order": 62,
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
    return line_total > 0 and line_covered * 100 >= threshold * line_total


def gate_column(module: str, line_covered: int, line_total: int) -> tuple[str, str | None]:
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
        set(glob.glob("waves-*/build/reports/jacoco/test/jacocoTestReport.csv"))
        | set(glob.glob("waves-*/*/build/reports/jacoco/test/jacocoTestReport.csv"))
    )
    for csv_path in csv_paths:
        module = csv_path.rsplit(os.sep + "build" + os.sep, 1)[0]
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

    print(
        f"| **合计** | **{percent(total_line_covered, total_line)}** "
        f"({total_line_covered}/{total_line}) | **{percent(total_branch_covered, total_branch)}** "
        f"({total_branch_covered}/{total_branch}) | — |"
    )
    print("\n完整 HTML/XML 报告见本次运行页面的 `jacoco-coverage` artifact。")

    if failures:
        print(f"覆盖率门禁未通过（{len(failures)} 个模块）:", file=sys.stderr)
        for detail in failures:
            print(f"  {detail}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
