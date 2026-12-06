package com.suirei.shellgpt.termux

import android.content.Context
import android.os.Build
import android.system.ErrnoException
import android.system.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.concurrent.TimeUnit

/**
 * Memasang bootstrap Termux dari assets ke prefix aplikasi.
 *
 * Alur: verifikasi SHA-256 -> ekstrak ke usr-staging (validasi path & symlink) ->
 * cek isi -> prefix lama dipindah ke usr-backup -> staging menjadi prefix ->
 * second stage (postinst paket) -> sukses: backup dihapus; gagal: prefix lama dipulihkan.
 */
class BootstrapInstaller(context: Context, private val env: TermuxEnvironment) {
    private val app = context.applicationContext
    private val mutex = Mutex()
    private val staging = File(env.filesDir, "usr-staging")
    private val backup = File(env.filesDir, "usr-backup")
    private val marker = File(env.filesDir, ".shellgpt-bootstrap")
    private val log = File(env.filesDir, "bootstrap-install.log")

    sealed interface State {
        data object Checking : State
        data class Installing(val step: String) : State
        data object Ready : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Checking)
    val state = _state.asStateFlow()

    val isReady: Boolean get() = _state.value == State.Ready

    /** Memasang bila belum terpasang atau bootstrap di APK berbeda. Aman dipanggil berulang. */
    suspend fun ensureInstalled() = mutex.withLock {
        withContext(Dispatchers.IO) {
            try {
                val expected = expectedSha()
                if (marker.isFile && marker.readText().trim() == expected && env.bash.canExecute()) {
                    _state.value = State.Ready
                    return@withContext
                }
                install(expected)
                _state.value = State.Ready
            } catch (e: Exception) {
                _state.value = State.Failed(e.message ?: e.toString())
                throw e
            }
        }
    }

    private fun step(text: String) {
        _state.value = State.Installing(text)
        log.appendText("[*] $text\n")
    }

    private fun expectedSha(): String {
        val text = try {
            app.assets.open(SHA_ASSET).bufferedReader().use { it.readText() }
        } catch (e: IOException) {
            throw IllegalStateException("Bootstrap tidak ada di APK ($SHA_ASSET). Build ulang aplikasi.")
        }
        return text.trim().split(Regex("\\s+")).first().lowercase().also {
            check(it.matches(Regex("[0-9a-f]{64}"))) { "Isi $SHA_ASSET tidak valid" }
        }
    }

    private fun install(expected: String) {
        check("arm64-v8a" in Build.SUPPORTED_ABIS) {
            "Bootstrap ini untuk ARM64; perangkat: ${Build.SUPPORTED_ABIS.joinToString()}"
        }
        check(sameDirectory(env.appFilesDir, env.filesDir)) {
            "Termux hanya bisa dipasang di pengguna utama Android: ${env.appFilesDir.path} " +
                "bukan folder yang sama dengan ${env.expectedFilesPath}"
        }
        log.writeText("")

        step("Memeriksa SHA-256 bootstrap")
        val actual = app.assets.open(ZIP_ASSET).use { BootstrapExtractor.sha256(it.buffered()) }
        check(actual == expected) { "SHA-256 bootstrap tidak cocok (APK rusak?): $actual" }

        step("Mengekstrak bootstrap")
        BootstrapExtractor.deleteTree(staging)
        val result = app.assets.open(ZIP_ASSET).use { input ->
            BootstrapExtractor.extract(input.buffered(1 shl 16), staging, env.prefix.absolutePath) { n ->
                _state.value = State.Installing("Mengekstrak bootstrap: $n file")
            }
        }
        log.appendText("[*] ${result.files} file, ${result.symlinks} symlink\n")
        val missing = REQUIRED.filterNot { File(staging, it).exists() }
        check(missing.isEmpty()) { "Bootstrap tidak lengkap: ${missing.joinToString()}" }
        writeAptConfig(staging)

        step("Mengaktifkan prefix")
        BootstrapExtractor.deleteTree(backup)
        val hadPrefix = Files.exists(env.prefix.toPath(), java.nio.file.LinkOption.NOFOLLOW_LINKS)
        if (hadPrefix) Files.move(env.prefix.toPath(), backup.toPath(), StandardCopyOption.ATOMIC_MOVE)
        Files.move(staging.toPath(), env.prefix.toPath(), StandardCopyOption.ATOMIC_MOVE)
        env.home.mkdirs()
        env.tmp.mkdirs()

        step("Menjalankan second stage (postinst paket)")
        val (code, output) = runSecondStage()
        log.appendText(output)
        if (code != 0) {
            BootstrapExtractor.deleteTree(env.prefix)
            if (hadPrefix) Files.move(backup.toPath(), env.prefix.toPath(), StandardCopyOption.ATOMIC_MOVE)
            throw IllegalStateException(
                "Second stage gagal (exit $code); prefix lama dipulihkan.\n" + output.takeLast(1500)
            )
        }
        BootstrapExtractor.deleteTree(backup)
        val tmpMarker = File(env.filesDir, ".shellgpt-bootstrap.tmp")
        tmpMarker.writeText(expected)
        Files.move(tmpMarker.toPath(), marker.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        log.appendText("[*] Selesai\n")
    }

    /**
     * /data/data dan /data/user/0 adalah folder yang sama untuk pengguna utama, tetapi teks
     * path-nya berbeda (bind mount, bukan symlink). Bandingkan device dan inode-nya.
     */
    private fun sameDirectory(a: File, b: File): Boolean = try {
        val x = Os.stat(a.path)
        val y = Os.stat(b.path)
        x.st_dev == y.st_dev && x.st_ino == y.st_ino
    } catch (e: ErrnoException) {
        false
    }

    /** apt tanpa pertanyaan: perintah dijalankan tanpa terminal interaktif. */
    private fun writeAptConfig(root: File) {
        val dir = File(root, "etc/apt/apt.conf.d").apply { mkdirs() }
        File(dir, "99-shellgpt").writeText(
            """
            // ShellGPT: perintah berjalan tanpa terminal interaktif.
            APT::Get::Assume-Yes "true";
            Dpkg::Options { "--force-confdef"; "--force-confold"; };
            """.trimIndent() + "\n"
        )
    }

    private fun runSecondStage(): Pair<Int, String> {
        val script = File(env.prefix, SECOND_STAGE)
        if (!script.isFile) return 0 to "[*] Second stage tidak ada, dilewati\n"
        val process = ProcessBuilder(env.bash.absolutePath, script.absolutePath)
            .directory(env.home)
            .redirectErrorStream(true)
            .apply { environment().clear(); environment().putAll(env.environment()) }
            .start()
        process.outputStream.close()
        val output = StringBuilder()
        val reader = Thread { process.inputStream.bufferedReader().forEachLine { output.appendLine(it) } }
        reader.start()
        if (!process.waitFor(10, TimeUnit.MINUTES)) {
            process.destroyForcibly()
            reader.join(5_000)
            return -1 to "$output\n[*] Second stage melewati 10 menit\n"
        }
        reader.join(5_000)
        return process.exitValue() to output.toString()
    }

    companion object {
        const val ZIP_ASSET = "bootstrap-aarch64.zip"
        const val SHA_ASSET = "bootstrap-aarch64.zip.sha256"
        private const val SECOND_STAGE = "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh"
        private val REQUIRED = listOf("bin/bash", "bin/apt", "bin/dpkg", "bin/pkg", "etc/apt/sources.list")
    }
}
