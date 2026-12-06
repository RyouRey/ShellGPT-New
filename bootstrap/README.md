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

| Urutan | mode | Input | Isi |
|---|---|---|---|
| 1 | `bootstrap` | `bootstrap_add` kosong | Paket dasar Termux saja (bootstrap ramping) |
| 2 | `packages` | `@list` | Paket di `packages.txt` (python, git, curl, …) yang belum ada di repo; dipasang di aplikasi dengan `pkg install` |
| 3 | `packages` | `libllvm` | clang/LLVM. Sangat lama, jalankan sendirian |

- Setiap run maksimal **±6 jam** (batas GitHub). Bila sebuah run kehabisan
  waktu, pecah paketnya ke beberapa run. Dependensi yang sudah terbit
  otomatis diunduh dari repo ini, tidak dibangun ulang.
- Tambah paket lain dengan menambah baris di `packages.txt` atau mengetik
  namanya langsung di input `packages`. "Semua paket Termux" dicapai
  **bertahap** dengan cara ini; ada lebih dari seribu paket, jadi tidak
  mungkin dalam satu run.
- `force` membangun ulang paket yang sudah ada, misalnya setelah versi
  termux-packages naik.

## Hasil

- **Repo apt**: `https://<owner>.github.io/<repo>/termux-main` (`stable main`).
- **Bootstrap**: di halaman **Releases** (`bootstrap-YYYYMMDD-HHMM`) dan
  artifact `shellgpt-bootstrap-aarch64`:
  - `bootstrap-aarch64.zip`: taruh di `app/src/main/assets/` ShellGPT
  - `bootstrap-aarch64.zip.sha256`: diverifikasi aplikasi sebelum instalasi
  - `bootstrap-aarch64.zip.json`: ringkasan dan peringatan
  - `termux-packages-commit.txt`: commit termux-packages yang dipakai

`postprocess-bootstrap.py` menolak bootstrap yang `bin/bash`, `bin/apt`, atau
`bin/dpkg`-nya masih berisi `/data/data/com.termux/`.

## Batasan

- **GitHub Pages**: situs maksimal ±1 GB, file maksimal 100 MB. Cukup untuk
  bootstrap dan puluhan sampai ratusan paket. Untuk repo yang jauh lebih
  besar, pindahkan isi `gh-pages` ke hosting lain (misalnya Cloudflare R2,
  seperti Code On The Go) dan isi `SHELLGPT_REPO_URL` **sebelum** build
  pertama.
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
