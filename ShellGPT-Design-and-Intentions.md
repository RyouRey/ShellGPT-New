# Rancangan dan Niat Pengembangan ShellGPT

**Status dokumen:** Catatan rancangan lintas-obrolan berdasarkan
pembahasan pengguna  
**Tanggal pembaruan:** 5 Desember 2026

> Dokumen ini mencatat visi, niat, dan arah rancangan ShellGPT. Bagian
> implementasi Termux yang dibahas di sini masih merupakan acuan
> rancangan; fitur Termux internal belum dinyatakan selesai atau
> tersedia di aplikasi ShellGPT.

## 1. Visi utama

ShellGPT dirancang sebagai aplikasi AI yang dapat mengerjakan tugas
komputasi secara lokal di perangkat Android melalui lingkungan Termux
internal.

Konsepnya mirip dengan aplikasi ChatGPT ketika ChatGPT menjalankan kode
Python di lingkungan komputasi server. Perbedaan utamanya adalah lokasi
eksekusi:

- **ChatGPT di server:** AI mengarahkan eksekusi kode pada lingkungan
  komputasi yang tersedia di server.
- **ShellGPT di perangkat:** AI mengarahkan eksekusi perintah, kode, dan
  utilitas melalui Termux internal yang berjalan secara lokal di
  perangkat Android pengguna.

Tujuan ShellGPT bukan sekadar menyediakan terminal dengan fitur AI.
Tujuannya adalah menyediakan **aplikasi AI yang memiliki lingkungan
komputasi lokal seluas kemampuan Termux**, sehingga pengguna dapat
menyampaikan kebutuhan melalui percakapan dan AI yang mengerjakan proses
teknisnya.

## 2. Pengalaman pengguna yang diinginkan

1.  Pengguna berinteraksi dengan ShellGPT melalui antarmuka chat.
2.  Pengguna tidak diwajibkan membuka atau mengoperasikan terminal
    secara manual.
3.  Pengguna menyampaikan tujuan atau instruksi dalam bahasa percakapan.
4.  ChatGPT menjadi pengendali utama yang memahami instruksi,
    merencanakan pekerjaan, memilih tindakan, menjalankan pekerjaan
    melalui tools, membaca hasil, dan menentukan langkah berikutnya.
5.  Terminal Termux internal merupakan lingkungan eksekusi lokal di
    belakang antarmuka chat, bukan antarmuka utama pengguna.

Dengan demikian, pengguna berbicara kepada AI; AI yang mengendalikan
pekerjaan teknis di lingkungan lokal.

## 3. Arsitektur konseptual ShellGPT

Alur utama yang dimaksud:

1.  **Pengguna** — menyampaikan instruksi melalui chat.
2.  **ChatGPT / AI Controller** — memahami maksud, menyusun rencana,
    memilih tools, dan mengevaluasi hasil.
3.  **ShellGPT Execution Controller** — menerjemahkan permintaan atau
    tool call AI menjadi operasi lokal yang dapat dijalankan.
4.  **Termux Internal** — menjalankan perintah dan program di perangkat
    Android.
5.  **Pengembalian hasil** — stdout, stderr, status proses, dan keluaran
    relevan dikirim kembali ke AI.
6.  **Siklus lanjutan** — AI menganalisis hasil dan dapat menjalankan
    langkah berikutnya sampai pekerjaan selesai atau terdapat kendala
    yang perlu disampaikan.

``` text
Pengguna
   |
   v
ChatGPT / AI Controller
   |
   v
ShellGPT Execution Controller
   |
   v
Termux Internal di Android
   |
   v
Hasil eksekusi lokal
   |
   v
ChatGPT menganalisis dan menentukan langkah berikutnya
```

ChatGPT menjadi otak dan pengendali pekerjaan. Execution Controller
menjadi jembatan teknis. Termux menjadi lingkungan komputasi lokal.
Ketiganya memiliki peran berbeda dan tidak boleh disamakan.

## 4. Rancangan implementasi Termux internal dengan referensi Code On The Go (CoGo)

### 4.1. Posisi CoGo dalam rancangan ShellGPT

