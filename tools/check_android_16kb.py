#!/usr/bin/env python3
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

LOAD_RE = re.compile(r"^\s*LOAD\s+(?:0x[0-9a-fA-F]+\s+){5,6}(?:[RWEA-Z]+(?:\s+[RWEA-Z]+)*)\s+(0x[0-9a-fA-F]+)\s*$")
MACHINE_RE = re.compile(r"^\s*Machine:\s+(.*)$")

DEFAULT_NDK_PATHS = [
    Path("/Users/Francis/Library/Android/sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/darwin-x86_64/bin"),
    Path("/Users/Francis/Library/Android/sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/darwin-arm64/bin"),
    Path("/Users/Francis/Library/Android/sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/linux-x86_64/bin"),
]


def find_llvm_readelf():
    for p in DEFAULT_NDK_PATHS:
        candidate = p / "llvm-readelf"
        if candidate.exists():
            return str(candidate)
    if shutil.which("llvm-readelf"):
        return "llvm-readelf"
    if shutil.which("readelf"):
        return "readelf"
    raise FileNotFoundError("llvm-readelf not found. Install Android NDK 28 or add llvm-readelf to PATH.")


def file_abi(path: str) -> str:
    lower = path.lower()
    for abi in ("arm64-v8a", "armeabi-v7a", "x86_64", "x86"):
        if f"/{abi}/" in lower or lower.endswith(f"/{abi}"):
            return abi
    return "unknown"


def parse_elf_alignment(elf_path: str):
    readelf = find_llvm_readelf()
    cmd = [readelf, "-l", elf_path]
    result = subprocess.run(cmd, capture_output=True, text=True, check=False)
    if result.returncode != 0:
        raise RuntimeError(f"Failed to inspect ELF: {elf_path}\n{result.stderr.strip()}")
    aligns = []
    machine = "unknown"
    for line in result.stdout.splitlines():
        m = MACHINE_RE.match(line)
        if m:
            machine = m.group(1).strip()
        mm = LOAD_RE.match(line)
        if mm:
            value = mm.group(1)
            aligns.append(int(value, 16))
    return {"machine": machine, "alignments": aligns, "compliant": bool(aligns) and all(a >= 0x4000 for a in aligns)}


def inspect_path(path: Path):
    if path.is_dir():
        for child in sorted(path.rglob("*.so")):
            yield child
        for child in sorted(path.rglob("*.aar")):
            yield child
    elif path.is_file():
        yield path


def inspect_aar(aar_path: Path):
    with zipfile.ZipFile(aar_path) as zf:
        for name in sorted(zf.namelist()):
            if name.endswith(".so"):
                with tempfile.NamedTemporaryFile(delete=False) as tmp:
                    tmp.write(zf.read(name))
                    tmp_path = tmp.name
                try:
                    yield name, tmp_path
                finally:
                    try:
                        os.unlink(tmp_path)
                    except FileNotFoundError:
                        pass


def collect_report(paths):
    report = []
    for raw in paths:
        target = Path(raw)
        if not target.exists():
            print(f"Skipping missing path: {raw}", file=sys.stderr)
            continue
        if target.is_dir():
            for child in inspect_path(target):
                if child.suffix == ".aar":
                    for entry_name, temp_path in inspect_aar(child):
                        result = parse_elf_alignment(temp_path)
                        report.append({
                            "source": str(child),
                            "entry": entry_name,
                            "abi": file_abi(entry_name),
                            "machine": result["machine"],
                            "alignments": result["alignments"],
                            "compliant": result["compliant"],
                        })
                elif child.suffix == ".so":
                    result = parse_elf_alignment(str(child))
                    report.append({
                        "source": str(child),
                        "entry": child.name,
                        "abi": file_abi(str(child)),
                        "machine": result["machine"],
                        "alignments": result["alignments"],
                        "compliant": result["compliant"],
                    })
        elif target.is_file() and target.suffix in {".so", ".apk", ".aar"}:
            if target.suffix == ".aar":
                for entry_name, temp_path in inspect_aar(target):
                    result = parse_elf_alignment(temp_path)
                    report.append({
                        "source": str(target),
                        "entry": entry_name,
                        "abi": file_abi(entry_name),
                        "machine": result["machine"],
                        "alignments": result["alignments"],
                        "compliant": result["compliant"],
                    })
            else:
                result = parse_elf_alignment(str(target))
                report.append({
                    "source": str(target),
                    "entry": target.name,
                    "abi": file_abi(str(target)),
                    "machine": result["machine"],
                    "alignments": result["alignments"],
                    "compliant": result["compliant"],
                })
    return report


def main():
    parser = argparse.ArgumentParser(description="Audit Android ELF libraries for 16 KB PT_LOAD alignment.")
    parser.add_argument("paths", nargs="+", help="Directories or files to inspect. Supports .so and .aar files.")
    parser.add_argument("--json", dest="json_path", help="Optional output JSON file")
    args = parser.parse_args()

    report = collect_report(args.paths)
    total = len(report)
    compliant = sum(1 for item in report if item["compliant"])
    non_compliant = total - compliant

    for item in sorted(report, key=lambda r: (r["source"], r["entry"])):
        align_values = ", ".join(hex(v) for v in item["alignments"]) if item["alignments"] else "none"
        status = "OK" if item["compliant"] else "FAIL"
        print(f"{status}\t{item['abi']}\t{item['source']}::{item['entry']}\t{align_values}\t{item['machine']}")

    summary = {
        "total": total,
        "compliant": compliant,
        "non_compliant": non_compliant,
        "requirements": "Android 16 KB page-size minimum: LOAD segment p_align >= 0x4000",
        "items": report,
    }

    if args.json_path:
        path = Path(args.json_path)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(json.dumps(summary, indent=2))
        print(f"JSON report written to: {path}")

    print(f"Summary: {compliant} compliant / {non_compliant} non-compliant / {total} total")
    return 0 if non_compliant == 0 else 1


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:  # pragma: no cover
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(2)
