# Plugin ShellGPT

Plugin adalah paket kemampuan untuk satu bidang. ChatGPT memakainya sendiri saat permintaan
pengguna masuk bidang itu; pengguna cukup mengaktifkannya di menu samping → Plugin.

Satu plugin bisa berisi:

| Bagian | Fungsi | Cara kerja |
|---|---|---|
| `skill` | Petunjuk (markdown) cara mengerjakan tugas di bidang itu | Instruksi hanya memuat nama dan deskripsi plugin. Isi lengkap dibaca ChatGPT lewat tool `read_plugin` saat dibutuhkan, dijawab aplikasi tanpa jaringan. |
| `mcp_servers` | Konektor ke layanan luar (server MCP jarak jauh, HTTPS, transport Streamable HTTP) | Aplikasi sendiri yang terhubung ke server MCP (`McpClient`), membaca daftar tool-nya, lalu mendaftarkannya ke ChatGPT sebagai function `mcp_<label>__<tool>`. Token hanya dikirim ke server MCP, tidak ke OpenAI. |
| `secrets` | Token yang diisi pengguna di layar plugin | Disimpan terenkripsi di perangkat. `${KEY}` di `headers` diganti nilainya. |
| `packages` | Paket Termux yang dibutuhkan | Untuk build dengan terminal. Di ShellGPT-Test hanya ditampilkan, tidak dipasang. |

Plugin harus punya `skill` atau `mcp_servers` (atau keduanya).

## Format manifest

```json
{
  "id": "github",
  "name": "GitHub",
  "description": "Kalimat yang menjelaskan kapan plugin ini dipakai. ChatGPT memilih plugin dari sini.",
  "version": "1.0",
  "author": "Nama",
  "skill": "# Judul\n\nPetunjuk dalam markdown...",
  "mcp_servers": [
    {
      "label": "github",
      "url": "https://api.githubcopilot.com/mcp/",
      "headers": { "Authorization": "Bearer ${GITHUB_TOKEN}" },
      "allowed_tools": []
    }
  ],
  "secrets": [
    { "key": "GITHUB_TOKEN", "label": "GitHub token", "help": "Cara membuat token..." }
  ],
  "packages": ["git"]
}
```

Aturan:

- `id`: huruf kecil, angka, dan `-`, 2–40 karakter. Plugin dengan `id` yang sama diganti versi barunya.
- `label` server MCP: huruf, angka, `_`, `-`; unik dalam satu plugin. `url` wajib `https://`.
- `allowed_tools` opsional: batasi tool MCP yang boleh dipakai.
- Tool MCP dijalankan tanpa konfirmasi. Tulis di `skill` bila ChatGPT harus meminta persetujuan
  pengguna sebelum mengubah sesuatu.
- Maksimal 100 tool MCP per pesan; batasi dengan `allowed_tools` atau header server (misalnya
  `X-MCP-Toolsets` untuk GitHub).

## Plugin bawaan

File di `app/src/main/assets/plugins/`:

- `elf-analysis.json`: Analisis ELF (skill, dari dokumentasi elf_tools).
- `github.json`: GitHub (konektor MCP resmi GitHub + skill singkat; perlu personal access token).

Semua plugin nonaktif sampai pengguna mengaktifkannya.

## Menambah plugin

Layar Plugin → tombol `+` → tempel manifest JSON atau pilih file `.json` (maksimal 256 KB).

## Catatan

- Keluar (logout) menghapus juga status plugin, token plugin, dan plugin tambahan.
- Endpoint paket ChatGPT menolak tool `mcp` bawaan Responses API ("Unsupported tool type: mcp"),
  karena itu klien MCP dijalankan di aplikasi.
