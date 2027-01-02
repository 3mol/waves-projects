#!/usr/bin/env python3
"""Merge per-service image tags into Helm values.yaml while preserving comments.

Supports differential release (Scheme 2):
- Rebuilt services get ``--new-tag``.
- Unchanged services retain their resolved tag from ``--baseline-values``
  (falling back from ``service.image.tag`` -> ``global.image.tag`` -> ``--baseline-app-version``).
- If any unchanged service is missing from baseline or resolves to an empty tag,
  exits non-zero with a clear diagnostic so the release workflow falls back to
  a full rebuild.
"""

from __future__ import annotations

import argparse
import re
import sys

BACKEND_SERVICES = [
    "waves-auth",
    "waves-base",
    "waves-trade",
    "waves-supply-chain",
    "waves-connector",
    "waves-stats",
    "waves-task",
    "waves-gateway",
]
ALL_SERVICES = BACKEND_SERVICES + ["waves-frontend"]

DUAL_TRACK_SERVICES = [
    "waves-auth",
    "waves-base",
    "waves-trade",
    "waves-supply-chain",
    "waves-stats",
]
JVM_JAVA_OPTS = "-XX:+UseContainerSupport -XX:MaxRAMPercentage=75 -Duser.timezone=Asia/Shanghai"
JVM_RESOURCES: dict[str, dict[str, dict[str, str]]] = {
    "waves-auth": {
        "requests": {"cpu": "100m", "memory": "192Mi"},
        "limits": {"cpu": "500m", "memory": "512Mi"},
    },
    "waves-base": {
        "requests": {"cpu": "100m", "memory": "192Mi"},
        "limits": {"cpu": "500m", "memory": "512Mi"},
    },
    "waves-stats": {
        "requests": {"cpu": "100m", "memory": "192Mi"},
        "limits": {"cpu": "500m", "memory": "512Mi"},
    },
    "waves-trade": {
        "requests": {"cpu": "100m", "memory": "256Mi"},
        "limits": {"cpu": "1000m", "memory": "640Mi"},
    },
    "waves-supply-chain": {
        "requests": {"cpu": "100m", "memory": "256Mi"},
        "limits": {"cpu": "1000m", "memory": "640Mi"},
    },
}

_TAG_LINE_RE = re.compile(r'^(\s*tag:\s*)(?:"([^"]*)"|\'([^\']*)\'|([^\s#]*))(\s*(?:#.*)?)$')
_KV_LINE_RE = re.compile(r'^(\s*)([A-Za-z0-9_]+)(:\s*)(?:"([^"]*)"|\'([^\']*)\'|([^\s#]*))(\s*(?:#.*)?)$')


def _unquote(m: re.Match[str]) -> str:
    if m.group(2) is not None:
        return m.group(2)
    if m.group(3) is not None:
        return m.group(3)
    return (m.group(4) or "").strip()


def _parse_tags(text: str) -> tuple[str, dict[str, str]]:
    """Return (global_image_tag, {service_name: image_tag_str}) for services present in YAML."""
    global_tag = ""
    service_tags: dict[str, str] = {}

    section: str | None = None
    in_global_image = False
    in_frontend_image = False
    current_svc: str | None = None
    in_svc_image = False

    for line in text.splitlines():
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        indent = len(line) - len(line.lstrip(" "))

        if indent == 0:
            section = stripped.rstrip(":") if stripped.endswith(":") else None
            in_global_image = False
            in_frontend_image = False
            current_svc = None
            in_svc_image = False
            continue

        if section == "global":
            if indent == 2:
                in_global_image = stripped == "image:"
            elif indent == 4 and in_global_image and stripped.startswith("tag:"):
                m = _TAG_LINE_RE.match(line)
                if m:
                    global_tag = _unquote(m)
        elif section == "frontend":
            if indent == 2:
                in_frontend_image = stripped == "image:"
                if in_frontend_image:
                    service_tags.setdefault("waves-frontend", "")
            elif indent == 4 and in_frontend_image and stripped.startswith("tag:"):
                m = _TAG_LINE_RE.match(line)
                if m:
                    service_tags["waves-frontend"] = _unquote(m)
        elif section == "services":
            if indent == 2 and stripped.endswith(":"):
                current_svc = stripped[:-1].strip()
                in_svc_image = False
                service_tags.setdefault(current_svc, "")
            elif indent == 4 and current_svc is not None:
                in_svc_image = stripped == "image:"
            elif indent == 6 and current_svc is not None and in_svc_image and stripped.startswith("tag:"):
                m = _TAG_LINE_RE.match(line)
                if m:
                    service_tags[current_svc] = _unquote(m)

    return global_tag, service_tags


