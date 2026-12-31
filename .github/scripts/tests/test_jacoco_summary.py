#!/usr/bin/env python3
"""jacoco-summary.py 的轻量自测（Gradle CSV 布局，零依赖，python3 直接运行）。"""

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


CSV_HEADER = (
    "GROUP,PACKAGE,CLASS,INSTRUCTION_MISSED,INSTRUCTION_COVERED,"
    "BRANCH_MISSED,BRANCH_COVERED,LINE_MISSED,LINE_COVERED,"
    "COMPLEXITY_MISSED,COMPLEXITY_COVERED,METHOD_MISSED,METHOD_COVERED"
)


def make_csv(root: str, module: str, line_missed: int, line_covered: int,
             branch_missed: int = 0, branch_covered: int = 0) -> None:
    d = os.path.join(root, module, "build", "reports", "jacoco", "test")
    os.makedirs(d)
    with open(os.path.join(d, "jacocoTestReport.csv"), "w", encoding="utf-8") as f:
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
    old = os.getcwd()
    with tempfile.TemporaryDirectory() as tmp:
        os.chdir(tmp)
        try:
            fn(tmp)
        finally:
            os.chdir(old)


def with_threshold(threshold: dict[str, int], fn) -> None:
    saved = dict(js.LINE_THRESHOLD)
    js.LINE_THRESHOLD.clear()
    js.LINE_THRESHOLD.update(threshold)
    try:
        fn()
    finally:
        js.LINE_THRESHOLD.clear()
        js.LINE_THRESHOLD.update(saved)


def run_scenarios() -> None:
    def s1():
        make_csv(os.getcwd(), "waves-a", 30, 70)
        code, out, err = run_main()
        check("pass-exit0", code == 0)
        check("pass-markdown-has-check", "✅" in out and "≥50%" in out)
        check("pass-no-stderr", err == "")

    with_threshold({"waves-a": 50}, lambda: in_temp_root(lambda tmp: s1()))

    def s2():
        make_csv(os.getcwd(), "waves-b", 80, 20)
        code, out, err = run_main()
        check("fail-exit1", code == 1)
        check("fail-markdown-still-complete", "| `waves-b` |" in out and "❌" in out and "**合计**" in out)
        check("fail-stderr-detail", "waves-b" in err and "50%" in err and "20.0%" in err)

    with_threshold({"waves-b": 50}, lambda: in_temp_root(lambda tmp: s2()))

    def s3():
        code, out, _ = run_main()
        check("no-csv-exit0", code == 0)
        check("no-csv-message", "没有生成覆盖率数据" in out)

    in_temp_root(lambda tmp: s3())

    def s4():
        make_csv(os.getcwd(), "waves-c", 50, 50)
        code, out, err = run_main()
        check("no-threshold-exit0", code == 0 and err == "")
        check("no-threshold-dash", "| `waves-c` |" in out and "—" in out and "✅" not in out and "❌" not in out)

    in_temp_root(lambda tmp: with_threshold({}, s4))

    def s5():
        make_csv(os.getcwd(), "waves-d", 3, 2)
        code, out, _ = run_main()
        check("exactly-at-threshold-passes", code == 0 and "✅" in out)

    with_threshold({"waves-d": 40}, lambda: in_temp_root(lambda tmp: s5()))

    def s6():
        make_csv(os.getcwd(), "waves-e", 4, 2)
        code, _, err = run_main()
        check("one-line-short-fails", code == 1 and "waves-e" in err)

    with_threshold({"waves-e": 40}, lambda: in_temp_root(lambda tmp: s6()))

    def s7():
        make_csv(os.getcwd(), "waves-f", 10, 90)
        make_csv(os.getcwd(), "waves-g", 90, 10)
        code, out, err = run_main()
        check("mixed-exit1", code == 1)
        check("mixed-both-rows", "| `waves-f` |" in out and "| `waves-g` |" in out)
        check("mixed-only-failing-in-stderr", "waves-f" not in err and "waves-g" in err)

    with_threshold({"waves-f": 50, "waves-g": 50}, lambda: in_temp_root(lambda tmp: s7()))

    def s8():
        make_csv(os.getcwd(), "waves-h", 30, 70)
        code, out, _ = run_main()
        total_row = next((l for l in out.splitlines() if l.startswith("| **合计**")), "")
        check("total-row-dash", "—" in total_row and "✅" not in total_row)

    with_threshold({"waves-h": 50}, lambda: in_temp_root(lambda tmp: s8()))

    def s9():
        make_csv(os.getcwd(), "waves-i", 0, 0)
        code, out, err = run_main()
        check("zero-total-dash-exit0", code == 0 and err == "" and "—" in out and "✅" not in out and "❌" not in out)

    with_threshold({"waves-i": 40}, lambda: in_temp_root(lambda tmp: s9()))

    def s10():
        make_csv(os.getcwd(), "waves-j", 30, 70)
        code, out, err = run_main()
        check("missing-csv-module-skipped", code == 0 and "waves-k" not in out and err == "")

    with_threshold({"waves-j": 50, "waves-k": 50}, lambda: in_temp_root(lambda tmp: s10()))

    # 两级子模块（waves-connector/*）
    def s11():
        make_csv(os.getcwd(), "waves-connector/sync-app", 8, 92)
        make_csv(os.getcwd(), "waves-connector/sync-spi", 20, 80)
        code, out, err = run_main()
        check("nested-module-exit1", code == 1)
        check("nested-module-pass-row", "| `waves-connector/sync-app` |" in out and "✅ 达标 (≥91%)" in out)
        check("nested-module-fail-stderr", "waves-connector/sync-spi" in err and "85%" in err)

    with_threshold(
        {"waves-connector/sync-app": 91, "waves-connector/sync-spi": 85},
        lambda: in_temp_root(lambda tmp: s11()),
    )

    # 父薄壳 + 嵌套子模块同时存在（waves-trade 与 waves-trade/goods）
    def s12():
        make_csv(os.getcwd(), "waves-trade", 15, 85)
        make_csv(os.getcwd(), "waves-trade/goods", 20, 80)
        code, out, err = run_main()
        check("parent-and-child-exit1", code == 1)
        check("parent-pass-row", "| `waves-trade` |" in out and "✅ 达标 (≥80%)" in out)
        check("child-fail-stderr", "waves-trade/goods" in err and "82%" in err)

    with_threshold(
        {"waves-trade": 80, "waves-trade/goods": 82},
        lambda: in_temp_root(lambda tmp: s12()),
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
