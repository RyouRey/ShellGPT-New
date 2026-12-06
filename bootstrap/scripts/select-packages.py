#!/usr/bin/env python3
"""Menentukan paket yang dibangun pada mode "packages".

Input "@list" berarti semua nama di packages.txt. Tanpa --force, paket yang
namanya sudah ada di repo ShellGPT dilewati. Nama yang tidak punya resep di
termux-packages membuat proses berhenti.
"""
import argparse
import json
import os
import sys
import urllib.error
import urllib.request
from pathlib import Path


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--input", required=True)
    ap.add_argument("--list", required=True, type=Path)
    ap.add_argument("--termux-packages", required=True, type=Path)
    ap.add_argument("--repo-json", required=True, type=Path)
    ap.add_argument("--arch", default="aarch64")
    ap.add_argument("--force", action="store_true")
    a = ap.parse_args()

    if a.input.strip() == "@list":
        wanted = [l.split("#")[0].strip() for l in a.list.read_text().splitlines()]
    else:
        wanted = a.input.replace(",", " ").split()
    wanted = list(dict.fromkeys(w for w in wanted if w))

    repo = json.loads(a.repo_json.read_text())
    dirs = [k for k in repo if k != "pkg_format"]
    unknown = [w for w in wanted if not any((a.termux_packages / d / w / "build.sh").is_file() for d in dirs)]
    if unknown:
        print(f"::error::Tidak ada resep untuk: {' '.join(unknown)}", file=sys.stderr)
        sys.exit(1)

    published = set()
    main_ch = repo["packages"]
    url = f"{main_ch['url']}/dists/{main_ch['distribution']}/{main_ch['component']}/binary-{a.arch}/Packages"
    try:
        with urllib.request.urlopen(url, timeout=60) as r:
            for line in r.read().decode().splitlines():
                if line.startswith("Package:"):
                    published.add(line.split(":", 1)[1].strip())
    except urllib.error.HTTPError as e:
        if e.code != 404:
            raise
        print(f"Repo belum punya indeks ({url}); semua paket dibangun.")
    except urllib.error.URLError as e:
        print(f"::warning::Repo tidak bisa dihubungi ({e.reason}); semua paket dibangun.")

    todo = wanted if a.force else [w for w in wanted if w not in published]
    skipped = [w for w in wanted if w not in todo]
    if skipped:
        print("Sudah ada di repo, dilewati:", " ".join(skipped))
    print("Akan dibangun:", " ".join(todo) or "(tidak ada)")
    with open(os.environ.get("GITHUB_OUTPUT", os.devnull), "a") as f:
        f.write(f"list={' '.join(todo)}\n")


if __name__ == "__main__":
    main()
