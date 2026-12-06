# Ikon launcher ShellGPT

Aplikasi memakai **adaptive icon** (Android 8+): dua lapisan, latar dan gambar depan,
yang dipotong launcher menjadi lingkaran, kotak tumpul, dan sebagainya.

| File | Isi |
|---|---|
| `app/src/main/res/drawable/ic_launcher_foreground.xml` | Gambar depan (sementara: `>_` hijau) |
| `app/src/main/res/drawable/ic_launcher_monochrome.xml` | Versi satu warna untuk ikon bertema Android 13+ |
| `app/src/main/res/values/colors.xml` (`ic_launcher_background`) | Warna latar (`#171717`) |
| `app/src/main/res/mipmap-anydpi-v26/ic_launcher*.xml` | Penggabung lapisan (tidak perlu diubah) |

## Meminta ikon ke ChatGPT

Minta **dua gambar PNG**:

1. **Foreground**: 432 × 432 piksel, **latar transparan**, simbol berada di tengah dan
   **tidak melewati lingkaran berdiameter ±288 piksel** di tengah (zona aman 66%).
   Bagian di luar zona itu bisa terpotong oleh bentuk ikon launcher.
2. **Monochrome** (opsional): bentuk yang sama, satu warna putih, latar transparan.

Warna latar cukup ditulis sebagai kode hex, misalnya `#171717`.

Contoh permintaan:

> Buat ikon aplikasi Android bernama ShellGPT (AI yang menjalankan perintah terminal).
> PNG 432×432, latar transparan, simbol di tengah dalam lingkaran berdiameter 288 piksel,
> gaya flat minimalis, warna utama hijau #4FD1A5 untuk dipakai di atas latar #171717.

## Memasang ikon PNG

1. Simpan foreground sebagai `app/src/main/res/drawable-nodpi/ic_launcher_foreground.png`.
2. Hapus `app/src/main/res/drawable/ic_launcher_foreground.xml` (nama file tidak boleh ganda).
3. Bila ada monochrome: simpan sebagai `drawable-nodpi/ic_launcher_monochrome.png` dan
   hapus `drawable/ic_launcher_monochrome.xml`.
4. Ubah warna latar di `values/colors.xml` bila perlu, lalu build ulang.
