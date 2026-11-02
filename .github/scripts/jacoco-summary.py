#!/usr/bin/env python3
"""汇总各模块的 JaCoCo CSV 报告，生成写入 GitHub Actions Job Summary 的 Markdown 表格。

只统计生成了 target/site/jacoco/jacoco.csv 的模块；没有单元测试的模块不会产生报告。
"""

import csv
import glob
import os
import sys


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


def main() -> int:
    rows = []
    for csv_path in sorted(glob.glob("waves-*/target/site/jacoco/jacoco.csv")):
        module = csv_path.split(os.sep)[0]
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

    print("| 模块 | 行覆盖 | 分支覆盖 |")
    print("| --- | ---: | ---: |")
    total_line_covered = total_line = total_branch_covered = total_branch = 0
    for module, line_covered, line_total, branch_covered, branch_total in rows:
        print(
            f"| `{module}` | {percent(line_covered, line_total)} "
            f"({line_covered}/{line_total}) | {percent(branch_covered, branch_total)} "
            f"({branch_covered}/{branch_total}) |"
        )
        total_line_covered += line_covered
        total_line += line_total
        total_branch_covered += branch_covered
        total_branch += branch_total

    print(
        f"| **合计** | **{percent(total_line_covered, total_line)}** "
        f"({total_line_covered}/{total_line}) | **{percent(total_branch_covered, total_branch)}** "
        f"({total_branch_covered}/{total_branch}) |"
    )
    print("\n完整 HTML/XML 报告见本次运行页面的 `jacoco-coverage` artifact。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
