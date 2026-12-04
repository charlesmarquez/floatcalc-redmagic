package com.floatcalc

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.service.quicksettings.TileService
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Shows the calculator as a floating window over any app (including games in RedMagic Game Space).
 * - Drag by the title bar, resize from the bottom-right corner
 * - Minimize to a bubble that snaps to the screen edge; tap the bubble to restore
 * - Opacity toggle, "open full app", close
 * Runs as a foreground service so RedMagic OS doesn't kill it while you're in another app.
 */
class FloatingCalculatorService : Service() {

    companion object {
        const val ACTION_SHOW = "com.floatcalc.SHOW"
        const val ACTION_SHOW_MINIMIZED = "com.floatcalc.SHOW_MINIMIZED"
        const val ACTION_TOGGLE_MINIMIZE = "com.floatcalc.TOGGLE_MINIMIZE"
        const val ACTION_STOP = "com.floatcalc.STOP"
        private const val CHANNEL_ID = "floating_calculator"
        private const val NOTIFICATION_ID = 7

        @Volatile
        var isRunning = false
            private set

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, FloatingCalculatorService::class.java).setAction(ACTION_SHOW))
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, FloatingCalculatorService::class.java))
        }
    }

    private lateinit var wm: WindowManager
    private lateinit var prefs: SharedPreferences
    private lateinit var ui: Context

    private var panelRoot: View? = null
    private var panel: CalculatorPanel? = null
    private lateinit var panelParams: WindowManager.LayoutParams

    private var bubble: View? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams

    private var minimized = false
    private val alphaSteps = floatArrayOf(1f, 0.85f, 0.65f)
    private var alphaIndex = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs = getSharedPreferences("floating_window", MODE_PRIVATE)
        ui = ContextThemeWrapper(this, R.style.AppTheme)
        alphaIndex = prefs.getInt("alpha", 0).coerceIn(alphaSteps.indices)
        isRunning = true
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        when (intent?.action) {
            ACTION_STOP -> { stopSelf(); return START_NOT_STICKY }
            ACTION_SHOW_MINIMIZED -> if (panelRoot == null && bubble == null) {
                minimized = true
                showBubble()
                updateNotification()
            }
            ACTION_TOGGLE_MINIMIZE -> when {
                panelRoot == null && bubble == null -> showPanel()
                minimized -> expand()
                else -> minimize()
            }
            else -> when {
                panelRoot == null && bubble == null -> showPanel()
                minimized -> expand()
            }
        }
        refreshTile()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        savePanelGeometry()
        removeSafely(panelRoot)
        removeSafely(bubble)
        panelRoot = null; bubble = null
        isRunning = false
        refreshTile()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotation / fold / freeform changes: keep windows on screen.
        panelRoot?.let { clampPanel(); wm.updateViewLayout(it, panelParams) }
        bubble?.let { snapBubble(animate = false) }
    }

    // ---------------------------------------------------------------- panel

    private fun overlayType() = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    @SuppressLint("ClickableViewAccessibility")
    private fun showPanel() {
        val screen = screenSize()
        val w = prefs.getInt("w", dp(280)).coerceAtMost(screen.x)
        val h = prefs.getInt("h", dp(430)).coerceAtMost(screen.y)
        panelParams = WindowManager.LayoutParams(
            w, h, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt("x", screen.x - w - dp(12))
            y = prefs.getInt("y", dp(120))
            alpha = alphaSteps[alphaIndex]
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        clampPanel()

        val root = FrameLayout(ui).apply {
            background = roundedBg(Palette.BG, dp(16).toFloat(), dp(1), 0x40FFFFFF)
            clipToOutline = true
        }
        val column = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }

        // Title bar = drag handle
        val titleBar = LinearLayout(ui).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Palette.TITLE_BAR)
            setPadding(dp(10), 0, dp(2), 0)
        }
        val grip = ImageView(ui).apply {
            setImageResource(R.drawable.ic_drag)
            imageTintList = ColorStateList.valueOf(Palette.TEXT_DIM)
        }
        val title = TextView(ui).apply {
            text = getString(R.string.app_name)
            setTextColor(Palette.TEXT_DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setPadding(dp(6), 0, 0, 0)
            maxLines = 1
        }
        titleBar.addView(grip, LinearLayout.LayoutParams(dp(16), dp(16)))
        titleBar.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        titleBar.addView(ui.iconButton(R.drawable.ic_opacity, "Transparency", 34) { cycleAlpha() })
        titleBar.addView(ui.iconButton(R.drawable.ic_open_full, "Open full app", 34) { openFullApp() })
        titleBar.addView(ui.iconButton(R.drawable.ic_minimize, "Minimize", 34) { minimize() })
        titleBar.addView(ui.iconButton(R.drawable.ic_close, "Close", 34) { stopSelf() })
        titleBar.setOnTouchListener(DragListener(
            moveBy = { dx, dy, sx, sy ->
                panelParams.x = sx + dx; panelParams.y = sy + dy
                clampPanel(); panelRoot?.let { wm.updateViewLayout(it, panelParams) }
            },
            origin = { panelParams.x to panelParams.y },
            onRelease = { savePanelGeometry() }
        ))

        val p = CalculatorPanel(ui, compact = true)
        column.addView(titleBar, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(36)))
        column.addView(p, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))

        // Resize handle (bottom-right corner)
        val resize = ImageView(ui).apply {
            setImageResource(R.drawable.ic_resize)
            imageTintList = ColorStateList.valueOf(Palette.TEXT_DIM)
            alpha = 0.7f
            setPadding(dp(4), dp(4), dp(2), dp(2))
            contentDescription = "Resize"
        }
        resize.setOnTouchListener(ResizeListener())
        root.addView(resize, FrameLayout.LayoutParams(dp(24), dp(24), Gravity.BOTTOM or Gravity.END))

        panel = p
        panelRoot = root
        wm.addView(root, panelParams)
        minimized = false
        updateNotification()
    }

    private fun clampPanel() {
        val s = screenSize()
        val minW = dp(200); val minH = dp(280)
        panelParams.width = panelParams.width.coerceIn(minW, maxOf(minW, s.x))
        panelParams.height = panelParams.height.coerceIn(minH, maxOf(minH, s.y))
        panelParams.x = panelParams.x.coerceIn(0, maxOf(0, s.x - panelParams.width))
        // keep at least the title bar reachable
        panelParams.y = panelParams.y.coerceIn(0, maxOf(0, s.y - dp(48)))
    }

    private fun savePanelGeometry() {
        if (!::panelParams.isInitialized) return
        prefs.edit()
            .putInt("x", panelParams.x).putInt("y", panelParams.y)
            .putInt("w", panelParams.width).putInt("h", panelParams.height)
            .putInt("alpha", alphaIndex)
            .apply()
    }

    private fun cycleAlpha() {
        alphaIndex = (alphaIndex + 1) % alphaSteps.size
        panelParams.alpha = alphaSteps[alphaIndex]
        panelRoot?.let { wm.updateViewLayout(it, panelParams) }
        savePanelGeometry()
    }

    private fun openFullApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        stopSelf()
    }

    // ---------------------------------------------------------------- bubble

    private fun minimize() {
        val root = panelRoot ?: return
        savePanelGeometry()
        removeSafely(root)
        panelRoot = null
        minimized = true
        showBubble()
        updateNotification()
    }

    private fun expand() {
        bubble?.let { removeSafely(it) }
        bubble = null
        if (panelRoot == null) showPanel()
        panel?.refresh()
        minimized = false
        updateNotification()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun showBubble() {
        val size = dp(54)
        bubbleParams = WindowManager.LayoutParams(
            size, size, overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            val s = screenSize()
            x = prefs.getInt("bx", if (::panelParams.isInitialized) panelParams.x else s.x)
            y = prefs.getInt("by", if (::panelParams.isInitialized) panelParams.y else dp(160))
        }
        val b = FrameLayout(ui).apply {
            background = roundedBg(Palette.ACCENT, size / 2f, dp(2), 0x55FFFFFF)
            contentDescription = "Open calculator"
            addView(ImageView(ui).apply {
                setImageResource(R.drawable.ic_calc)
                imageTintList = ColorStateList.valueOf(Palette.TEXT)
            }, FrameLayout.LayoutParams(dp(26), dp(26), Gravity.CENTER))
        }
        b.setOnTouchListener(DragListener(
            moveBy = { dx, dy, sx, sy ->
                bubbleParams.x = sx + dx; bubbleParams.y = sy + dy
                bubble?.let { wm.updateViewLayout(it, bubbleParams) }
            },
            origin = { bubbleParams.x to bubbleParams.y },
            onRelease = { snapBubble(animate = true) },
            onTap = { expand() }
        ))
        bubble = b
        wm.addView(b, bubbleParams)
        snapBubble(animate = false)
    }

    private fun snapBubble(animate: Boolean) {
        val b = bubble ?: return
        val s = screenSize()
        val w = bubbleParams.width
        bubbleParams.y = bubbleParams.y.coerceIn(0, maxOf(0, s.y - bubbleParams.height))
        val target = if (bubbleParams.x + w / 2 < s.x / 2) 0 else s.x - w
        if (!animate) {
            bubbleParams.x = target
            wm.updateViewLayout(b, bubbleParams)
            saveBubble()
            return
        }
        ValueAnimator.ofInt(bubbleParams.x, target).apply {
            duration = 220
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                if (b.isAttachedToWindow) {
                    bubbleParams.x = it.animatedValue as Int
                    wm.updateViewLayout(b, bubbleParams)
                }
            }
            doOnEnd { saveBubble() }
            start()
        }
    }

    private fun ValueAnimator.doOnEnd(block: () -> Unit) {
        addListener(object : android.animation.AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: android.animation.Animator) = block()
        })
    }

    private fun saveBubble() {
        prefs.edit().putInt("bx", bubbleParams.x).putInt("by", bubbleParams.y).apply()
    }

    // ---------------------------------------------------------------- touch

    /** Drags a window; reports a tap if the finger didn't move past the touch slop. */
    private inner class DragListener(
        val moveBy: (dx: Int, dy: Int, startX: Int, startY: Int) -> Unit,
        val origin: () -> Pair<Int, Int>,
        val onRelease: () -> Unit,
        val onTap: (() -> Unit)? = null
    ) : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@FloatingCalculatorService).scaledTouchSlop
        private var sx = 0; private var sy = 0
        private var tx = 0f; private var ty = 0f
        private var moved = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    val (x, y) = origin(); sx = x; sy = y
                    tx = e.rawX; ty = e.rawY; moved = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - tx).toInt(); val dy = (e.rawY - ty).toInt()
                    if (!moved && (abs(dx) > slop || abs(dy) > slop)) moved = true
                    if (moved) moveBy(dx, dy, sx, sy)
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) onRelease() else { v.performClick(); onTap?.invoke() }
                }
                MotionEvent.ACTION_CANCEL -> if (moved) onRelease()
            }
            return true
        }
    }

    private inner class ResizeListener : View.OnTouchListener {
        private var sw = 0; private var sh = 0
        private var tx = 0f; private var ty = 0f

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    sw = panelParams.width; sh = panelParams.height; tx = e.rawX; ty = e.rawY
                }
                MotionEvent.ACTION_MOVE -> {
                    val s = screenSize()
                    panelParams.width = (sw + (e.rawX - tx).toInt()).coerceIn(dp(200), maxOf(dp(200), s.x - panelParams.x))
                    panelParams.height = (sh + (e.rawY - ty).toInt()).coerceIn(dp(280), maxOf(dp(280), s.y - panelParams.y))
                    panelRoot?.let { wm.updateViewLayout(it, panelParams) }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> savePanelGeometry()
            }
            return true
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun screenSize(): Point {
        return if (Build.VERSION.SDK_INT >= 30) {
            val b = wm.currentWindowMetrics.bounds
            Point(b.width(), b.height())
        } else {
            @Suppress("DEPRECATION")
            Point().also { wm.defaultDisplay.getRealSize(it) }
        }
    }

    private fun removeSafely(v: View?) {
        if (v != null && v.isAttachedToWindow) runCatching { wm.removeView(v) }
    }

    private fun refreshTile() {
        runCatching {
            TileService.requestListeningState(this, ComponentName(this, CalculatorTileService::class.java))
        }
    }

    // ---------------------------------------------------------------- notification

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val ch = NotificationChannel(CHANNEL_ID, getString(R.string.channel_name), NotificationManager.IMPORTANCE_MIN).apply {
            description = getString(R.string.channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    private fun buildNotification(): Notification {
        fun svc(action: String, req: Int) = PendingIntent.getService(
            this, req, Intent(this, FloatingCalculatorService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val toggle = svc(ACTION_TOGGLE_MINIMIZE, 1)
        val stop = svc(ACTION_STOP, 2)
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_calc)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(if (minimized) R.string.notif_minimized else R.string.notif_open))
            .setContentIntent(toggle)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(Notification.Action.Builder(null, getString(if (minimized) R.string.action_show else R.string.action_hide), toggle).build())
            .addAction(Notification.Action.Builder(null, getString(R.string.action_close), stop).build())
            .build()
    }

    private fun startInForeground() {
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }
}
