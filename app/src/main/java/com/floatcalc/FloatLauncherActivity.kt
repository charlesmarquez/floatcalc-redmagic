package com.floatcalc

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * Invisible trampoline used by the "Floating calculator" home-screen shortcut
 * (long-press the app icon). Opens the floating window without showing the full app.
 */
class FloatLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Settings.canDrawOverlays(this)) {
            FloatingCalculatorService.start(this)
        } else {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(MainActivity.EXTRA_START_FLOATING, true)
            )
        }
        finish()
    }
}