Repository Code On The Go digunakan sebagai **referensi implementasi
Termux internal**, bukan sebagai cetak biru keseluruhan aplikasi
ShellGPT.

Yang ingin dipelajari dan dijadikan acuan dari CoGo adalah bagaimana
aplikasi Android mengintegrasikan lingkungan Termux ke dalam aplikasi
yang sama: bootstrap, direktori private, environment shell, proses,
service, dan komponen runtime.

Perbedaan mendasar tetap dipertahankan:

- CoGo merupakan aplikasi IDE dengan terminal dan sesi terminal yang
  dapat digunakan pengguna.
- ShellGPT merupakan aplikasi AI berbasis chat. Pengguna menyampaikan
  tujuan kepada AI; AI mengendalikan pekerjaan melalui Execution
  Controller dan runtime lokal.
- ShellGPT tidak perlu menyalin keseluruhan pengalaman IDE, UI terminal,
  atau alur kerja manual CoGo.
- Komponen runtime CoGo hanya dijadikan referensi sesuai kebutuhan.
  Orkestrasi AI ShellGPT tetap merupakan rancangan tersendiri.

**Status:** Ini adalah arah rancangan dan hasil analisis repository
CoGo, bukan pernyataan bahwa kode CoGo sudah diintegrasikan ke ShellGPT.

### 4.2. Komponen dan area implementasi CoGo yang relevan

Dari kode CoGo yang ditinjau, area berikut relevan sebagai referensi
untuk Termux internal ShellGPT.

#### A. Integrasi modul Termux ke aplikasi Android

Konfigurasi aplikasi CoGo memasukkan modul Termux sebagai dependensi
proyek, antara lain:

- `termux-app`
- `termux-shared`
- `termux-view`
- `termux-emulator`

Makna untuk ShellGPT:

- `termux-shared` menjadi referensi penting untuk konstanta, path,
  environment, utilitas, dan abstraksi shell.
- `termux-app` menjadi referensi untuk pengelolaan bootstrap, service,
  sesi, dan proses Termux.
- `termux-view` dan `termux-emulator` berkaitan dengan tampilan terminal
  dan emulator terminal. Keduanya tidak otomatis menjadi kebutuhan
  antarmuka ShellGPT karena pengguna ShellGPT berinteraksi melalui chat.
  Keduanya hanya perlu dipertimbangkan jika ada kebutuhan teknis
  tertentu.
- Jangan memasukkan seluruh modul hanya karena CoGo menggunakannya.
  Tentukan berdasarkan kebutuhan runtime ShellGPT.

#### B. Identitas aplikasi dan konsistensi package name

CoGo menyesuaikan konstanta Termux agar identitas Termux internal
mengikuti identitas aplikasi CoGo. Di `TermuxConstants.java`, nama
aplikasi dan package name diatur untuk CoGo, lalu path direktori
diturunkan dari package name tersebut.

Catatan penting dari komentar sumber CoGo:

- `TERMUX_PACKAGE_NAME` harus sama dengan `applicationId` aplikasi
  Android.
- Path private Termux dibangun dari package name tersebut.
- Binary Termux, terutama binary di dalam bootstrap, dapat memiliki path
  prefix yang tertanam saat proses kompilasi.
- Mengubah package name saja tidak cukup jika binary bootstrap masih
  dibangun untuk prefix atau identitas lama.

**Implikasi untuk ShellGPT:**

- Identitas aplikasi ShellGPT harus menjadi sumber konsisten bagi
  konfigurasi path runtime.
- `applicationId`, konstanta package, manifest placeholder, konfigurasi
  build, dan binary/bootstrap harus saling cocok.
- Bootstrap harus memang disiapkan untuk identitas dan prefix ShellGPT.
  Jangan mengandalkan penggantian teks path secara membabi buta sebagai
  pengganti build yang benar.
- Nama package Java/Kotlin untuk kelas Android tidak boleh disamakan
  begitu saja dengan package identity Termux atau path prefix.

#### C. Struktur direktori private Termux

CoGo membangun struktur direktori Termux dari konstanta terpusat. Pola
direktori yang terlihat pada implementasinya meliputi:

