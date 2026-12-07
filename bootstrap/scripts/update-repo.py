#!/usr/bin/env python3
"""Memasukkan .deb ke repo apt ShellGPT dan menyusun ulang indeksnya.

Struktur yang dihasilkan, satu per channel di repo.json:

    <site>/<nama-channel>/pool/<komponen>/<huruf>/<paket>/<file>.deb
    <site>/<nama-channel>/dists/<distribusi>/<komponen>/binary-<arch>/Packages{,.gz,.xz}
    <site>/<nama-channel>/dists/<distribusi>/{Release,InRelease,Release.gpg}
    <site>/<nama-channel>/dists/<distribusi>/Contents-<arch>.gz   (baris "path paket")

Semua .deb baru dimasukkan ke channel utama (direktori "packages" di repo.json).
Versi lama dari paket yang sama dengan arsitektur yang sama dihapus.
Channel lain tetap diberi indeks (kosong pun) agar build-package.sh -I dan apt
tidak gagal saat mengunduh Release-nya.
"""
import argparse
import email.utils
import gzip
import hashlib
import json
import lzma
import os
import re
import shutil
import subprocess
import sys
import tarfile
from pathlib import Path

MAX_FILE = 95 * 1024 * 1024  # batas aman di bawah 100 MB per file GitHub
MAX_SITE = 950 * 1024 * 1024  # batas aman di bawah 1 GB situs GitHub Pages
HASHES = (("MD5Sum", "md5"), ("SHA1", "sha1"), ("SHA256", "sha256"))


def fail(msg: str) -> None:
    print(f"::error::update-repo: {msg}", file=sys.stderr)
    sys.exit(1)


def control(deb: Path) -> str:
    out = subprocess.run(["dpkg-deb", "-f", str(deb)], check=True, capture_output=True, text=True).stdout
    return out.strip("\n")


def field(paragraph: str, name: str) -> str:
    for line in paragraph.splitlines():
        if line.lower().startswith(name.lower() + ":"):
            return line.split(":", 1)[1].strip()
    return ""


def digests(path: Path) -> dict:
    hs = {algo: hashlib.new(algo) for _, algo in HASHES}
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            for h in hs.values():
                h.update(chunk)
    return {algo: h.hexdigest() for algo, h in hs.items()}


def pool_dir(root: Path, comp: str, package: str) -> Path:
    initial = package[:4] if package.startswith("lib") and len(package) > 3 else package[0]
    return root / "pool" / comp / initial / package


def add_debs(channel: Path, comp: str, debs: list) -> list:
    """Mengembalikan baris catatan gagal untuk .deb yang terlalu besar."""
    skipped = []
    existing = {}
    for old in channel.glob("pool/**/*.deb"):
        c = control(old)
        existing.setdefault((field(c, "Package"), field(c, "Architecture")), []).append(old)
    for deb in debs:
        c = control(deb)
        if deb.stat().st_size > MAX_FILE:
            mb = deb.stat().st_size // 2**20
            print(f"::warning::{deb.name} {mb} MB melebihi batas file GitHub (100 MB), dilewati")
            skipped.append(f"{field(c, 'Package')}\tterlalu besar ({mb} MB)\t{deb.name}")
            continue
        pkg, arch, ver = field(c, "Package"), field(c, "Architecture"), field(c, "Version")
        if not pkg or not arch:
            fail(f"{deb.name}: control tidak lengkap")
        for old in existing.pop((pkg, arch), []):
            print(f"  hapus versi lama {old.name}")
            old.unlink()
        dest = pool_dir(channel, comp, pkg)
        dest.mkdir(parents=True, exist_ok=True)
        # Seperti Debian, epoch ("1:") tidak ikut di nama file: ':' bermasalah di URL dan sistem file.
        shutil.copy2(deb, dest / re.sub(r"_\d+:", "_", deb.name))
        print(f"  + {pkg} {ver} ({arch})")
    return skipped


def dep_names(value: str) -> list:
    """Nama paket dari field Depends/Pre-Depends: "a (>= 1), b | c" -> [a, b, c]."""
    names = []
    for part in value.split(","):
        for alt in part.split("|"):
            name = alt.strip().split(" ")[0].split("(")[0].split(":")[0].strip()
            if name:
                names.append(name)
    return names


