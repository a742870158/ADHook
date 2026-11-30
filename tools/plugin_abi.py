"""Generate and verify the host-plugin ABI surface.

The plugin ABI is the set of base classes (and their public/protected members) a plugin
dex may link against by name. Plugins are compiled against ``adhook-plugin-api-<abi>.jar``;
the release APK must keep these exact class and public/protected member names through R8.

The closure is computed from ``tools/plugin_abi_seeds.txt`` and the compiled production
classes using ``javap -protected -s`` descriptors. Only base ``com.adhook`` types
referenced from public/protected member signatures, superclasses or interfaces are added;
private and package-private implementation types are not plugin ABI.

Commands::

    python tools/plugin_abi.py generate --classes-dir DIR [--classes-dir DIR ...]
    python tools/plugin_abi.py check --classes-dir DIR ...
    python tools/plugin_abi.py check-mapping --mapping FILE

``generate`` writes ``app/plugin-abi-keep.pro``, ``tools/plugin_abi_allowlist.txt`` and
``tools/plugin_abi_signatures.txt``. ``check`` fails when any checked-in ABI file is stale
or a seed/referenced class or member signature changed. ``check-mapping`` fails when R8
renamed or removed an allowlisted class or renamed any kept public/protected ABI member.
"""

from __future__ import annotations

import argparse
import os
import re
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SEEDS = ROOT / "tools/plugin_abi_seeds.txt"
DEFAULT_KEEP = ROOT / "app/plugin-abi-keep.pro"
DEFAULT_ALLOWLIST = ROOT / "tools/plugin_abi_allowlist.txt"
DEFAULT_SIGNATURES = ROOT / "tools/plugin_abi_signatures.txt"
JAVAP_NAMES = ("javap.exe", "javap")
DESCRIPTOR_TYPE = re.compile(r"L([A-Za-z0-9_$/]+);")
EXTENDS_TYPE = re.compile(r"\b(?:extends|implements)\s+([A-Za-z0-9_.$]+)")
MODIFIER_ORDER = ("public", "protected", "abstract", "default", "static", "final")
MODIFIER_SET = frozenset(MODIFIER_ORDER + ("synchronized", "native", "strictfp", "transient", "volatile"))
MEMBER_MAPPING = re.compile(
    r"^\s+(?:\d+:\d+:)?(?:[^\s]+\s+)?([A-Za-z0-9_$<>]+)(?:\([^)]*\))?(?::\d+(?::\d+)?)?\s+->\s+([A-Za-z0-9_$<>]+)\s*$"
)


class AbiError(RuntimeError):
    pass


def _javap_candidates() -> list[Path]:
    candidates: list[Path] = []
    java_home = os.environ.get("JAVA_HOME")
    if java_home:
        home = Path(java_home)
        candidates.extend(home / "bin" / name for name in JAVAP_NAMES)
    candidates.extend(Path(name) for name in JAVAP_NAMES)
    return candidates


def find_javap(explicit: str | None = None) -> Path:
    if explicit:
        path = Path(explicit)
        if not path.is_file():
            raise AbiError(f"javap not found: {path}")
        return path
    for candidate in _javap_candidates():
        if candidate.is_file():
            return candidate
    raise AbiError("javap not found; set JAVA_HOME or pass --javap")


def read_seeds(path: Path = SEEDS) -> list[str]:
    if not path.is_file():
        raise AbiError(f"Missing ABI seed file: {path}")
    seeds: list[str] = []
    for line in path.read_text(encoding="utf-8-sig").splitlines():
        value = line.split("#", 1)[0].strip()
        if value:
            seeds.append(value)
    if not seeds:
        raise AbiError(f"ABI seed file is empty: {path}")
    return seeds


def _class_file(dirs: list[Path], class_name: str) -> Path | None:
    relative = class_name.replace(".", "/") + ".class"
    for directory in dirs:
        candidate = directory / relative
        if candidate.is_file():
            return candidate
    return None


