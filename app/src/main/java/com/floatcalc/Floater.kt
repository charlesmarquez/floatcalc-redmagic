package com.floatcalc

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.Rect
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.provider.Settings

/**
 * All the ways Float Calc can float, from most to least "native":
 *
 *  BUBBLE   – Android's own bubble window (Android 11+). Drawn and managed by the OS, fully tappable,
 *             no overlay permission, and NOT subject to RedMagic's small-window whitelist.
 *  OVERLAY  – the app's own floating window ("display over other apps"). Works everywhere.
 *  FREEFORM – asks Android to open the calculator in a freeform window via ActivityOptions.setLaunchBounds.
 *             Only does anything when freeform windows are enabled (Developer options). Experimental:
 *             RedMagic may still block it with its whitelist.
 *  PIP      – Android picture-in-picture. Native, but display-only on phones.
 *
 *  AUTO picks the first one that's ready on this phone.
 */
object Floater {
    enum class Mode { AUTO, BUBBLE, OVERLAY, FREEFORM, PIP }

    private const val BUBBLE_CHANNEL = "calculator_bubble"
    private const val SHORTCUT_ID = "calculator"
    const val BUBBLE_ID = 42
    const val SHARE_CATEGORY = "com.floatcalc.category.CALCULATOR"

    /**
     * Per-process bubble tag. After the app is force-stopped (e.g. "clear all" in recents), Android
     * may keep stale state for a bubble with the same key, including its now-cancelled
     * PendingIntent, so tapping it launches nothing and the bubble disappears. A new tag per
     * process gives every fresh start a fresh bubble.
     */
    private val bubbleTag = "b" + Process.getStartUptimeMillis()

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun nm(ctx: Context) = ctx.getSystemService(NotificationManager::class.java)

    fun mode(ctx: Context): Mode =
        runCatching { Mode.valueOf(prefs(ctx).getString("float_mode", Mode.AUTO.name)!!) }.getOrDefault(Mode.AUTO)

    fun setMode(ctx: Context, m: Mode) = prefs(ctx).edit().putString("float_mode", m.name).apply()
    fun floatOnLeave(ctx: Context) = prefs(ctx).getBoolean("float_on_leave", true)
    fun setFloatOnLeave(ctx: Context, v: Boolean) = prefs(ctx).edit().putBoolean("float_on_leave", v).apply()

    // ------------------------------------------------------------------ capability checks

    fun notificationsAllowed(ctx: Context): Boolean {
        val perm = Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        return perm && nm(ctx).areNotificationsEnabled()
    }

    /** Bubbles exist on this Android version and aren't switched off system-wide. */
    fun bubblesSupported(ctx: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 31 -> nm(ctx).areBubblesEnabled()
        Build.VERSION.SDK_INT >= 30 -> true
        else -> false
    }

    /** The user hasn't set this app to "Nothing can bubble". */
    fun bubblesAllowedForApp(ctx: Context): Boolean = when {
        Build.VERSION.SDK_INT >= 31 -> nm(ctx).bubblePreference != NotificationManager.BUBBLE_PREFERENCE_NONE
        Build.VERSION.SDK_INT >= 30 -> @Suppress("DEPRECATION") nm(ctx).areBubblesAllowed()
        else -> false
    }

    fun bubbleReady(ctx: Context) = bubblesSupported(ctx) && bubblesAllowedForApp(ctx) && notificationsAllowed(ctx)

    fun overlayAllowed(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun pipSupported(ctx: Context) = ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)

