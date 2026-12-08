package com.suirei.shellgpt

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import com.suirei.shellgpt.chat.GroupNav
import com.suirei.shellgpt.ui.ChatScreen
import com.suirei.shellgpt.ui.ShellGptTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        handle(intent)
        setContent { ShellGptTheme { ChatScreen() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    /** Notifikasi obrolan grup membuka grup saat aplikasi tampil. */
    private fun handle(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_GROUP, false) == true) {
            GroupNav.openRequested = true
            intent.removeExtra(EXTRA_OPEN_GROUP)
        }
    }

    companion object {
        const val EXTRA_OPEN_GROUP = "open_group"
    }
}
