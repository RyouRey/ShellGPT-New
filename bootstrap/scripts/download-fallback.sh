# ShellGPT: mirror cadangan untuk unduhan source paket.
# Ditambahkan ke akhir scripts/build/termux_download.sh oleh prepare-termux-packages.sh.
# Bila URL asli gagal, mirror dicoba dengan checksum SHA-256 yang SAMA, jadi file
# yang berbeda tetap ditolak. Unduhan tanpa checksum tidak dialihkan.
# Setelah itu, URL asli dicoba lagi dengan jeda (gangguan jaringan sementara, mis. git.kernel.org).

shellgpt_mirrors() {
	local url="$1" rest
	case "$url" in
		https://nano-editor.org/dist/*/*|https://www.nano-editor.org/dist/*/*)
			rest="${url##*/}"
			echo "https://mirrors.kernel.org/gnu/nano/$rest https://ftpmirror.gnu.org/nano/$rest https://ftp.gwdg.de/pub/gnu/ftp/gnu/nano/$rest" ;;
		https://ftp.gnu.org/gnu/*|https://ftpmirror.gnu.org/*)
			rest="${url#https://ftp.gnu.org/gnu/}"; rest="${rest#https://ftpmirror.gnu.org/}"
			echo "https://mirrors.kernel.org/gnu/$rest https://ftp.gwdg.de/pub/gnu/ftp/gnu/$rest https://ftpmirror.gnu.org/$rest" ;;
		https://download.savannah.gnu.org/releases/*|https://download.savannah.nongnu.org/releases/*)
			rest="${url#https://download.savannah.gnu.org/releases/}"; rest="${rest#https://download.savannah.nongnu.org/releases/}"
			echo "https://download-mirror.savannah.gnu.org/releases/$rest https://mirrors.kernel.org/nongnu/$rest https://mirror.fi.ossplanet.net/nongnu/$rest" ;;
	esac
}

if ! declare -F termux_download_shellgpt_orig >/dev/null; then
	eval "$(declare -f termux_download | sed '1s/^termux_download /termux_download_shellgpt_orig /')"
	termux_download() {
		termux_download_shellgpt_orig "$@" && return 0
		local rc=$? alt
		local checksum="${3:-SKIP_CHECKSUM}"
		if [[ "$checksum" =~ ^[0-9a-f]{64}$ ]]; then
			for alt in $(shellgpt_mirrors "$1"); do
				echo "ShellGPT: unduhan $1 gagal, mencoba mirror $alt"
				termux_download_shellgpt_orig "$alt" "$2" "$checksum" && return 0
			done
		fi
		local wait
		for wait in ${SHELLGPT_DOWNLOAD_RETRY_WAITS-60 180}; do
			echo "ShellGPT: unduhan $1 gagal, dicoba lagi dalam $wait detik"
			sleep "$wait"
			termux_download_shellgpt_orig "$@" && return 0
		done
		return "$rc"
	}
fi
