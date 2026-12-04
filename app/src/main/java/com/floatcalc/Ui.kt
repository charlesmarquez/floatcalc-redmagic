package com.floatcalc

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.View
import android.widget.ImageView

object Palette {
    const val BG = 0xFF0E0E10.toInt()
    const val SURFACE = 0xFF1A1A1E.toInt()
    const val TITLE_BAR = 0xFF17171A.toInt()
    const val KEY_DIGIT = 0xFF26262B.toInt()
    const val KEY_FUNC = 0xFF34343A.toInt()
    const val KEY_OP = 0xFF3A1A1D.toInt()
    const val ACCENT = 0xFFE5262D.toInt()      // RedMagic-style red
    const val ACCENT_SOFT = 0xFFFF5A5F.toInt()
    const val TEXT = 0xFFF4F4F6.toInt()
    const val TEXT_DIM = 0xFF8E8E96.toInt()
    const val RIPPLE = 0x33FFFFFF
}

fun Context.dp(v: Float): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

fun Context.dp(v: Int): Int = dp(v.toFloat())
fun View.dp(v: Int): Int = context.dp(v)

fun roundedBg(color: Int, radiusPx: Float, strokePx: Int = 0, strokeColor: Int = 0): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
        if (strokePx > 0) setStroke(strokePx, strokeColor)
    }

fun rippleBg(color: Int, radiusPx: Float): RippleDrawable =
    RippleDrawable(ColorStateList.valueOf(Palette.RIPPLE), roundedBg(color, radiusPx), roundedBg(-1, radiusPx))

fun Context.iconButton(res: Int, desc: String, sizeDp: Int = 36, onClick: () -> Unit): ImageView =
    ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(Palette.TEXT_DIM)
        contentDescription = desc
        val p = dp(8)
        setPadding(p, p, p, p)
        background = RippleDrawable(ColorStateList.valueOf(Palette.RIPPLE), null, null)
        setOnClickListener { onClick() }
        layoutParams = android.widget.LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }
