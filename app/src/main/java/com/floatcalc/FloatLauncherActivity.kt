package com.floatcalc

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible launcher used by the home-screen shortcut and the Quick Settings tile.
 * Floats the calculator with the best method that's ready; if something needs the
 * user's permission first, it opens the app to ask.
 */
class FloatLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (Floater.quickMode(this)) {
            Floater.Mode.BUBBLE -> Floater.showBubble(this, expand = true) { ok ->
                if (!ok && Floater.mode(this) == Floater.Mode.AUTO && Floater.overlayAllowed(this)) {
                    Floater.hideBubble(this)
                    Floater.startOverlay(this, minimized = false)
                } else if (!ok) {
                    Floater.hideBubble(this)
                    openAppToSetUp()
                }
                finish()
            }
            Floater.Mode.OVERLAY -> { Floater.startOverlay(this, minimized = false); finish() }
            Floater.Mode.FREEFORM -> { Floater.openFreeform(this); finish() }
            else -> { openAppToSetUp(); finish() }   // PiP needs the full app on screen
        }
    }

    private fun openAppToSetUp() {
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_START_FLOATING, true)
        )
    }
}
