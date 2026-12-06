package com.suirei.shellgpt.chat

import com.suirei.shellgpt.termux.ShellSession
import com.suirei.shellgpt.termux.TermuxRuntime
import org.json.JSONArray
import org.json.JSONObject

/**
 * Tool `run_shell`: ChatGPT menjalankan perintah langsung di Termux internal (sesi bash khusus AI).
 * Perintah dieksekusi otomatis tanpa konfirmasi, sesuai desain ShellGPT; hasil asli (output dan
 * exit code) dikembalikan ke model apa adanya.
 */
class ShellTool(private val termux: TermuxRuntime) {

    data class Outcome(val exitCode: Int, val note: String?, val forModel: String)

    val definitions: JSONArray = JSONArray().put(
        JSONObject()
            .put("type", "function")
            .put("name", NAME)
            .put(
                "description",
                "Run a bash command in the app's internal Termux environment on the user's Android device " +
                    "and return its combined stdout/stderr and exit code. The shell session persists between " +
                    "calls (working directory and variables are kept)."
            )
            .put(
                "parameters",
                JSONObject()
                    .put("type", "object")
                    .put(
                        "properties",
                        JSONObject()
                            .put("command", JSONObject().put("type", "string").put("description", "Bash command or script to run."))
                            .put(
                                "timeout_seconds",
                                JSONObject().put("type", "integer")
                                    .put("description", "Time limit, 1-1800 seconds. Default 120; use more for installs or builds.")
                            )
                    )
                    .put("required", JSONArray().put("command"))
                    .put("additionalProperties", false)
            )
    )

    val instructions: String
        get() = """
            You are ShellGPT, an assistant inside an Android app. You have the tool `run_shell`, which executes
            bash commands for real in the app's own Termux environment on the user's phone. Commands run
            immediately, without asking the user, so use it whenever running something answers the request
            better than guessing.

            Environment:
            - PREFIX=${termux.env.prefix.absolutePath}, HOME=${termux.env.home.absolutePath}
            - Install packages with `pkg install -y <name>` (apt, the app's own repository). No root, no sudo.
            - No terminal (no PTY) and stdin is /dev/null: interactive programs (editors, prompts, pagers) will
              not work. Use non-interactive flags such as -y and --no-pager.
            - Output longer than about 16,000 characters is cut; filter it (head, tail, grep) when needed.

            Rules:
            - Report results honestly. If a command fails, say so, show the relevant error, and do not claim
              success that the output does not show.
            - Avoid destructive commands (deleting user data, rm -rf on broad paths) unless the user clearly asked.
            - Answer in the user's language.
        """.trimIndent()

    /** Menjalankan satu panggilan tool. Tidak melempar kecuali dibatalkan. */
    suspend fun execute(call: ChatRepository.ToolCall, onCommand: (String) -> Unit): Outcome {
        if (call.name != NAME) return Outcome(-1, "Tool tidak dikenal", "error: unknown tool ${call.name}")
        val args = runCatching { JSONObject(call.arguments) }.getOrNull()
        val command = args?.optString("command").orEmpty().trim()
        if (command.isEmpty()) return Outcome(-1, "Perintah kosong", "error: empty command")
        onCommand(command)

        if (!termux.installer.isReady) {
            val installed = runCatching { termux.installer.ensureInstalled() }
            installed.exceptionOrNull()?.let { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                val msg = "Termux belum terpasang: ${e.message ?: e}"
                return Outcome(-1, msg, "error: $msg")
            }
        }

        val timeout = (args?.optInt("timeout_seconds", 120) ?: 120).coerceIn(1, 1800)
        val result: ShellSession.Result = termux.aiShell.run(command, timeoutMs = timeout * 1000L)
        return Outcome(result.exitCode, result.note, format(result))
    }

    private fun format(r: ShellSession.Result): String = buildString {
        append("exit_code: ").append(r.exitCode).append('\n')
        r.note?.let { append("note: ").append(it).append('\n') }
        append("output:\n")
        append(trim(r.output).ifEmpty { "(no output)" })
    }

    /** Menyisakan awal dan akhir output bila terlalu panjang. */
    private fun trim(text: String, limit: Int = 16_000): String {
        if (text.length <= limit) return text
        val head = text.take(limit / 4)
        val tail = text.takeLast(limit - head.length)
        return "$head\n[... ${text.length - limit} characters omitted ...]\n$tail"
    }

    companion object { const val NAME = "run_shell" }
}
