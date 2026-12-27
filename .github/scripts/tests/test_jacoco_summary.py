#!/usr/bin/env python3
"""jacoco-summary.py 的轻量自测（零依赖，python3 直接运行，CI detect 作业每次执行）。

用法：
    python3 .github/scripts/tests/test_jacoco_summary.py

覆盖场景（issue #71 门禁验收）：
 1. 达标模块                 → exit 0，表格含 ✅
 2. 未达标模块               → exit 1，stderr 含模块名与阈值
 3. 无任何 csv               → exit 0，打印"没有生成覆盖率数据"文案
 4. 有 csv 但无阈值配置      → 门禁列 —，exit 0
 5. 恰好等于阈值             → 达标（整数交叉相乘的 == 分支）
 6. 差一行低于阈值           → 未达标
 7. 多模块混合               → 一个达标 + 一个未达标 → exit 1
 8. 合计行                   → 门禁列为 —，不产生失败明细
 9. line_total=0 的 csv      → 门禁列 —，exit 0（无数据不判定）
10. 阈值表有、本次无 csv     → 模块不进表格、不判定（差分 CI 语义）
11. meets_threshold 纯函数边界（0 total / 恰好相等 / 大数无溢出）
"""

from __future__ import annotations

import contextlib
import importlib.util
import io
import os
import sys
import tempfile

TESTS_DIR = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(TESTS_DIR, "..", "jacoco-summary.py")

_spec = importlib.util.spec_from_file_location("jacoco_summary", SCRIPT)
js = importlib.util.module_from_spec(_spec)  # type: ignore[arg-type]
_spec.loader.exec_module(js)  # type: ignore[union-attr]

_failures: list[str] = []


def check(name: str, cond: bool, detail: str = "") -> None:
    status = "PASS" if cond else "FAIL"
    print(f"[{status}] {name}" + (f" — {detail}" if detail and not cond else ""))
    if not cond:
        _failures.append(name)


# JaCoCo report 真实表头（coverage_totals 只取 BRANCH_* / LINE_* 四列）。
CSV_HEADER = (
    "GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,"
    "BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,"
    "COMPLEXITY_MISSED,COMPLEXITY_COVERED,METHOD_MISSED,METHOD_COVERED"
)


def make_csv(root: str, module: str, line_missed: int, line_covered: int,
             branch_missed: int = 0, branch_covered: int = 0) -> None:
    d = os.path.join(root, module, "target", "site", "jacoco")
    os.makedirs(d)
    with open(os.path.join(d, "jacoco.csv"), "w", encoding="utf-8") as f:
        f.write(CSV_HEADER + "\n")
        f.write(
            f"x,p,C,{line_missed * 3},{line_covered * 3},{branch_missed},{branch_covered},"
            f"{line_missed},{line_covered},0,0,0,0\n"
        )


def run_main() -> tuple[int, str, str]:
    out, err = io.StringIO(), io.StringIO()
    with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
        code = js.main()
    return code, out.getvalue(), err.getvalue()


def in_temp_root(fn) -> None:
    """在空临时目录中执行 fn(tmpdir)，finally 还原 cwd（脚本用相对路径 glob，必须 chdir）。"""
    old = os.getcwd()
    with tempfile.TemporaryDirectory() as tmp:
        os.chdir(tmp)
        try:
            fn(tmp)
        finally:
            os.chdir(old)


def with_threshold(threshold: dict[str, int], fn) -> None:
    """临时替换 LINE_THRESHOLD 执行 fn（结束恢复），测试不依赖真实基线数值。"""
    saved = dict(js.LINE_THRESHOLD)
    js.LINE_THRESHOLD.clear()
    js.LINE_THRESHOLD.update(threshold)
    try:
        fn()
    finally:
        js.LINE_THRESHOLD.clear()
        js.LINE_THRESHOLD.update(saved)


def run_scenarios() -> None:
    # ---- 场景 1：达标模块 → exit 0，表格含 ✅ ----
    def s1():
        make_csv(os.getcwd(), "waves-a", 30, 70)  # 70% >= 50
        code, out, err = run_main()
        check("pass-exit0", code == 0)
        check("pass-markdown-has-check", "✅" in out and "≥50%" in out)
        check("pass-no-stderr", err == "")

    with_threshold({"waves-a": 50}, lambda: in_temp_root(lambda tmp: s1()))

    # ---- 场景 2：未达标模块 → exit 1，stderr 含模块名与阈值 ----
    def s2():
        make_csv(os.getcwd(), "waves-b", 80, 20)  # 20% < 50
        code, out, err = run_main()
        check("fail-exit1", code == 1)
        check("fail-markdown-still-complete", "| `waves-b` |" in out and "❌" in out
              and "**合计**" in out and "jacoco-coverage" in out)
        check("fail-stderr-detail", "waves-b" in err and "50%" in err and "20.0%" in err)

    with_threshold({"waves-b": 50}, lambda: in_temp_root(lambda tmp: s2()))

    # ---- 场景 3：无任何 csv → exit 0，打印无数据文案 ----
    def s3():
        code, out, _ = run_main()
        check("no-csv-exit0", code == 0)
        check("no-csv-message", "没有生成覆盖率数据" in out)

    in_temp_root(lambda tmp: s3())

    # ---- 场景 4：有 csv 但无阈值配置 → 门禁列 —，exit 0 ----
    def s4():
        make_csv(os.getcwd(), "waves-c", 50, 50)
        code, out, err = run_main()
        check("no-threshold-exit0", code == 0 and err == "")
        check("no-threshold-dash", "| `waves-c` |" in out and "—" in out
              and "✅" not in out and "❌" not in out)

    in_temp_root(lambda tmp: with_threshold({}, s4))

    # ---- 场景 5：恰好等于阈值 → 达标（== 分支，2/5 = 40% 对阈值 40）----
    def s5():
        make_csv(os.getcwd(), "waves-d", 3, 2)
        code, out, _ = run_main()
        check("exactly-at-threshold-passes", code == 0 and "✅" in out)

    with_threshold({"waves-d": 40}, lambda: in_temp_root(lambda tmp: s5()))

    # ---- 场景 6：差一行低于阈值 → 未达标（2/6 = 33.3% 对阈值 40）----
    def s6():
        make_csv(os.getcwd(), "waves-e", 4, 2)
        code, _, err = run_main()
        check("one-line-short-fails", code == 1 and "waves-e" in err)

    with_threshold({"waves-e": 40}, lambda: in_temp_root(lambda tmp: s6()))

    # ---- 场景 7：多模块混合 → 一个达标 + 一个未达标 → exit 1 ----
    def s7():
        make_csv(os.getcwd(), "waves-f", 10, 90)   # 90% >= 50 ✅
        make_csv(os.getcwd(), "waves-g", 90, 10)   # 10% < 50 ❌
        code, out, err = run_main()
        check("mixed-exit1", code == 1)
        check("mixed-both-rows", "| `waves-f` |" in out and "| `waves-g` |" in out)
        check("mixed-only-failing-in-stderr", "waves-f" not in err and "waves-g" in err)

    with_threshold({"waves-f": 50, "waves-g": 50}, lambda: in_temp_root(lambda tmp: s7()))

    # ---- 场景 8：合计行门禁列为 — ----
    def s8():
        make_csv(os.getcwd(), "waves-h", 30, 70)
        code, out, _ = run_main()
        total_row = next((l for l in out.splitlines() if l.startswith("| **合计**")), "")
        check("total-row-dash", "—" in total_row and "✅" not in total_row)

    with_threshold({"waves-h": 50}, lambda: in_temp_root(lambda tmp: s8()))

    # ---- 场景 9：line_total=0 的 csv → 门禁列 —，exit 0 ----
    def s9():
        make_csv(os.getcwd(), "waves-i", 0, 0)
        code, out, err = run_main()
        check("zero-total-dash-exit0", code == 0 and err == "" and "—" in out
              and "✅" not in out and "❌" not in out)

    with_threshold({"waves-i": 40}, lambda: in_temp_root(lambda tmp: s9()))

    # ---- 场景 10：阈值表有、本次无 csv → 模块不进表格、不判定 ----
    def s10():
        make_csv(os.getcwd(), "waves-j", 30, 70)
        code, out, err = run_main()
        check("missing-csv-module-skipped", code == 0 and "waves-k" not in out and err == "")

    with_threshold({"waves-j": 50, "waves-k": 50}, lambda: in_temp_root(lambda tmp: s10()))

    # ---- 场景 11：两级子模块（如 waves-order-sync/sync-app）正常扫描与门禁判定 ----
    def s11():
        make_csv(os.getcwd(), "waves-order-sync/sync-app", 8, 92)
        make_csv(os.getcwd(), "waves-order-sync/sync-spi", 20, 80)
        code, out, err = run_main()
        check("nested-module-exit1", code == 1)
        check("nested-module-pass-row", "| `waves-order-sync/sync-app` |" in out and "✅ 达标 (≥91%)" in out)
        check("nested-module-fail-stderr", "waves-order-sync/sync-spi" in err and "85%" in err)

    with_threshold(
        {"waves-order-sync/sync-app": 91, "waves-order-sync/sync-spi": 85},
        lambda: in_temp_root(lambda tmp: s11()),
    )


def run_pure_function() -> None:
    check("meets-zero-total-false", js.meets_threshold(0, 0, 0) is False)
    check("meets-exact-equality", js.meets_threshold(2, 5, 40) is True)
    check("meets-just-below", js.meets_threshold(199, 500, 40) is False)
    check("meets-large-no-overflow", js.meets_threshold(10**18, 10**18, 100) is True)
    check("meets-threshold-zero-with-data", js.meets_threshold(1, 1000, 0) is True)


def main() -> int:
    print(f"script: {SCRIPT}\n")
    run_scenarios()
    print()
    run_pure_function()
    print()
    if _failures:
        print(f"FAILED: {len(_failures)} 项未通过: {_failures}")
        return 1
    print("全部场景通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
