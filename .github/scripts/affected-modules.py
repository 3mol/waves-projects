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

import re
import subprocess
import sys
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

# Module path -> artifactIds it depends on (from its pom.xml).
DEPENDS_ON = {
    "waves-common": {"waves-bom"},
    "waves-eventing": {"waves-bom", "waves-common"},
    "clients/goods-client": {"waves-bom", "waves-common"},
    "clients/inventory-client": {"waves-bom", "waves-common"},
    "clients/logistics-client": {"waves-bom", "waves-common"},
    "clients/settlement-client": {"waves-bom", "waves-common"},
    "waves-base": {"waves-bom", "waves-common"},
    "waves-gateway": {"waves-bom", "waves-common"},
    "waves-goods": {"waves-bom", "waves-common"},
    "waves-logistics": {"waves-bom", "waves-common", "waves-eventing"},
    "waves-order": {"waves-bom", "waves-common", "waves-eventing",
                     "waves-goods-client", "waves-inventory-client",
                     "waves-logistics-client"},
    "waves-order-sync": {"waves-bom", "waves-common", "waves-eventing",
                          "waves-goods-client"},
    "waves-purchase": {"waves-bom", "waves-common", "waves-eventing",
                        "waves-goods-client", "waves-inventory-client"},
    "waves-settlement": {"waves-bom", "waves-common", "waves-eventing"},
    "waves-task": {"waves-bom", "waves-common", "waves-goods-client"},
    "waves-transfer": {"waves-bom", "waves-common", "waves-eventing",
                        "waves-inventory-client", "waves-logistics-client"},
    "waves-inventory": {"waves-bom", "waves-common", "waves-eventing",
                         "waves-goods-client"},
    "waves-test": {"waves-bom", "waves-common"},
    "waves-bom": set(),
}

# Paths that never affect any build.
IGNORE_RE = re.compile(
    r"^(\.github/(?!workflows/)|docs/|grafana/|prometheus/)"
    r"|\.md$|^\.(git|docker)ignore$|CLAUDE\.md$|LICENSE"
)

FRONTEND_PREFIX = "waves-frontend/"


def reverse_deps() -> dict[str, set[str]]:
    """artifactId -> set of module paths that depend on it (directly)."""
    rev = {art: set() for art in MODULES.values()}
    for path, deps in DEPENDS_ON.items():
        for art in deps:
            rev[art].add(path)
    return rev


def affected_from_changed(changed: set[str]) -> tuple[set[str], bool, bool]:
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

    rev = reverse_deps()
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
        except subprocess.CalledProcessError:
            # Unresolvable base (e.g. first push of a new branch): full build.
            affected, full, frontend = set(MODULES), True, True
        else:
            affected, full, frontend = affected_from_changed(changed)

    ordered = [m for m in ORDER if m in affected]
    print(f"affected={','.join(ordered)}")
    print(f"all_backend={'true' if full else 'false'}")
    print(f"frontend={'true' if frontend else 'false'}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
