#!/usr/bin/env python3
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

DEFAULT_NDK = "/Users/Francis/Library/Android/sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/darwin-x86_64/bin"


def find_llvm_readelf():
    candidates = [
        os.path.join(DEFAULT_NDK, "llvm-readelf"),
        shutil.which("llvm-readelf"),
        shutil.which("readelf"),
    ]
    for c in candidates:
        if c and os.path.exists(c):
            return c
    raise FileNotFoundError("No llvm-readelf/readelf found in PATH or Android NDK.")


def run(cmd):
    res = subprocess.run(cmd, capture_output=True, text=True)
    if res.returncode != 0:
        raise RuntimeError(f"Command failed: {' '.join(cmd)}\nSTDERR:\n{res.stderr.strip()}")
    return res.stdout


def readelf_sections(path):
    rr = find_llvm_readelf()
    out = run([rr, "-Ws", path])
    syms = []
    for line in out.splitlines():
        if not line.strip():
            continue
        if re.match(r"^\s*Num:\s+Value", line):
            continue
        if line.startswith("Symbol table"):
            continue
        cols = line.split()
        if len(cols) < 8:
            continue
        if cols[0].isdigit():
            try:
                n = int(cols[0])
            except ValueError:
                continue
            sym = {
                "index": n,
                "value": cols[1],
                "size": cols[2],
                "type": cols[3],
                "bind": cols[4],
                "vis": cols[5],
                "ndx": cols[6],
                "name": cols[7],
            }
            syms.append(sym)
    return syms


def readelf_needed(path):
    rr = find_llvm_readelf()
    out = run([rr, "-d", path])
    needed = []
    for line in out.splitlines():
        if "NEEDED" in line:
            m = re.search(r"\[(.*?)\]", line)
            if m:
                needed.append(m.group(1))
    return needed


def readelf_load_align(path):
    rr = find_llvm_readelf()
    out = run([rr, "-l", path])
    aligns = []
    for line in out.splitlines():
        if re.match(r"\s*LOAD\s+", line):
            m = re.search(r"Align\s+(0x[0-9a-fA-F]+)", line)
            if m:
                aligns.append(m.group(1))
    return aligns


def summarize_library(path: str):
    p = Path(path)
    return {
        "path": str(p),
        "name": p.name,
        "abi": "arm64-v8a" if "/arm64-v8a/" in str(p) or "/arm64/" in str(p) else "armeabi-v7a" if "/armeabi-v7a/" in str(p) or "/arm32/" in str(p) else "x86" if "/x86/" in str(p) else "x86_64" if "/x86_64/" in str(p) else "unknown",
        "needed": readelf_needed(str(p)),
        "load_align": readelf_load_align(str(p)),
        "symbols": [s["name"] for s in readelf_sections(str(p))[:80]],
        "export_count": len(readelf_sections(str(p))),
    }


def main():
    parser = argparse.ArgumentParser(description="Compare candidate native libs with current app libraries for Android 16KB integration planning.")
    parser.add_argument("actual", help="Path to the actual app library to compare.")
    parser.add_argument("candidates", nargs="+", help="One or more candidate replacement libraries to inspect.")
    parser.add_argument("--json", dest="json_path", help="Optional JSON output path")
    args = parser.parse_args()

    actual = summarize_library(args.actual)
    candidates = [summarize_library(c) for c in args.candidates]
    payload = {
        "actual": actual,
        "candidates": candidates,
    }

    for cand in candidates:
        print(f"=== {cand['name']} ===")
        print(f"ABI: {cand['abi']}")
        print(f"NEEDED: {cand['needed']}")
        print(f"LOAD_ALIGN: {cand['load_align']}")
        print(f"sample symbols: {cand['symbols'][:10]}")
        print()

    if args.json_path:
        p = Path(args.json_path)
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_text(json.dumps(payload, indent=2))
        print(f"JSON written to {p}")

    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"ERROR: {exc}", file=sys.stderr)
        raise SystemExit(2)
