TERMUX_PKG_HOMEPAGE=https://github.com/rizinorg/rz-ghidra
TERMUX_PKG_DESCRIPTION="Ghidra decompiler and Sleigh disassembler plugin for rizin"
TERMUX_PKG_LICENSE="LGPL-3.0"
TERMUX_PKG_MAINTAINER="ShellGPT"
# Seri versi harus cocok dengan rizin di repo (rizin 0.9.x -> rz-ghidra v0.9.x).
TERMUX_PKG_VERSION="0.9.0"
TERMUX_PKG_SRCURL=git+https://github.com/rizinorg/rz-ghidra
TERMUX_PKG_GIT_BRANCH="v${TERMUX_PKG_VERSION}"
TERMUX_PKG_DEPENDS="libc++, rizin (>= 0.9.0), rizin (<< 0.10), zlib"
TERMUX_PKG_HOSTBUILD=true
TERMUX_PKG_EXTRA_CONFIGURE_ARGS="
-DBUILD_SLASPECS=ON
-DBUILD_SLEIGH_PLUGIN=ON
-DUSE_SYSTEM_ZLIB=ON
-DUSE_SYSTEM_PUGIXML=OFF
"
_PROCESSORS="AARCH64 ARM x86 Dalvik JVM MIPS RISCV DATA"

termux_step_post_get_source() {
	# Hanya spesifikasi prosesor yang relevan, supaya paket kecil.
	local p keep
	for p in ghidra/ghidra/Ghidra/Processors/*/; do
		p=$(basename "$p")
		keep=false
		for k in $_PROCESSORS; do [ "$p" = "$k" ] && keep=true; done
		$keep || rm -rf "ghidra/ghidra/Ghidra/Processors/$p"
	done

	# sleighc hasil cross-compile tidak bisa dijalankan di mesin build; pakai sleighc versi host.
	local f=ghidra/CMakeLists.txt
	[ "$(grep -c 'COMMAND sleighc "${slaspec}" "${sla_file}"' "$f")" = 1 ] || termux_error_exit "Pola sleighc di $f berubah"
	sed -i 's|COMMAND sleighc "${slaspec}" "${sla_file}"|COMMAND "${SHELLGPT_SLEIGHC}" "${slaspec}" "${sla_file}"|' "$f"
}

termux_step_host_build() {
	termux_setup_cmake
	termux_setup_ninja
	# Salinan sumber tanpa bagian yang butuh rizin: cukup third-party dan ghidra (sleighc).
	rm -rf src && cp -r "$TERMUX_PKG_SRCDIR" src
	sed -i 's|^find_package(Rizin REQUIRED Core)$|set(Rizin_PLUGINDIR "/nonexistent")|' src/CMakeLists.txt
	sed -i '/^add_subdirectory(ghidra)$/q' src/CMakeLists.txt
	grep -q '^add_subdirectory(ghidra)$' src/CMakeLists.txt || termux_error_exit "Pola CMakeLists.txt rz-ghidra berubah"
	cmake -G Ninja -S src -B build -DCMAKE_BUILD_TYPE=Release \
		-DBUILD_SLASPECS=OFF -DBUILD_SLEIGH_PLUGIN=OFF -DSHELLGPT_SLEIGHC=unused
	ninja -C build sleighc
}

termux_step_pre_configure() {
	local s="$TERMUX_PKG_HOSTBUILD_DIR/build/ghidra/sleighc"
	[ -x "$s" ] || termux_error_exit "sleighc host tidak ditemukan"
	TERMUX_PKG_EXTRA_CONFIGURE_ARGS+=" -DSHELLGPT_SLEIGHC=$s"
}
