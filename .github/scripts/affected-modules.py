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

Usage:
    affected-modules.py <git-repo-root> [base-sha] [head-sha]

With no base/sha arguments, or on error, the script falls back to the full set
(conservative). The diff is ``base...head`` (merge-base), so commits merged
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
    "waves-eventing": "waves-eventing",
    "clients/goods-client": "waves-goods-client",
    "clients/inventory-client": "waves-inventory-client",
    "clients/logistics-client": "waves-logistics-client",
    "clients/settlement-client": "waves-settlement-client",
    "waves-base": "waves-base",
    "waves-gateway": "waves-gateway",
    "waves-goods": "waves-goods",
    "waves-logistics": "waves-logistics",
    "waves-order": "waves-order",
    "waves-order-sync": "waves-order-sync",
    "waves-purchase": "waves-purchase",
    "waves-settlement": "waves-settlement",
    "waves-task": "waves-task",
    "waves-transfer": "waves-transfer",
    "waves-inventory": "waves-inventory",
    "waves-test": "waves-test",
}

# Build/test order for the workflow (shared modules first).
ORDER = [
    "waves-bom",
    "waves-common",
    "waves-eventing",
    "clients/goods-client",
    "clients/inventory-client",
    "clients/logistics-client",
    "clients/settlement-client",
    "waves-base",
    "waves-gateway",
    "waves-goods",
    "waves-logistics",
    "waves-order",
    "waves-order-sync",
    "waves-purchase",
    "waves-settlement",
    "waves-task",
    "waves-transfer",
    "waves-inventory",
    "waves-test",
]

# 仓库自身的 groupId；对它的依赖即兄弟模块。
OWN_GROUP_ID = "cc.miaooo"

# Paths that never affect any build.
IGNORE_RE = re.compile(
    r"^(\.github/(?!workflows/)|docs/|grafana/|prometheus/)"
    r"|\.md$|^\.(git|docker)ignore$|CLAUDE\.md$|LICENSE"
)

FRONTEND_PREFIX = "waves-frontend/"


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
    return 0


if __name__ == "__main__":
    sys.exit(main())
