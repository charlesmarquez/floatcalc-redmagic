package com.floatcalc

import android.app.Activity
import android.os.Build
import android.os.Bundle
import android.view.WindowInsets

/** Just the calculator, sized for small windows. Used inside OS-managed floating windows. */
open class CompactCalcActivity : Activity() {
    private lateinit var panel: CalculatorPanel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CalculatorState.load(this)
        panel = CalculatorPanel(this, compact = true)
        panel.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(v.dp(6) + b.left, v.dp(3) + b.top, v.dp(6) + b.right, v.dp(6) + b.bottom)
            }
            insets
        }
        setContentView(panel)
    }

    override fun onResume() {
        super.onResume()
        panel.refresh()
    }
}

/** Shown inside an Android bubble (the OS draws the floating window around it). */
class BubbleActivity : CompactCalcActivity()

/** Launched into a freeform window with ActivityOptions.setLaunchBounds. */
class WindowActivity : CompactCalcActivity()
