#!/usr/bin/env bash
# Uji lokal skrip ShellGPT packages dengan data tiruan (tanpa jaringan, tanpa docker).
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
PKG=com.suirei.shellgpt; BASE=https://example.github.io/shellgpt-packages
pass() { echo "  OK  $*"; }
die() { echo "  GAGAL  $*" >&2; exit 1; }

echo "[1] Kunci GPG sementara"
export GNUPGHOME=$T/gnupg; mkdir -m700 "$GNUPGHOME"
gpg --batch -q --passphrase '' --quick-gen-key "Tes <t@e>" rsa2048 sign never 2>/dev/null
FPR=$(gpg --with-colons --list-keys | awk -F: '/^fpr/{print $10;exit}')
gpg --batch --export "$FPR" > "$T/pub.gpg"; pass "$FPR"

echo "[2] prepare-termux-packages.sh"
tp=$T/tp; mkdir -p "$tp"/{scripts,packages/{termux-keyring,termux-tools,command-not-found,apt,bash},x11-packages,root-packages}
touch "$tp/build-package.sh"
mkdir -p "$tp/scripts/build"; printf 'termux_download() {\n\treturn 1\n}\n' > "$tp/scripts/build/termux_download.sh"
printf '\tzip -r9 "${BOOTSTRAP_TMPDIR}/bootstrap-${1}.zip" ./*\n\tmv -f "${BOOTSTRAP_TMPDIR}/bootstrap-${1}.zip" "$TERMUX_PACKAGES_DIRECTORY/"\n\t\tadd_termux_bootstrap_second_stage_files "$package_arch"\n\t\textract_debs "$TERMUX_ARCH" || return $?\n' > "$tp/scripts/build-bootstraps.sh"
cat > "$tp/scripts/properties.sh" <<'P'
TERMUX_APP__PACKAGE_NAME="com.termux"
TERMUX_APP__DATA_DIR="/data/data/$TERMUX_APP__PACKAGE_NAME"
TERMUX__ROOTFS="$TERMUX_APP__DATA_DIR/files"
TERMUX__PREFIX="$TERMUX__ROOTFS/usr"
TERMUX__HOME="$TERMUX__ROOTFS/home"
TERMUX_REPO_APP__PACKAGE_NAME="com.termux"
TERMUX_REPO_APP__DATA_DIR="/data/data/com.termux"
TERMUX_REPO__ROOTFS="/data/data/com.termux/files"
TERMUX_REPO__PREFIX="/data/data/com.termux/files/usr"
TERMUX_REPO__HOME="/data/data/com.termux/files/home"
P
cat > "$tp/repo.json" <<'J'
{"pkg_format":"debian",
 "packages":{"name":"termux-main","distribution":"stable","component":"main","url":"https://packages-cf.termux.dev/apt/termux-main"},
 "root-packages":{"name":"termux-root","distribution":"root","component":"stable","url":"https://packages-cf.termux.dev/apt/termux-root"},
 "x11-packages":{"name":"termux-x11","distribution":"x11","component":"main","url":"https://packages-cf.termux.dev/apt/termux-x11"}}
J
printf 'TERMUX_PKG_VERSION=1\n' > "$tp/packages/termux-keyring/build.sh"
printf 'TERMUX_PKG_VERSION=1\n' > "$tp/packages/termux-tools/build.sh"
printf 'TERMUX_PKG_VERSION=1\ntermux_step_pre_configure() {\n\t:\n}\n' > "$tp/packages/command-not-found/build.sh"
printf 'TERMUX_PKG_VERSION=1\ntermux_step_post_make_install() {\n\techo "deb https://packages-cf.termux.dev/apt/termux-main/ stable main" > x\n}\n' > "$tp/packages/apt/build.sh"
printf '#!/bin/bash\n\t\t# komentar\n\t\ttermux_run_base_and_multilib_build_step termux_step_configure\n' > "$tp/build-package.sh"
mkdir -p "$tp/packages/libmpg123"
printf 'TERMUX_PKG_VERSION=1\nTERMUX_PKG_BUILD_DEPENDS="pulseaudio"\n' > "$tp/packages/libmpg123/build.sh"
printf 'TERMUX_SUBPKG_DEPENDS="libc++, pulseaudio"\n' > "$tp/packages/libmpg123/mpg123.subpackage.sh"
"$ROOT/scripts/prepare-termux-packages.sh" "$tp" "$PKG" "$BASE" "$T/pub.gpg" > "$T/prep.log" || { cat "$T/prep.log"; die prepare; }
! grep -q pulseaudio "$tp/packages/libmpg123/mpg123.subpackage.sh" && grep -q '^TERMUX_SUBPKG_DEPENDS="libc++"$' "$tp/packages/libmpg123/mpg123.subpackage.sh" \
  && grep -q '^TERMUX_PKG_BUILD_DEPENDS=""$' "$tp/packages/libmpg123/build.sh" && grep -q 'with-audio=dummy' "$tp/packages/libmpg123/build.sh" \
  && pass "libmpg123 tanpa pulseaudio" || die "libmpg123: $(cat "$tp/packages/libmpg123/"*)"
