#!/usr/bin/env python3
"""Menentukan paket yang dibangun pada mode "packages".

Input "@list" berarti isi packages.txt. Baris "@all" di packages.txt (atau
sebagai input) berarti semua direktori di termux-packages/packages, setelah
paket yang disebut lebih dulu. Paket yang sudah terbit di repo ShellGPT atau
tercatat gagal (shellgpt-failed.txt) dilewati, kecuali --force.

Keluaran: file daftar paket (satu per baris) dan jumlahnya di GITHUB_OUTPUT.
"""
import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path


def fetch_lines(url: str) -> list:
    try:
        with urllib.request.urlopen(url, timeout=60) as r:
            return r.read().decode().splitlines()
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
        print(f"Belum ada: {url}")
    except urllib.error.URLError as e:
        print(f"::warning::Tidak bisa dihubungi ({e.reason}): {url}")
    return []


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True)
    ap.add_argument("--list", required=True, type=Path)
    ap.add_argument("--termux-packages", required=True, type=Path)
    ap.add_argument("--repo-json", required=True, type=Path)
    ap.add_argument("--site-url", required=True, help="URL dasar situs (tempat shellgpt-failed.txt)")
    ap.add_argument("--arch", default="aarch64")
    ap.add_argument("--output", required=True, type=Path)
    ap.add_argument("--force", action="store_true")
    a = ap.parse_args()

    if a.input.strip() == "@list":
        tokens = [l.split("#")[0].strip() for l in a.list.read_text().splitlines()]
    else:
        tokens = a.input.replace(",", " ").split()
    main_dir = a.termux_packages / "packages"
    wanted = []
    for t in tokens:
        if t == "@all":
            wanted += sorted(p.name for p in main_dir.iterdir() if (p / "build.sh").is_file())
        elif t:
            wanted.append(t)
    wanted = list(dict.fromkeys(wanted))

    repo = json.loads(a.repo_json.read_text())
    dirs = [k for k in repo if k != "pkg_format"]
    unknown = [w for w in wanted if not any((a.termux_packages / d / w / "build.sh").is_file() for d in dirs)]
    if unknown:
        print(f"::error::Tidak ada resep untuk: {' '.join(unknown)}", file=sys.stderr)
        sys.exit(1)

    ch = repo["packages"]
    index = f"{ch['url']}/dists/{ch['distribution']}/{ch['component']}/binary-{a.arch}/Packages"
    published = {l.split(":", 1)[1].strip() for l in fetch_lines(index) if l.startswith("Package:")}
    failed = {l.split()[0] for l in fetch_lines(f"{a.site_url.rstrip('/')}/shellgpt-failed.txt") if l.strip()}

    if a.force:
        todo = wanted
    else:
        todo = [w for w in wanted if w not in published and w not in failed]
    print(f"Diminta {len(wanted)}, sudah terbit {len([w for w in wanted if w in published])}, "
          f"pernah gagal {len([w for w in wanted if w in failed])}, akan dibangun {len(todo)}")
    print("Urutan awal:", " ".join(todo[:20]), "..." if len(todo) > 20 else "")
    a.output.write_text("".join(f"{t}\n" for t in todo))
    with open(os.environ.get("GITHUB_OUTPUT", os.devnull), "a") as f:
        f.write(f"count={len(todo)}\n")


if __name__ == "__main__":
    main()
