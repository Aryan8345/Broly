package com.aryan.broly

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.aryan.broly.ui.BrolyRoot
import com.aryan.broly.ui.BrolyTheme

class MainActivity : ComponentActivity() {

    companion object {
        const val EXTRA_LISTEN = "listen"
    }

    /** Bumped on every resume so permission states refresh after returning from Settings. */
    private var resumeTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BrolyTheme {
                BrolyRoot(resumeTick)
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
        // Android only lets a microphone service start while the app is on screen,
        // so (re)start always-listening whenever Broly is opened.
        if (Prefs.wakeEnabled && Perms.mic(this) && !BrolyService.running) {
            BrolyService.start(this)
        }
    }

    private fun handle(intent: Intent?) {
        if (intent == null) return
        val wantsListen = intent.getBooleanExtra(EXTRA_LISTEN, false) || intent.action == Intent.ACTION_ASSIST
        if (wantsListen && Perms.mic(this)) {
            intent.removeExtra(EXTRA_LISTEN)
            intent.action = Intent.ACTION_MAIN
            BrolyService.start(this, BrolyService.ACTION_LISTEN)
        }
    }
}
