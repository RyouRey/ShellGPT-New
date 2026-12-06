# ShellGPT 0.2

Chat ChatGPT untuk Android (Kotlin + Compose) dengan Sign in with ChatGPT. Tanpa Termux, terminal, atau NDK.

## Struktur
- `auth/` login OAuth PKCE dan penyimpanan token terenkripsi
- `chat/` daftar model, streaming Responses API, cache model
- `ui/` ViewModel, layar chat, Markdown ringan

## Build
Buka folder di Code On The Go (atau Android Studio), sync Gradle, jalankan `:app:assembleDebug`.
`gradlew` tidak disertakan.

## Catatan
- Riwayat chat tidak disimpan setelah proses aplikasi ditutup.
- "Keluar" hanya menghapus token lokal.

## Bootstrap Termux
Build bootstrap dan repo apt ShellGPT ada di folder [`bootstrap/`](bootstrap/README.md), dijalankan lewat GitHub Actions.
