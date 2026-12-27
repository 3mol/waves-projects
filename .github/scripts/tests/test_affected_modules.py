#!/usr/bin/env python3
"""affected-modules.py 的轻量自测（零依赖，python3 直接运行，CI detect 作业每次执行）。

用法：
    python3 .github/scripts/tests/test_affected_modules.py [repo-root]

覆盖场景（对应 issue #25 的两条验收）：
 1. 仅改 .github/scripts/  → 触发全量（此前被 IGNORE_RE 吞掉，CI 零验证合入）
 2. 仅改 waves-goods      → 只影响 goods（无兄弟直接依赖 waves-goods 产物）
 3. 改 waves-common       → 扩散到依赖它的模块，但不触发 force_full
 4. 改 waves-bom          → 全量
 5. 改模块外根/构建文件   → 全量（deploy/docker/Dockerfile.base 等）
 6. 改 docs/、*.md        → 全部忽略，affected 为空
 7. 改 waves-frontend     → 只触发 frontend
 8. ORDER 漏模块          → 启动校验报错退出，而非输出时静默剔除
 9. 清单与磁盘不一致      → 启动校验报错退出（新模块目录忘加清单 / 清单残留）
10. SHARED 引用未知模块   → 启动校验报错退出
11. 按 ci.yml 的调用方式子进程跑一遍（空 diff / 空 base 回退全量 / shared_modules 输出）
"""

from __future__ import annotations

import importlib.util
import os
import subprocess
import sys

TESTS_DIR = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(TESTS_DIR, "..", "affected-modules.py")
REPO = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(TESTS_DIR, "..", "..", ".."))

_spec = importlib.util.spec_from_file_location("affected_modules", SCRIPT)
am = importlib.util.module_from_spec(_spec)  # type: ignore[arg-type]
_spec.loader.exec_module(am)  # type: ignore[union-attr]

_failures: list[str] = []


def check(name: str, cond: bool, detail: str = "") -> None:
    status = "PASS" if cond else "FAIL"
    print(f"[{status}] {name}" + (f" — {detail}" if detail and not cond else ""))
    if not cond:
        _failures.append(name)


def expect_exit(name: str, fn, *args) -> None:
    """断言 fn(*args) 抛 SystemExit（validate_catalog 的失败路径）。"""
    try:
        fn(*args)
    except SystemExit:
        check(name, True)
    else:
        check(name, False, "未报错退出")


def run_scenarios() -> None:
    depends_on = am.parse_depends_on(REPO)

    def affected_of(*changed: str):
        return am.affected_from_changed(set(changed), depends_on)

    # ---- 场景 1：仅改 .github/scripts/ → 全量（issue #25 核心 bug）----
    affected, full, frontend = affected_of(".github/scripts/affected-modules.py")
    check("scripts-change-forces-full", full and frontend and affected == set(am.MODULES))
    check("scripts-not-ignored-by-ignore-re", am.IGNORE_RE.search(".github/scripts/jacoco-summary.py") is None)
    check("workflows-still-not-ignored", am.IGNORE_RE.search(".github/workflows/ci.yml") is None)

    # ---- 场景 2：仅改 waves-goods → 只有 goods ----
    affected, full, frontend = affected_of("waves-goods/src/main/kotlin/Foo.kt")
    check("goods-only", not full and not frontend and affected == {"waves-goods"})

    # ---- 场景 3：改 waves-common → 扩散到依赖方，但不 force_full ----
    affected, full, frontend = affected_of("waves-common/src/main/kotlin/cc/miaooo/waves/common/entity/BaseEntity.kt")
    check(
        "common-spreads",
        not full and not frontend
        and {"waves-common", "waves-goods", "waves-order", "waves-test"} <= affected
        and "waves-bom" not in affected,
        f"affected={sorted(affected)}",
    )

    # ---- 场景 3b：改 waves-logging-starter → 扩散到接入服务，但不影响 gateway / bom ----
    affected, full, frontend = affected_of("waves-logging-starter/src/main/kotlin/cc/miaooo/waves/logging/config/WavesLoggingAutoConfiguration.kt")
    check(
        "logging-starter-spreads",
        not full and not frontend
        and {"waves-logging-starter", "waves-auth", "waves-goods", "waves-order", "waves-transfer"} <= affected
        and "waves-gateway" not in affected
        and "waves-bom" not in affected,
        f"affected={sorted(affected)}",
    )

    # ---- 场景 4：改 waves-bom → 全量 ----
    affected, full, frontend = affected_of("waves-bom/pom.xml")
    check("bom-forces-full", full and affected == set(am.MODULES))

    # ---- 场景 5：模块外根文件 → 全量 ----
    affected, full, frontend = affected_of("deploy/docker/Dockerfile.base")
    check("root-file-forces-full", full and frontend and affected == set(am.MODULES))

    # ---- 场景 6：忽略路径 → 全部跳过 ----
    affected, full, frontend = affected_of("docs/design.md", "README.md", "deploy/observability/grafana/dashboards/x.json", "deploy/observability/loki/loki-config.yml", "deploy/helm/waves/values.yaml", "deploy/flux/helmrelease.yaml", "deploy/medusa/docker-compose.yml")
    check("ignored-paths-skip-all", not full and not frontend and affected == set())

    # ---- 场景 7：仅前端 → 只触发 frontend ----
    affected, full, frontend = affected_of("waves-frontend/src/App.tsx")
    check("frontend-only", frontend and not full and affected == set())

    # ---- 场景 8：db/migration/<module>/... 精确映射到对应模块，不触发全量 ----
    affected, full, frontend = affected_of("db/migration/waves-inventory/V5__warehouse_country_code_varchar.sql")
    check(
        "migration-maps-to-module",
        not full and not frontend and affected == {"waves-inventory"},
        f"affected={sorted(affected)}, full={full}, frontend={frontend}",
    )

    # 未知 migration 目录或根目录脚本仍保守回退全量
    affected, full, frontend = affected_of("db/migration/unknown-svc/V1__init.sql")
    check("unknown-migration-forces-full", full and frontend and affected == set(am.MODULES))
    affected, full, frontend = affected_of("db/migration/init.sql")
    check("root-migration-forces-full", full and frontend and affected == set(am.MODULES))

    # ---- 场景 9：docker-compose 编排文件不影响单元测试，但 Dockerfile 仍触发全量 ----
    affected, full, frontend = affected_of("deploy/docker-compose.yml", "deploy/docker-compose.e2e.yml")
    check("compose-files-ignored", not full and not frontend and affected == set())

    # ---- 场景 10：waves-order-sync 多模块差异扩散与 migration 别名 ----
    affected, full, frontend = affected_of("waves-order-sync/sync-spi/src/main/kotlin/Foo.kt")
    check(
        "order-sync-spi-spreads",
        not full and not frontend
        and affected == {
            "waves-order-sync/sync-spi",
            "waves-order-sync/sync-platform-medusa",
            "waves-order-sync/sync-platform-mock",
            "waves-order-sync/sync-platform-amazon",
            "waves-order-sync/sync-app",
        },
        f"affected={sorted(affected)}",
    )
    affected, full, frontend = affected_of("waves-order-sync/sync-platform-medusa/src/main/kotlin/Bar.kt")
    check(
        "order-sync-medusa-only-app",
        not full and not frontend
        and affected == {"waves-order-sync/sync-platform-medusa", "waves-order-sync/sync-app"},
        f"affected={sorted(affected)}",
    )
    affected, full, frontend = affected_of("db/migration/waves-order-sync/V3__local_goods_listing.sql")
    check(
        "order-sync-migration-alias",
        not full and not frontend and affected == {"waves-order-sync/sync-app"},
        f"affected={sorted(affected)}",
    )


