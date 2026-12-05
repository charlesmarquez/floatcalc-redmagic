package com.floatcalc

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible launcher used by the home-screen shortcut and the Quick Settings tile.
 * Floats the calculator with the best method that's ready; if something needs the
 * user's permission first, it opens the app to ask.
 *
 * Bubbles are posted collapsed (tap to open). Auto-expanding them from here races with this
 * activity's own transition, and on Android 15 that leaves the bubble empty
 * ("launching TaskView in the wrong transition") and can block later bubbles until restart.
 */
class FloatLauncherActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (Floater.quickMode(this)) {
            Floater.Mode.BUBBLE -> Floater.showBubble(this, expand = false) { ok ->
                if (!ok) {
                    Floater.hideBubble(this)
                    if (Floater.mode(this) == Floater.Mode.AUTO && Floater.overlayAllowed(this)) {
                        Floater.startOverlay(this, minimized = false)
                    } else openAppToSetUp()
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
