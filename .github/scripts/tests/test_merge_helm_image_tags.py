#!/usr/bin/env python3
"""merge-helm-image-tags.py 的轻量自测（零依赖，python3 直接运行）。"""

from __future__ import annotations

import importlib.util
import os
import sys
import tempfile

TESTS_DIR = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(TESTS_DIR, "..", "merge-helm-image-tags.py")

_spec = importlib.util.spec_from_file_location("merge_helm_image_tags", SCRIPT)
mh = importlib.util.module_from_spec(_spec)  # type: ignore[arg-type]
_spec.loader.exec_module(mh)  # type: ignore[union-attr]

_failures: list[str] = []


def check(name: str, cond: bool, detail: str = "") -> None:
    status = "PASS" if cond else "FAIL"
    print(f"[{status}] {name}" + (f" — {detail}" if detail and not cond else ""))
    if not cond:
        _failures.append(name)


def make_values(global_tag: str = "", tags: dict[str, str] | None = None, include_services: list[str] | None = None) -> str:
    tags = tags or {}
    svcs = mh.BACKEND_SERVICES if include_services is None else include_services
    lines = [
        "# top comment preserved",
        "global:",
        "  image:",
        f'    tag: "{global_tag}" # keep inline comment',
        "services:",
    ]
    for s in svcs:
        lines.extend([
            f"  {s}:",
            "    enabled: true",
            "    image:",
            f'      repository: "{s}"',
            f'      tag: "{tags.get(s, "")}"',
        ])
    lines.extend([
        "frontend:",
        "  enabled: true",
        "  image:",
        '    repository: "waves-frontend"',
        f'    tag: "{tags.get("waves-frontend", "")}"',
    ])
    return "\n".join(lines) + "\n"


def run_scenarios() -> None:
    with tempfile.TemporaryDirectory() as tmp:
        # 1. Full rebuild assigns new tag to all 9 services and preserves comments
        target = os.path.join(tmp, "values-full.yaml")
        summary = os.path.join(tmp, "summary.md")
        with open(target, "w", encoding="utf-8") as f:
            f.write(make_values())
        rc = mh.main(["--values", target, "--all-rebuilt", "--new-tag", "v2.0.0", "--summary-md", summary])
        with open(target, encoding="utf-8") as f:
            content = f.read()
        _, parsed = mh._parse_tags(content)
        check("full-rebuild-rc0", rc == 0)
        check("full-rebuild-all-tagged", all(parsed[s] == "v2.0.0" for s in mh.ALL_SERVICES), f"parsed={parsed}")
        check("full-rebuild-preserves-comments", "# top comment preserved" in content and "# keep inline comment" in content)
        with open(summary, encoding="utf-8") as f:
            summary_txt = f.read()
        check("full-rebuild-summary-written", "本次重建" in summary_txt and "v2.0.0" in summary_txt)

        # 2. Incremental merge keeps baseline tags for unchanged services
        baseline = os.path.join(tmp, "baseline.yaml")
        target2 = os.path.join(tmp, "values-inc.yaml")
        base_tags = {s: "v2.0.0" for s in mh.ALL_SERVICES}
        base_tags["waves-auth"] = "v1.9.0"
        with open(baseline, "w", encoding="utf-8") as f:
            f.write(make_values(tags=base_tags))
        with open(target2, "w", encoding="utf-8") as f:
            f.write(make_values())
        rc = mh.main([
            "--values", target2,
            "--baseline-values", baseline,
            "--rebuilt", "waves-trade,waves-frontend",
            "--new-tag", "v2.1.0",
        ])
        with open(target2, encoding="utf-8") as f:
            _, parsed2 = mh._parse_tags(f.read())
        check("incremental-rc0", rc == 0)
        check(
            "incremental-tags-merged",
            parsed2["waves-trade"] == "v2.1.0"
            and parsed2["waves-frontend"] == "v2.1.0"
            and parsed2["waves-auth"] == "v1.9.0"
            and parsed2["waves-supply-chain"] == "v2.0.0",
            f"parsed2={parsed2}",
        )

        # 3. Legacy baseline with empty per-service tags falls back to --baseline-app-version
        legacy_base = os.path.join(tmp, "legacy.yaml")
        target3 = os.path.join(tmp, "values-legacy.yaml")
        with open(legacy_base, "w", encoding="utf-8") as f:
            f.write(make_values(global_tag="", tags={}))
        with open(target3, "w", encoding="utf-8") as f:
            f.write(make_values())
        rc = mh.main([
            "--values", target3,
            "--baseline-values", legacy_base,
            "--baseline-app-version", "v1.8.0",
            "--rebuilt", "waves-connector",
            "--new-tag", "v1.9.0",
        ])
        with open(target3, encoding="utf-8") as f:
            _, parsed3 = mh._parse_tags(f.read())
        check("legacy-fallback-rc0", rc == 0)
        check(
            "legacy-fallback-resolved",
            parsed3["waves-connector"] == "v1.9.0" and parsed3["waves-auth"] == "v1.8.0",
            f"parsed3={parsed3}",
        )

        # 4. Missing unchanged service in baseline fails (triggers full rebuild fallback)
        incomplete_base = os.path.join(tmp, "incomplete.yaml")
        with open(incomplete_base, "w", encoding="utf-8") as f:
            f.write(make_values(global_tag="v1.0.0", include_services=["waves-auth"]))
        rc_fail = mh.main([
            "--values", target3,
            "--baseline-values", incomplete_base,
            "--rebuilt", "waves-auth",
            "--new-tag", "v2.0.0",
            "--check-only",
        ])
        check("missing-service-fails-check-only", rc_fail == 1)

        # 5. Valid --check-only passes without modifying target
        rc_ok = mh.main([
            "--values", target2,
            "--baseline-values", baseline,
            "--rebuilt", "waves-trade",
            "--check-only",
        ])
        check("valid-check-only-passes", rc_ok == 0)


def main() -> int:
    print(f"script: {SCRIPT}\n")
    run_scenarios()
    print()
    if _failures:
        print(f"FAILED: {len(_failures)} 项未通过: {_failures}")
        return 1
    print("全部场景通过。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