[ "$(grep -c 'SHELLGPT: hapus .la' "$tp/build-package.sh")" = 1 ] && grep -B1 'termux_step_configure$' "$tp/build-package.sh" | grep -q '\.la" -delete' \
  && bash -n "$tp/build-package.sh" && pass "build-package.sh: .la dihapus sebelum configure" || die "tambalan .la: $(cat "$tp/build-package.sh")"
for r in "$ROOT"/recipes/*/; do n=$(basename "$r"); cmp -s "$r/build.sh" "$tp/packages/$n/build.sh" || die "resep $n tidak disalin"; bash -n "$r/build.sh" || die "sintaks resep $n"; done
pass "resep ShellGPT disalin ($(ls -d "$ROOT"/recipes/*/ | wc -l))"
grep -q "^TERMUX_REPO__PREFIX=\"/data/data/$PKG/files/usr\"" "$tp/scripts/properties.sh" && pass "properties.sh"
[ "$(jq -r '.packages.url' "$tp/repo.json")" = "$BASE/termux-main" ] && pass "repo.json"
grep -q "$BASE/termux-main/" "$tp/packages/apt/build.sh" && ! grep -q termux.dev "$tp/packages/apt/build.sh" && pass "URL apt diganti"
grep -q SHELLGPT-HOOK "$tp/packages/termux-keyring/build.sh" && grep -q "$BASE/" "$tp/packages/termux-tools/build.sh" && pass "hook keyring & tools"
( TERMUX_APP__PACKAGE_NAME=$PKG; . "$tp/packages/termux-tools/build.sh"; [ "$TERMUX_APP_PACKAGE" = "$PKG" ] ) && pass "TERMUX_APP_PACKAGE untuk termux-tools"
cmp -s "$tp/shellgpt/shellgpt.gpg" "$T/pub.gpg" && [ -x "$tp/shellgpt/in-container.sh" ] && pass "file pembantu"
"$ROOT/scripts/prepare-termux-packages.sh" "$tp" "$PKG" "$BASE" "$T/pub.gpg" >/dev/null && \
  [ "$(grep -c SHELLGPT-HOOK "$tp/packages/termux-tools/build.sh")" = 1 ] && pass "aman dijalankan ulang"
# Hook termux-tools benar-benar mengganti URL di massage dir.
( m=$T/massage/data/data/$PKG/files/usr/etc/apt; mkdir -p "$m"
  echo "deb https://packages-cf.termux.dev/apt/termux-main stable main" > "$m/sources.list"
  termux_error_exit() { echo "$*"; exit 1; }
  TERMUX_APP__PACKAGE_NAME=$PKG TERMUX_PKG_MASSAGEDIR=$T/massage; . "$tp/packages/termux-tools/build.sh"; termux_step_post_massage
  grep -q "^deb $BASE/termux-main stable main" "$m/sources.list" ) && pass "hook termux-tools jalan"
( d=$T/massage2/data/data/$PKG/files/usr/etc/apt/trusted.gpg.d; mkdir -p "$d"
  termux_error_exit() { echo "$*"; exit 1; }
  TERMUX_PKG_MASSAGEDIR=$T/massage2 TERMUX_SCRIPTDIR=$tp; . "$tp/packages/termux-keyring/build.sh"; termux_step_post_massage
  cmp -s "$d/shellgpt.gpg" "$T/pub.gpg" ) && pass "hook termux-keyring jalan"
