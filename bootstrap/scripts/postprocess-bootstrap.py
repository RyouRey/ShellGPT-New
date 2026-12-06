#!/usr/bin/env python3
"""Memeriksa dan merapikan bootstrap hasil build sebelum dipakai ShellGPT.

Pemeriksaan (gagal = berhenti):
  - entri penting ada: SYMLINKS.txt, bin/bash, bin/apt, bin/pkg, bin/dpkg
  - tidak ada entri dengan path absolut atau ".."
  - bin/bash berisi prefix aplikasi dan tidak berisi prefix com.termux

Penyesuaian (dicatat sebagai peringatan bila perlu diubah):
  - etc/apt/sources.list hanya berisi repo ShellGPT
  - baris repo resmi Termux di etc/apt/sources.list.d dikomentari
  - kunci publik ShellGPT ada di etc/apt/trusted.gpg.d/shellgpt.gpg
  - etc/profile.d/shellgpt.sh mematikan rotasi mirror di pkg

Juga menulis file .sha256 dan .json berisi ringkasan.
"""
import argparse
import copy
import hashlib
import json
import re
import sys
import zipfile
from pathlib import Path

REQUIRED = ["SYMLINKS.txt", "bin/bash", "bin/apt", "bin/dpkg", "bin/pkg"]
STRICT = ["bin/bash", "bin/apt", "bin/dpkg"]
# File di bin/ yang boleh menyebut prefix com.termux (hanya di komentar).
BIN_ALLOW = {"bin/termux-exec-ld-preload-lib"}
TERMUX_URL = re.compile(r"https://packages(-cf)?\.termux\.(dev|org)/apt/")
PROFILE = b"# Ditambahkan oleh ShellGPT: repo ShellGPT tidak memakai rotasi mirror Termux.\nexport TERMUX_PKG_NO_MIRROR_SELECT=1\n"
warnings = []


def fail(msg: str) -> None:
    print(f"::error::bootstrap: {msg}", file=sys.stderr)
    sys.exit(1)


def warn(msg: str) -> None:
    warnings.append(msg)
    print(f"::warning::bootstrap: {msg}")


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True, type=Path)
    ap.add_argument("--output", required=True, type=Path)
    ap.add_argument("--package", required=True)
    ap.add_argument("--sources-line", required=True, help='misal "deb https://x/termux-main stable main"')
    ap.add_argument("--key", required=True, type=Path)
    a = ap.parse_args()

    ours = f"/data/data/{a.package}/".encode()
    theirs = b"/data/data/com.termux/"
    src = zipfile.ZipFile(a.input)
    names = src.namelist()
    entries = {i.filename: i for i in src.infolist()}

    for n in names:
        if n.startswith("/") or ".." in Path(n).parts:
            fail(f"entri berbahaya: {n}")
    missing = [n for n in REQUIRED if n not in entries]
    if missing:
        fail("entri wajib tidak ada: " + ", ".join(missing))

    stage = "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
    if stage in entries:
        text = src.read(stage).decode()
        if 'TERMUX_PACKAGE_MANAGER="apt"' not in text or not re.search(r'TERMUX_PACKAGE_ARCH="[a-z0-9_]+"', text):
            fail(f"{stage}: TERMUX_PACKAGE_MANAGER/TERMUX_PACKAGE_ARCH kosong; postinst paket tidak akan dijalankan")
    else:
        warn("skrip second stage tidak ada di bootstrap")

    for line in src.read("SYMLINKS.txt").decode().splitlines():
        if line and "←" not in line:
            fail(f"format SYMLINKS.txt tidak dikenal: {line!r}")

    # Prefix: binary utama wajib bersih; sisanya cukup dilaporkan.
    for n in STRICT:
        data = src.read(n)
        if theirs in data:
            fail(f"{n} masih berisi /data/data/com.termux/; bootstrap tidak dibangun untuk {a.package}")
    if ours not in src.read("bin/bash"):
        fail(f"bin/bash tidak berisi prefix {ours.decode()}")
    leftovers = [n for n in names if (n.startswith(("bin/", "lib/", "libexec/")) and entries[n].file_size < 64 * 2**20
                                      and theirs in src.read(n))]
    bad_bin = [n for n in leftovers if n.startswith("bin/") and n not in BIN_ALLOW]
    if bad_bin:
        fail(f"program di bin/ masih memakai /data/data/com.termux/: {', '.join(bad_bin)}")
    if leftovers:
        warn(f"{len(leftovers)} file masih menyebut com.termux, misal: {', '.join(leftovers[:15])}")

    replace = {}
    want = a.sources_line.strip() + "\n"
    current = src.read("etc/apt/sources.list").decode() if "etc/apt/sources.list" in entries else ""
    def norm(line: str) -> str:
        parts = line.split()
        if len(parts) >= 2:
            parts[1] = parts[1].rstrip("/")
        return " ".join(parts)

    active = [l.strip() for l in current.splitlines() if l.strip() and not l.lstrip().startswith("#")]
    if [norm(l) for l in active] != [norm(want)]:
        warn(f"sources.list diganti (sebelumnya: {active})")
        replace["etc/apt/sources.list"] = ("# Repo paket ShellGPT\n" + want).encode()

    for n in names:
        if n.startswith("etc/apt/sources.list.d/") and not n.endswith("/"):
            text = src.read(n).decode()
            if TERMUX_URL.search(text):
                fixed = "".join("# " + l if TERMUX_URL.search(l) and not l.lstrip().startswith("#") else l
                                for l in text.splitlines(True))
                warn(f"{n}: repo resmi Termux dikomentari")
                replace[n] = fixed.encode()

    key = a.key.read_bytes()
    add = {}
    kpath = "etc/apt/trusted.gpg.d/shellgpt.gpg"
    if kpath not in entries:
        warn("kunci ShellGPT tidak ada di bootstrap (hook termux-keyring tidak berjalan?), ditambahkan")
        add[kpath] = key
    elif src.read(kpath) != key:
        fail(f"{kpath} berbeda dengan keys/shellgpt.gpg")
    add["etc/profile.d/shellgpt.sh"] = PROFILE

    status = src.read("var/lib/dpkg/status").decode(errors="replace") if "var/lib/dpkg/status" in entries else ""
    installed = sorted(l.split(":", 1)[1].strip() for l in status.splitlines() if l.startswith("Package:"))

    a.output.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(a.output, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as out:
        for n in names:
            if n in add:
                continue
            out.writestr(copy.copy(entries[n]), replace.get(n, src.read(n)))
        for n, data in add.items():
            info = zipfile.ZipInfo(n, date_time=(2026, 1, 1, 0, 0, 0))
            info.external_attr = 0o100600 << 16
            info.compress_type = zipfile.ZIP_DEFLATED
            out.writestr(info, data)

    digest = hashlib.sha256(a.output.read_bytes()).hexdigest()
    a.output.with_name(a.output.name + ".sha256").write_text(f"{digest}  {a.output.name}\n")
    summary = {
        "package": a.package,
        "sha256": digest,
        "size": a.output.stat().st_size,
        "entries": len(names) + len([n for n in add if n not in entries]),
        "sources_line": a.sources_line.strip(),
        "packages": installed,
        "warnings": warnings,
    }
    a.output.with_name(a.output.name + ".json").write_text(json.dumps(summary, indent=2, ensure_ascii=False) + "\n")
    print(json.dumps(summary, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
