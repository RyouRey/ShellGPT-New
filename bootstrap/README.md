# ShellGPT Bootstrap

Build system untuk **bootstrap Termux** dan **repo apt** milik ShellGPT
(`com.suirei.shellgpt`), dijalankan di GitHub Actions.

Paket dari repo resmi Termux dikompilasi untuk `/data/data/com.termux/...`,
jadi tidak bisa dipakai di ShellGPT. Repo ini membangun ulang paket dari
sumber [termux-packages](https://github.com/termux/termux-packages) dengan
prefix ShellGPT, menandatanganinya dengan kunci sendiri, lalu menerbitkannya
di GitHub Pages. Dengan begitu `pkg install` di dalam ShellGPT memasang paket
yang memang cocok.

> **Status:** skrip sudah diuji lokal dengan data tiruan (`tests/run-tests.sh`),
> tetapi **belum pernah dijalankan di GitHub Actions** dengan termux-packages
> sungguhan. Jalankan pertama kali, lalu kirim log-nya bila gagal.

## Cara kerja

```text
termux-packages (master)
   │  prepare-termux-packages.sh
   │    - package name & TERMUX_REPO_* -> com.suirei.shellgpt
   │    - repo.json & URL repo -> GitHub Pages repo ini
   │    - termux-keyring memasang kunci ShellGPT
   │    - termux-tools memakai URL repo ShellGPT
   ▼
build di container Termux (Docker)
   │  mode bootstrap : build-bootstraps.sh --add <paket tambahan>
   │  mode packages  : build-package.sh -I <paket>  (dependensi diunduh dari repo ini)
   ▼
.deb ─► update-repo.py ─► cabang gh-pages (repo apt bertanda tangan GPG)
bootstrap ─► postprocess-bootstrap.py ─► GitHub Release + artifact (+ .sha256)
```

## Persiapan (sekali)

1. Folder ini berada di repo aplikasi ShellGPT; workflow-nya
   `.github/workflows/bootstrap.yml`. Repo harus publik agar GitHub Pages gratis.
2. **Buat kunci GPG.** Bisa di aplikasi Termux resmi, dari root repo:
   ```sh
   pkg install gnupg git
   bash bootstrap/scripts/create-gpg-key.sh
   ```
   - Commit `bootstrap/keys/shellgpt.gpg` (kunci publik).
   - Salin isi `shellgpt-private.asc` ke secret **`SHELLGPT_GPG_PRIVATE_KEY`**
     (Settings → Secrets and variables → Actions), lalu hapus filenya.
   - Jangan pernah mengganti kunci setelah aplikasi dirilis. Bootstrap dan
     aplikasi menyimpan kunci publik ini.
3. Jalankan workflow sekali (lihat di bawah). Setelah cabang `gh-pages`
   muncul, aktifkan **Settings → Pages → Deploy from a branch → `gh-pages` /
   root**.

URL repo otomatis `https://<owner>.github.io/<nama-repo>` (untuk repo ini: `https://ryourey.github.io/ShellGPT-New`). Untuk domain lain,
isi variabel repo `SHELLGPT_REPO_URL`. URL ini tertanam di paket dan bootstrap,
jadi **jangan diubah** setelah build pertama.

## Menjalankan

Buka **Actions → ShellGPT bootstrap → Run workflow**.

| mode | Input | Isi |
|---|---|---|
| `bootstrap` | `bootstrap_add` kosong | Bootstrap ramping: paket dasar Termux saja |
| `packages` | `@list` | Semua paket di `packages.txt`: prioritas dulu (python, git, …, libllvm), lalu `@all` |
| `packages` | nama paket | Paket tertentu, misalnya `ffmpeg nodejs` |

### Membangun semua paket Termux

`packages.txt` diakhiri baris `@all`, yaitu semua paket di `termux-packages/packages`
(sekitar 2.200 paket, dibaca langsung dari checkout sehingga selalu terbaru).
Satu run GitHub dibatasi ±6 jam, jadi mode `packages` bekerja bertahap:

- Paket dibangun **satu per satu**, paling lama ±5 jam per run.
- Paket yang **gagal** dicatat di `shellgpt-failed.txt` (di situs repo) lalu
  dilewati; build lanjut ke paket berikutnya. `force` mencoba ulang semuanya.
- Paket yang **terpotong batas waktu** diulang di awal run berikutnya. Bila
  dengan waktu penuh pun tidak selesai, paket dicatat gagal (timeout).
- `.deb` di atas 95 MB (batas file GitHub) dilewati dan dicatat gagal.
- Dengan `auto_continue` (bawaan aktif), run berikutnya **dipicu otomatis**
  dengan commit termux-packages yang sama, sampai daftar habis.
- Dependensi yang sudah terbit diunduh dari repo ini, tidak dibangun ulang.

Menghentikan rantai: batalkan run yang sedang berjalan atau yang mengantre di
tab Actions.

## Hasil

- **Repo apt**: `https://<owner>.github.io/<repo>/termux-main` (`stable main`).
- **Bootstrap**: di halaman **Releases** (`bootstrap-YYYYMMDD-HHMM`) dan
  artifact `shellgpt-bootstrap-aarch64`:
  - `bootstrap-aarch64.zip`: taruh di `app/src/main/assets/` ShellGPT
  - `bootstrap-aarch64.zip.sha256`: diverifikasi aplikasi sebelum instalasi
  - `bootstrap-aarch64.zip.json`: ringkasan dan peringatan
  - `termux-packages-commit.txt`: commit termux-packages yang dipakai

`command-not-found` (saran "perintah X ada di paket Y") membangun databasenya
dari `Contents-aarch64.gz` repo ini. Pada build pertama repo masih kosong, jadi
databasenya kosong. Setelah paket-paket terbit, jalankan mode `packages` dengan
input `command-not-found` dan `force` aktif; aplikasi mendapatkannya lewat
`pkg upgrade`.

`postprocess-bootstrap.py` menolak bootstrap yang `bin/bash`, `bin/apt`, atau
`bin/dpkg`-nya masih berisi `/data/data/com.termux/`.

## Batasan

- **GitHub Pages**: situs maksimal ±1 GB, file maksimal 100 MB. Ini cukup
  untuk bootstrap dan ratusan paket, tetapi **tidak cukup untuk semua paket
  Termux** (diperkirakan belasan GB). Publikasi berhenti dengan pesan jelas
  sebelum melewati 950 MB. Untuk repo penuh, pindahkan isi `gh-pages` ke
  hosting yang lebih besar (misalnya Cloudflare R2, seperti Code On The Go) dan
  isi `SHELLGPT_REPO_URL`. Karena URL repo tertanam di paket dan bootstrap,
  idealnya ini diputuskan sebelum banyak paket dibangun.
- Paket arsitektur `aarch64` saja.
- termux-packages `master` bisa berubah sewaktu-waktu. Bila build gagal,
  catat commit di log dan coba `termux_packages_ref` ke commit yang lebih
  lama, atau kirim log-nya untuk dibuatkan patch.
- Aplikasi ShellGPT perlu menyetel `TERMUX_PKG_NO_MIRROR_SELECT=1` di
  environment-nya (bootstrap juga menambahkannya lewat
  `etc/profile.d/shellgpt.sh`) supaya `pkg` tidak memilih mirror Termux.

## Uji lokal

```sh
bootstrap/tests/run-tests.sh
```

Butuh `bash`, `python3`, `gpg`, `dpkg-deb`, `jq`, `zip`, dan `unzip`. Tidak
butuh Docker maupun jaringan.

## Lisensi

Skrip di repo ini ditulis khusus untuk ShellGPT. Setiap paket yang dibangun
mengikuti lisensinya sendiri (lihat termux-packages). Repo Code On The Go
`appdevforall/terminal-packages` hanya menjadi referensi konsep; kodenya
berlisensi GPL-3.0 dan **tidak disalin** ke sini.
