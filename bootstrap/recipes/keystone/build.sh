TERMUX_PKG_HOMEPAGE=https://www.keystone-engine.org/
TERMUX_PKG_DESCRIPTION="Lightweight multi-platform, multi-architecture assembler framework"
TERMUX_PKG_LICENSE="GPL-2.0"
TERMUX_PKG_MAINTAINER="ShellGPT"
_COMMIT=0d9567f08c0c23e8f604b2cad3d49450c93cfb40
_COMMIT_DATE=2026.07.18
TERMUX_PKG_VERSION="0.9.2.${_COMMIT_DATE//./}"
TERMUX_PKG_SRCURL=git+https://github.com/keystone-engine/keystone
TERMUX_PKG_GIT_BRANCH=master
TERMUX_PKG_DEPENDS="libc++"
TERMUX_PKG_EXTRA_CONFIGURE_ARGS="
-DBUILD_SHARED_LIBS=ON
-DLLVM_TARGETS_TO_BUILD=all
-DKEYSTONE_BUILD_STATIC_RUNTIME=OFF
"

termux_step_post_get_source() {
	git fetch --depth=1 origin "$_COMMIT"
	git checkout -q "$_COMMIT"
}

termux_step_post_make_install() {
	# Binding Python murni (ctypes). Tautan ke libkeystone.so di dalam paket membuat binding
	# memuat library tanpa bergantung pada jalur pencarian linker.
	local site="$TERMUX_PREFIX/lib/python${TERMUX_PYTHON_VERSION}/site-packages/keystone"
	mkdir -p "$site"
	install -m600 "$TERMUX_PKG_SRCDIR"/bindings/python/keystone/*.py "$site"/
	ln -sf "$TERMUX_PREFIX/lib/libkeystone.so.0" "$site/libkeystone.so"
}
