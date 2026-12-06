package com.suirei.shellgpt.termux

import android.content.Context

/** Satu instans Termux untuk seluruh aplikasi (layar Terminal dan nanti ChatGPT memakai yang sama). */
class TermuxRuntime private constructor(context: Context) {
    val env = TermuxEnvironment(context)
    val installer = BootstrapInstaller(context, env)
    val shell = ShellSession(env)

    companion object {
        @Volatile
        private var instance: TermuxRuntime? = null

        fun get(context: Context): TermuxRuntime =
            instance ?: synchronized(this) {
                instance ?: TermuxRuntime(context.applicationContext).also { instance = it }
            }
    }
}