def prune(channel: Path, keep: set) -> None:
    """Menghapus .deb yang bukan paket di [keep] atau dependensinya (rekursif)."""
    debs = {}
    provides = {}
    for deb in channel.glob("pool/**/*.deb"):
        c = control(deb)
        name = field(c, "Package")
        debs.setdefault(name, []).append((deb, c))
        for prov in dep_names(field(c, "Provides")):
            provides.setdefault(prov, []).append(name)
    todo = [k for k in keep]
    reached = set()
    while todo:
        name = todo.pop()
        for target in [name] + provides.get(name, []):
            if target in reached or target not in debs:
                continue
            reached.add(target)
            for _, c in debs[target]:
                todo += dep_names(field(c, "Depends")) + dep_names(field(c, "Pre-Depends"))
    missing = sorted(k for k in keep if k not in debs and k not in provides)
    removed = 0
    for name, items in debs.items():
        if name in reached:
            continue
        for deb, _ in items:
            deb.unlink()
            removed += 1
    for d in sorted((p for p in channel.glob("pool/**") if p.is_dir()), key=lambda p: len(p.parts), reverse=True):
        if not any(d.iterdir()):
            d.rmdir()
    print(f"  pangkas: {len(reached)} paket dipertahankan, {removed} .deb dihapus, "
          f"{len(missing)} paket daftar belum ada di repo")


def deb_files(deb: Path) -> list:
    """Path file (bukan direktori) di dalam .deb, tanpa awalan "./"."""
    proc = subprocess.Popen(["dpkg-deb", "--fsys-tarfile", str(deb)], stdout=subprocess.PIPE)
    names = []
    with tarfile.open(fileobj=proc.stdout, mode="r|*") as tar:
        for m in tar:
            if not m.isdir():
                names.append(m.name[2:] if m.name.startswith("./") else m.name.lstrip("/"))
    if proc.wait() != 0:
        fail(f"gagal membaca isi {deb.name}")
    return names


def write_contents(channel: Path, dist_dir: Path, arch: str) -> None:
    """Contents-<arch>.gz dengan format yang dibaca command-not-found: "path paket" per baris."""
    cache_path = channel / "contents-cache.json"
    try:
        cache = json.loads(cache_path.read_text())
    except (FileNotFoundError, ValueError):
        cache = {}
    fresh, lines = {}, []
    for deb in sorted(channel.glob("pool/**/*.deb")):
        key = f"{deb.relative_to(channel).as_posix()}:{deb.stat().st_size}"
        entry = cache.get(key)
        if entry is None:
            entry = {"package": field(control(deb), "Package"), "files": deb_files(deb)}
        fresh[key] = entry
        lines += [f"{f} {entry['package']}" for f in entry["files"]]
    cache_path.write_text(json.dumps(fresh, separators=(",", ":")))
    data = ("\n".join(sorted(lines)) + "\n").encode() if lines else b""
    with gzip.GzipFile(dist_dir / f"Contents-{arch}.gz", "wb", mtime=0) as f:
        f.write(data)


def write_indexes(channel: Path, dist: str, comp: str, arch: str, origin: str) -> Path:
    paragraphs = []
    for deb in sorted(channel.glob("pool/**/*.deb"), key=lambda p: (p.parent.name, p.name)):
        d = digests(deb)
        paragraphs.append("\n".join([
            control(deb),
            f"Filename: {deb.relative_to(channel).as_posix()}",
            f"Size: {deb.stat().st_size}",
            f"MD5sum: {d['md5']}",
            f"SHA1: {d['sha1']}",
            f"SHA256: {d['sha256']}",
        ]))
    data = ("\n\n".join(paragraphs) + "\n").encode() if paragraphs else b""

    dist_dir = channel / "dists" / dist
    binary = dist_dir / comp / f"binary-{arch}"
    binary.mkdir(parents=True, exist_ok=True)
    (binary / "Packages").write_bytes(data)
    with gzip.GzipFile(binary / "Packages.gz", "wb", mtime=0) as f:
        f.write(data)
    (binary / "Packages.xz").write_bytes(lzma.compress(data))
    write_contents(channel, dist_dir, arch)

    signed = {"Release", "InRelease", "Release.gpg"}
    files = sorted(p for p in dist_dir.rglob("*") if p.is_file() and not (p.parent == dist_dir and p.name in signed))
    lines = [
        f"Origin: {origin}",
        f"Label: {origin}",
        f"Suite: {dist}",
        f"Codename: {dist}",
        f"Date: {email.utils.formatdate(usegmt=True)}",
        f"Architectures: {arch}",
        f"Components: {comp}",
        f"Description: {origin} {channel.name}",
    ]
    sums = {p: digests(p) for p in files}
    for title, algo in HASHES:
        lines.append(f"{title}:")
        for p in files:
            lines.append(f" {sums[p][algo]} {p.stat().st_size:>12} {p.relative_to(dist_dir).as_posix()}")
    release = dist_dir / "Release"
    release.write_text("\n".join(lines) + "\n")
    print(f"  indeks {channel.name}/{dist}: {len(paragraphs)} paket")
    return release