def _run_javap(javap: Path, class_name: str, class_dirs: list[Path]) -> str:
    classpath = os.pathsep.join(str(directory) for directory in class_dirs)
    result = subprocess.run(
        [str(javap), "-protected", "-s", "-classpath", classpath, class_name],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    if result.returncode != 0:
        raise AbiError(f"javap failed for {class_name}: {result.stderr.strip()}")
    return result.stdout


def _referenced_types(output: str) -> set[str]:
    references: set[str] = set()
    for match in DESCRIPTOR_TYPE.finditer(output):
        references.add(match.group(1).replace("/", "."))
    for line in output.splitlines():
        stripped = line.strip()
        if stripped.startswith("descriptor:") or stripped.startswith("Compiled from"):
            continue
        for match in EXTENDS_TYPE.finditer(stripped):
            if match.group(1).startswith("com.adhook."):
                references.add(match.group(1))
    return {name for name in references if name.startswith("com.adhook.")}


def _strip_generics(text: str) -> str:
    result: list[str] = []
    depth = 0
    for ch in text:
        if ch == "<":
            depth += 1
        elif ch == ">":
            depth = max(0, depth - 1)
        elif depth == 0:
            result.append(ch)
    return "".join(result)


def extract_class_surface(class_name: str, output: str) -> tuple[str, list[str]]:
    """Extract normalized class header and sorted public/protected member descriptors."""
    header_kind = "class"
    lines = output.splitlines()
    members: list[str] = []
    pending_decl: str | None = None
    dotted_name = class_name.replace("$", ".")
    simple_name = class_name.rsplit(".", 1)[-1].rsplit("$", 1)[-1]

    for raw in lines:
        stripped = raw.strip()
        if not stripped or stripped.startswith("Compiled from ") or stripped == "}":
            continue
        if stripped.endswith("{") and not raw.startswith("  "):
            no_generics = _strip_generics(stripped[:-1]).strip()
            if " interface " in f" {no_generics} ":
                header_kind = "interface"
            elif " enum " in f" {no_generics} ":
                header_kind = "enum"
            else:
                header_kind = "class"
            continue
        if stripped.startswith("descriptor:"):
            descriptor = stripped.removeprefix("descriptor:").strip()
            if pending_decl is not None:
                entry = _normalize_member(class_name, dotted_name, simple_name, pending_decl, descriptor)
                if entry is not None:
                    members.append(entry)
                pending_decl = None
            continue
        if raw.startswith("  ") and stripped.endswith(";"):
            pending_decl = stripped[:-1].strip()

    return header_kind, sorted(set(members))


def _normalize_member(class_name: str, dotted_name: str, simple_name: str,
                      decl: str, descriptor: str) -> str | None:
    if decl == "static {}":
        return None
    before_throws = decl.split(" throws ", 1)[0].strip()
    head = before_throws.split("(", 1)[0].strip()
    no_generics = _strip_generics(head)
    tokens = no_generics.split()
    if not tokens:
        return None
    mods = [t for t in tokens[:-1] if t in MODIFIER_SET]
    ordered_mods = [m for m in MODIFIER_ORDER if m in mods]
    raw_name = tokens[-1]
    if "(" in before_throws:
        if raw_name in {class_name, dotted_name, simple_name}:
            name = "<init>"
        else:
            name = raw_name
    else:
        name = raw_name
    prefix = " ".join(ordered_mods)
    return f"{prefix} {name} {descriptor}".strip()


def parse_signatures_text(text: str) -> dict[str, tuple[str, list[str]]]:
    """Parse ``plugin_abi_signatures.txt`` into ``{class_name: (kind, [members])}``."""
    surface: dict[str, tuple[str, list[str]]] = {}
    current_name: str | None = None
    current_kind = "class"
    current_members: list[str] = []
    for raw in text.splitlines():
        line = raw.rstrip()
        stripped = line.strip()
        if not stripped or stripped.startswith("#"):
            continue
        if not line.startswith("  ") and stripped.endswith(":"):
            if current_name is not None:
                surface[current_name] = (current_kind, current_members)
            parts = stripped[:-1].split()
            if len(parts) != 2:
                raise AbiError(f"Malformed ABI signature header: {line}")
            current_kind, current_name = parts[0], parts[1]
            current_members = []
        elif line.startswith("  ") and current_name is not None:
            current_members.append(stripped)
        else:
            raise AbiError(f"Malformed ABI signature line: {line}")
    if current_name is not None:
        surface[current_name] = (current_kind, current_members)
    return surface


def render_signatures(surface: dict[str, tuple[str, list[str]]]) -> str:
    lines = [
        "# GENERATED by tools/plugin_abi.py from tools/plugin_abi_seeds.txt.",
        "# Normalized public/protected binary descriptors for host-plugin ABI classes.",
        "# Breaking any entry here requires bumping PluginConstants.PLUGIN_ABI.",
    ]
    for name in sorted(surface):
        kind, members = surface[name]
        lines.append(f"{kind} {name}:")
        for member in members:
            lines.append(f"  {member}")
    return "\n".join(lines) + "\n"


def compute_closure(seeds: list[str], class_dirs: list[Path], javap: Path,
                    skip_missing: bool = False) -> tuple[list[str], list[str], dict[str, str]]:
    if not class_dirs or not all(directory.is_dir() for directory in class_dirs):
        raise AbiError("At least one existing --classes-dir is required")
    missing: list[str] = []
    seen: set[str] = set()
    outputs: dict[str, str] = {}
    queue = list(seeds)
    while queue:
        name = queue.pop(0)
        if name in seen:
            continue
        if _class_file(class_dirs, name) is None:
            missing.append(name)
            if skip_missing:
                continue
            raise AbiError(f"ABI class is missing from compiled classes: {name}")
        seen.add(name)
        output = _run_javap(javap, name, class_dirs)
        outputs[name] = output
        for reference in sorted(_referenced_types(output)):
            if reference not in seen:
                queue.append(reference)
    return sorted(seen), missing, outputs


def build_surface(classes: list[str], outputs: dict[str, str]) -> dict[str, tuple[str, list[str]]]:
    return {name: extract_class_surface(name, outputs[name]) for name in classes}


def render_keep(classes: list[str], surface: dict[str, tuple[str, list[str]]]) -> str:
    lines = [
        "# GENERATED by tools/plugin_abi.py from tools/plugin_abi_seeds.txt.",
        "# Host-plugin ABI: do not hand edit; regenerate instead. See docs/PLUGIN_FORMAT.md.",
        "# Only names plugin dex links against are kept; other module classes still shrink.",
    ]
    for name in classes:
        kind, _ = surface[name]
        if kind == "interface":
            lines.append(f"-keep interface {name} {{ public *; }}")
        else:
            lines.append(f"-keep class {name} {{ public *; protected *; }}")
    return "\n".join(lines) + "\n"


def _write(path: Path, content: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(content, encoding="utf-8", newline="\n")


def command_generate(args: argparse.Namespace) -> int:
    javap = find_javap(args.javap)
    seeds = read_seeds(Path(args.seeds))
    class_dirs = [Path(value) for value in args.classes_dir]
    closure, missing, outputs = compute_closure(seeds, class_dirs, javap, args.skip_missing)
    surface = build_surface(closure, outputs)
    _write(Path(args.keep), render_keep(closure, surface))
    _write(Path(args.allowlist), "\n".join(closure) + "\n")
    _write(Path(args.signatures), render_signatures(surface))
    for name in missing:
        print(f"warning: ABI reference has no compiled class: {name}", file=sys.stderr)
    print(f"Plugin ABI {args.abi}: {len(closure)} classes")
    print(f"keep: {args.keep}")
    print(f"allowlist: {args.allowlist}")
    print(f"signatures: {args.signatures}")
    return 0


def command_check(args: argparse.Namespace) -> int:
    javap = find_javap(args.javap)
    seeds = read_seeds(Path(args.seeds))
    class_dirs = [Path(value) for value in args.classes_dir]
    closure, missing, outputs = compute_closure(seeds, class_dirs, javap, True)
    surface = build_surface(closure, outputs)
    errors: list[str] = [f"Missing compiled ABI class: {name}" for name in missing]
    keep_path = Path(args.keep)
    allowlist_path = Path(args.allowlist)
    signatures_path = Path(args.signatures)
    if not keep_path.is_file():
        errors.append(f"Missing generated keep file: {keep_path}")
    if not allowlist_path.is_file():
        errors.append(f"Missing generated allowlist: {allowlist_path}")
    if not signatures_path.is_file():
        errors.append(f"Missing generated ABI signatures file: {signatures_path}")
    if errors:
        return _report(errors)
    expected_keep = render_keep(closure, surface)
    actual_keep = keep_path.read_text(encoding="utf-8-sig").replace("\r\n", "\n")
    if actual_keep != expected_keep:
        errors.append("Keep file does not match computed ABI closure/rules; re-run tools/plugin_abi.py generate")
    allowlist = [line.strip() for line in allowlist_path.read_text(encoding="utf-8-sig").splitlines() if line.strip()]
    for name in closure:
        if name not in allowlist:
            errors.append(f"Allowlist is stale; missing ABI class: {name}")
    for name in allowlist:
        if name not in closure:
            errors.append(f"Allowlist contains a class outside the computed ABI closure: {name}")
    expected_signatures = render_signatures(surface)
    actual_signatures = signatures_path.read_text(encoding="utf-8-sig").replace("\r\n", "\n")
    if actual_signatures != expected_signatures:
        errors.append(
            "ABI member signatures changed against tools/plugin_abi_signatures.txt; "
            "if intentional, bump PluginConstants.PLUGIN_ABI and re-run tools/plugin_abi.py generate"
        )
    return _report(errors, f"Plugin ABI check passed ({len(closure)} classes)")


def _abi_member_names(signatures_path: Path | None) -> dict[str, set[str]]:
    if signatures_path is None or not signatures_path.is_file():
        return {}
    parsed = parse_signatures_text(signatures_path.read_text(encoding="utf-8-sig"))
    names_by_class: dict[str, set[str]] = {}
    for cls, (_kind, members) in parsed.items():
        names: set[str] = set()
        for entry in members:
            parts = entry.split()
            if len(parts) >= 2:
                names.add(parts[-2])
        names_by_class[cls] = names
    return names_by_class


def command_check_mapping(args: argparse.Namespace) -> int:
    mapping = Path(args.mapping)
    allowlist_path = Path(args.allowlist)
    if not mapping.is_file():
        return _report([f"Missing R8 mapping: {mapping}"])
    if not allowlist_path.is_file():
        return _report([f"Missing ABI allowlist: {allowlist_path}"])
    allowlist = [line.strip() for line in allowlist_path.read_text(encoding="utf-8-sig").splitlines() if line.strip()]
    allowset = set(allowlist)
    signatures_path = Path(args.signatures) if args.signatures else (
        DEFAULT_SIGNATURES if allowlist_path.resolve() == DEFAULT_SIGNATURES.parent.joinpath("plugin_abi_allowlist.txt").resolve() else None
    )
    abi_members = _abi_member_names(signatures_path)

    lines = mapping.read_text(encoding="utf-8-sig", errors="replace").splitlines()
    mapped: set[str] = set()
    errors: list[str] = []
    current_abi_class: str | None = None
    for line in lines:
        if not line.startswith(" ") and " -> " in line:
            original, renamed = line.split(" -> ", 1)
            orig_name = original.strip()
            renamed_name = renamed.rstrip(":").strip()
            if orig_name == renamed_name:
                mapped.add(orig_name)
            current_abi_class = orig_name if orig_name in allowset else None
            continue
        if current_abi_class is not None and " -> " in line:
            match = MEMBER_MAPPING.match(line)
            if not match:
                continue
            orig_member, renamed_member = match.group(1), match.group(2)
            if orig_member == renamed_member:
                continue
            guarded_names = abi_members.get(current_abi_class)
            if guarded_names is not None:
                if orig_member in guarded_names:
                    errors.append(
                        f"R8 renamed ABI member in {current_abi_class}: {orig_member} -> {renamed_member}"
                    )
            elif " public " in line or " protected " in line:
                errors.append(
                    f"R8 renamed public/protected member in {current_abi_class}: {orig_member} -> {renamed_member}"
                )

    for name in allowlist:
        if name not in mapped:
            errors.append(f"R8 renamed or removed plugin ABI class: {name}")
    return _report(errors, f"Plugin ABI mapping check passed ({len(mapped)} names)")


def _report(errors: list[str], success: str | None = None) -> int:
    if errors:
        for error in errors:
            print("ERROR: " + error, file=sys.stderr)
        return 1
    if success:
        print(success)
    return 0


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Generate and verify the ADHook host-plugin ABI")
    subparsers = parser.add_subparsers(dest="command", required=True)

    def add_common(sub: argparse.ArgumentParser) -> None:
        sub.add_argument("--seeds", default=str(SEEDS))
        sub.add_argument("--javap", default=None)
        sub.add_argument("--classes-dir", action="append", default=[], required=True)
        sub.add_argument("--keep", default=str(DEFAULT_KEEP))
        sub.add_argument("--allowlist", default=str(DEFAULT_ALLOWLIST))
        sub.add_argument("--signatures", default=str(DEFAULT_SIGNATURES))
        sub.add_argument("--abi", type=int, default=2)

    generate = subparsers.add_parser("generate", help="regenerate keep file, allowlist and signatures")
    add_common(generate)
    generate.add_argument("--skip-missing", action="store_true")
    generate.set_defaults(handler=command_generate)

    check = subparsers.add_parser("check", help="verify checked-in keep/allowlist/signatures are current")
    add_common(check)
    check.set_defaults(handler=command_check)

    mapping = subparsers.add_parser("check-mapping", help="verify R8 mapping keeps ABI class and member names")
    mapping.add_argument("--mapping", required=True)
    mapping.add_argument("--allowlist", default=str(DEFAULT_ALLOWLIST))
    mapping.add_argument("--signatures", default=None)
    mapping.set_defaults(handler=command_check_mapping)

    args = parser.parse_args(argv)
    try:
        return int(args.handler(args))
    except AbiError as error:
        print("ERROR: " + str(error), file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