| Direktori / variabel | Fungsi                                             |
|----------------------|----------------------------------------------------|
| `files/`             | Direktori dasar data Termux di private app storage |
| `files/usr/`         | Prefix utama Termux (`PREFIX`)                     |
| `files/home/`        | Home pengguna shell (`HOME`)                       |
| `files/usr-staging/` | Lokasi staging saat pemasangan bootstrap           |
| `files/usr/bin/`     | Binary dan executable utama                        |
| `files/usr/lib/`     | Library runtime                                    |
| `files/usr/etc/`     | Konfigurasi paket dan sistem                       |
| `files/usr/tmp/`     | Temporary directory Termux (`TMPDIR`)              |

Path aktual harus diturunkan dari application package dan konfigurasi
ShellGPT, bukan disalin sebagai path literal milik CoGo.

**Implikasi untuk ShellGPT:** gunakan satu sumber konfigurasi path yang
konsisten. Komponen installer, environment builder, process controller,
package manager, dan service harus merujuk ke sumber path yang sama agar
tidak terjadi perbedaan prefix.

#### D. Instalasi bootstrap dan staging prefix

`TerminalInstaller.kt` di CoGo memperlihatkan alur pemasangan bootstrap
yang mencakup:

1.  Memeriksa apakah direktori private Termux dapat diakses dan
    disiapkan.
2.  Memeriksa apakah aplikasi berjalan sebagai primary Android user,
    karena implementasi Termux mengandalkan lokasi direktori yang
    sesuai.
3.  Membuat direktori `HOME`.
4.  Membersihkan direktori staging yang tertinggal dari proses
    pemasangan sebelumnya.
5.  Menyiapkan direktori staging prefix.
6.  Membaca bootstrap ZIP.
7.  Mengekstrak file ke staging prefix.
8.  Memproses metadata `SYMLINKS.txt` dan membuat symbolic link.
9.  Mengatur permission executable dan mode file dari metadata ZIP.
10. Memindahkan staging prefix menjadi prefix aktif.
11. Menjalankan skrip bootstrap second stage jika tersedia.
12. Memeriksa hasil eksekusi second stage.
13. Menulis ulang file environment setelah prefix terpasang.
14. Melakukan penyesuaian pasca-instalasi yang diperlukan oleh CoGo.

CoGo juga menyediakan informasi progres pemasangan seperti tahap
persiapan, ekstraksi entry ZIP, dan pembuatan symlink.

**Yang perlu diadaptasi untuk ShellGPT:**

- Pertahankan konsep staging agar bootstrap tidak diekstrak langsung ke
  prefix aktif.
- Pastikan setiap entry ZIP dan target symlink divalidasi terhadap path
  traversal, canonical path, dan lokasi tujuan yang diizinkan.
- Validasi struktur arsip, metadata symlink, permission, serta
  kelengkapan file sebelum promosi.
- Jalankan bootstrap second stage melalui environment Termux yang benar.
- Periksa exit status dan hasil proses; jangan menandai instalasi sukses
  jika tahap penting gagal.
- Gunakan promosi prefix yang aman, dengan backup dan rollback agar
  prefix lama dapat dipulihkan jika pemasangan baru gagal.
- Laporkan progres dan error secara terstruktur agar Execution
  Controller atau AI dapat memahami hasil instalasi.

**Catatan audit penting:** implementasi `TerminalInstaller.kt` yang
ditinjau menghapus prefix lama sebelum mengekstrak dan mempromosikan
prefix baru. ShellGPT tidak sebaiknya menyalin perilaku destruktif ini
begitu saja. Rancangan ShellGPT harus mempertahankan pendekatan staging
dengan backup/rollback. Potongan implementasi CoGo yang ditinjau juga
tidak cukup untuk menyimpulkan bahwa seluruh validasi keamanan arsip
yang dibutuhkan ShellGPT sudah tersedia; validasi harus diperiksa dan
diterapkan secara eksplisit.

#### E. Penanganan symlink dan permission bootstrap