def sign(release: Path, key: str) -> None:
    base = ["gpg", "--batch", "--yes", "--local-user", key, "--digest-algo", "SHA256"]
    if os.environ.get("GPG_PASSPHRASE"):
        base += ["--pinentry-mode", "loopback", "--passphrase", os.environ["GPG_PASSPHRASE"]]
    d = release.parent
    subprocess.run(base + ["--clearsign", "-o", str(d / "InRelease"), str(release)], check=True)
    subprocess.run(base + ["--armor", "--detach-sign", "-o", str(d / "Release.gpg"), str(release)], check=True)


def update_failed(site: Path, attempted: Path, failed: Path, extra: list) -> None:
    """shellgpt-failed.txt: paket yang gagal dibangun, agar tidak dicoba ulang terus."""
    path = site / "shellgpt-failed.txt"
    rows = {}
    if path.exists():
        rows = {l.split("\t")[0]: l for l in path.read_text().splitlines() if l.strip()}
    for pkg in attempted.read_text().split():
        rows.pop(pkg, None)  # dicoba lagi: hapus catatan lama, tambahkan lagi bila masih gagal
    if failed.exists():
        rows.update({l.split("\t")[0]: l for l in failed.read_text().splitlines() if l.strip()})
    rows.update({l.split("\t")[0]: l for l in extra})
    path.write_text("".join(rows[k] + "\n" for k in sorted(rows)))
    print(f"Paket gagal tercatat: {len(rows)}")


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--site", required=True, type=Path)
    ap.add_argument("--debs", type=Path, help="direktori berisi .deb baru")
    ap.add_argument("--repo-json", required=True, type=Path)
    ap.add_argument("--arch", default="aarch64")
    ap.add_argument("--sign-key", help="fingerprint kunci GPG untuk menandatangani")
    ap.add_argument("--public-key", type=Path, help="disalin ke <site>/shellgpt.gpg")
    ap.add_argument("--origin", default="ShellGPT")
    ap.add_argument("--attempted", type=Path, help="daftar paket yang dicoba run ini")
    ap.add_argument("--failed", type=Path, help="daftar paket yang gagal run ini")
    ap.add_argument("--keep", type=Path, action="append",
                    help="file daftar nama paket; repo dipangkas ke paket ini dan dependensinya")
    a = ap.parse_args()

    repo = json.loads(a.repo_json.read_text())
    channels = {k: v for k, v in repo.items() if k != "pkg_format"}
    if "packages" not in channels:
        fail("repo.json tidak punya channel 'packages'")
    debs = sorted(a.debs.glob("*.deb")) if a.debs else []
    a.site.mkdir(parents=True, exist_ok=True)

    too_big = []
    for key, ch in channels.items():
        root = a.site / ch["name"]
        print(f"Channel {ch['name']} ({ch['distribution']} {ch['component']})")
        if key == "packages" and debs:
            too_big = add_debs(root, ch["component"], debs)
        if key == "packages" and a.keep:
            keep = set()
            for f in a.keep:
                keep.update(l.split("#")[0].strip() for l in f.read_text().splitlines())
            keep.discard("")
            if len(keep) < 20:
                fail(f"daftar --keep hanya {len(keep)} nama; dibatalkan supaya repo tidak terhapus")
            prune(root, keep)
        release = write_indexes(root, ch["distribution"], ch["component"], a.arch, a.origin)
        if a.sign_key:
            sign(release, a.sign_key)

    if a.attempted or too_big:
        update_failed(a.site, a.attempted or Path("/dev/null"), a.failed or Path("/nonexistent"), too_big)
    if a.public_key:
        shutil.copy2(a.public_key, a.site / "shellgpt.gpg")
    (a.site / ".nojekyll").touch()
    big = [p for p in a.site.rglob("*") if p.is_file() and ".git" not in p.parts and p.stat().st_size > MAX_FILE]
    if big:
        fail("file terlalu besar untuk GitHub: " + ", ".join(map(str, big)))
    total = sum(p.stat().st_size for p in a.site.rglob("*") if p.is_file() and ".git" not in p.parts)
    print(f"Ukuran repo: {total / 2**20:.1f} MB")
    if total > MAX_SITE:
        fail(f"repo {total / 2**20:.0f} MB melewati batas aman GitHub Pages (1 GB). "
             "Tidak di-push. Pindahkan repo apt ke hosting lain (lihat bootstrap/README.md).")
    if total > 800 * 2**20:
        print("::warning::Repo mendekati batas 1 GB GitHub Pages.")


if __name__ == "__main__":
    main()
