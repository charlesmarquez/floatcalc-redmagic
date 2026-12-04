package com.floatcalc

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.StatusBarManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    companion object {
        const val EXTRA_START_FLOATING = "start_floating"
        private const val REQ_NOTIF = 10
    }

    private lateinit var panel: CalculatorPanel
    private var waitingForOverlayPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CalculatorState.load(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Palette.BG)
        }

        val topBar = LinearLayout(this).apply {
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
        topBar.addView(iconButton(R.drawable.ic_float, getString(R.string.float_button), 48) { launchFloating() })
        lateinit var more: android.widget.ImageView
        more = iconButton(R.drawable.ic_more, "More options", 48) { showMenu(more) }
        topBar.addView(more)

        panel = CalculatorPanel(this, compact = false)
        root.addView(topBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(56)))
        root.addView(panel, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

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
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_START_FLOATING, false) == true) {
            intent.removeExtra(EXTRA_START_FLOATING)
            launchFloating()
        }
    }

    override fun onResume() {
        super.onResume()
        panel.refresh()
        if (waitingForOverlayPermission && Settings.canDrawOverlays(this)) {
            waitingForOverlayPermission = false
            startFloating()
        }
    }

    // ------------------------------------------------------------ floating window

    private fun launchFloating() {
        if (Settings.canDrawOverlays(this)) {
            startFloating()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.perm_title)
            .setMessage(R.string.perm_message)
            .setPositiveButton(R.string.perm_open_settings) { _, _ -> openOverlaySettings() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openOverlaySettings() {
        waitingForOverlayPermission = true
        val pkg = Uri.parse("package:$packageName")
        try {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg))
        } catch (e: ActivityNotFoundException) {
            // Some custom ROMs hide the direct page — fall back to the app's info page.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg))
        }
    }

    private fun startFloating() {
        // Ask for notification permission once (Android 13+) so the "running" notification with
        // Show/Close buttons is visible. The floating window works either way.
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !getPreferences(MODE_PRIVATE).getBoolean("asked_notif", false)
        ) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notif", true).apply()
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            return
        }
        FloatingCalculatorService.start(this)
        moveTaskToBack(true)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_NOTIF) startFloating()
    }

    // ------------------------------------------------------------ menu

    private fun showMenu(anchor: android.view.View) {
        val menu = PopupMenu(this, anchor)
        menu.menu.add(0, 1, 0, R.string.menu_battery)
        menu.menu.add(0, 2, 1, R.string.menu_overlay)
        if (Build.VERSION.SDK_INT >= 33) menu.menu.add(0, 3, 2, R.string.menu_add_tile)
        menu.menu.add(0, 4, 3, R.string.menu_tips)
        menu.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> requestUnrestrictedBattery()
                2 -> openOverlaySettings().also { waitingForOverlayPermission = false }
                3 -> addQuickSettingsTile()
                4 -> showTips()
            }
            true
        }
        menu.show()
    }

    @android.annotation.SuppressLint("BatteryLife")
    private fun requestUnrestrictedBattery() {
        val pm = getSystemService(PowerManager::class.java)
        if (pm.isIgnoringBatteryOptimizations(packageName)) {
            Toast.makeText(this, R.string.battery_already, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
        } catch (e: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    private fun addQuickSettingsTile() {
        if (Build.VERSION.SDK_INT < 33) return
        val sbm = getSystemService(StatusBarManager::class.java)
        sbm.requestAddTileService(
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

    private fun showTips() {
        AlertDialog.Builder(this)
            .setTitle(R.string.tips_title)
            .setMessage(R.string.tips_message)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