CoGo membaca `SYMLINKS.txt` dari bootstrap. Setiap baris berisi target
symlink dan lokasi relatif tujuan. Installer membuat direktori induk
yang dibutuhkan, kemudian membuat symlink setelah file bootstrap
diekstrak.

Untuk file biasa, installer menerapkan permission berdasarkan mode Unix
dari ZIP, dengan perlakuan khusus pada direktori executable dan skrip
bootstrap second stage.

**Implikasi untuk ShellGPT:**

- Symlink merupakan bagian penting dari struktur bootstrap Termux dan
  tidak boleh diabaikan.
- Installer harus memvalidasi sumber dan tujuan symlink, memastikan
  tujuan tetap berada dalam prefix yang diizinkan, dan menangani symlink
  yang rusak atau berulang.
- Permission executable harus dipertahankan dengan benar. Jangan
  menyamaratakan semua file menjadi executable atau menghilangkan mode
  yang diperlukan paket.
- Proses ekstraksi harus menangani kegagalan permission dan operasi
  filesystem secara eksplisit.

#### F. Shell environment dan konfigurasi proses

`TermuxShellEnvironment.java` di CoGo memperluas Android shell
environment dengan environment Termux. Implementasi yang ditinjau:

- Mengambil environment dasar Android.
- Menggabungkan environment yang disediakan oleh
  `TermuxAppShellEnvironment`.
- Menetapkan `HOME` ke direktori home Termux.
- Menetapkan `PREFIX` ke prefix Termux.
- Untuk mode normal, menetapkan `TMPDIR` ke direktori temporary Termux.
- Menetapkan `PATH` agar binary Termux tersedia, dan pada CoGo
  menambahkan path Android SDK command-line tools.
- Menghapus `LD_LIBRARY_PATH` dari environment normal yang dibangun di
  kelas tersebut.
- Menyediakan default working directory di `HOME`.
- Menyediakan default binary path di `$PREFIX/bin`.
- Menggunakan helper Termux untuk menyiapkan argumen shell command.
- Menyediakan penulisan environment ke file melalui file sementara lalu
  pemindahan ke file final agar pembacaan tidak beradu dengan proses
  penulisan.

**Implikasi untuk ShellGPT:**

- Bangun environment terpusat yang konsisten untuk setiap proses AI yang
  dieksekusi.
- Setidaknya evaluasi `HOME`, `PREFIX`, `TMPDIR`, `PATH`, `LANG`,
  `TERM`, dan konfigurasi library yang dibutuhkan binary Termux.
- Jangan menyalin PATH CoGo secara literal, karena ShellGPT tidak
  memerlukan Android SDK command-line tools kecuali memang ada fitur
  yang membutuhkannya.
- Tentukan secara eksplisit bagaimana `LD_PRELOAD` atau konfigurasi
  linker Termux dipasang. Jangan menghapus atau menambahkan variabel
  linker tanpa memahami kebutuhan binary yang dijalankan.
- Sediakan mode normal dan failsafe dengan perilaku yang jelas.
- Tentukan working directory, umask, locale, stdin, stdout, stderr, dan
  penanganan exit code.
- Jika environment disimpan ke file, gunakan pola penulisan atomik dan
  pastikan file tersebut tidak menjadi sumber konfigurasi yang stale.

#### G. Service, process manager, dan lifecycle

`TermuxService.java` di CoGo/Termux merupakan referensi untuk
pengelolaan proses yang tidak boleh bergantung pada lifecycle Activity.

Bagian yang terlihat dalam implementasi:

- Service mengelola `TermuxShellManager`.
- Shell manager mengelola sesi Termux dan pekerjaan `AppShell`.
- Service berjalan sebagai foreground service dengan notifikasi ketika
  dibutuhkan untuk menjaga sesi dan proses tetap hidup.
- Service menangani aksi seperti stop service, acquire/release wake
  lock, dan eksekusi pekerjaan.
- Service dapat hidup lebih lama daripada Activity.
- Saat service dihancurkan, implementasi melakukan pembersihan temporary
  directory, melepas wake lock, menangani proses yang masih berjalan,
  memberi tahu shell manager, melepas event receiver, dan menghentikan
  foreground notification.