def run_catalog_validation() -> None:
    # 现状清单必须通过启动校验（清单漂移在 CI 当场红灯）。
    try:
        am.validate_catalog(REPO)
        check("catalog-valid-on-pristine-repo", True)
    except SystemExit as e:
        check("catalog-valid-on-pristine-repo", False, str(e))

    # ORDER 漏模块 → 报错而非静默剔除（issue #25 验收 1）。
    removed = am.ORDER.pop()
    try:
        expect_exit("order-missing-module-errors", am.validate_catalog, REPO)
    finally:
        am.ORDER.append(removed)

    # 清单多出磁盘上不存在的模块 → 报错。
    am.MODULES["waves-fake"] = "waves-fake"
    am.ORDER.insert(0, "waves-fake")
    try:
        expect_exit("catalog-drift-errors", am.validate_catalog, REPO)
    finally:
        del am.MODULES["waves-fake"]
        am.ORDER.remove("waves-fake")

    # SHARED 引用未知模块 → 报错。
    am.SHARED.append("no-such-module")
    try:
        expect_exit("shared-unknown-module-errors", am.validate_catalog, REPO)
    finally:
        am.SHARED.pop()


def run_cli() -> None:
    """按 ci.yml 的调用方式（子进程 + key=value 输出）验证。"""
    def run(*args: str) -> dict[str, str]:
        out = subprocess.run(
            [sys.executable, SCRIPT, REPO, *args],
            check=True, capture_output=True, text=True,
        ).stdout
        result = {}
        for line in out.splitlines():
            key, _, value = line.partition("=")
            result[key] = value
        return result

    # 空 diff（base == head）：affected 为空、不触发全量，shared_modules 正常输出。
    r = run("HEAD", "HEAD")
    check("cli-empty-diff", r["affected"] == "" and r["all_backend"] == "false" and r["frontend"] == "false")
    check(
        "cli-shared-modules",
        r["shared_modules"] == ",".join(am.SHARED) and r["shared_modules"].startswith("waves-bom"),
        f"shared_modules={r.get('shared_modules')}",
    )

    # base 为空字符串（ci.yml 里 workflow_dispatch 场景）：回退全量。
    r = run("", "HEAD")
    check("cli-empty-base-falls-back", r["all_backend"] == "true" and r["frontend"] == "true")
    check("cli-fallback-lists-all", set(r["affected"].split(",")) == set(am.MODULES))


def main() -> int:
    print(f"repo: {REPO}")
    print(f"script: {SCRIPT}\n")
    run_scenarios()
    print()
    run_catalog_validation()
    print()
    run_cli()
    print()
    if _failures:
        print(f"FAILED: {len(_failures)} 项未通过: {_failures}")
        return 1
    print("全部场景通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