def _rewrite_tags(text: str, final_tags: dict[str, str]) -> str:
    """Replace only the image.tag line of each tracked service, preserving comments/formatting."""
    lines = text.splitlines(keepends=True)
    out: list[str] = []
    updated: set[str] = set()

    section: str | None = None
    in_frontend_image = False
    current_svc: str | None = None
    in_svc_image = False

    for line in lines:
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            out.append(line)
            continue
        indent = len(line) - len(line.lstrip(" "))

        if indent == 0:
            section = stripped.rstrip(":") if stripped.endswith(":") else None
            in_frontend_image = False
            current_svc = None
            in_svc_image = False
            out.append(line)
            continue

        if section == "frontend":
            if indent == 2:
                in_frontend_image = stripped == "image:"
            elif indent == 4 and in_frontend_image and stripped.startswith("tag:"):
                m = _TAG_LINE_RE.match(line.rstrip("\r\n"))
                if m and "waves-frontend" in final_tags:
                    nl = "\r\n" if line.endswith("\r\n") else ("\n" if line.endswith("\n") else "")
                    line = f'{m.group(1)}"{final_tags["waves-frontend"]}"{m.group(5)}{nl}'
                    updated.add("waves-frontend")
        elif section == "services":
            if indent == 2 and stripped.endswith(":"):
                current_svc = stripped[:-1].strip()
                in_svc_image = False
            elif indent == 4 and current_svc is not None:
                in_svc_image = stripped == "image:"
            elif indent == 6 and current_svc is not None and in_svc_image and stripped.startswith("tag:"):
                m = _TAG_LINE_RE.match(line.rstrip("\r\n"))
                if m and current_svc in final_tags:
                    nl = "\r\n" if line.endswith("\r\n") else ("\n" if line.endswith("\n") else "")
                    line = f'{m.group(1)}"{final_tags[current_svc]}"{m.group(5)}{nl}'
                    updated.add(current_svc)

        out.append(line)

    missing = [s for s in ALL_SERVICES if s not in updated]
    if missing:
        raise ValueError(f"目标 values.yaml 缺少以下服务的 image.tag 字段: {missing}")

    return "".join(out)


def _rewrite_jvm_all(text: str) -> str:
    """Switch all 5 dual-track services from native to JVM runtime, opts, and resources."""
    lines = text.splitlines(keepends=True)
    out: list[str] = []
    updated: dict[str, set[str]] = {s: set() for s in DUAL_TRACK_SERVICES}
    required_fields = {"runtime", "javaOpts", "requests.cpu", "requests.memory", "limits.cpu", "limits.memory"}

    section: str | None = None
    current_svc: str | None = None
    in_resources = False
    res_section: str | None = None

    for line in lines:
        raw = line.rstrip("\r\n")
        nl = "\r\n" if line.endswith("\r\n") else ("\n" if line.endswith("\n") else "")
        stripped = raw.strip()
        if not stripped or stripped.startswith("#"):
            out.append(line)
            continue
        indent = len(raw) - len(raw.lstrip(" "))

        if indent == 0:
            section = stripped.rstrip(":") if stripped.endswith(":") else None
            current_svc = None
            in_resources = False
            res_section = None
            out.append(line)
            continue

        if section == "services":
            if indent == 2 and stripped.endswith(":"):
                current_svc = stripped[:-1].strip()
                in_resources = False
                res_section = None
            elif indent == 4 and current_svc in updated:
                in_resources = stripped == "resources:"
                res_section = None
                m = _KV_LINE_RE.match(raw)
                if m:
                    lead, key, sep, _, _, _, comment = m.groups()
                    if key == "runtime":
                        line = f"{lead}runtime{sep}jvm{comment}{nl}"
                        updated[current_svc].add("runtime")
                    elif key in ("nativeOpts", "javaOpts"):
                        if "javaOpts" in updated[current_svc]:
                            continue
                        line = f'{lead}javaOpts{sep}"{JVM_JAVA_OPTS}"{comment}{nl}'
                        updated[current_svc].add("javaOpts")
            elif indent == 6 and current_svc in updated and in_resources:
                if stripped == "requests:":
                    res_section = "requests"
                elif stripped == "limits:":
                    res_section = "limits"
                else:
                    res_section = None
            elif indent == 8 and current_svc in updated and in_resources and res_section in ("requests", "limits"):
                m = _KV_LINE_RE.match(raw)
                if m:
                    lead, key, sep, _, _, _, comment = m.groups()
                    if key in ("cpu", "memory"):
                        target_val = JVM_RESOURCES[current_svc][res_section][key]
                        line = f'{lead}{key}{sep}"{target_val}"{comment}{nl}'
                        updated[current_svc].add(f"{res_section}.{key}")

        out.append(line)

    problems: list[str] = []
    for svc in DUAL_TRACK_SERVICES:
        missing = sorted(required_fields - updated[svc])
        if missing:
            problems.append(f"{svc} 缺少 {missing}")
    if problems:
        raise ValueError(f"--jvm-all 覆写失败，目标 values.yaml 字段不完整: {'; '.join(problems)}")

    return "".join(out)