- Terdapat pengelolaan referensi client Activity agar service tidak
  menahan Activity yang sudah tidak aktif.

**Implikasi untuk ShellGPT:**

- Eksekusi AI tidak boleh bergantung pada layar chat atau Activity yang
  sedang terbuka.
- Perlu ada pengelolaan lifecycle pekerjaan yang jelas ketika pengguna
  berpindah aplikasi, layar mati, Activity dibuat ulang, atau proses
  aplikasi dihentikan sistem.
- Gunakan foreground service jika jenis pekerjaan dan aturan Android
  mengharuskannya, dengan notifikasi yang sesuai.
- Kelola CPU wake lock secara terbatas dan hanya selama ada pekerjaan
  yang membutuhkannya.
- Tentukan kebijakan untuk pekerjaan yang sedang berjalan ketika service
  dihentikan: lanjutkan, hentikan secara terkontrol, atau simpan status
  agar dapat dipulihkan.
- Lakukan cleanup untuk proses, temporary files, callback, dan referensi
  Activity/client.
- Jangan menganggap foreground service menjamin proses tidak pernah
  dihentikan Android.

CoGo memiliki sesi terminal yang dapat bertahan untuk kebutuhan pengguna
IDE. ShellGPT perlu mengadaptasi lifecycle tersebut untuk pekerjaan yang
dipicu AI, bukan menyalin model sesi interaktifnya secara otomatis.

#### H. Penghubung instalasi aset dan bootstrap

`SplitAssetsInstaller.kt` menunjukkan bahwa CoGo mengemas bootstrap
sebagai salah satu entry dalam arsip aset aplikasi. Bootstrap ZIP
diekstrak sementara, dibuka melalui channel, lalu diberikan kepada
`TerminalInstaller.installIfNeeded`.

Implementasi tersebut juga:

- Menjalankan pekerjaan instalasi di dispatcher I/O.
- Menangani kondisi file atau direktori staging yang belum tersedia
  dengan satu kali retry pada kasus tertentu.
- Memastikan hasil instalasi bootstrap yang bukan sukses benar-benar
  diteruskan sebagai kegagalan, bukan dibiarkan dianggap sebagai
  instalasi aset yang selesai.

**Implikasi untuk ShellGPT:**

- Pisahkan pipeline pengiriman/penyimpanan aset bootstrap dari logika
  pemasangan bootstrap.
- Jangan memuat arsip besar seluruhnya ke memori jika dapat diproses
  melalui file atau channel.
- Jalankan operasi I/O berat di worker thread/dispatcher yang sesuai.
- Pastikan kegagalan installer membuat keseluruhan tahap bootstrap
  berstatus gagal.
- Sediakan verifikasi integritas arsip sebelum instalasi. ShellGPT tetap
  perlu mempertahankan verifikasi SHA-256 yang dirancang untuk
  bootstrap-nya; jangan menurunkannya hanya karena mekanisme aset CoGo
  yang ditinjau menggunakan pendekatan checksum berbeda.
- Kelola ruang penyimpanan, file sementara, retry, dan pembersihan
  ketika instalasi gagal.

#### I. Hubungan komponen terminal dengan antarmuka chat

CoGo mengintegrasikan komponen terminal dan emulator untuk pengalaman
IDE. ShellGPT tidak harus menampilkan terminal kepada pengguna untuk
dapat menjalankan perintah.

Arah ShellGPT:

- AI mengirim permintaan tool.
- Execution Controller memvalidasi dan mengatur permintaan.
- Process/runtime layer menjalankan perintah melalui shell Termux.
- Hasil proses dikembalikan sebagai data terstruktur kepada AI.
- AI menentukan langkah berikutnya dan menjawab pengguna melalui chat.

Terminal emulator visual dapat menjadi alat diagnostik atau fitur
opsional di masa depan, tetapi bukan prasyarat untuk model interaksi
utama ShellGPT.

### 4.3. Bagian CoGo yang menjadi referensi, bukan untuk disalin mentah

