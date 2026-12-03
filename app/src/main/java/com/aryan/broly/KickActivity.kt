package com.aryan.broly

import android.app.Activity

/** Invisible, instant activity used to (re)start the "Hey Broly" listener from the background. */
class KickActivity : Activity() {
    override fun onResume() {
        super.onResume()
        if (Prefs.wakeEnabled && !BrolyService.running) BrolyService.start(this)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }
}
