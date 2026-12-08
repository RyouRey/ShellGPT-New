TERMUX_PKG_HOMEPAGE=https://github.com/radareorg/r2ghidra
TERMUX_PKG_DESCRIPTION="Ghidra decompiler and Sleigh disassembler plugin for radare2"
TERMUX_PKG_LICENSE="LGPL-3.0"
TERMUX_PKG_MAINTAINER="ShellGPT"
# Versi harus sama dengan radare2 di repo (plugin dipasang ke lib/radare2/<versi>).
TERMUX_PKG_VERSION="6.2.6"
TERMUX_PKG_SRCURL=git+https://github.com/radareorg/r2ghidra
TERMUX_PKG_GIT_BRANCH="${TERMUX_PKG_VERSION}"
TERMUX_PKG_DEPENDS="libc++, radare2 (>= ${TERMUX_PKG_VERSION}), zlib"
TERMUX_PKG_HOSTBUILD=true
TERMUX_PKG_EXTRA_CONFIGURE_ARGS="--wrap-mode=nodownload"
_GHIDRA_NATIVE_TAG=0.7.2
_PROCESSORS="AARCH64 ARM x86 Dalvik JVM MIPS RISCV"

termux_step_post_get_source() {
	local tag
	tag=$(sed -n 's/^revision = //p' subprojects/ghidra-native.wrap)
	[ "$tag" = "$_GHIDRA_NATIVE_TAG" ] || termux_error_exit "ghidra-native.wrap meminta $tag, resep memakai $_GHIDRA_NATIVE_TAG"
	rm -rf subprojects/ghidra-native
	git clone --depth 1 --branch "$_GHIDRA_NATIVE_TAG" https://github.com/radareorg/ghidra-native subprojects/ghidra-native

	printf '%s\n' $_PROCESSORS > ghidra-processors.txt.default

	# Ada configure (acr) yang membutuhkan program r2 di mesin build; build-package.sh memilih configure
	# sebelum meson. Hapus supaya resep memakai meson.build.
	rm -f configure configure.acr

	# sleighc hasil cross-compile tidak bisa dijalankan di mesin build; pakai sleighc versi host.
	local f=subprojects/ghidra-native/scripts/compile_sleigh.py
	sed -i 's|^import pathlib$|import os\nimport pathlib|' "$f"
	sed -i 's|^\(    sleighc, proc_dir, stamp_path = sys.argv\[1:4\]\)$|\1\n    sleighc = os.environ.get("SHELLGPT_SLEIGHC", sleighc)|' "$f"
	grep -q 'SHELLGPT_SLEIGHC' "$f" || termux_error_exit "Tambalan compile_sleigh.py gagal"

	# Lokasi plugin radare2 di Termux: lib/radare2/<versi>. meson.build menanyakannya ke program radare2,
	# yang tidak ada di mesin build (run_command gagal walau check:false), jadi blok itu diganti nilai tetap.
	python3 - "${TERMUX_PKG_VERSION}" <<'PY'
import re, sys
s = open("meson.build").read()
block = re.compile(r"res = run_command\(\['radare2'.*?\nendif\n", re.S)
new, n = block.subn("r2_plugdir = get_option('prefix') + '/lib/radare2/%s'\n" % sys.argv[1], s, count=1)
if n != 1:
    sys.exit("blok run_command radare2 tidak ditemukan")
open("meson.build", "w").write(new)
PY
	grep -q "lib/radare2/${TERMUX_PKG_VERSION}'" meson.build || termux_error_exit "Tambalan r2_plugdir gagal"
	! grep -q "run_command(\['radare2'" meson.build || termux_error_exit "run_command radare2 masih ada"
}

termux_step_host_build() {
	# termux_setup_meson menulis cross-file dari variabel toolchain yang belum ada di host build
	# (cara yang sama dengan resep glib upstream).
	AR=;CC=;CFLAGS=;CPPFLAGS=;CXX=;CXXFLAGS=;LD=;LDFLAGS=;PKG_CONFIG=;STRIP=
	termux_setup_meson
	unset AR CC CFLAGS CPPFLAGS CXX CXXFLAGS LD LDFLAGS PKG_CONFIG STRIP
	termux_setup_ninja
	# Build native (tanpa cross-file): hanya sleighc yang dibutuhkan.
	$TERMUX_MESON setup gn "$TERMUX_PKG_SRCDIR/subprojects/ghidra-native" -Dtests=false
	ninja -C gn sleighc
}

termux_step_pre_configure() {
	export SHELLGPT_SLEIGHC="$TERMUX_PKG_HOSTBUILD_DIR/gn/sleighc"
	[ -x "$SHELLGPT_SLEIGHC" ] || termux_error_exit "sleighc host tidak ditemukan"
}
