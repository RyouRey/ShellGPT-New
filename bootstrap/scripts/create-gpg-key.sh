#!/usr/bin/env bash
# Membuat kunci GPG penanda tangan repo ShellGPT.
#   keys/shellgpt.gpg      kunci publik, di-commit ke repo
#   shellgpt-private.asc   kunci privat, masukkan ke secret SHELLGPT_GPG_PRIVATE_KEY lalu HAPUS
# Bisa dijalankan di Termux (pkg install gnupg) atau Linux.
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -s keys/shellgpt.gpg ]; then
  echo "keys/shellgpt.gpg sudah ada. Hapus dulu bila memang ingin mengganti kunci." >&2
  echo "Mengganti kunci berarti bootstrap dan aplikasi harus dibangun ulang." >&2
  exit 1
fi
export GNUPGHOME; GNUPGHOME=$(mktemp -d); trap 'rm -rf "$GNUPGHOME"' EXIT
gpg --batch --passphrase '' --quick-gen-key "ShellGPT Packages <shellgpt-packages@users.noreply.github.com>" rsa4096 sign never
fpr=$(gpg --batch --with-colons --list-keys | awk -F: '/^fpr/ {print $10; exit}')
mkdir -p keys
gpg --batch --export "$fpr" > keys/shellgpt.gpg
( umask 077; gpg --batch --armor --export-secret-keys "$fpr" > shellgpt-private.asc )
cat <<MSG

Kunci dibuat: $fpr
1. Commit keys/shellgpt.gpg.
2. Salin seluruh isi shellgpt-private.asc ke secret repo GitHub bernama SHELLGPT_GPG_PRIVATE_KEY
   (Settings > Secrets and variables > Actions > New repository secret).
3. Hapus shellgpt-private.asc dari perangkat ini setelah disimpan di tempat aman.
MSG
