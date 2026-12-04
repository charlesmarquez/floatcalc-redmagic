package com.floatcalc

import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.TextUtils
import android.util.Rational
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView

/**
 * The calculator is a normal resizable activity, so the OS window systems handle floating it:
 *
 *  • RedMagic Small Window / floating window / split screen (Android multi-window & freeform):
 *    the activity is resizeable and handles size changes itself, so it can be opened in the
 *    OS's own floating window, and the keypad adapts to whatever size the window is.
 *
 *  • Android picture-in-picture: the app declares PiP support, so it appears in
 *    Settings → Apps → Special app access → Picture-in-picture. When you go Home, the OS shrinks
 *    it into a PiP window that keeps showing your current calculation and result. (Android doesn't
 *    pass taps into PiP windows on phones, so PiP is a pinned result display; tap it and choose
 *    expand to keep typing.)
 */
class MainActivity : Activity() {

    private lateinit var root: FrameLayout
    private lateinit var normalLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private var panel: CalculatorPanel? = null
    private var panelCompact: Boolean? = null

    private lateinit var pipLayout: LinearLayout
    private lateinit var pipEquation: TextView
    private lateinit var pipResult: TextView

    private val prefs by lazy { getSharedPreferences("settings", MODE_PRIVATE) }
    private val autoPip get() = prefs.getBoolean("auto_pip", true)
    private val pipSupported by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CalculatorState.load(this)

        root = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }

        // ---- normal (full screen / floating window / split screen) ----
        normalLayout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(4), dp(6), 0)
        }
        val title = TextView(this).apply {
            text = getString(R.string.app_name)
            setTextColor(Palette.TEXT)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }
        topBar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        lateinit var more: android.widget.ImageView
        more = iconButton(R.drawable.ic_more, "More options", 48) { showMenu(more) }
        topBar.addView(more)
        normalLayout.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))

        // ---- picture-in-picture (display only) ----
        pipLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL or Gravity.END
            setPadding(dp(10), dp(6), dp(10), dp(6))
            visibility = View.GONE
        }
        pipEquation = TextView(this).apply {
            setTextColor(Palette.TEXT_DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        pipResult = TextView(this).apply {
            setTextColor(Palette.TEXT)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setAutoSizeTextTypeUniformWithConfiguration(12, 40, 1, TypedValue.COMPLEX_UNIT_SP)
        }
        pipLayout.addView(pipEquation, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        pipLayout.addView(pipResult, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(normalLayout, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        root.addView(pipLayout, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // targetSdk 35 = edge-to-edge: pad for status/navigation bars and cutouts.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }
        setContentView(root)
        adaptToWindowSize(resources.configuration)
        updatePipParams()
    }

    override fun onResume() {
        super.onResume()
        panel?.refresh()
    }

    // ------------------------------------------------------------ window size

    /**
     * Called for every resize of RedMagic's floating window / split screen (the manifest
     * declares these config changes, so the activity isn't recreated and nothing is lost).
     */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        adaptToWindowSize(newConfig)
    }

    private fun adaptToWindowSize(config: Configuration) {
        val w = config.screenWidthDp
        val h = config.screenHeightDp
        val compact = w < 360 || h < 560
        // In small windows give every pixel to the keypad; the OS window has its own title bar.
        topBar.visibility = if (h < 460 || isInMultiWindowMode) View.GONE else View.VISIBLE
        if (compact != panelCompact) {
            panel?.let { normalLayout.removeView(it) }
            val p = CalculatorPanel(this, compact)
            normalLayout.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            panel = p
            panelCompact = compact
        }
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        adaptToWindowSize(newConfig)
    }

    // ------------------------------------------------------------ picture-in-picture

    private fun pipParams(): PictureInPictureParams {
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(2, 1))
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(autoPip)       // OS shrinks to PiP on the Home gesture
            b.setSeamlessResizeEnabled(false)    // text content, not video
        }
        return b.build()
    }

    private fun updatePipParams() {
        if (pipSupported) runCatching { setPictureInPictureParams(pipParams()) }
    }

    /** Android 8–11: no auto-enter flag, so request PiP when the user presses Home. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < 31 && pipSupported && autoPip && !isInMultiWindowMode) {
            runCatching { enterPictureInPictureMode(pipParams()) }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            val input = CalculatorState.input
            val preview = input.preview()
            when {
                input.justEvaluated -> {
                    pipEquation.text = input.lastEquation
                    pipResult.text = input.displayExpression()
                }
                preview.startsWith("= ") -> {           // mid-calculation: show live result
                    pipEquation.text = input.displayExpression()
                    pipResult.text = preview.removePrefix("= ")
                }
                else -> {
                    pipEquation.text = ""
                    pipResult.text = input.displayExpression()
                }
            }
            normalLayout.visibility = View.GONE
            pipLayout.visibility = View.VISIBLE
        } else {
            pipLayout.visibility = View.GONE
            normalLayout.visibility = View.VISIBLE
            adaptToWindowSize(newConfig)
            panel?.refresh()
        }
    }

    // ------------------------------------------------------------ menu

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        if (pipSupported) {
            menu.menu.add(0, 1, 0, R.string.menu_auto_pip).apply {
                isCheckable = true
                isChecked = autoPip
            }
        }
        menu.menu.add(0, 2, 1, R.string.menu_tips)
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> {
                    prefs.edit().putBoolean("auto_pip", !autoPip).apply()
                    updatePipParams()
                }
                2 -> showTips()
            }
            true
        }
        menu.show()
    }

    private fun showTips() {
        AlertDialog.Builder(this)
            .setTitle(R.string.tips_title)
            .setMessage(R.string.tips_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