grep -q SHELLGPT-DOWNLOAD-FALLBACK "$tp/scripts/build/termux_download.sh" \
  && [ "$(grep -c SHELLGPT-DOWNLOAD-FALLBACK "$tp/scripts/build/termux_download.sh")" = 1 ] \
  && ( . "$tp/scripts/build/termux_download.sh"; declare -F termux_download_shellgpt_orig >/dev/null ) && pass "mirror cadangan unduhan"
grep -qF '"$TERMUX_PACKAGES_DIRECTORY/output/"' "$tp/scripts/build-bootstraps.sh" && pass "ZIP bootstrap ke output/"
grep -B1 -xF $'\t\textract_debs "$TERMUX_ARCH" || return $?' "$tp/scripts/build-bootstraps.sh" | grep -q 'bootstrap-closure.py' \
  && [ -f "$tp/shellgpt/bootstrap-closure.py" ] && pass "closure dipanggil sebelum extract_debs"
grep -qF 'TERMUX_PACKAGE_MANAGER="${TERMUX_PACKAGE_MANAGER:-apt}" add_termux_bootstrap_second_stage_files "$TERMUX_ARCH"' "$tp/scripts/build-bootstraps.sh" && pass "second stage diisi"
# Hook command-not-found: 404 dianggap kosong (pola baris asli generate-db.js v3.5.0).
( s=$T/cnf; mkdir -p "$s"
  printf '  if (!response.ok) {\n    throw new Error(`${url} returned ${response.status}`);\n  }\n' > "$s/generate-db.js"
  termux_error_exit() { echo "$*"; exit 1; }
  TERMUX_PKG_SRCDIR=$s; . "$tp/packages/command-not-found/build.sh"; termux_step_post_get_source
  grep -q 'response.status === 404' "$s/generate-db.js" && grep -q 'throw new Error' "$s/generate-db.js" ) && pass "hook command-not-found jalan"
# Format properties.sh yang tidak dikenal harus gagal.
sed -i 's/^TERMUX_APP__PACKAGE_NAME=.*/TERMUX_APP__PACKAGE_NAME="x.y"/' "$tp/scripts/properties.sh"
"$ROOT/scripts/prepare-termux-packages.sh" "$tp" "$PKG" "$BASE" "$T/pub.gpg" >/dev/null 2>&1 && die "harusnya gagal" || pass "format asing ditolak"

echo "[3] update-repo.py"
mkdeb() { # nama versi arsitektur
  local d=$T/debsrc/$1-$2; mkdir -p "$d/DEBIAN" "$d/data/data/$PKG/files/usr/bin"
  printf 'Package: %s\nVersion: %s\nArchitecture: %s\nMaintainer: t\nDescription: tes %s\n' "$1" "$2" "$3" "$1" > "$d/DEBIAN/control"
  echo "#!x" > "$d/data/data/$PKG/files/usr/bin/$1"
  dpkg-deb --root-owner-group --build "$d" "$4/${1}_${2}_$3.deb" >/dev/null
}
mkdir -p "$T/d1" "$T/d2"
mkdeb bash 5.2 aarch64 "$T/d1"; mkdeb python 3.12 aarch64 "$T/d1"; mkdeb libllvm 19 aarch64 "$T/d1"; mkdeb cajava 1:2026.12 all "$T/d1"
cp "$tp/repo.json" "$T/repo.json"
python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site" --debs "$T/d1" --repo-json "$T/repo.json" \
  --sign-key "$FPR" --public-key "$T/pub.gpg" > "$T/u1.log" 2>&1 || { cat "$T/u1.log"; die update1; }