    fun pipAllowed(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, Process.myUid(), ctx.packageName)
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_PICTURE_IN_PICTURE, Process.myUid(), ctx.packageName)
        }
        return mode == AppOpsManager.MODE_ALLOWED || mode == AppOpsManager.MODE_DEFAULT
    }

    fun pipReady(ctx: Context) = pipSupported(ctx) && pipAllowed(ctx)

    fun freeformSupported(ctx: Context): Boolean =
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT) ||
            Settings.Global.getInt(ctx.contentResolver, "enable_freeform_support", 0) != 0

    fun isBubbleShowing(ctx: Context): Boolean =
        runCatching {
            nm(ctx).activeNotifications.any { it.id == BUBBLE_ID && (it.notification.flags and Notification.FLAG_BUBBLE) != 0 }
        }.getOrDefault(false)

    fun isFloating(ctx: Context) = FloatingCalculatorService.isRunning || isBubbleShowing(ctx)

    /** The method a no-questions-asked float (leaving the app, tile, shortcut) would use right now. */
    fun quickMode(ctx: Context): Mode? = when (mode(ctx)) {
        Mode.AUTO -> when {
            bubbleReady(ctx) -> Mode.BUBBLE
            overlayAllowed(ctx) -> Mode.OVERLAY
            pipReady(ctx) -> Mode.PIP
            else -> null
        }
        Mode.BUBBLE -> if (bubbleReady(ctx)) Mode.BUBBLE else null
        Mode.OVERLAY -> if (overlayAllowed(ctx)) Mode.OVERLAY else null
        Mode.PIP -> if (pipReady(ctx)) Mode.PIP else null
        Mode.FREEFORM -> if (freeformSupported(ctx)) Mode.FREEFORM else null
    }

    // ------------------------------------------------------------------ actions

    /**
     * Posts the calculator as an Android bubble, then checks whether the OS actually turned it
     * into a bubble (RedMagic or the user may have bubbles off). [onResult] gets true if it did.
     */
    fun showBubble(ctx: Context, expand: Boolean, onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 30) { onResult(false); return }
        val app = ctx.applicationContext
        val nm = nm(app)
        nm.createNotificationChannel(
            NotificationChannel(BUBBLE_CHANNEL, app.getString(R.string.bubble_channel), NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = app.getString(R.string.bubble_channel_desc)
                setAllowBubbles(true)
                setShowBadge(false)
                setSound(null, null)
            }
        )

        val icon = Icon.createWithResource(app, R.mipmap.ic_launcher)
        val calc = Person.Builder().setName(app.getString(R.string.app_name)).setIcon(icon).setImportant(true).setKey("calc").build()
        // Bubbles only attach to "conversations", which need a long-lived sharing shortcut.
        val shortcut = ShortcutInfo.Builder(app, SHORTCUT_ID)
            .setShortLabel(app.getString(R.string.app_name))
            .setLongLived(true)
            .setPerson(calc)
            .setIcon(icon)
            .setCategories(setOf(SHARE_CATEGORY))
            .setIntent(Intent(app, MainActivity::class.java).setAction(Intent.ACTION_VIEW))
            .build()
        runCatching { app.getSystemService(ShortcutManager::class.java).pushDynamicShortcut(shortcut) }

        val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        val bubbleIntent = PendingIntent.getActivity(
            app, bubbleTag.hashCode(), Intent(app, BubbleActivity::class.java).setAction(bubbleTag),
            mutable or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openApp = PendingIntent.getActivity(
            app, 2, Intent(app, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val meta = Notification.BubbleMetadata.Builder(bubbleIntent, icon)
            .setDesiredHeight(560)
            .setAutoExpandBubble(expand)
            .setSuppressNotification(true)
            .build()
        val me = Person.Builder().setName("You").build()
        val style = Notification.MessagingStyle(me)
            .addMessage(app.getString(R.string.bubble_message), System.currentTimeMillis(), calc)
        val n = Notification.Builder(app, BUBBLE_CHANNEL)
            .setSmallIcon(R.drawable.ic_calc)
            .setContentTitle(app.getString(R.string.app_name))
            .setStyle(style)
            .setShortcutId(SHORTCUT_ID)
            .addPerson(calc)
            .setCategory(Notification.CATEGORY_MESSAGE)
            .setContentIntent(openApp)
            .setBubbleMetadata(meta)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .build()
        try {
            nm.notify(bubbleTag, BUBBLE_ID, n)
        } catch (e: SecurityException) {
            onResult(false); return
        }
        // The OS turns the notification into a bubble asynchronously, which can take well over a
        // second on a busy phone. Keep checking for a few seconds before deciding it didn't work,
        // and never cancel a bubble that's still being set up.
        val handler = Handler(Looper.getMainLooper())
        var tries = 0
        val check = object : Runnable {
            override fun run() {
                when {
                    isBubbleShowing(app) -> onResult(true)
                    ++tries >= 16 -> onResult(false)
                    else -> handler.postDelayed(this, 250)
                }
            }
        }
        handler.postDelayed(check, 300)
    }

    fun hideBubble(ctx: Context) {
        val nm = nm(ctx)
        runCatching { nm.activeNotifications.filter { it.id == BUBBLE_ID }.forEach { nm.cancel(it.tag, it.id) } }
        nm.cancel(BUBBLE_ID)
    }

    fun startOverlay(ctx: Context, minimized: Boolean) {
        hideBubble(ctx)
        val action = if (minimized) FloatingCalculatorService.ACTION_SHOW_MINIMIZED else FloatingCalculatorService.ACTION_SHOW
        ctx.startForegroundService(Intent(ctx, FloatingCalculatorService::class.java).setAction(action))
    }

    /** Opens the compact calculator in a freeform window. Returns false if the launch threw. */
    fun openFreeform(activity: Activity): Boolean {
        val m = activity.resources.displayMetrics
        val w = activity.dp(300); val h = activity.dp(460)
        val left = m.widthPixels - w - activity.dp(16)
        val top = activity.dp(120)
        val opts = ActivityOptions.makeBasic().setLaunchBounds(Rect(left, top, left + w, top + h))
        return runCatching {
            activity.startActivity(
                Intent(activity, WindowActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK),
                opts.toBundle()
            )
        }.isSuccess
    }

    fun hideAll(ctx: Context) {
        hideBubble(ctx)
        FloatingCalculatorService.stop(ctx)
    }

    // ------------------------------------------------------------------ report

    /** Plain-text report of what this phone supports, for the "Check floating support" screen. */
    fun report(ctx: Context): String {
        fun yn(b: Boolean) = if (b) "✓" else "✗"
        val sb = StringBuilder()
        sb.append("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})\n")
        sb.append("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), build ${Build.DISPLAY}\n\n")

        sb.append("Bubbles (OS floating window, recommended)\n")
        if (Build.VERSION.SDK_INT < 30) {
            sb.append("  ✗ Needs Android 11 or newer\n")
        } else {
            sb.append("  ${yn(bubblesSupported(ctx))} Bubbles on for the phone\n")
            sb.append("  ${yn(bubblesAllowedForApp(ctx))} Bubbles allowed for Float Calc")
            if (Build.VERSION.SDK_INT >= 31) {
                sb.append(when (nm(ctx).bubblePreference) {
                    NotificationManager.BUBBLE_PREFERENCE_ALL -> " (all)"
                    NotificationManager.BUBBLE_PREFERENCE_SELECTED -> " (selected only)"
                    else -> " (none)"
                })
            }
            sb.append("\n  ${yn(notificationsAllowed(ctx))} Notifications allowed\n")
            sb.append("  ${yn(isBubbleShowing(ctx))} Bubble showing right now\n")
        }

        sb.append("\nFloating window (overlay)\n")
        sb.append("  ${yn(overlayAllowed(ctx))} \"Display over other apps\" allowed\n")

        sb.append("\nPicture-in-picture\n")
        sb.append("  ${yn(pipSupported(ctx))} Supported by the phone\n")
        sb.append("  ${yn(pipAllowed(ctx))} Allowed for Float Calc\n")

        sb.append("\nFreeform window (experimental)\n")
        sb.append("  ${yn(ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_FREEFORM_WINDOW_MANAGEMENT))} Freeform feature\n")
        sb.append("  ${yn(Settings.Global.getInt(ctx.contentResolver, "enable_freeform_support", 0) != 0)} \"Enable freeform windows\" (Developer options)\n")
        sb.append("  ${yn(Settings.Global.getInt(ctx.contentResolver, "force_resizable_activities", 0) != 0)} \"Force activities to be resizable\"\n")
        if (prefs(ctx).getBoolean("freeform_failed", false)) sb.append("  ✗ Last try: the phone opened it full screen instead\n")

        sb.append("\nRedMagic small window\n")
        sb.append("  ? Controlled by a RedMagic app list that apps can't read or join\n")

        sb.append("\nCurrent mode: ${mode(ctx).name.lowercase()}  →  would use: ${quickMode(ctx)?.name?.lowercase() ?: "nothing yet (needs setup)"}\n")
        return sb.toString()
    }
}
