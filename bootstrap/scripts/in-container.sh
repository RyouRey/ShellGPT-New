#!/usr/bin/env bash
# Dijalankan di dalam container builder Termux.
# Mengimpor kunci publik ShellGPT sebagai kunci tepercaya, lalu menjalankan perintah.
set -euo pipefail
cd "$(dirname "$0")/.."
key=shellgpt/shellgpt.gpg
fpr=$(gpg --batch --with-colons --import-options show-only --import "$key" | awk -F: '/^fpr/ {print $10; exit}')
[ -n "$fpr" ] || { echo "Kunci $key tidak valid" >&2; exit 1; }
gpg --batch --quiet --import "$key"
echo "$fpr:6:" | gpg --batch --import-ownertrust
echo "Kunci ShellGPT tepercaya: $fpr"
exec "$@"
