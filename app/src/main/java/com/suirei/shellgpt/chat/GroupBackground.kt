package com.suirei.shellgpt.chat

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.suirei.shellgpt.MainActivity
import com.suirei.shellgpt.R
import com.suirei.shellgpt.auth.EncryptedSiwcTokenStore
import com.suirei.shellgpt.auth.SiwcAuthRepository
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** Permintaan membuka obrolan grup dari notifikasi, diambil layar saat aplikasi tampil. */
object GroupNav {
    @Volatile var openRequested: Boolean = false
}

/** Status tampilan aplikasi untuk seluruh proses: pekerjaan latar belakang tidak jalan saat aplikasi terbuka. */
object AppVisibility {
    @Volatile var foreground: Boolean = false
}

/** Id obrolan grup dan aturan bersama antara layar dan pekerjaan latar belakang. */
object GroupRules {
    const val ID = "group"
    /** Obrolan grup direset setiap 7 hari. */
    const val LIFETIME = 7L * 24 * 60 * 60 * 1000
    /** Paling banyak topik spontan berturut-turut tanpa tanggapan pengguna. */
    const val MAX_UNANSWERED = 3
    /** Pengaman rangkaian pesan AI beruntun. */
    const val SAFETY_CAP = 20
    /** Di latar belakang, satu rangkaian lebih pendek supaya hemat kuota. */
    const val BACKGROUND_CAP = 6

    /** Jam tenang: tidak ada pesan latar belakang (dan notifikasi) antara 23.00 sampai 06.59. */
    fun quietHours(now: Calendar = Calendar.getInstance()): Boolean {
        val h = now.get(Calendar.HOUR_OF_DAY)
        return h >= 23 || h < 7
    }

    fun timeOfDay(): String {
        val c = Calendar.getInstance()
        val part = when (c.get(Calendar.HOUR_OF_DAY)) {
            in 0..3 -> "dini hari"
            in 4..10 -> "pagi"
            in 11..14 -> "siang"
            in 15..17 -> "sore"
            else -> "malam"
        }
        val locale = Locale("id", "ID")
        val day = java.text.SimpleDateFormat("EEEE", locale).format(c.time)
        val date = java.text.SimpleDateFormat("d MMMM yyyy", locale).format(c.time)
        val clock = java.text.SimpleDateFormat("HH.mm", locale).format(c.time)
        val zone = java.util.TimeZone.getDefault().getDisplayName(false, java.util.TimeZone.SHORT, locale)
        return "$day $part, $date, jam $clock $zone"
    }

    fun firstName(name: String): String =
        name.trim().split(" ").firstOrNull()?.takeIf { it.isNotBlank() && name != "Akun ChatGPT" } ?: "Pengguna"
}

/** Menjadwalkan obrolan grup di latar belakang pada waktu acak. */
object GroupScheduler {
    private const val WORK = "group-chat-background"

    /** Jeda acak sebelum percobaan berikutnya. */
    private fun randomDelayMinutes() = Random.nextLong(25, 120)

    /** Menjadwalkan bila belum ada jadwal (dipanggil saat aplikasi dibuka). */
    fun ensure(context: Context) = enqueue(context, ExistingWorkPolicy.KEEP)

    /** Jadwal berikutnya, dipanggil di akhir setiap pekerjaan. */
    fun next(context: Context) = enqueue(context, ExistingWorkPolicy.APPEND_OR_REPLACE)

    fun cancel(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
    }

    private fun enqueue(context: Context, policy: ExistingWorkPolicy) {
        val request = OneTimeWorkRequestBuilder<GroupChatWorker>()
            .setInitialDelay(randomDelayMinutes(), TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, policy, request)
    }
}

/**
 * Saat aplikasi tertutup, ChatGPT atau Groq sesekali memulai obrolan di grup, lalu yang lain boleh
 * menanggapi. Pesan disimpan ke obrolan grup dan diberitahukan lewat notifikasi.
 */
class GroupChatWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val groq = GroqStore(applicationContext)
        if (!groq.backgroundEnabled) return Result.success()
        try {
            if (shouldRun(groq)) talk(groq)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            // Gagal (jaringan, sesi, kuota): coba lagi di jadwal berikutnya.
        } finally {
            if (groq.backgroundEnabled) GroupScheduler.next(applicationContext)
        }
        return Result.success()
    }

    private fun shouldRun(groq: GroqStore): Boolean {
        if (AppVisibility.foreground) return false              // layar yang mengurus saat aplikasi terbuka
        if (GroupRules.quietHours()) return false
        if (groq.unanswered >= GroupRules.MAX_UNANSWERED) return false
        if (groq.groupStarted == 0L) return false               // pengguna belum pernah memakai grup
        return EncryptedSiwcTokenStore(applicationContext).siwcAccessToken().isNotBlank() &&
            ModelCache(applicationContext).selected.isNotBlank()
    }

    private suspend fun talk(groq: GroqStore) {
        val ctx = applicationContext
        val tokens = EncryptedSiwcTokenStore(ctx)
        val auth = SiwcAuthRepository(tokens, appName = "ShellGPT")
        val chat = ChatRepository(tokens) { auth.refreshSession() }
        val model = ModelCache(ctx).selected
        val user = GroupRules.firstName(tokens.accountName())
        val chats = ChatStore(ctx)

        var all = chats.load()
        // Reset mingguan, sama seperti di layar.
        val now = System.currentTimeMillis()
        if (groq.groupStarted != 0L && now - groq.groupStarted >= GroupRules.LIFETIME) {
            all = all.filter { it.id != GroupRules.ID }
            groq.groupStarted = now
        }
        var messages = all.firstOrNull { it.id == GroupRules.ID }?.messages.orEmpty()
        val fresh = mutableListOf<Message>()

        fun save() {
            val latest = chats.load().filter { it.id != GroupRules.ID }
            chats.save(listOf(Conversation(GroupRules.ID, "Obrolan grup", messages, System.currentTimeMillis())) + latest)
        }

        var groqOnline = groq.apiKey.isNotBlank() && groq.model.isNotBlank()
        var speaker = if (groqOnline && Random.nextBoolean()) Speaker.GROQ else Speaker.CHATGPT
        val opener = Persona.opener(
            user = user,
            other = if (speaker == Speaker.CHATGPT) "Groq" else "ChatGPT",
            topic = Persona.TOPICS.random(),
            time = GroupRules.timeOfDay()
        )
        var mustReply = false
        var spoke = 0
        var passes = 0
        while (spoke < GroupRules.BACKGROUND_CAP) {
            val other = if (speaker == Speaker.CHATGPT) Speaker.GROQ else Speaker.CHATGPT
            val nudge = when {
                spoke == 0 && passes == 0 -> opener
                mustReply -> Persona.yourTurn(GroupTranscript.name(other))
                else -> null
            }
            val reply = ReplyFilter(user)
            val ok = if (speaker == Speaker.CHATGPT) {
                val input = JSONArray()
                GroupTranscript.build(messages, Speaker.CHATGPT, user).forEach { (mine, t) ->
                    input.put(JSONObject().put("role", if (mine) "assistant" else "user").put("content", t))
                }
                nudge?.let { input.put(JSONObject().put("role", "user").put("content", it)) }
                chat.turn(model, Persona.chatgptGroup(user), input, null) { reply.add(it) }
                true
            } else {
                val turns = (GroupTranscript.build(messages, Speaker.GROQ, user)
                    .map { (mine, t) -> GroqClient.Turn(if (mine) "assistant" else "user", t) } +
                    listOfNotNull(nudge?.let { GroqClient.Turn("user", it) }))
                    .dropWhile { it.role == "assistant" }
                try {
                    GroqClient(groq.apiKey).stream(groq.model, Persona.groq(user), turns) { reply.add(it) }
                    true
                } catch (e: GroqLimitException) {
                    groqOnline = false
                    false
                }
            }

            if (!ok || reply.isPass) {
                passes++
                if (spoke > 0 || passes >= 2) break
            } else {
                val m = Message(fromUser = false, text = reply.text.trim(), speaker = speaker, to = reply.to)
                messages = messages + m
                fresh += m
                spoke++
                passes = 0
                save()
            }
            if (other == Speaker.GROQ && !groqOnline) break
            mustReply = ok && !reply.isPass && reply.to == other
            speaker = other
        }

        if (fresh.isNotEmpty()) {
            groq.unanswered = groq.unanswered + 1
            notify(fresh)
        }
    }

    private fun notify(fresh: List<Message>) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = ctx.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, "Obrolan grup", NotificationManager.IMPORTANCE_DEFAULT).apply {
                    description = "Pesan dari ChatGPT dan Groq di obrolan grup"
                }
            )
        }
        val open = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).putExtra(MainActivity.EXTRA_OPEN_GROUP, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val lines = fresh.map { "${GroupTranscript.name(it.speaker)}: ${it.text.lineSequence().first()}" }
        val style = NotificationCompat.InboxStyle().also { s -> lines.takeLast(6).forEach { s.addLine(it) } }
        val notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("Obrolan grup")
            .setContentText(lines.last())
            .setStyle(style)
            .setNumber(fresh.size)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(NOTIFICATION_ID, notification) }
    }

    companion object {
        const val CHANNEL = "group_chat"
        const val NOTIFICATION_ID = 4201
    }
}
