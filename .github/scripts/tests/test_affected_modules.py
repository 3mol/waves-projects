#!/usr/bin/env python3
"""affected-modules.py 的轻量自测（零依赖，python3 直接运行）。"""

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

    # 1. .github/scripts/ 改动 → 全量
    affected, full, frontend = affected_of(".github/scripts/affected-modules.py")
    check("scripts-change-forces-full", full and frontend and affected == am.MODULES)
    check("scripts-not-ignored", am.IGNORE_RE.search(".github/scripts/merge-helm-image-tags.py") is None)
    check("workflows-not-ignored", am.IGNORE_RE.search(".github/workflows/release-images.yml") is None)

    # 2. 改 waves-trade/goods → 扩散到 waves-trade，但不影响供应链
    affected, full, frontend = affected_of("waves-trade/goods/src/main/kotlin/Foo.kt")
    check(
        "goods-spreads-to-trade-only",
        not full and not frontend and affected == {"waves-trade/goods", "waves-trade"},
        f"affected={sorted(affected)}",
    )
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check(
        "goods-release-only-trade",
        rel_n == ["waves-trade"] and rel_j == [] and not rel_fe and rel_all == ["waves-trade"],
        f"rel={rel_all}",
    )

    # 3. 改 waves-supply-chain/inventory → 扩散到 waves-supply-chain
    affected, full, frontend = affected_of("waves-supply-chain/inventory/src/main/kotlin/Bar.kt")
    check(
        "inventory-spreads-to-supply-chain",
        not full and not frontend and affected == {"waves-supply-chain/inventory", "waves-supply-chain"},
        f"affected={sorted(affected)}",
    )
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check("inventory-release-only-supply-chain", rel_all == ["waves-supply-chain"], f"rel={rel_all}")

    # 4. 改 waves-common → 扩散到全后端模块但不强制 frontend
    affected, full, frontend = affected_of("waves-common/src/main/kotlin/Foo.kt")
    check(
        "common-spreads-backend",
        not full and not frontend
        and {"waves-common", "waves-trade", "waves-supply-chain", "waves-connector/sync-app", "waves-test"} <= affected,
        f"affected={sorted(affected)}",
    )

    # 5. 改 gradle 根配置 → 全量（含 frontend）
    for root_file in ("settings.gradle.kts", "build.gradle.kts", "gradle/libs.versions.toml"):
        affected, full, frontend = affected_of(root_file)
        check(f"root-file-forces-full:{root_file}", full and frontend and affected == am.MODULES)

    # 6. 忽略路径 → 空集合
    affected, full, frontend = affected_of(
        "docs/design.md",
        "README.md",
        "AGENTS.md",
        "deploy/observability/prometheus/prometheus.yml",
        "deploy/helm/waves/values.yaml",
        "deploy/flux/helmrelease.yaml",
        "deploy/flux-dev/helmrelease.yaml",
        "deploy/docker-compose.yml",
    )
    check("ignored-paths-skip-all", not full and not frontend and affected == set())

    # 7. 仅前端
    affected, full, frontend = affected_of("waves-frontend/src/App.tsx")
    check("frontend-only", frontend and not full and affected == set())
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check("frontend-only-release", rel_n == [] and rel_j == [] and rel_fe and rel_all == ["waves-frontend"])

    # 8. db/migration 精确映射
    affected, full, frontend = affected_of("db/migration/waves-purchase/V2__x.sql")
    check(
        "migration-purchase-hits-supply-chain",
        not full and not frontend and affected == {"waves-supply-chain/purchase", "waves-supply-chain"},
        f"affected={sorted(affected)}",
    )
    affected, full, frontend = affected_of("db/migration/waves-connector/V3__x.sql")
    check(
        "migration-connector-alias",
        not full and not frontend and affected == {"waves-connector/sync-app"},
        f"affected={sorted(affected)}",
    )
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check("connector-release-jvm", rel_n == [] and rel_j == ["waves-connector"] and rel_all == ["waves-connector"])

    affected, full, frontend = affected_of("db/migration/unknown-svc/V1__init.sql")
    check("unknown-migration-forces-full", full and frontend and affected == am.MODULES)

    # 9. waves-connector/Dockerfile 精确映射，不触发全量
    affected, full, frontend = affected_of("waves-connector/Dockerfile")
    check(
        "connector-dockerfile-scoped",
        not full and not frontend and affected == {"waves-connector/sync-app"},
        f"affected={sorted(affected)}",
    )

    # 10. waves-connector/sync-spi 扩散至全部子模块
    affected, full, frontend = affected_of("waves-connector/sync-spi/src/main/kotlin/Spi.kt")
    check(
        "connector-spi-spreads",
        not full and not frontend
        and affected == {
            "waves-connector/sync-spi",
            "waves-connector/sync-platform-medusa",
            "waves-connector/sync-platform-mock",
            "waves-connector/sync-platform-amazon",
            "waves-connector/sync-app",
        },
        f"affected={sorted(affected)}",
    )

    # 11. waves-demo 改动不触发核心发布服务
    affected, full, frontend = affected_of("waves-demo/src/main/kotlin/Demo.kt")
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check("demo-not-in-release-services", affected == {"waves-demo"} and rel_all == [])

    # 12. 父薄壳与嵌套子模块路径消歧
    affected, full, frontend = affected_of("waves-trade/Dockerfile")
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check(
        "trade-dockerfile-scoped-to-shell",
        not full and not frontend and affected == {"waves-trade"} and rel_all == ["waves-trade"],
        f"affected={sorted(affected)}, rel={rel_all}",
    )

    affected, full, frontend = affected_of("waves-trade/src/main/kotlin/App.kt")
    check(
        "trade-src-scoped-to-shell",
        not full and not frontend and affected == {"waves-trade"},
        f"affected={sorted(affected)}",
    )

    affected, full, frontend = affected_of("waves-supply-chain/Dockerfile.native")
    rel_n, rel_j, rel_fe, rel_all = am.release_targets_from_affected(affected, full, frontend)
    check(
        "supply-chain-dockerfile-scoped-to-shell",
        not full and not frontend and affected == {"waves-supply-chain"} and rel_all == ["waves-supply-chain"],
        f"affected={sorted(affected)}, rel={rel_all}",
    )


