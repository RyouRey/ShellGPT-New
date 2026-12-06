#!/usr/bin/env python3
"""Menyisakan paket bootstrap beserta dependensi runtime-nya di folder .deb.

build-bootstraps.sh (termux-packages master) mengekstrak SEMUA .deb di output/,
termasuk dependensi build (python, perl, docbook, ...). Bootstrap Termux resmi
hanya berisi paket bootstrap + dependensi runtime (Depends/Pre-Depends), seperti
generate-bootstraps.sh. Skrip ini dipanggil tepat sebelum extract_debs dan
memindahkan .deb lain ke subfolder .not-in-bootstrap/ (tetap ikut terbit ke repo apt).

Pemakaian: bootstrap-closure.py <dir-deb> <arch> <paket bootstrap...>
"""
import re
import subprocess
import sys
from pathlib import Path

FIELDS = ("Package", "Depends", "Pre-Depends", "Provides")


def control(deb: Path) -> dict:
    out = subprocess.run(["dpkg-deb", "-f", str(deb), *FIELDS], check=True, capture_output=True, text=True).stdout
    fields = {}
    for line in out.splitlines():
        if ":" in line and not line.startswith(" "):
            key, value = line.split(":", 1)
            fields[key.strip()] = value.strip()
    return fields


def names(value: str) -> list:
    """'a (>= 1), b | c:any' -> [['a'], ['b', 'c']]"""
    groups = []
    for group in value.split(","):
        alts = [re.sub(r"\(.*?\)|\[.*?\]|:\w+", "", alt).strip() for alt in group.split("|")]
        alts = [a for a in alts if a]
        if alts:
            groups.append(alts)
    return groups


def main() -> None:
    debdir, arch, roots = Path(sys.argv[1]), sys.argv[2], sys.argv[3:]
    if not roots:
        sys.exit("bootstrap-closure: daftar paket kosong")
    packages, provides = {}, {}
    for deb in sorted(debdir.glob("*.deb")):
        m = re.search(r"_(aarch64|all|arm|i686|x86_64)\.deb$", deb.name)
        if not m or m.group(1) not in (arch, "all"):
            continue
        c = control(deb)
        name = c["Package"]
        if name in packages:
            continue
        deps = names(c.get("Pre-Depends", "")) + names(c.get("Depends", ""))
        packages[name] = (deb, deps)
        for p in names(c.get("Provides", "")):
            provides.setdefault(p[0], name)

    def resolve(alts: list):
        for a in alts:
            if a in packages:
                return a
            if a in provides:
                return provides[a]
        return None

    missing_roots = [r for r in roots if resolve([r]) is None]
    if missing_roots:
        sys.exit(f"bootstrap-closure: paket bootstrap tidak dibangun: {' '.join(missing_roots)}")

    keep, todo, missing = set(), [resolve([r]) for r in roots], set()
    while todo:
        name = todo.pop()
        if name in keep:
            continue
        keep.add(name)
        for alts in packages[name][1]:
            found = resolve(alts)
            if found is None:
                missing.add(" | ".join(alts))
            elif found not in keep:
                todo.append(found)

    extra = debdir / ".not-in-bootstrap"
    extra.mkdir(exist_ok=True)
    moved = []
    for deb in sorted(debdir.glob("*.deb")):
        m = re.search(r"_(aarch64|all|arm|i686|x86_64)\.deb$", deb.name)
        name = deb.name.split("_", 1)[0]
        if m and m.group(1) in (arch, "all") and name in keep and packages[name][0] == deb:
            continue
        deb.rename(extra / deb.name)
        moved.append(name)
    print(f"[*] Bootstrap: {len(keep)} paket ({len(roots)} paket bootstrap + dependensi runtime)")
    print(f"[*] Isi bootstrap: {' '.join(sorted(keep))}")
    print(f"[*] Tidak masuk bootstrap ({len(moved)}, tetap terbit ke repo): {' '.join(sorted(set(moved)))}")
    if missing:
        print(f"[!] Dependensi tidak ditemukan: {', '.join(sorted(missing))}")


if __name__ == "__main__":
    main()
