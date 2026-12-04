package com.floatcalc

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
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
import android.widget.Toast

/**
 * Full calculator. Floating is handled by [Floater]: the float button (or leaving the app, if
 * "Float when I leave" is on) uses an OS bubble, the overlay window, a freeform window or
 * picture-in-picture, whichever is chosen/available. The activity is also resizable, so if
 * RedMagic's own small window ever allows it, that works too.
 */
class MainActivity : Activity() {

    companion object {
        const val EXTRA_START_FLOATING = "start_floating"
        private const val REQ_NOTIF = 10
    }

    private lateinit var normalLayout: LinearLayout
    private lateinit var topBar: LinearLayout
    private var panel: CalculatorPanel? = null
    private var panelCompact: Boolean? = null

    private lateinit var pipLayout: LinearLayout
    private lateinit var pipEquation: TextView
    private lateinit var pipResult: TextView

    /** Set when we open another screen ourselves, so it doesn't count as "leaving the app". */
    private var leavingOnPurpose = false
    private var floatAfterNotifPermission = false
    private var waitingForSetup = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CalculatorState.load(this)

        val root = FrameLayout(this).apply { setBackgroundColor(Palette.BG) }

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
        topBar.addView(iconButton(R.drawable.ic_float, getString(R.string.float_button), 48) { floatNow() })
        lateinit var more: android.widget.ImageView
        more = iconButton(R.drawable.ic_more, "More options", 48) { showMenu(more) }
        topBar.addView(more)
        normalLayout.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))

        // Picture-in-picture shows only the display (Android doesn't pass taps into PiP on phones).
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
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.getBooleanExtra(EXTRA_START_FLOATING, false)) {
            intent.removeExtra(EXTRA_START_FLOATING)
            floatNow()
        }
        // Text shared to Float Calc (e.g. a number from another app) becomes the calculation.
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            val cleaned = text.replace(",", "").filter { it.isDigit() || it in ".+-−×÷*/()%" }
                .replace('-', '−').replace('*', '×').replace('/', '÷')
            if (cleaned.isNotEmpty()) {
                CalculatorState.input.restore(cleaned.take(CalculatorInput.MAX_LEN), false, "")
                CalculatorState.save(this)
                panel?.refresh()
            }
            intent.action = Intent.ACTION_MAIN
        }
    }

    override fun onResume() {
        super.onResume()
        leavingOnPurpose = false
        panel?.refresh()
        updatePipParams()
        if (waitingForSetup) {
            waitingForSetup = false
            if (Floater.quickMode(this) != null) floatNow()
        }
    }

    // ------------------------------------------------------------ window size

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        adaptToWindowSize(newConfig)
    }

    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean, newConfig: Configuration) {
        super.onMultiWindowModeChanged(isInMultiWindowMode, newConfig)
        adaptToWindowSize(newConfig)
    }

    private fun adaptToWindowSize(config: Configuration) {
        val compact = config.screenWidthDp < 360 || config.screenHeightDp < 560
        topBar.visibility = if (config.screenHeightDp < 460 || isInMultiWindowMode) View.GONE else View.VISIBLE
        if (compact != panelCompact) {
            panel?.let { normalLayout.removeView(it) }
            val p = CalculatorPanel(this, compact)
            normalLayout.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            panel = p
            panelCompact = compact
        }
    }

    // ------------------------------------------------------------ floating

    /** Float button / shortcut / tile: float now, asking for whatever is missing. */
    private fun floatNow() {
        when (Floater.mode(this)) {
            Floater.Mode.AUTO -> when {
                Floater.bubbleReady(this) -> floatAsBubble(fallbackToOverlay = true)
                Floater.overlayAllowed(this) -> floatAsOverlay()
                else -> showSetupChoices()
            }
            Floater.Mode.BUBBLE -> when {
                Build.VERSION.SDK_INT < 30 -> info(R.string.bubble_unsupported)
                !Floater.notificationsAllowed(this) -> requestNotificationsThenFloat()
                !Floater.bubblesSupported(this) || !Floater.bubblesAllowedForApp(this) -> askToAllowBubbles()
                else -> floatAsBubble(fallbackToOverlay = false)
            }
            Floater.Mode.OVERLAY ->
                if (Floater.overlayAllowed(this)) floatAsOverlay() else askForOverlay()
            Floater.Mode.FREEFORM ->
                if (Floater.freeformSupported(this)) {
                    if (Floater.openFreeform(this)) moveTaskToBack(true) else info(R.string.freeform_failed)
                } else explainFreeform()
            Floater.Mode.PIP -> when {
                !Floater.pipSupported(this) -> info(R.string.pip_unsupported)
                !Floater.pipAllowed(this) -> askToAllowPip()
                else -> enterPip()
            }
        }
    }

    private fun floatAsBubble(fallbackToOverlay: Boolean) {
        Floater.showBubble(this, expand = false) { ok ->
            when {
                ok -> moveTaskToBack(true)
                fallbackToOverlay && Floater.overlayAllowed(this) -> { Floater.hideBubble(this); floatAsOverlay() }
                else -> { Floater.hideBubble(this); bubbleDidNotAppear() }
            }
        }
    }

    private fun floatAsOverlay() {
        Floater.startOverlay(this, minimized = false)
        moveTaskToBack(true)
    }

    private fun enterPip() {
        runCatching { enterPictureInPictureMode(pipParams(autoEnter = false)) }
            .onFailure { askToAllowPip() }
    }

    /** Leaving the app (Home / recents) floats it automatically, like a native PiP app. */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (leavingOnPurpose || !Floater.floatOnLeave(this) || isInMultiWindowMode || Floater.isFloating(this)) return
        when (Floater.quickMode(this)) {
            Floater.Mode.BUBBLE -> Floater.showBubble(applicationContext, expand = false) { ok ->
                if (!ok) {
                    Floater.hideBubble(applicationContext)
                    if (Floater.mode(applicationContext) == Floater.Mode.AUTO && Floater.overlayAllowed(applicationContext)) {
                        Floater.startOverlay(applicationContext, minimized = true)
                    }
                }
            }
            Floater.Mode.OVERLAY -> Floater.startOverlay(applicationContext, minimized = true)
            Floater.Mode.PIP -> if (Build.VERSION.SDK_INT < 31) runCatching { enterPictureInPictureMode(pipParams(false)) }
            else -> {}
        }
    }

    // ------------------------------------------------------------ picture-in-picture

    private fun pipParams(autoEnter: Boolean): PictureInPictureParams {
        val b = PictureInPictureParams.Builder().setAspectRatio(Rational(2, 1))
        if (Build.VERSION.SDK_INT >= 31) {
            b.setAutoEnterEnabled(autoEnter)
            b.setSeamlessResizeEnabled(false)
        }
        return b.build()
    }

    /** On Android 12+ the OS enters PiP itself on the Home gesture, if PiP is the chosen method. */
    private fun updatePipParams() {
        if (!Floater.pipSupported(this)) return
        val auto = Floater.floatOnLeave(this) && Floater.quickMode(this) == Floater.Mode.PIP && !Floater.isFloating(this)
        runCatching { setPictureInPictureParams(pipParams(auto)) }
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
                preview.startsWith("= ") -> {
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

    // ------------------------------------------------------------ setup prompts

    private fun openSettings(vararg intents: Intent) {
        leavingOnPurpose = true
        waitingForSetup = true
        for (i in intents) {
            try {
                startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NO_USER_ACTION))
                return
            } catch (e: ActivityNotFoundException) { /* try the next one */ } catch (e: SecurityException) { }
        }
        waitingForSetup = false
        Toast.makeText(this, R.string.settings_not_found, Toast.LENGTH_LONG).show()
    }

    private fun appDetails() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))

    private fun info(msg: Int) {
        AlertDialog.Builder(this).setMessage(msg).setPositiveButton(android.R.string.ok, null).show()
    }

    private fun showSetupChoices() {
        val b = AlertDialog.Builder(this)
            .setTitle(R.string.setup_title)
            .setMessage(R.string.setup_message)
            .setNegativeButton(R.string.setup_overlay) { _, _ -> askForOverlay() }
        if (Build.VERSION.SDK_INT >= 30) {
            b.setPositiveButton(R.string.setup_bubbles) { _, _ ->
                if (!Floater.notificationsAllowed(this)) requestNotificationsThenFloat() else askToAllowBubbles()
            }
        }
        if (Floater.pipSupported(this)) {
            b.setNeutralButton(R.string.setup_pip) { _, _ ->
                Floater.setMode(this, Floater.Mode.PIP)
                if (Floater.pipAllowed(this)) enterPip() else askToAllowPip()
            }
        }
        b.show()
    }

    private fun requestNotificationsThenFloat() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("asked_notif", false)
        ) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notif", true).apply()
            floatAfterNotifPermission = true
            leavingOnPurpose = true
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
        } else {
            // Already refused once: Android won't ask again, so go to the app's notification settings.
            AlertDialog.Builder(this)
                .setTitle(R.string.notif_needed_title)
                .setMessage(R.string.notif_needed_message)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    openSettings(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName), appDetails())
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF && floatAfterNotifPermission) {
            floatAfterNotifPermission = false
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
                if (Floater.bubblesSupported(this) && Floater.bubblesAllowedForApp(this)) floatNow() else askToAllowBubbles()
            }
        }
    }

    private fun askToAllowBubbles() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bubbles_title)
            .setMessage(R.string.bubbles_message)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                if (Build.VERSION.SDK_INT >= 30) {
                    openSettings(
                        Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    )
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun bubbleDidNotAppear() {
        AlertDialog.Builder(this)
            .setTitle(R.string.bubble_failed_title)
            .setMessage(R.string.bubble_failed_message)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                openSettings(
                    Intent(Settings.ACTION_APP_NOTIFICATION_BUBBLE_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName),
                    appDetails()
                )
            }
            .setNeutralButton(R.string.use_overlay_instead) { _, _ ->
                Floater.setMode(this, Floater.Mode.OVERLAY)
                floatNow()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun askForOverlay() {
        if (Floater.overlayAllowed(this)) { floatAsOverlay(); return }
        AlertDialog.Builder(this)
            .setTitle(R.string.perm_title)
            .setMessage(R.string.perm_message)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                openSettings(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")), appDetails())
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun askToAllowPip() {
        AlertDialog.Builder(this)
            .setTitle(R.string.pip_title)
            .setMessage(R.string.pip_message)
            .setPositiveButton(R.string.open_settings) { _, _ ->
                openSettings(
                    Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS", Uri.parse("package:$packageName")),
                    Intent("android.settings.PICTURE_IN_PICTURE_SETTINGS"),
                    appDetails()
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun explainFreeform() {
        AlertDialog.Builder(this)
            .setTitle(R.string.freeform_title)
            .setMessage(R.string.freeform_message)
            .setPositiveButton(R.string.open_developer_options) { _, _ ->
                openSettings(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS), Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    // ------------------------------------------------------------ menu

    private fun showMenu(anchor: View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, R.string.menu_mode)
        menu.menu.add(0, 2, 1, R.string.menu_float_on_leave).apply {
            isCheckable = true
            isChecked = Floater.floatOnLeave(this@MainActivity)
        }
        menu.menu.add(0, 3, 2, R.string.menu_check)
        menu.menu.add(0, 4, 3, R.string.menu_battery)
        if (Build.VERSION.SDK_INT >= 33) menu.menu.add(0, 5, 4, R.string.menu_add_tile)
        menu.menu.add(0, 6, 5, R.string.menu_tips)
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> chooseMode()
                2 -> {
                    Floater.setFloatOnLeave(this, !Floater.floatOnLeave(this))
                    updatePipParams()
                }
                3 -> showSupportReport()
                4 -> requestUnrestrictedBattery()
                5 -> addQuickSettingsTile()
                6 -> info(R.string.tips_message)
            }
            true
        }
        menu.show()
    }

    private fun chooseMode() {
        val modes = Floater.Mode.values()
        val labels = arrayOf(
            getString(R.string.mode_auto), getString(R.string.mode_bubble), getString(R.string.mode_overlay),
            getString(R.string.mode_freeform), getString(R.string.mode_pip)
        )
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_mode)
            .setSingleChoiceItems(labels, modes.indexOf(Floater.mode(this))) { d, which ->
                Floater.setMode(this, modes[which])
                updatePipParams()
                d.dismiss()
            }
            .show()
    }

    private fun showSupportReport() {
        val report = Floater.report(this)
        AlertDialog.Builder(this)
            .setTitle(R.string.menu_check)
            .setMessage(report)
            .setPositiveButton(R.string.copy_report) { _, _ ->
                getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Float Calc support", report))
                if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton(R.string.test_bubble) { _, _ ->
                if (Build.VERSION.SDK_INT < 30) { info(R.string.bubble_unsupported); return@setNeutralButton }
                if (!Floater.notificationsAllowed(this)) { requestNotificationsThenFloat(); return@setNeutralButton }
                Floater.showBubble(this, expand = true) { ok ->
                    Toast.makeText(this, if (ok) R.string.test_bubble_ok else R.string.test_bubble_fail, Toast.LENGTH_LONG).show()
                    if (!ok) Floater.hideBubble(this)
                }
            }
            .setNegativeButton(android.R.string.ok, null)
            .show()
    }

    @android.annotation.SuppressLint("BatteryLife")
    private fun requestUnrestrictedBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, R.string.battery_already, Toast.LENGTH_SHORT).show()
            return
        }
        openSettings(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        )
        waitingForSetup = false
    }

    private fun addQuickSettingsTile() {
        if (Build.VERSION.SDK_INT < 33) return
        getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(this, CalculatorTileService::class.java),
            getString(R.string.tile_label),
            Icon.createWithResource(this, R.drawable.ic_calc),
            mainExecutor
        ) { result ->
            val msg = when (result) {
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> R.string.tile_added
                StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> R.string.tile_already
                else -> null
            }
            msg?.let { Toast.makeText(this, it, Toast.LENGTH_SHORT).show() }
        }
    }
}
