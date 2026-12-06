import java.net.URI
import java.security.MessageDigest

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Bootstrap Termux (113 MB) tidak disimpan di Git: diunduh dari GitHub Releases saat build
// dan diverifikasi SHA-256. Untuk build tanpa internet, taruh file ZIP-nya di
// bootstrap/bootstrap-aarch64.zip (diabaikan Git). Ganti tag dan SHA-256 saat bootstrap diperbarui.
val bootstrapTag = "bootstrap-20261206-1440"
val bootstrapSha256 = "d4788d063b711e00f0c81c7d467459a2bfca5b7022f83273db0c0a5da5a8647d"
val bootstrapAssets = layout.buildDirectory.dir("generated/bootstrap-assets")

val downloadBootstrap by tasks.registering {
    description = "Mengunduh bootstrap Termux ShellGPT dan memverifikasi SHA-256."
    val outDir = bootstrapAssets
    val localZip = rootProject.file("bootstrap/bootstrap-aarch64.zip")
    val tag = bootstrapTag
    val expected = bootstrapSha256
    inputs.property("sha256", expected)
    outputs.dir(outDir)
    doLast {
        fun sha(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { s ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    val n = s.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
        val dir = outDir.get().asFile.apply { mkdirs() }
        val zip = File(dir, "bootstrap-aarch64.zip")
        if (!zip.isFile || sha(zip) != expected) {
            if (localZip.isFile) {
                logger.lifecycle("Memakai $localZip")
                localZip.copyTo(zip, overwrite = true)
            } else {
                val url = "https://github.com/RyouRey/ShellGPT-New/releases/download/$tag/bootstrap-aarch64.zip"
                logger.lifecycle("Mengunduh $url")
                URI(url).toURL().openStream().use { input -> zip.outputStream().use { input.copyTo(it) } }
            }
            val got = sha(zip)
            if (got != expected) {
                zip.delete()
                throw GradleException("SHA-256 bootstrap tidak cocok: $got (seharusnya $expected)")
            }
        }
        File(dir, "bootstrap-aarch64.zip.sha256").writeText("$expected  bootstrap-aarch64.zip\n")
    }
}
android {
    namespace = "com.suirei.shellgpt"
    compileSdk = 35
    defaultConfig {
        applicationId = "com.suirei.shellgpt"
        minSdk = 26
        // Android 10+ melarang aplikasi dengan targetSdk >= 29 menjalankan program dari folder
        // datanya sendiri; Termux internal (bash, apt, pkg) membutuhkannya. Sama seperti Termux.
        targetSdk = 28
        versionCode = 3
        versionName = "0.3.0"
    }
    sourceSets["main"].assets.srcDir(bootstrapAssets)
    lint { disable += setOf("ExpiredTargetSdkVersion", "OldTargetApi") }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    packaging { resources.excludes += "META-INF/versions/9/OSGI-INF/MANIFEST.MF" }
}


dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.nimbusds:nimbus-jose-jwt:9.40")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
}

// preBuild dibuat plugin Android; daftarkan ketergantungan begitu task itu ada.
tasks.matching { it.name == "preBuild" }.configureEach { dependsOn(downloadBootstrap) }