R=$T/site/termux-main/dists/stable
[ "$(grep -c '^Package:' "$R/main/binary-aarch64/Packages")" = 4 ] && pass "4 paket di indeks"
grep -q '^Filename: .*/cajava_2026.12_all.deb$' "$R/main/binary-aarch64/Packages" && grep -q '^Version: 1:2026.12$' "$R/main/binary-aarch64/Packages" && pass "epoch tidak ikut nama file, tetap di Version"
gpgv --keyring "$T/pub.gpg" "$R/InRelease" 2>/dev/null && gpgv --keyring "$T/pub.gpg" "$R/Release.gpg" "$R/Release" 2>/dev/null && pass "tanda tangan valid"
[ -f "$T/site/termux-root/dists/root/Release" ] && [ -f "$T/site/termux-x11/dists/x11/InRelease" ] && pass "channel kosong punya indeks"
# Hash di Release cocok dengan file.
( cd "$R"; awk '/^SHA256:/{f=1;next} /^[A-Z]/{f=0} f{print $1"  "$3}' Release | sha256sum -c --quiet ) && pass "hash Release cocok"
xz -dc "$R/main/binary-aarch64/Packages.xz" | cmp -s - "$R/main/binary-aarch64/Packages" && pass "Packages.xz"
zcat "$R/Contents-aarch64.gz" | grep -qx "data/data/$PKG/files/usr/bin/python python" && grep -q 'Contents-aarch64.gz' "$R/Release" && pass "Contents-aarch64.gz"
# Filename menunjuk file yang ada.
while read -r f; do [ -f "$T/site/termux-main/$f" ] || die "hilang $f"; done < <(awk '/^Filename:/{print $2}' "$R/main/binary-aarch64/Packages")
pass "Filename valid ($(awk '/^Filename:/{print $2}' "$R/main/binary-aarch64/Packages" | tr '\n' ' '))"
mkdeb python 3.13 aarch64 "$T/d2"
python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site" --debs "$T/d2" --repo-json "$T/repo.json" --sign-key "$FPR" >/dev/null 2>&1
grep -q 'Version: 3.13' "$R/main/binary-aarch64/Packages" && ! grep -q 'Version: 3.12' "$R/main/binary-aarch64/Packages" \
  && [ "$(find "$T/site" -name 'python_*.deb' | wc -l)" = 1 ] && pass "versi lama diganti"

printf 'python\nfoo\n' > "$T/att.txt"; printf 'foo\texit 1\t2026-01-01\n' > "$T/fail.txt"
python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site" --repo-json "$T/repo.json" --attempted "$T/att.txt" --failed "$T/fail.txt" >/dev/null 2>&1
[ "$(cut -f1 "$T/site/shellgpt-failed.txt")" = foo ] && pass "catatan gagal"
printf 'foo\n' > "$T/att.txt"; : > "$T/fail.txt"
python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site" --repo-json "$T/repo.json" --attempted "$T/att.txt" --failed "$T/fail.txt" >/dev/null 2>&1
[ ! -s "$T/site/shellgpt-failed.txt" ] && pass "catatan gagal dihapus setelah berhasil"

mkdir -p "$T/d3"; mkdeb rust 1.0 aarch64 "$T/d3"; mkdeb jq 1.7 aarch64 "$T/d3"
python3 -I - "$T/d3" <<'P'
import sys, pathlib; p = next(pathlib.Path(sys.argv[1]).glob("rust_*.deb")); f = p.open("ab"); f.truncate(96 * 2**20)
P
python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site" --debs "$T/d3" --repo-json "$T/repo.json" >/dev/null 2>&1 || die "deb besar menggagalkan publish"
grep -q '^Package: jq' "$R/main/binary-aarch64/Packages" && ! grep -q '^Package: rust' "$R/main/binary-aarch64/Packages" \
  && grep -q '^rust	terlalu besar' "$T/site/shellgpt-failed.txt" && pass "deb >95 MB dilewati & dicatat"
: > "$T/site/shellgpt-failed.txt"
# Pangkas: hanya daftar --keep dan dependensinya (Depends, Pre-Depends, Provides) yang tersisa.
mkdepdeb() { # nama field-tambahan
  local d=$T/debsrc/dep-$1; mkdir -p "$d/DEBIAN"
  printf 'Package: %s\nVersion: 1\nArchitecture: aarch64\nMaintainer: t\nDescription: tes\n%b' "$1" "$2" > "$d/DEBIAN/control"
  dpkg-deb --root-owner-group --build "$d" "$T/d5/${1}_1_aarch64.deb" >/dev/null
}
mkdir -p "$T/d5"
mkdepdeb pa 'Depends: pb (>= 1), libx | liby\n'; mkdepdeb pb ''; mkdepdeb liby ''
mkdepdeb pc 'Provides: virt\n'; mkdepdeb pd 'Pre-Depends: virt\n'; mkdepdeb pe ''
{ echo "# komentar"; echo pa; echo pd; for i in $(seq 1 18); do echo "tidakada$i"; done; } > "$T/keep.txt"
python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site5" --debs "$T/d5" --repo-json "$T/repo.json" \
  --keep "$T/keep.txt" > "$T/u5.log" 2>&1 || { cat "$T/u5.log"; die prune; }
