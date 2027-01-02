#!/usr/bin/env python3
"""Compute Gradle modules and deployable release services affected by a change.

Outputs (stdout, one ``key=value`` per line, consumed by GitHub Actions):
- ``affected=<comma-separated module paths>``
- ``all_backend=<true|false>``
- ``frontend=<true|false>``
- ``release_native=<comma-separated service names>``
- ``release_jvm=<comma-separated service names>``
- ``release_frontend=<true|false>``
- ``release_services=<comma-separated service names>``

Usage:
    affected-modules.py <git-repo-root> [base-sha] [head-sha]

With no base argument, or on git/parsing errors, conservatively falls back to
the full module & release set. Startup catalog validation always fails hard
if MODULES/ORDER drifts from disk or settings.gradle.kts.
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
from collections import deque

# All 29 Gradle subproject paths (matching settings.gradle.kts).
ORDER = [
    "waves-common",
    "waves-logging-starter",
    "waves-eventing",
    "clients/base-client",
    "clients/goods-client",
    "clients/inventory-client",
    "clients/logistics-client",
    "clients/settlement-client",
    "waves-auth",
    "waves-base",
    "waves-trade",
    "waves-trade/goods",
    "waves-trade/order",
    "waves-supply-chain",
    "waves-supply-chain/inventory",
    "waves-supply-chain/purchase",
    "waves-supply-chain/transfer",
    "waves-supply-chain/logistics",
    "waves-supply-chain/settlement",
    "waves-connector/sync-spi",
    "waves-connector/sync-platform-medusa",
    "waves-connector/sync-platform-mock",
    "waves-connector/sync-platform-amazon",
    "waves-connector/sync-app",
    "waves-stats",
    "waves-task",
    "waves-gateway",
    "waves-demo",
    "waves-test",
]

MODULES = set(ORDER)

# Single source of truth for publishable container services (8 persistent backend + 1 frontend).
RELEASE_NATIVE_SERVICES = [
    "waves-auth",
    "waves-base",
    "waves-trade",
    "waves-supply-chain",
    "waves-stats",
]
RELEASE_JVM_SERVICES = [
    "waves-gateway",
    "waves-task",
    "waves-connector",
]
MODULE_TO_RELEASE_SERVICE = {
    "waves-auth": "waves-auth",
    "waves-base": "waves-base",
    "waves-trade": "waves-trade",
    "waves-supply-chain": "waves-supply-chain",
    "waves-stats": "waves-stats",
    "waves-gateway": "waves-gateway",
    "waves-task": "waves-task",
    "waves-connector/sync-app": "waves-connector",
}

# Paths that never affect backend/frontend builds or release images.
IGNORE_RE = re.compile(
    r"^(docs/|deploy/observability/|deploy/helm/|deploy/flux(-dev)?/|deploy/medusa/|deploy/docker-compose[^/]*\.ya?ml$)"
    r"|\.md$|^\.(git|docker)ignore$|CLAUDE\.md$|AGENTS\.md$|LICENSE"
)

FRONTEND_PREFIX = "waves-frontend/"
MIGRATION_PREFIX = "db/migration/"
MIGRATION_ALIASES = {
    "waves-goods": "waves-trade/goods",
    "waves-order": "waves-trade/order",
    "waves-inventory": "waves-supply-chain/inventory",
    "waves-purchase": "waves-supply-chain/purchase",
    "waves-transfer": "waves-supply-chain/transfer",
    "waves-logistics": "waves-supply-chain/logistics",
    "waves-settlement": "waves-supply-chain/settlement",
    "waves-connector": "waves-connector/sync-app",
}
EXPLICIT_FILE_ALIASES = {
    "waves-connector/Dockerfile": "waves-connector/sync-app",
}

_PROJECT_DEP_RE = re.compile(r'project\(\s*":([^"]+)"\s*\)')
_INCLUDE_ENTRY_RE = re.compile(r'":([^"]+)"')
_LINE_COMMENT_RE = re.compile(r"//[^\n]*")


def discover_modules(repo: str) -> set[str]:
    """Scan disk for Gradle subproject directories (containing build.gradle.kts)."""
    top = os.path.abspath(repo)
    found: set[str] = set()
    for entry in sorted(os.listdir(top)):
        if entry.startswith("."):
            continue
        path = os.path.join(top, entry)
        if not os.path.isdir(path):
            continue
        children = [
            sub
            for sub in sorted(os.listdir(path))
            if not sub.startswith(".")
            and os.path.isfile(os.path.join(path, sub, "build.gradle.kts"))
        ]
        if children:
            found.update(f"{entry}/{sub}" for sub in children)
        if os.path.isfile(os.path.join(path, "build.gradle.kts")):
            found.add(entry)
    return found


def parse_settings_modules(repo: str) -> set[str]:
    """Parse included subprojects from root settings.gradle.kts."""
    settings_path = os.path.join(repo, "settings.gradle.kts")
    with open(settings_path, encoding="utf-8") as handle:
        text = handle.read()
    match = re.search(r"\binclude\s*\((.*?)\)", text, re.DOTALL)
    if not match:
        raise ValueError("settings.gradle.kts missing include(...) block")
    body = _LINE_COMMENT_RE.sub("", match.group(1))
    return {entry.replace(":", "/") for entry in _INCLUDE_ENTRY_RE.findall(body)}


def validate_catalog(repo: str) -> None:
    """Hard-fail if ORDER/MODULES drifts from disk or settings.gradle.kts."""
    problems: list[str] = []

    duplicated = sorted({m for m in ORDER if ORDER.count(m) > 1})
    if duplicated:
        problems.append(f"ORDER 存在重复项: {duplicated}")

    if set(ORDER) != MODULES:
        problems.append(f"ORDER 与 MODULES 不一致: {sorted(set(ORDER) ^ MODULES)}")

    unknown_release = sorted(set(MODULE_TO_RELEASE_SERVICE) - MODULES)
    if unknown_release:
        problems.append(f"MODULE_TO_RELEASE_SERVICE 引用了未知模块: {unknown_release}")

    discovered = discover_modules(repo)
    missing_disk = sorted(MODULES - discovered)
    extra_disk = sorted(discovered - MODULES)
    if missing_disk:
        problems.append(f"MODULES 中的模块在磁盘上不存在: {missing_disk}")
    if extra_disk:
        problems.append(f"磁盘上发现未登记的 Gradle 模块: {extra_disk}")

    try:
        included = parse_settings_modules(repo)
    except (OSError, ValueError) as exc:
        problems.append(f"无法解析 settings.gradle.kts: {exc}")
    else:
        missing_settings = sorted(MODULES - included)
        extra_settings = sorted(included - MODULES)
        if missing_settings:
            problems.append(f"MODULES 未出现在 settings.gradle.kts include: {missing_settings}")
        if extra_settings:
            problems.append(f"settings.gradle.kts 包含未登记模块: {extra_settings}")

    if problems:
        for p in problems:
            print(f"ERROR: {p}", file=sys.stderr)
        raise SystemExit("模块清单校验失败：请同步修正 affected-modules.py / settings.gradle.kts。")


def parse_depends_on(repo: str) -> dict[str, set[str]]:
    """Parse module path -> set of sibling module paths via project(':...') calls."""
    deps: dict[str, set[str]] = {}
    for path in MODULES:
        build_file = os.path.join(repo, path, "build.gradle.kts")
        with open(build_file, encoding="utf-8") as handle:
            raw = handle.read()
        content = _LINE_COMMENT_RE.sub("", raw)
        found = set()
        for coord in _PROJECT_DEP_RE.findall(content):
            dep_path = coord.replace(":", "/")
            if dep_path in MODULES and dep_path != path:
                found.add(dep_path)
        deps[path] = found
    return deps


def reverse_deps(depends_on: dict[str, set[str]]) -> dict[str, set[str]]:
    rev = {m: set() for m in MODULES}
    for path, deps in depends_on.items():
        for dep in deps:
            rev[dep].add(path)
    return rev


def affected_from_changed(
    changed: set[str], depends_on: dict[str, set[str]]
) -> tuple[set[str], bool, bool]:
    """Return (affected module paths, force_full_backend, frontend_changed)."""
    directly: set[str] = set()
    force_full = False
    frontend = False
    modules_by_depth = sorted(MODULES, key=len, reverse=True)

    for path in changed:
        if not path or path == "/dev/null":
            continue
        if path.startswith(FRONTEND_PREFIX):
            frontend = True
            continue
        if IGNORE_RE.search(path):
            continue
        if path in EXPLICIT_FILE_ALIASES:
            directly.add(EXPLICIT_FILE_ALIASES[path])
            continue
        if path.startswith(MIGRATION_PREFIX):
            rest = path[len(MIGRATION_PREFIX):]
            parts = rest.split("/", 1)
            if len(parts) == 2:
                mapped = MIGRATION_ALIASES.get(parts[0], parts[0])
                if mapped in MODULES:
                    directly.add(mapped)
                    continue
        module = next(
            (m for m in modules_by_depth if path == m or path.startswith(m + "/")), None
        )
        if module:
            directly.add(module)
            continue
        force_full = True

    if force_full:
        return set(MODULES), True, True

    rev = reverse_deps(depends_on)
    affected: set[str] = set(directly)
    queue = deque(directly)
    while queue:
        mod = queue.popleft()
        for depender in rev[mod]:
            if depender not in affected:
                affected.add(depender)
                queue.append(depender)

    return affected, False, frontend


def release_targets_from_affected(
    affected: set[str], full: bool, frontend: bool
) -> tuple[list[str], list[str], bool, list[str]]:
    """Map affected Gradle modules to publishable container services."""
    if full:
        native = list(RELEASE_NATIVE_SERVICES)
        jvm = list(RELEASE_JVM_SERVICES)
        fe = True
    else:
        hit_services = {
            MODULE_TO_RELEASE_SERVICE[m]
            for m in affected
            if m in MODULE_TO_RELEASE_SERVICE
        }
        native = [s for s in RELEASE_NATIVE_SERVICES if s in hit_services]
        jvm = [s for s in RELEASE_JVM_SERVICES if s in hit_services]
        fe = frontend
    all_release = native + jvm + (["waves-frontend"] if fe else [])
    return native, jvm, fe, all_release


def diff_names(repo: str, base: str, head: str) -> set[str]:
    out = subprocess.run(
        ["git", "-C", repo, "diff", "--name-only", f"{base}...{head}"],
        check=True,
        capture_output=True,
        text=True,
    ).stdout
    return {line.strip() for line in out.splitlines() if line.strip()}


def main() -> int:
    repo = sys.argv[1] if len(sys.argv) > 1 else "."
    base = sys.argv[2] if len(sys.argv) > 2 else None
    head = sys.argv[3] if len(sys.argv) > 3 else "HEAD"

    validate_catalog(repo)

    if not base:
        affected, full, frontend = set(MODULES), True, True
    else:
        try:
            changed = diff_names(repo, base, head)
            depends_on = parse_depends_on(repo)
        except (subprocess.CalledProcessError, OSError):
            affected, full, frontend = set(MODULES), True, True
        else:
            affected, full, frontend = affected_from_changed(changed, depends_on)

    ordered = [m for m in ORDER if m in affected]
    rel_native, rel_jvm, rel_fe, rel_all = release_targets_from_affected(affected, full, frontend)
    print(f"affected={','.join(ordered)}")
    print(f"all_backend={'true' if full else 'false'}")
    print(f"frontend={'true' if frontend else 'false'}")
    print(f"release_native={','.join(rel_native)}")
    print(f"release_jvm={','.join(rel_jvm)}")
    print(f"release_frontend={'true' if rel_fe else 'false'}")
    print(f"release_services={','.join(rel_all)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
