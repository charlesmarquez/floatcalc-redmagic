package com.floatcalc

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Invisible launcher used by the home-screen shortcut and the Quick Settings tile.
 * Floats the calculator with the best method that's ready; if something needs the
 * user's permission first, it opens the app to ask.
 *
 * Bubbles: Android 15 drops a bubble's content if the bubble expands while this activity's own
 * opening transition is still running ("launching TaskView in the wrong transition"), so the
 * bubble is only posted once that transition has finished.
 */
class FloatLauncherActivity : Activity() {
    private var bubblePending = false
    private var bubblePosted = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (Floater.quickMode(this)) {
            Floater.Mode.BUBBLE -> {
                bubblePending = true
                // Safety net in case the enter-animation callback never arrives.
                window.decorView.postDelayed({ postBubble() }, 1500)
            }
            Floater.Mode.OVERLAY -> { Floater.startOverlay(this, minimized = false); finish() }
            Floater.Mode.FREEFORM -> { Floater.openFreeform(this); finish() }
            else -> { openAppToSetUp(); finish() }   // PiP needs the full app on screen
        }
    }

    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        if (bubblePending) window.decorView.postDelayed({ postBubble() }, 150)
    }

    private fun postBubble() {
        if (bubblePosted || isFinishing) return
        bubblePosted = true
        Floater.showBubble(this, expand = true) { ok ->
            if (!ok) {
                Floater.hideBubble(this)
                if (Floater.mode(this) == Floater.Mode.AUTO && Floater.overlayAllowed(this)) {
                    Floater.startOverlay(this, minimized = false)
                } else openAppToSetUp()
            }
            finish()
            overridePendingTransition(0, 0)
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