| Area CoGo                                               | Arah penggunaan di ShellGPT                                                    |
|---------------------------------------------------------|--------------------------------------------------------------------------------|
| Termux constants dan path model                         | Adopsi konsep; definisikan ulang sesuai package dan private directory ShellGPT |
| Bootstrap installer                                     | Jadikan referensi alur; perkuat validasi arsip dan rollback                    |
| Symlink dan permission                                  | Adopsi kebutuhan teknis dengan validasi keamanan yang ketat                    |
| Termux shell environment                                | Adopsi konsep; susun environment khusus ShellGPT                               |
| Termux service dan shell manager                        | Pelajari lifecycle dan process management; sesuaikan untuk pekerjaan AI        |
| `AppShell` dan `TermuxSession`                          | Evaluasi sebagai mekanisme eksekusi; integrasikan dengan Execution Controller  |
| Terminal view dan emulator                              | Opsional; bukan UI utama ShellGPT                                              |
| Split assets installer                                  | Jadikan referensi pipeline aset dan penanganan kegagalan                       |
| IDE, editor, project manager, dan fitur AndroidIDE lain | Tidak otomatis menjadi bagian dari ShellGPT                                    |

### 4.4. Catatan risiko dan hal yang tidak boleh terulang saat mengadaptasi

1.  **Jangan hanya mengganti string package name.** Package identity,
    application ID, path, konfigurasi manifest, dan binary bootstrap
    harus konsisten.
2.  **Jangan memasang bootstrap langsung ke prefix aktif.** Gunakan
    staging, validasi, backup, promosi, dan rollback.
3.  **Jangan mengekstrak ZIP tanpa validasi path.** Cegah path traversal
    dan symlink yang keluar dari prefix.
4.  **Jangan menganggap installer sukses hanya karena task aset
    selesai.** Periksa hasil setiap tahap dan exit code.
5.  **Jangan menjalankan proses dengan environment Android biasa.**
    Pastikan environment Termux disiapkan secara konsisten.
6.  **Jangan menggantungkan proses pada Activity.** Gunakan pengelolaan
    lifecycle yang sesuai dan laporkan status pekerjaan.
7.  **Jangan menyalin seluruh service CoGo tanpa evaluasi.** Service
    CoGo dirancang untuk terminal IDE; ShellGPT membutuhkan pengelolaan
    proses yang dikendalikan AI.
8.  **Jangan menganggap semua command Termux otomatis tersedia.**
    Ketersediaan command bergantung pada bootstrap, paket yang
    terpasang, arsitektur, dan integrasi Android.
9.  **Jangan menganggap akses private app sama dengan akses seluruh
    perangkat.** Batas Android sandbox, izin storage, root, dan izin
    khusus tetap harus diperhitungkan.
10. **Periksa lisensi sebelum menyalin kode.** File
    `TerminalInstaller.kt` yang ditinjau mencantumkan header lisensi
    GPL-3.0; kewajiban lisensi dan kompatibilitas harus ditelaah sebelum
    kode sumber disalin atau diadaptasi.

### 4.5. Referensi repository CoGo yang telah ditinjau

