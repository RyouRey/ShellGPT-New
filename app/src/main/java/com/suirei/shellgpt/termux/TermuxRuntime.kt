package com.suirei.shellgpt.termux

import android.content.Context

/**
 * Satu lingkungan Termux untuk seluruh aplikasi, dengan dua sesi bash terpisah:
 * [shell] untuk Terminal manual dan [aiShell] untuk perintah dari ChatGPT.
 * Keduanya memakai prefix dan home yang sama, tetapi direktori kerja dan variabelnya terpisah.
 */
class TermuxRuntime private constructor(context: Context) {
    val env = TermuxEnvironment(context)
    val installer = BootstrapInstaller(context, env)
    val shell = ShellSession(env)
    val aiShell = ShellSession(env)

    companion object {
        @Volatile
        private var instance: TermuxRuntime? = null

        fun get(context: Context): TermuxRuntime =
            instance ?: synchronized(this) {
                instance ?: TermuxRuntime(context.applicationContext).also { instance = it }
            }
    }
}
