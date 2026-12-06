package com.suirei.shellgpt.termux

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedReader
import java.util.UUID

/**
 * Sesi bash Termux yang bertahan antar perintah (direktori kerja dan variabel tetap).
 *
 * Tanpa PTY: setiap perintah dijalankan dengan stdin /dev/null, stdout dan stderr digabung,
 * lalu diakhiri penanda unik berisi exit code. Timeout atau pembatalan menghentikan sesi;
 * perintah berikutnya membuat sesi baru.
 */
class ShellSession(private val env: TermuxEnvironment) {
    data class Result(val output: String, val exitCode: Int, val note: String? = null)

    private val mutex = Mutex()
    private val readers = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var process: Process? = null
    private var reader: BufferedReader? = null

    suspend fun run(command: String, timeoutMs: Long = 120_000): Result = mutex.withLock {
        val (p, r) = withContext(Dispatchers.IO) { started() }
        val marker = "__SHELLGPT_${UUID.randomUUID().toString().replace("-", "")}__"
        val script = "{\n$command\n} </dev/null 2>&1\nprintf '\\n%s:%d\\n' '$marker' \"\$?\"\n"
        withContext(Dispatchers.IO) {
            p.outputStream.write(script.toByteArray())
            p.outputStream.flush()
        }
        val sink = Output()
        val reading = readers.async { readUntil(r, marker, sink) }
        try {
            val code = withTimeout(timeoutMs) { reading.await() }
            if (code == null) {
                stop()
                Result(sink.text(), -1, "Shell berhenti; sesi baru dibuat untuk perintah berikutnya.")
            } else {
                Result(sink.text(), code)
            }
        } catch (e: TimeoutCancellationException) {
            stop()
            Result(sink.text(), -1, "Melewati ${timeoutMs / 1000} detik; proses dihentikan dan sesi dimulai ulang.")
        } catch (e: CancellationException) {
            stop()
            throw e
        }
    }

    private fun started(): Pair<Process, BufferedReader> {
        val p = process
        val r = reader
        if (p != null && r != null && p.isAlive) return p to r
        stop()
        env.home.mkdirs()
        env.tmp.mkdirs()
        val started = ProcessBuilder(env.bash.absolutePath, "--login")
            .directory(env.home)
            .redirectErrorStream(true)
            .apply { environment().clear(); environment().putAll(env.environment()) }
            .start()
        return (started to started.inputStream.bufferedReader()).also {
            process = it.first
            reader = it.second
        }
    }

    private fun readUntil(r: BufferedReader, marker: String, sink: Output): Int? {
        while (true) {
            val line = r.readLine() ?: return null
            val at = line.indexOf("$marker:")
            if (at >= 0) {
                if (at > 0) sink.add(line.substring(0, at))
                return line.substring(at + marker.length + 1).trim().toIntOrNull() ?: -1
            }
            sink.add(line)
        }
    }

    /** Menghentikan sesi bash (dan membuka blokir pembaca). */
    fun stop() {
        process?.let { p ->
            runCatching { p.inputStream.close() }
            p.destroyForcibly()
        }
        process = null
        reader = null
    }

    fun close() {
        stop()
        readers.cancel()
    }

    /** Menyimpan output dengan batas ukuran; bagian awal dibuang bila terlalu panjang. */
    private class Output(private val limit: Int = 200_000) {
        private val sb = StringBuilder()
        private var dropped = false

        @Synchronized
        fun add(line: String) {
            sb.append(line).append('\n')
            if (sb.length > limit) {
                sb.delete(0, sb.length - limit)
                dropped = true
            }
        }

        @Synchronized
        fun text(): String = (if (dropped) "[...output awal dipotong]\n" else "") + sb.toString().trimEnd()
    }
}
