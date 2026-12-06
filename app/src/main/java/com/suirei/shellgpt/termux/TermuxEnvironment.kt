package com.suirei.shellgpt.termux

import android.content.Context
import java.io.File

/**
 * Satu sumber path dan environment Termux internal ShellGPT.
 * Bootstrap dibangun untuk /data/data/<package>/files/usr, jadi path di sini harus sama persis.
 */
class TermuxEnvironment(context: Context) {
    private val app = context.applicationContext
    val packageName: String = app.packageName
    /** Path files dari Android (biasanya /data/user/0/<package>/files). */
    val appFilesDir: File = app.filesDir
    val expectedFilesPath = "/data/data/$packageName/files"
    /**
     * Semua path Termux memakai bentuk /data/data/..., sama dengan yang tertanam di bootstrap
     * (seperti aplikasi Termux). Untuk pengguna utama, ini folder yang sama dengan [appFilesDir].
     */
    val filesDir = File(expectedFilesPath)
    val prefix = File(filesDir, "usr")
    val home = File(filesDir, "home")
    val tmp = File(prefix, "tmp")
    val bash = File(prefix, "bin/bash")

    /** Environment untuk setiap proses Termux (bash, second stage). */
    fun environment(): Map<String, String> {
        val p = prefix.absolutePath
        val env = linkedMapOf(
            "HOME" to home.absolutePath,
            "PREFIX" to p,
            "TMPDIR" to tmp.absolutePath,
            "PATH" to "$p/bin",
            "SHELL" to bash.absolutePath,
            "PWD" to home.absolutePath,
            "LANG" to "en_US.UTF-8",
            "TERM" to "dumb",
            "TERMUX_APP__PACKAGE_NAME" to packageName,
            "TERMUX__ROOTFS" to filesDir.absolutePath,
            "TERMUX__PREFIX" to p,
            "TERMUX__HOME" to home.absolutePath,
            "TERMUX_PREFIX" to p,
            // Repo ShellGPT tidak memakai rotasi mirror Termux.
            "TERMUX_PKG_NO_MIRROR_SELECT" to "1",
            "DEBIAN_FRONTEND" to "noninteractive",
        )
        for (name in listOf(
            "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_ART_ROOT", "ANDROID_I18N_ROOT", "ANDROID_TZDATA_ROOT",
            "ANDROID_RUNTIME_ROOT", "BOOTCLASSPATH", "DEX2OATBOOTCLASSPATH", "SYSTEMSERVERCLASSPATH",
            "EXTERNAL_STORAGE", "ANDROID_STORAGE", "ANDROID_ASSETS"
        )) System.getenv(name)?.let { env[name] = it }
        // termux-exec: memperbaiki shebang dan eksekusi program, seperti di aplikasi Termux.
        listOf("lib/libtermux-exec-ld-preload.so", "lib/libtermux-exec.so")
            .map { File(prefix, it) }.firstOrNull { it.isFile }
            ?.let { env["LD_PRELOAD"] = it.absolutePath }
        return env
    }
}