def resolve_final_tags(
    rebuilt: set[str],
    new_tag: str,
    all_rebuilt: bool,
    baseline_text: str | None,
    baseline_app_version: str,
) -> tuple[dict[str, str], dict[str, str]]:
    """Return (final_tags, sources) where source is 'rebuilt' or 'baseline'."""
    if all_rebuilt:
        return (
            {s: new_tag for s in ALL_SERVICES},
            {s: "rebuilt" for s in ALL_SERVICES},
        )

    if baseline_text is None:
        raise ValueError("增量合并模式必须提供 --baseline-values")

    global_tag, base_tags = _parse_tags(baseline_text)
    fallback_tag = global_tag or baseline_app_version.strip()

    final_tags: dict[str, str] = {}
    sources: dict[str, str] = {}
    missing: list[str] = []

    for svc in ALL_SERVICES:
        if svc in rebuilt:
            final_tags[svc] = new_tag
            sources[svc] = "rebuilt"
            continue
        if svc not in base_tags:
            missing.append(f"{svc} (absent in baseline)")
            continue
        resolved = base_tags[svc] or fallback_tag
        if not resolved:
            missing.append(f"{svc} (empty tag in baseline)")
            continue
        final_tags[svc] = resolved
        sources[svc] = "baseline"

    if missing:
        raise ValueError(f"基线 Chart 无法解析全部未变更服务版本: {', '.join(missing)}")

    return final_tags, sources


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--values", required=True, help="Target Helm values.yaml path")
    parser.add_argument("--output", help="Output path (defaults to overwriting --values)")
    parser.add_argument("--baseline-values", help="Previous published Chart values.yaml")
    parser.add_argument("--baseline-app-version", default="", help="Previous Chart appVersion fallback")
    parser.add_argument("--rebuilt", default="", help="Comma-separated list of rebuilt service names")
    parser.add_argument("--new-tag", default="", help="Image tag assigned to rebuilt services")
    parser.add_argument("--all-rebuilt", action="store_true", help="Assign --new-tag to all services")
    parser.add_argument(
        "--jvm-all",
        action="store_true",
        help="Switch all 5 dual-track services to runtime=jvm with JVM javaOpts and resources",
    )
    parser.add_argument("--check-only", action="store_true", help="Validate baseline without writing output")
    parser.add_argument("--summary-md", help="Optional path to write Markdown tag summary table")
    args = parser.parse_args(argv)

    rebuilt = {s.strip() for s in args.rebuilt.split(",") if s.strip()}
    unknown = sorted(rebuilt - set(ALL_SERVICES))
    if unknown:
        print(f"ERROR: 未知服务名: {unknown}", file=sys.stderr)
        return 1

    if not args.check_only and not args.new_tag and not (args.baseline_values and not rebuilt):
        print("ERROR: 非 --check-only 模式必须指定 --new-tag", file=sys.stderr)
        return 1

    baseline_text: str | None = None
    if args.baseline_values:
        try:
            with open(args.baseline_values, encoding="utf-8") as handle:
                baseline_text = handle.read()
        except OSError as exc:
            print(f"ERROR: 读取基线 values 失败: {exc}", file=sys.stderr)
            return 1

    effective_new_tag = args.new_tag or "CHECK"
    try:
        final_tags, sources = resolve_final_tags(
            rebuilt=rebuilt,
            new_tag=effective_new_tag,
            all_rebuilt=args.all_rebuilt,
            baseline_text=baseline_text,
            baseline_app_version=args.baseline_app_version,
        )
    except ValueError as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        return 1

    if args.check_only:
        print("Baseline validation passed.")
        return 0

    try:
        with open(args.values, encoding="utf-8") as handle:
            target_text = handle.read()
        merged_text = _rewrite_tags(target_text, final_tags)
        if args.jvm_all:
            merged_text = _rewrite_jvm_all(merged_text)
    except (OSError, ValueError) as exc:
        print(f"ERROR: 更新 values.yaml 失败: {exc}", file=sys.stderr)
        return 1

    out_path = args.output or args.values
    with open(out_path, "w", encoding="utf-8") as handle:
        handle.write(merged_text)

    if args.summary_md:
        lines = [
            "| 服务 | 镜像 Tag | 来源 |",
            "| --- | --- | --- |",
        ]
        for svc in ALL_SERVICES:
            src_label = "本次重建" if sources[svc] == "rebuilt" else "基线锁定"
            lines.append(f"| `{svc}` | `{final_tags[svc]}` | {src_label} |")
        if args.jvm_all:
            lines.append("")
            lines.append("> 运行时覆写：已通过 `--jvm-all` 将 5 个双轨服务切换为 `runtime: jvm`。")
        with open(args.summary_md, "w", encoding="utf-8") as handle:
            handle.write("\n".join(lines) + "\n")

    return 0


if __name__ == "__main__":
    sys.exit(main())