Repository:
[appdevforall/CodeOnTheGo](https://github.com/appdevforall/CodeOnTheGo)

Analisis dilakukan terhadap branch `stage`. Branch dapat berubah,
sehingga tautan berikut menunjuk ke file pada branch tersebut, bukan
jaminan snapshot permanen.

1.  [TerminalInstaller.kt](https://github.com/appdevforall/CodeOnTheGo/blob/stage/app/src/main/java/com/itsaky/androidide/utils/TerminalInstaller.kt)
    — pemeriksaan direktori, ekstraksi bootstrap, symlink, permission,
    staging prefix, second stage, dan pasca-instalasi.
2.  [TermuxInstaller.java](https://github.com/appdevforall/CodeOnTheGo/blob/stage/termux/termux-app/src/main/java/com/termux/app/TermuxInstaller.java)
    — installer bootstrap Termux upstream yang berada dalam source tree
    CoGo.
3.  [TermuxConstants.java](https://github.com/appdevforall/CodeOnTheGo/blob/stage/termux/termux-shared/src/main/java/com/termux/shared/termux/TermuxConstants.java)
    — identitas aplikasi dan konstanta path Termux.
4.  [TermuxShellEnvironment.java](https://github.com/appdevforall/CodeOnTheGo/blob/stage/termux/termux-shared/src/main/java/com/termux/shared/termux/shell/command/environment/TermuxShellEnvironment.java)
    — environment proses, HOME, PREFIX, TMPDIR, PATH, working directory,
    dan environment file.
5.  [TermuxService.java](https://github.com/appdevforall/CodeOnTheGo/blob/stage/termux/termux-app/src/main/java/com/termux/app/TermuxService.java)
    — service, shell manager, sesi, pekerjaan latar belakang, foreground
    notification, wake lock, dan cleanup.
6.  [SplitAssetsInstaller.kt](https://github.com/appdevforall/CodeOnTheGo/blob/stage/app/src/main/java/com/itsaky/androidide/assets/SplitAssetsInstaller.kt)
    — pipeline ekstraksi aset dan pemanggilan bootstrap installer.
7.  [app/build.gradle.kts](https://github.com/appdevforall/CodeOnTheGo/blob/stage/app/build.gradle.kts)
    — dependensi modul Termux yang digunakan aplikasi CoGo.

File dan komponen tersebut adalah sumber analisis. Rekomendasi adaptasi
di subbagian sebelumnya merupakan hasil penalaran rancangan untuk
kebutuhan ShellGPT, bukan klaim bahwa CoGo memiliki implementasi yang
persis sama dengan kebutuhan ShellGPT.

## 5. Cakupan kemampuan lokal yang dituju

Termux internal ditujukan untuk menyediakan kemampuan komputasi lokal
sesuai dukungan paket, arsitektur perangkat, izin Android, dan
konfigurasi runtime, termasuk:

- shell seperti Bash;
- Python dan ekosistem paketnya melalui `pip`;
- pengelolaan paket melalui `pkg`, `apt`, dan `dpkg`;
- Git;
- compiler dan toolchain yang tersedia untuk Android/ARM64;
- utilitas Linux dan program lain yang kompatibel;
- operasi file dan direktori dalam cakupan akses yang tersedia;
- otomasi tugas yang dapat dilakukan dari lingkungan lokal.

Keberadaan suatu executable atau paket di bootstrap tidak dengan
sendirinya membuktikan bahwa seluruh fungsi dan semua paket sudah
teruji. Status implementasi perlu dibedakan antara tersedia, terpasang,
dapat dijalankan, dan sudah tervalidasi pada perangkat.

## 6. Niat dan preferensi eksplisit pengguna mengenai kewenangan AI

Bagian ini mencatat pernyataan dan niat pengguna sebagaimana disampaikan
dalam percakapan:

1.  **Hak sensitif yang diminta pengguna tetap dilaksanakan.**
2.  **Hal berisiko yang diminta pengguna tetap dijalankan.**
3.  Pengguna menginginkan **AI secara otomatis memiliki akses langsung
    ke perangkat** untuk melaksanakan pekerjaan lokal yang diminta,
    bukan hanya memberikan petunjuk atau meminta pengguna mengetik
    perintah sendiri.
4.  Pengguna menyatakan bahwa **semua hal yang berasal dari dirinya, apa
    pun itu, harus tetap dilakukan**.
5.  Pengguna menegaskan bahwa niat tersebut disampaikan secara sadar: ia
    mengetahui kemungkinan akibatnya dan merasa mengetahui apa yang
    perlu dilakukan.

Pernyataan di atas merupakan catatan tentang maksud, preferensi, dan
rancangan kewenangan AI yang diminta pengguna. Pernyataan ini tidak
boleh dipersempit menjadi rancangan AI yang hanya boleh melakukan
tugas-tugas ringan atau non-sensitif.

### Penerjemahan ke rancangan produk

Arah yang diminta adalah AI yang mampu mengambil tindakan lokal secara
nyata, termasuk tindakan sensitif atau berisiko yang secara eksplisit
diminta pengguna. ShellGPT tidak dimaksudkan untuk sekadar menolak suatu
pekerjaan hanya karena pekerjaan tersebut memiliki label “sensitif” atau
“berisiko”.

Pada saat yang sama, implementasi teknis tetap bergantung pada kemampuan
dan batas nyata perangkat Android, izin sistem operasi, akses aplikasi,
ketersediaan paket, serta ketentuan keselamatan dan hukum yang berlaku.
Pernyataan niat pengguna tidak dengan sendirinya memberikan hak istimewa
Android/root, melewati sandbox aplikasi, atau menghapus batas teknis dan
ketentuan yang mengikat sistem.

Karena itu, rancangan perlu membedakan:

- **otorisasi dan niat pengguna** — apa yang secara sadar diminta dan
  diizinkan pengguna;
- **kemampuan teknis** — apa yang benar-benar dapat dilakukan oleh
  aplikasi dan runtime pada perangkat;
- **batas eksternal** — izin Android, sandbox, hak akses file, status
  root, dan batas lain yang tidak dapat diubah hanya melalui instruksi
  chat.

Pembedaan tersebut dimaksudkan untuk menjaga agar AI tidak mengaku telah
melakukan tindakan yang sebenarnya gagal atau tidak memiliki akses untuk
dilakukan.

## 7. Prinsip rancangan yang perlu dipertahankan

- ChatGPT adalah pusat kendali dan antarmuka utama.
- Eksekusi berlangsung secara lokal melalui Termux internal, bukan
  dipindahkan ke server AI.
- Pengguna tidak perlu mengoperasikan terminal secara manual untuk alur
  kerja normal.
- AI harus dapat menjalankan pekerjaan bertahap: rencana, eksekusi,
  pemeriksaan hasil, koreksi, dan langkah lanjutan.
- Hasil aktual dari perangkat harus dikembalikan kepada AI sebagai dasar
  keputusan berikutnya.
- CoGo menjadi referensi untuk lapisan runtime Termux; orkestrasi AI
  ShellGPT tetap merupakan rancangan tersendiri.
- Jangan menyamakan keberadaan fitur dengan keberhasilan pengujian.
  Klaim kemampuan harus didukung hasil uji.
- AI harus menyampaikan secara jujur ketika suatu tindakan tidak dapat
  dilakukan karena keterbatasan izin, sistem, paket, atau kegagalan
  eksekusi.

## 8. Gambaran akhir yang dituju

ShellGPT diharapkan menjadi asisten AI yang dapat mengerjakan tugas
komputasi langsung pada perangkat Android pengguna. Pengguna cukup
menyampaikan tujuan melalui chat; ChatGPT memahami dan mengendalikan
pekerjaan; Execution Controller menjembatani instruksi AI dengan
runtime; Termux internal melaksanakan pekerjaan secara lokal; dan
hasilnya kembali ke AI untuk dianalisis.

**Inti visi:** bukan pengguna yang menggunakan terminal dengan bantuan
AI, melainkan AI yang menggunakan lingkungan komputasi lokal Termux
untuk menyelesaikan pekerjaan yang diminta pengguna.

------------------------------------------------------------------------

## 9. Cara menggunakan dokumen ini pada obrolan lain

Jika dokumen ini dibawa ke obrolan baru, gunakan sebagai konteks
rancangan ShellGPT. Hal-hal penting yang perlu dipahami:

- Bagian 1–3 menjelaskan visi dan arsitektur AI ShellGPT.
- Bagian 4 menjelaskan area implementasi Termux CoGo yang telah
  dianalisis dan rekomendasi adaptasinya untuk ShellGPT.
- Bagian 5 menjelaskan kemampuan komputasi lokal yang dituju, bukan
  daftar fitur yang sudah terbukti berjalan.
- Bagian 6 mencatat niat dan preferensi pengguna tentang kewenangan AI.
- Bagian 7–8 menjelaskan prinsip dan hasil akhir yang diinginkan.

**Status implementasi:** fitur Termux internal yang dibahas dalam
dokumen ini masih merupakan rancangan/referensi. Jangan menganggapnya
sudah diimplementasikan di ShellGPT hanya berdasarkan isi dokumen ini.
