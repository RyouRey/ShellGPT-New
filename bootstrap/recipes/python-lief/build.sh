TERMUX_PKG_HOMEPAGE=https://lief.re/
TERMUX_PKG_DESCRIPTION="Library to instrument executable formats (ELF, PE, Mach-O, DEX, OAT) - Python module"
TERMUX_PKG_LICENSE="Apache-2.0"
TERMUX_PKG_MAINTAINER="ShellGPT"
TERMUX_PKG_VERSION="1.0.0"
TERMUX_PKG_SRCURL=git+https://github.com/lief-project/LIEF
TERMUX_PKG_GIT_BRANCH="${TERMUX_PKG_VERSION}"
TERMUX_PKG_DEPENDS="libc++, python"
TERMUX_PKG_SETUP_PYTHON=true
TERMUX_PKG_EXTRA_CONFIGURE_ARGS="
-DLIEF_PYTHON_API=ON
-DLIEF_EXAMPLES=OFF
-DLIEF_TESTS=OFF
-DLIEF_USE_CCACHE=OFF
-DLIEF_C_API=OFF
-DLIEF_LOGGING_DEBUG=OFF
"

termux_step_pre_configure() {
	termux_setup_python_pip
	# CMake mencari Python target: interpreter crossenv (versi sama dengan python Termux),
	# header dan library dari prefix Termux.
	local py="python${TERMUX_PYTHON_VERSION}"
	TERMUX_PKG_EXTRA_CONFIGURE_ARGS+="
	-DPython_EXECUTABLE=$(command -v python)
	-DPython_INCLUDE_DIR=$TERMUX_PREFIX/include/$py
	-DPython_LIBRARY=$TERMUX_PREFIX/lib/lib$py.so
	"
}

termux_step_make_install() {
	local site="$TERMUX_PREFIX/lib/python${TERMUX_PYTHON_VERSION}/site-packages/lief"
	local ext
	ext=$(find "$TERMUX_PKG_BUILDDIR" -name '_lief*.so' -type f | head -n1)
	[ -n "$ext" ] || termux_error_exit "Modul _lief tidak ditemukan"
	rm -rf "$site"
	mkdir -p "$site"
	cp -r "$TERMUX_PKG_SRCDIR"/api/python/lief/. "$site"/
	install -m700 "$ext" "$site/_lief.so"
}
