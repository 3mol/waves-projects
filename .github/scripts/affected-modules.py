#!/usr/bin/env python3
"""Compute the set of Maven modules affected by a change, for differential CI.

The repository has no root reactor: every module builds standalone against the
local Maven repository. Therefore CI must, for a given change:

1. detect which modules' sources changed,
2. widen that set to every module that (transitively) depends on a changed one,
3. always pre-install the shared modules so downstream modules can resolve
   their siblings (the workflow does this part with -DskipTests).

Outputs (stdout, one ``key=value`` per line, consumed by the GitHub workflow):

- ``affected=<comma-separated module paths>`` — changed modules + dependents.
  Empty means "no backend module affected" (skip backend testing).
- ``all_backend=<true|false>`` — true when the change touches something outside
  any module that could affect every module (CI config, mvnw, Dockerfiles...),
  forcing the full backend set.
- ``frontend=<true|false>`` — whether waves-frontend (or global config) changed.
- ``shared_modules=<comma-separated module paths>`` — the shared modules CI
  must pre-install, in dependency order (waves-bom first). Single source of
  truth for the workflow's install loop (and kept in sync with deploy/docker/Dockerfile.base
  by hand — see its comment).

Usage:
    affected-modules.py <git-repo-root> [base-sha] [head-sha]

With no base/sha arguments, or on git/pom errors, the script falls back to the
full set (conservative). The startup catalog validation, however, always fails
hard: MODULES/ORDER/SHARED inconsistency or drift from the module directories
on disk is a CI error, never silently trimmed (see validate_catalog).
The diff is ``base...head`` (merge-base), so commits merged
into the base branch after the PR started do not count as changes.
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
import xml.etree.ElementTree as ET
from collections import deque

# Module path -> artifactId (see each module's pom.xml).
MODULES = {
    "waves-bom": "waves-bom",
    "waves-common": "waves-common",
    "waves-logging-starter": "waves-logging-starter",
    "waves-eventing": "waves-eventing",
    "clients/base-client": "waves-base-client",
    "clients/goods-client": "waves-goods-client",
    "clients/inventory-client": "waves-inventory-client",
    "clients/logistics-client": "waves-logistics-client",
    "clients/settlement-client": "waves-settlement-client",
    "waves-base": "waves-base",
    "waves-auth": "waves-auth",
    "waves-gateway": "waves-gateway",
    "waves-goods": "waves-goods",
    "waves-logistics": "waves-logistics",
    "waves-order": "waves-order",
    "waves-order-sync/sync-spi": "waves-sync-spi",
    "waves-order-sync/sync-platform-medusa": "waves-sync-platform-medusa",
    "waves-order-sync/sync-platform-mock": "waves-sync-platform-mock",
    "waves-order-sync/sync-platform-amazon": "waves-sync-platform-amazon",
    "waves-order-sync/sync-app": "waves-sync-app",
    "waves-purchase": "waves-purchase",
    "waves-settlement": "waves-settlement",
    "waves-stats": "waves-stats",
    "waves-task": "waves-task",
    "waves-transfer": "waves-transfer",
    "waves-inventory": "waves-inventory",
    "waves-demo": "waves-demo",
    "waves-test": "waves-test",
}

# Build/test order for the workflow (shared modules first).
ORDER = [
    "waves-bom",
    "waves-common",
    "waves-logging-starter",
    "waves-eventing",
    "clients/base-client",
    "clients/goods-client",
    "clients/inventory-client",
    "clients/logistics-client",
    "clients/settlement-client",
    "waves-base",
    "waves-auth",
    "waves-gateway",
    "waves-goods",
    "waves-logistics",
    "waves-order",
    "waves-order-sync/sync-spi",
    "waves-order-sync/sync-platform-medusa",
    "waves-order-sync/sync-platform-mock",
    "waves-order-sync/sync-platform-amazon",
    "waves-order-sync/sync-app",
    "waves-purchase",
    "waves-settlement",
    "waves-stats",
    "waves-task",
    "waves-transfer",
    "waves-inventory",
    "waves-demo",
    "waves-test",
]

# CI 需要预 install 的共享模块（按依赖序，waves-bom 最先）。
# 这是 ci.yml install 循环的单一事实源；与 deploy/docker/Dockerfile.base install 的模块集合
# 必须保持一致（deploy/docker/Dockerfile.base 无法被本脚本校验，改动时手动同步，见 PR 约定）。
SHARED = [
    "waves-bom",
    "waves-common",
    "waves-logging-starter",
    "waves-eventing",
    "clients/base-client",
    "clients/goods-client",
    "clients/inventory-client",
    "clients/logistics-client",
    "clients/settlement-client",
    # waves-order-sync 内部共享子模块：CI 差异构建仅改 sync-app 时需预装到本地 .m2；
    # deploy/docker/Dockerfile.base 无需同步添加（waves-order-sync/Dockerfile 会自行编译全部子模块）。
    "waves-order-sync/sync-spi",
    "waves-order-sync/sync-platform-medusa",
    "waves-order-sync/sync-platform-mock",
    "waves-order-sync/sync-platform-amazon",
]

# 仓库自身的 groupId；对它的依赖即兄弟模块。
OWN_GROUP_ID = "cc.miaooo"

# Paths that never affect any build.
# 注意：.github/ 下只有 workflows/ 属于全局配置；.github/scripts/ 是差分检测
# 逻辑自身（本脚本、jacoco-summary.py），改动必须触发全量验证，不能被忽略。
IGNORE_RE = re.compile(
    r"^(docs/|deploy/observability/|deploy/helm/|deploy/flux/|deploy/medusa/|deploy/docker-compose[^/]*\.ya?ml$)"
    r"|\.md$|^\.(git|docker)ignore$|CLAUDE\.md$|LICENSE"
)

FRONTEND_PREFIX = "waves-frontend/"
MIGRATION_PREFIX = "db/migration/"
# 聚合目录服务的 Flyway 迁移目录 -> 实际可执行子模块路径
MIGRATION_ALIASES = {
    "waves-order-sync": "waves-order-sync/sync-app",
}


def discover_modules(repo: str) -> set[str]:
    """扫描仓库磁盘，得到 Maven 模块目录候选集合。

    规则：顶层（及一层子目录，如 clients/*）含 pom.xml 的目录都是候选；
    自身有 pom.xml 且子目录也有的聚合目录（clients/）不算模块，取其子目录。
    waves-frontend 无 pom.xml，天然不在 Maven 模块清单内。
    """
    top = os.path.abspath(repo)
    found: set[str] = set()
    for entry in sorted(os.listdir(top)):
        if entry.startswith("."):
            continue
        path = os.path.join(top, entry)
        if not os.path.isdir(path):
            continue
        children = [
            sub for sub in sorted(os.listdir(path))
            if not sub.startswith(".")
            and os.path.isfile(os.path.join(path, sub, "pom.xml"))
        ]
        if children:
            found.update(f"{entry}/{sub}" for sub in children)
        elif os.path.isfile(os.path.join(path, "pom.xml")):
            found.add(entry)
    return found


def validate_catalog(repo: str) -> None:
    """启动自检：模块清单三处（MODULES / ORDER / SHARED）一致，且与磁盘一致。

    任何不一致都立即报错退出（CI 红灯），绝不静默剔除或修正——
    否则新模块会被 ORDER 过滤悄悄丢掉，不构建不测试无告警。
    """
    problems: list[str] = []

    only_in_modules = sorted(set(MODULES) - set(ORDER))
    only_in_order = sorted(set(ORDER) - set(MODULES))
    if only_in_modules:
        problems.append(
            f"模块在 MODULES 但不在 ORDER（输出时会被静默剔除）: {only_in_modules}"
        )
    if only_in_order:
        problems.append(f"模块在 ORDER 但不在 MODULES: {only_in_order}")
    duplicated = sorted({m for m in ORDER if ORDER.count(m) > 1})
    if duplicated:
        problems.append(f"ORDER 存在重复项: {duplicated}")
    unknown_shared = [m for m in SHARED if m not in MODULES]
    if unknown_shared:
        problems.append(f"SHARED 引用了未知模块: {unknown_shared}")

    discovered = discover_modules(repo)
    missing = sorted(set(MODULES) - discovered)
    extra = sorted(discovered - set(MODULES))
    if missing:
        problems.append(
            f"MODULES 中的模块在磁盘上已不存在（请同步删除清单项）: {missing}"
        )
    if extra:
        problems.append(
            f"磁盘上发现新模块目录（请加入 MODULES 与 ORDER）: {extra}"
        )

    if problems:
        for p in problems:
            print(f"ERROR: {p}", file=sys.stderr)
        raise SystemExit(
            "模块清单校验失败：MODULES/ORDER/SHARED 与磁盘模块不一致，"
            "请同步修正（见上方每条错误）。"
        )


def parse_depends_on(repo: str) -> dict[str, set[str]]:
    """解析每个模块的 pom.xml，得到 module path -> 依赖的兄弟模块 artifactId 集合。

    覆盖 <dependencies>、<dependencyManagement> 中的 BOM import 以及 <parent>，
    只认 groupId 为 OWN_GROUP_ID 的依赖。解析失败时抛异常，由调用方回退全量。
    """
    art_to_path = {art: path for path, art in MODULES.items()}
    deps: dict[str, set[str]] = {}
    for path, own_art in MODULES.items():
        pom = os.path.join(repo, path, "pom.xml")
        root = ET.parse(pom).getroot()
        found: set[str] = set()

        def local(tag: str) -> str:
            return tag.rsplit("}", 1)[-1]

        def child_text(elem: ET.Element, name: str) -> str | None:
            for child in elem:
                if local(child.tag) == name:
                    return (child.text or "").strip()
            return None

        for top in root:
            tag = local(top.tag)
            if tag == "parent":
                art = child_text(top, "artifactId")
                if art in art_to_path:
                    found.add(art)
                continue
            if tag == "dependencyManagement":
                # 只有 scope=import 的 BOM import 算依赖；
                # dependencyManagement 里普通管理的依赖不参与本模块解析。
                for mgmt in top:
                    if local(mgmt.tag) != "dependencies":
                        continue
                    for elem in mgmt:
                        if local(elem.tag) != "dependency":
                            continue
                        if child_text(elem, "scope") == "import" \
                                and child_text(elem, "groupId") == OWN_GROUP_ID:
                            art = child_text(elem, "artifactId")
                            if art in art_to_path:
                                found.add(art)
                continue
            if tag != "dependencies":
                continue
            for elem in top:
                if local(elem.tag) == "dependency" \
                        and child_text(elem, "groupId") == OWN_GROUP_ID:
                    art = child_text(elem, "artifactId")
                    if art in art_to_path:
                        found.add(art)
        deps[path] = found - {own_art}
    return deps


def reverse_deps(depends_on: dict[str, set[str]]) -> dict[str, set[str]]:
    """artifactId -> set of module paths that depend on it (directly)."""
    rev = {art: set() for art in MODULES.values()}
    for path, deps in depends_on.items():
        for art in deps:
            rev[art].add(path)
    return rev


def affected_from_changed(
    changed: set[str], depends_on: dict[str, set[str]]
) -> tuple[set[str], bool, bool]:
    """Return (affected module paths, force_full_backend, frontend_changed)."""
    directly: set[str] = set()
    force_full = False
    frontend = False

    for path in changed:
        if not path or path == "/dev/null":
            continue
        if path.startswith(FRONTEND_PREFIX):
            frontend = True
            continue
        if IGNORE_RE.search(path):
            continue
        if path.startswith(MIGRATION_PREFIX):
            # db/migration/<module>/V*.sql 精确映射到对应模块；
            # 若落在未知子目录或根目录脚本，则保守回退全量。
            rest = path[len(MIGRATION_PREFIX):]
            parts = rest.split("/", 1)
            if len(parts) == 2:
                mapped = MIGRATION_ALIASES.get(parts[0], parts[0])
                if mapped in MODULES:
                    directly.add(mapped)
                    continue
        module = next(
            (m for m in MODULES if path == m or path.startswith(m + "/")), None
        )
        if module:
            directly.add(module)
            continue
        # Not inside any module and not ignored: play safe, full backend.
        force_full = True

    if force_full:
        # Something outside any module changed (CI config, mvnw, scripts...):
        # run the full matrix, frontend included, to stay safe.
        return set(MODULES), True, True

    rev = reverse_deps(depends_on)
    affected: set[str] = set(directly)
    queue = deque(directly)
    while queue:
        mod = queue.popleft()
        for depender in rev[MODULES[mod]]:
            if depender not in affected:
                affected.add(depender)
                queue.append(depender)

    # waves-bom affects everything that resolves it (i.e. all modules).
    if "waves-bom" in affected:
        return set(MODULES), True, frontend
    return affected, False, frontend


def diff_names(repo: str, base: str, head: str) -> set[str]:
    out = subprocess.run(
        ["git", "-C", repo, "diff", "--name-only", f"{base}...{head}"],
        check=True, capture_output=True, text=True,
    ).stdout
    return {line.strip() for line in out.splitlines() if line.strip()}


def main() -> int:
    repo = sys.argv[1] if len(sys.argv) > 1 else "."
    base = sys.argv[2] if len(sys.argv) > 2 else None
    head = sys.argv[3] if len(sys.argv) > 3 else "HEAD"

    # 启动自检优先于一切路径（含回退全量路径）：清单漂移必须让 CI 失败，
    # 而不是带着一份残缺清单"保守"地跑。
    validate_catalog(repo)

    if not base:
        affected, full, frontend = set(MODULES), True, True
    else:
        try:
            changed = diff_names(repo, base, head)
            depends_on = parse_depends_on(repo)
        except (subprocess.CalledProcessError, ET.ParseError, OSError):
            # Unresolvable base / pom 解析失败（如首推新分支）：回退全量。
            affected, full, frontend = set(MODULES), True, True
        else:
            affected, full, frontend = affected_from_changed(changed, depends_on)

    ordered = [m for m in ORDER if m in affected]
    print(f"affected={','.join(ordered)}")
    print(f"all_backend={'true' if full else 'false'}")
    print(f"frontend={'true' if frontend else 'false'}")
    print(f"shared_modules={','.join(SHARED)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
