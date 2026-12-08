#!/usr/bin/env bash
# Menyiapkan checkout termux-packages agar membangun paket untuk ShellGPT.
#
# Pemakaian: prepare-termux-packages.sh <dir-termux-packages> <app-package> <repo-base-url> <kunci-publik.gpg>
#
# Langkah:
#  1. properties.sh: package name aplikasi dan TERMUX_REPO_* diganti, lalu diverifikasi.
#  2. repo.json: URL setiap channel diarahkan ke repo ShellGPT.
#  3. URL repo resmi Termux di resep paket diganti ke repo ShellGPT.
#  4. termux-keyring memasang kunci publik ShellGPT; termux-tools memakai URL repo ShellGPT.
#  5. Skrip pembantu di-container disalin ke <dir>/shellgpt/.
# Setiap langkah memeriksa hasilnya dan berhenti dengan pesan jelas bila gagal.
set -euo pipefail

TP=$(realpath "$1"); PKG=$2; BASE=${3%/}; KEY=$(realpath "$4")
HERE=$(dirname "$(realpath "$0")")
fail() { echo "::error::prepare: $*" >&2; exit 1; }

[[ $PKG =~ ^[a-z][a-z0-9_]*(\.[a-z][a-z0-9_]*)+$ ]] || fail "package name tidak valid: $PKG"
[[ $BASE =~ ^https:// ]] || fail "URL repo harus https: $BASE"
[ -f "$TP/build-package.sh" ] || fail "$TP bukan checkout termux-packages"
[ -s "$KEY" ] || fail "kunci publik tidak ditemukan: $KEY"
cd "$TP"

# --- 1. properties.sh -------------------------------------------------------
P=scripts/properties.sh
[ -f "$P" ] || fail "$P tidak ada"
grep -qE "^TERMUX_APP__PACKAGE_NAME=\"(com\.termux|${PKG//./\\.})\"\$" "$P" \
  || fail "baris TERMUX_APP__PACKAGE_NAME=\"com.termux\" tidak ditemukan; format properties.sh berubah"
sed -i -E \
  -e "s#^TERMUX_APP__PACKAGE_NAME=\"com\.termux\"\$#TERMUX_APP__PACKAGE_NAME=\"$PKG\"#" \
  -e "s#^(TERMUX_REPO_APP__PACKAGE_NAME)=\"com\.termux\"\$#\1=\"$PKG\"#" \
  -e "/^TERMUX_REPO_/ s#/data/data/com\.termux([/\"])#/data/data/$PKG\1#g" \
  "$P"

# Sumber kebenaran: nilai setelah properties.sh di-source oleh bash.
mapfile -t got < <(bash -c '
  set -e
  . scripts/properties.sh >/dev/null
  printf "%s\n" "${TERMUX_APP__PACKAGE_NAME-}" "${TERMUX__PREFIX-}" "${TERMUX__HOME-}" \
    "${TERMUX_REPO_APP__PACKAGE_NAME-<tidak ada>}" "${TERMUX_REPO__PREFIX-<tidak ada>}"
') || fail "gagal men-source $P"
want_prefix="/data/data/$PKG/files/usr"
echo "TERMUX_APP__PACKAGE_NAME      = ${got[0]}"
echo "TERMUX__PREFIX                = ${got[1]}"
echo "TERMUX__HOME                  = ${got[2]}"
echo "TERMUX_REPO_APP__PACKAGE_NAME = ${got[3]}"
echo "TERMUX_REPO__PREFIX           = ${got[4]}"
[ "${got[0]}" = "$PKG" ] || fail "TERMUX_APP__PACKAGE_NAME = ${got[0]}"
[ "${got[1]}" = "$want_prefix" ] || fail "TERMUX__PREFIX = ${got[1]}, seharusnya $want_prefix"
# Variabel repo harus cocok agar opsi -I (unduh dependensi dari repo ShellGPT) aktif.
[ "${got[3]}" = "$PKG" ] || fail "TERMUX_REPO_APP__PACKAGE_NAME = ${got[3]}; periksa: $(grep -n '^TERMUX_REPO_' "$P" | head -20)"
[ "${got[4]}" = "$want_prefix" ] || fail "TERMUX_REPO__PREFIX = ${got[4]}"
if grep -nE '^TERMUX_REPO_.*com\.termux' "$P"; then fail "masih ada TERMUX_REPO_* yang menyebut com.termux (lihat di atas)"; fi

# --- 2. repo.json -------------------------------------------------------------
RJ=repo.json; [ -f "$RJ" ] || RJ=scripts/repo.json
[ -f "$RJ" ] || fail "repo.json tidak ditemukan"
jq --arg base "$BASE" '
  with_entries(if .key == "pkg_format" then . else .value.url = ($base + "/" + .value.name) end)
' "$RJ" > "$RJ.tmp" && mv "$RJ.tmp" "$RJ"
echo "repo.json ($RJ):"; jq -c 'del(.pkg_format) | to_entries[] | {dir: .key, name: .value.name, dist: .value.distribution, comp: .value.component, url: .value.url}' "$RJ"
jq -e --arg base "$BASE" 'del(.pkg_format) | all(.[]; .url | startswith($base))' "$RJ" >/dev/null || fail "URL repo.json belum berubah"

# --- 3. URL repo resmi di resep paket ----------------------------------------
dirs=$(jq -r 'del(.pkg_format) | keys[]' "$RJ")
mapfile -d '' files < <(grep -rlIZE 'https://packages(-cf)?\.termux\.(dev|org)/apt/' $dirs 2>/dev/null || true)
for f in "${files[@]}"; do
  sed -i -E "s#https://packages(-cf)?\.termux\.(dev|org)/apt/#$BASE/#g" "$f"
  echo "URL repo diganti: $f"
done

# --- 4. Hook termux-keyring dan termux-tools ----------------------------------
mkdir -p shellgpt
cp "$KEY" shellgpt/shellgpt.gpg
cp "$HERE/in-container.sh" shellgpt/in-container.sh
chmod +x shellgpt/in-container.sh

add_hook() { # <direktori paket> <nama fungsi termux_step_*> <isi fungsi>
  local b="$1/build.sh"
  [ -f "$b" ] || fail "$b tidak ada"
  grep -q "SHELLGPT-HOOK $2" "$b" && return 0
  grep -qE "^$2\(\)" "$b" && fail "$b sudah punya $2; hook perlu digabung manual"
  printf '\n# SHELLGPT-HOOK %s: ditambahkan oleh prepare-termux-packages.sh\n%s() {\n%s\n}\n' "$2" "$2" "$3" >> "$b"
  bash -n "$b" || fail "sintaks $b rusak setelah hook"
  echo "Hook $2 ditambahkan: $b"
}

add_hook packages/termux-keyring termux_step_post_massage '	local d
	d=$(find "$TERMUX_PKG_MASSAGEDIR" -type d -path "*/etc/apt/trusted.gpg.d" | head -n 1)
	[ -n "$d" ] || termux_error_exit "ShellGPT: direktori etc/apt/trusted.gpg.d tidak ditemukan di massage dir"
	install -m 600 "$TERMUX_SCRIPTDIR/shellgpt/shellgpt.gpg" "$d/shellgpt.gpg"'

# configure.ac termux-tools membaca TERMUX_APP_PACKAGE (nama lama); tanpa itu path
# /data/data/com.termux/... tertanam di pkg, login, chsh, dan skrip lain.
TT=packages/termux-tools/build.sh
if ! grep -q 'SHELLGPT-ENV' "$TT"; then
  printf '\n# SHELLGPT-ENV: configure.ac termux-tools membaca TERMUX_APP_PACKAGE\nexport TERMUX_APP_PACKAGE="$TERMUX_APP__PACKAGE_NAME"\n' >> "$TT"
  bash -n "$TT" || fail "sintaks $TT rusak"
  echo "TERMUX_APP_PACKAGE diekspor untuk termux-tools"
fi

# URL repo di termux-tools berasal dari tarball sumbernya, jadi diganti setelah dipasang.
add_hook packages/termux-tools termux_step_post_massage '	local f
	grep -rlIE "https://[A-Za-z0-9.-]*termux\.(dev|org)/apt/" "$TERMUX_PKG_MASSAGEDIR" | while read -r f; do
		sed -i -E "s#https://packages(-cf)?\.termux\.(dev|org)/apt/#'"$BASE"'/#g" "$f"
	done'

# build-bootstraps.sh menaruh ZIP di root termux-packages, tetapi profil AppArmor container
# hanya mengizinkan tulis ke output/. Arahkan ZIP ke output/.
BB=scripts/build-bootstraps.sh
[ -f "$BB" ] || fail "$BB tidak ada"
old='mv -f "${BOOTSTRAP_TMPDIR}/bootstrap-${1}.zip" "$TERMUX_PACKAGES_DIRECTORY/"'
new='mv -f "${BOOTSTRAP_TMPDIR}/bootstrap-${1}.zip" "$TERMUX_PACKAGES_DIRECTORY/output/"'
if ! grep -qF "$new" "$BB"; then
  [ "$(grep -cF "$old" "$BB")" = 1 ] || fail "baris pemindahan ZIP di $BB berubah"
  sed -i 's#"$TERMUX_PACKAGES_DIRECTORY/"$#"$TERMUX_PACKAGES_DIRECTORY/output/"#' "$BB"
  grep -qF "$new" "$BB" || fail "gagal mengarahkan ZIP bootstrap ke output/"
  echo "ZIP bootstrap diarahkan ke output/: $BB"
fi

# build-bootstraps.sh tidak mengisi TERMUX_PACKAGE_MANAGER dan package_arch untuk skrip
# second stage, sehingga postinst paket tidak dijalankan saat bootstrap dipasang.
old2='add_termux_bootstrap_second_stage_files "$package_arch"'
new2='TERMUX_PACKAGE_MANAGER="${TERMUX_PACKAGE_MANAGER:-apt}" add_termux_bootstrap_second_stage_files "$TERMUX_ARCH"'
if ! grep -qF "$new2" "$BB"; then
  [ "$(grep -cF "$old2" "$BB")" = 1 ] || fail "pemanggilan add_termux_bootstrap_second_stage_files di $BB berubah"
  python3 -I - "$BB" "$old2" "$new2" <<'PY' || fail "gagal menambal second stage di $BB"
import sys
p, old, new = sys.argv[1:4]
s = open(p).read()
open(p, "w").write(s.replace(old, new, 1))
PY
  echo "Second stage diisi package manager & arsitektur: $BB"
fi

# build-bootstraps.sh mengekstrak semua .deb di output/, termasuk dependensi build
# (python, perl, docbook). Sisakan paket bootstrap + dependensi runtime sebelum ekstraksi.
old3='		extract_debs "$TERMUX_ARCH" || return $?'
new3='		python3 "$TERMUX_SCRIPTDIR/shellgpt/bootstrap-closure.py" "$TERMUX_BUILT_DEBS_DIRECTORY" "$TERMUX_ARCH" "${PACKAGES[@]}" || return $?'
if ! grep -qF "bootstrap-closure.py" "$BB"; then
  [ "$(grep -cxF "$old3" "$BB")" = 1 ] || fail "pemanggilan extract_debs di $BB berubah"
  python3 -I - "$BB" "$old3" "$new3" <<'PY' || fail "gagal menambal extract_debs di $BB"
import sys
p, old, new = sys.argv[1:4]
s = open(p).read()
open(p, "w").write(s.replace(old, new + "\n" + old, 1))
PY
  echo "Bootstrap dibatasi ke paket bootstrap + dependensi runtime: $BB"
fi
cp "$HERE/bootstrap-closure.py" shellgpt/bootstrap-closure.py

# Mirror cadangan untuk unduhan source (nano-editor.org, ftp.gnu.org, savannah).
D=scripts/build/termux_download.sh
[ -f "$D" ] || fail "$D tidak ada"
grep -q '^termux_download() {' "$D" || fail "format $D berubah"
if ! grep -q 'SHELLGPT-DOWNLOAD-FALLBACK' "$D"; then
  { printf '\n# SHELLGPT-DOWNLOAD-FALLBACK\n'; cat "$HERE/download-fallback.sh"; } >> "$D"
  bash -n "$D" || fail "sintaks $D rusak"
  echo "Mirror cadangan ditambahkan: $D"
fi

# command-not-found membangun databasenya dari Contents-<arch>.gz repo ShellGPT.
# Saat repo belum berisi (build bootstrap pertama), 404 dianggap daftar kosong.
# Setelah repo terisi, bangun ulang command-not-found (mode packages, force) agar databasenya lengkap.
add_hook packages/command-not-found termux_step_post_get_source '	local f="$TERMUX_PKG_SRCDIR/generate-db.js"
	local before="    throw new Error(\`\${url} returned \${response.status}\`);"
	[ "$(grep -cF "$before" "$f")" = 1 ] || termux_error_exit "ShellGPT: pola fetchURL di generate-db.js berubah"
	sed -i "s|^    throw new Error(\`\${url} returned \${response.status}\`);|    if (response.status === 404) { console.warn(\`\${url} returned 404; ShellGPT: dianggap kosong\`); return (await import(\"node:zlib\")).gzipSync(Buffer.alloc(0)); }\n&|" "$f"
	grep -qF "ShellGPT: dianggap kosong" "$f" || termux_error_exit "ShellGPT: tambalan generate-db.js gagal"'

# libmpg123 <-> pulseaudio membentuk lingkaran dependensi (libmpg123 butuh pulseaudio saat build,
# pulseaudio -> libsndfile -> libmpg123). Termux memecahnya dengan mengunduh libmpg123 versi lama
# dari repo, yang tidak ada di repo ShellGPT. Bangun libmpg123 tanpa output pulseaudio supaya
# lingkarannya hilang; openjdk-17, tool Java, dan qemu bergantung pada rantai ini.
M=packages/libmpg123
if [ -f "$M/build.sh" ]; then
  sed -i -E '/^TERMUX_PKG_BUILD_DEPENDS=/{s/(^|[",[:space:]])pulseaudio(,[[:space:]]*)?/\1/; s/,[[:space:]]*"/"/; s/"[[:space:]]*,[[:space:]]*/"/}' "$M/build.sh"
  if [ -f "$M/mpg123.subpackage.sh" ]; then
    sed -i -E '/^TERMUX_SUBPKG_DEPENDS=/{s/(^|[",[:space:]])pulseaudio(,[[:space:]]*)?/\1/; s/,[[:space:]]*"/"/; s/"[[:space:]]*,[[:space:]]*/"/}' "$M/mpg123.subpackage.sh"
  fi
  if ! grep -q 'SHELLGPT: tanpa pulseaudio' "$M/build.sh"; then
    printf '%s\n' '' '# SHELLGPT: tanpa pulseaudio (memutus lingkaran dependensi)' \
      'TERMUX_PKG_EXTRA_CONFIGURE_ARGS+=" --with-audio=dummy --with-default-audio=dummy"' >> "$M/build.sh"
  fi
  if grep -E '^TERMUX_(PKG_BUILD|SUBPKG)_DEPENDS=.*pulseaudio' "$M"/build.sh "$M"/*.subpackage.sh 2>/dev/null; then
    echo "Gagal melepas pulseaudio dari $M" >&2; exit 1
  fi
fi

# File libtool (.la) di prefix builder menunjuk ke .la dependensi lain. Dependensi yang diunduh dari
# repo tidak membawa .la (ada di subpaket -static, yang dipangkas dari repo ShellGPT), sehingga libtool
# gagal: "libX11.la is not a valid libtool archive". Hapus .la di prefix sebelum configure tiap paket;
# libtool tetap bisa menautkan lewat -l dan pkg-config.
if [ -f build-package.sh ] && ! grep -q 'SHELLGPT: hapus .la' build-package.sh; then
  [ "$(grep -c 'termux_run_base_and_multilib_build_step termux_step_configure$' build-package.sh)" = 1 ] || {
    echo "Pola termux_step_configure di build-package.sh berubah" >&2; exit 1; }
  sed -i 's|^\([[:space:]]*\)termux_run_base_and_multilib_build_step termux_step_configure$|\1find "$TERMUX_PREFIX/lib" -maxdepth 1 -name "*.la" -delete 2>/dev/null \|\| true # SHELLGPT: hapus .la\n&|' build-package.sh
  grep -q 'SHELLGPT: hapus .la' build-package.sh || { echo "Tambalan .la gagal" >&2; exit 1; }
fi

# Paket .deb di GitHub dibatasi 100 MB per file; openjdk-21 (101 MB) melewatinya.
# Pindahkan jmods (hanya untuk jlink) ke subpaket -jmods. java.desktop.jmod tetap di -x.
for v in 17 21; do
  d=packages/openjdk-$v
  [ -f "$d/build.sh" ] || continue
  printf '%s\n' \
    'TERMUX_SUBPKG_DESCRIPTION="JMOD files for jlink (ShellGPT: dipisah agar paket utama < 100 MB)"' \
    "TERMUX_SUBPKG_INCLUDE=\"lib/jvm/java-$v-openjdk/jmods/!(java.desktop).jmod\"" \
    > "$d/openjdk-$v-jmods.subpackage.sh"
done

# Resep tambahan ShellGPT (bootstrap/recipes/<nama>) disalin ke packages/<nama>.
R="$HERE/../recipes"
if [ -d "$R" ]; then
  for d in "$R"/*/; do
    [ -f "$d/build.sh" ] || continue
    n=$(basename "$d")
    rm -rf "packages/$n"
    cp -r "$d" "packages/$n"
    echo "Resep ShellGPT: $n"
  done
fi

echo "Persiapan termux-packages selesai untuk $PKG -> $BASE"