def run_catalog_validation() -> None:
    try:
        am.validate_catalog(REPO)
        check("catalog-valid-on-pristine-repo", True)
    except SystemExit as e:
        check("catalog-valid-on-pristine-repo", False, str(e))

    removed = am.ORDER.pop()
    am.MODULES.remove(removed)
    try:
        expect_exit("catalog-missing-module-errors", am.validate_catalog, REPO)
    finally:
        am.ORDER.append(removed)
        am.MODULES.add(removed)

    am.MODULES.add("waves-fake")
    am.ORDER.insert(0, "waves-fake")
    try:
        expect_exit("catalog-drift-errors", am.validate_catalog, REPO)
    finally:
        am.MODULES.remove("waves-fake")
        am.ORDER.remove("waves-fake")


def run_cli() -> None:
    def run(*args: str) -> dict[str, str]:
        out = subprocess.run(
            [sys.executable, SCRIPT, REPO, *args],
            check=True,
            capture_output=True,
            text=True,
        ).stdout
        result = {}
        for line in out.splitlines():
            key, _, value = line.partition("=")
            result[key] = value
        return result

    r = run("HEAD", "HEAD")
    check(
        "cli-empty-diff",
        r["affected"] == ""
        and r["all_backend"] == "false"
        and r["frontend"] == "false"
        and r["release_services"] == "",
        f"result={r}",
    )

    r = run("", "HEAD")
    check(
        "cli-empty-base-falls-back",
        r["all_backend"] == "true"
        and r["frontend"] == "true"
        and set(r["affected"].split(",")) == am.MODULES
        and set(r["release_native"].split(",")) == set(am.RELEASE_NATIVE_SERVICES)
        and set(r["release_jvm"].split(",")) == set(am.RELEASE_JVM_SERVICES)
        and r["release_frontend"] == "true",
        f"result={r}",
    )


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