P5=$(awk '/^Package:/{print $2}' "$T/site5/termux-main/dists/stable/main/binary-aarch64/Packages" | sort | tr '\n' ' ')
[ "$P5" = "liby pa pb pc pd " ] && [ -z "$(find "$T/site5" -name 'pe_*')" ] && pass "pangkas ke daftar + dependensi ($P5)" || die "pangkas: $P5"
printf 'pa\n' > "$T/keep-kecil.txt"
! python3 -I "$ROOT/scripts/update-repo.py" --site "$T/site5" --repo-json "$T/repo.json" --keep "$T/keep-kecil.txt" >/dev/null 2>&1 \
  && [ -n "$(find "$T/site5" -name 'pa_*')" ] && pass "daftar --keep terlalu kecil ditolak"

echo "[3b] select-packages.py"
sp=$T/sp; mkdir -p "$sp"/packages/{python,git,bash,zlib}; touch "$sp"/packages/{python,git,bash,zlib}/build.sh
printf 'python\n# x\n@all\n' > "$T/list.txt"
python3 -I "$ROOT/scripts/select-packages.py" --input @list --list "$T/list.txt" --termux-packages "$sp" \
  --repo-json "$T/repo.json" --site-url "file://$T/site" --output "$T/todo.txt" >/dev/null 2>&1 || die select
# Indeks repo tiruan berisi bash; url channel menunjuk ke $T/site lewat file://
jq --arg u "file://$T/site/termux-main" '.packages.url=$u' "$T/repo.json" > "$T/repo2.json"
printf 'zlib\texit 2\t2026-01-01\n' > "$T/site/shellgpt-failed.txt"
python3 -I "$ROOT/scripts/select-packages.py" --input @list --list "$T/list.txt" --termux-packages "$sp" \
  --repo-json "$T/repo2.json" --site-url "file://$T/site" --output "$T/todo.txt" >/dev/null 2>&1 || die select2
[ "$(tr '\n' ' ' < "$T/todo.txt")" = "git " ] && pass "@all, prioritas, lewati terbit & gagal ($(tr '\n' ' ' < "$T/todo.txt"))"
# Subpaket: curl (dari libcurl) dan python-pip (dari python) dibangun lewat resep induknya.
mkdir -p "$sp/packages/libcurl"; touch "$sp/packages/libcurl/build.sh" "$sp/packages/libcurl/curl.subpackage.sh" \
  "$sp/packages/python/python-pip.subpackage.sh"
printf 'curl\npython-pip\nlibcurl\n' > "$T/list2.txt"
python3 -I "$ROOT/scripts/select-packages.py" --input @list --list "$T/list2.txt" --termux-packages "$sp" \
  --repo-json "$T/repo2.json" --site-url "file://$T/site" --output "$T/todo.txt" --keep-output "$T/keep-out.txt" >/dev/null 2>&1 || die select3
[ "$(tr '\n' ' ' < "$T/keep-out.txt")" = "curl libcurl python-pip " ] && pass "keep-output ($(tr '\n' ' ' < "$T/keep-out.txt"))" || die "keep-output: $(tr '\n' ' ' < "$T/keep-out.txt")"
[ "$(tr '\n' ' ' < "$T/todo.txt")" = "libcurl python " ] && pass "subpaket -> resep induk ($(tr '\n' ' ' < "$T/todo.txt"))" \
  || die "subpaket: $(tr '\n' ' ' < "$T/todo.txt")"

echo "[4] postprocess-bootstrap.py"
b=$T/boot; mkdir -p "$b"/{bin,lib,etc/apt/sources.list.d,etc/apt/trusted.gpg.d}
for n in bash apt dpkg pkg; do printf 'ELF /data/data/%s/files/usr/lib\n' "$PKG" > "$b/bin/$n"; done
echo "deb https://packages-cf.termux.dev/apt/termux-main/ stable main" > "$b/etc/apt/sources.list"
echo "deb https://packages-cf.termux.dev/apt/termux-x11 x11 main" > "$b/etc/apt/sources.list.d/x11.list"
cp "$T/pub.gpg" "$b/etc/apt/trusted.gpg.d/shellgpt.gpg"
printf 'bash←./bin/sh\n' > "$b/SYMLINKS.txt"
mkdir -p "$b/etc/termux/termux-bootstrap/second-stage"
printf 'export TERMUX_PACKAGE_MANAGER="apt"\nexport TERMUX_PACKAGE_ARCH="aarch64"\n' > "$b/etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
printf 'x /data/data/com.termux/files/usr\n' > "$b/lib/libold.so"
printf '# komentar /data/data/com.termux/files/usr/lib\n' > "$b/bin/termux-exec-ld-preload-lib"
( cd "$b" && zip -qr "$T/in.zip" . )
line="deb $BASE/termux-main stable main"
python3 -I "$ROOT/scripts/postprocess-bootstrap.py" --input "$T/in.zip" --output "$T/out/bootstrap-aarch64.zip" \
  --package "$PKG" --sources-line "$line" --key "$T/pub.gpg" > "$T/pp.log" 2>&1 || { cat "$T/pp.log"; die postprocess; }
unzip -p "$T/out/bootstrap-aarch64.zip" etc/apt/sources.list | grep -qx "$line" && pass "sources.list"
# Beda garis miring saja: sources.list tidak diubah (file konfigurasi dpkg).
echo "deb $BASE/termux-main/ stable main" > "$b/etc/apt/sources.list"; rm "$T/in.zip"; ( cd "$b" && zip -qr "$T/in.zip" . )
python3 -I "$ROOT/scripts/postprocess-bootstrap.py" --input "$T/in.zip" --output "$T/out2/bootstrap-aarch64.zip" --package "$PKG" \
  --sources-line "$line" --key "$T/pub.gpg" >/dev/null 2>&1
unzip -p "$T/out2/bootstrap-aarch64.zip" etc/apt/sources.list | grep -qx "deb $BASE/termux-main/ stable main" && pass "sources.list beda '/' dibiarkan"
unzip -p "$T/out/bootstrap-aarch64.zip" etc/apt/sources.list.d/x11.list | grep -q '^# deb' && pass "sources.list.d dikomentari"
unzip -p "$T/out/bootstrap-aarch64.zip" etc/profile.d/shellgpt.sh | grep -q TERMUX_PKG_NO_MIRROR_SELECT=1 && pass "profile.d"
( cd "$T/out" && sha256sum -c --quiet bootstrap-aarch64.zip.sha256 ) && pass "sha256"
grep -q 'libold.so' "$T/out/bootstrap-aarch64.zip.json" && pass "sisa com.termux dilaporkan"
printf 'source /data/data/com.termux/files/usr/bin/x\n' > "$b/bin/login"; rm "$T/in.zip"; ( cd "$b" && zip -qr "$T/in.zip" . )
python3 -I "$ROOT/scripts/postprocess-bootstrap.py" --input "$T/in.zip" --output "$T/bad0.zip" --package "$PKG" \
  --sources-line "$line" --key "$T/pub.gpg" >/dev/null 2>&1 && die "harusnya gagal" || pass "skrip bin/ dengan com.termux ditolak"
rm "$b/bin/login"
printf 'export TERMUX_PACKAGE_MANAGER=""\n' > "$b/etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"; rm "$T/in.zip"; ( cd "$b" && zip -qr "$T/in.zip" . )
python3 -I "$ROOT/scripts/postprocess-bootstrap.py" --input "$T/in.zip" --output "$T/bad1.zip" --package "$PKG" \
  --sources-line "$line" --key "$T/pub.gpg" >/dev/null 2>&1 && die "harusnya gagal" || pass "second stage kosong ditolak"
printf 'export TERMUX_PACKAGE_MANAGER="apt"\nexport TERMUX_PACKAGE_ARCH="aarch64"\n' > "$b/etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
printf 'ELF /data/data/com.termux/files/usr\n' > "$b/bin/bash"; rm "$T/in.zip"; ( cd "$b" && zip -qr "$T/in.zip" . )
python3 -I "$ROOT/scripts/postprocess-bootstrap.py" --input "$T/in.zip" --output "$T/bad.zip" --package "$PKG" \
  --sources-line "$line" --key "$T/pub.gpg" >/dev/null 2>&1 && die "harusnya gagal" || pass "prefix com.termux ditolak"

echo "Semua uji lulus."
