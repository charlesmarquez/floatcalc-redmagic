package com.floatcalc

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

/**
 * The calculator UI (display + keypad). Built in code so the same view works full-screen,
 * in RedMagic's small-window/freeform mode, and inside the floating overlay at any size.
 * Key text scales with the key size, so resizing the floating window keeps it readable.
 */
@SuppressLint("ViewConstructor")
class CalculatorPanel(context: Context, private val compact: Boolean) : LinearLayout(context) {

    private enum class Kind { DIGIT, FUNC, OP, EQ }
    private data class Key(val label: String, val kind: Kind)

    private val rows = listOf(
        listOf(Key("AC", Kind.FUNC), Key("(", Kind.FUNC), Key(")", Kind.FUNC), Key("÷", Kind.OP)),
        listOf(Key("7", Kind.DIGIT), Key("8", Kind.DIGIT), Key("9", Kind.DIGIT), Key("×", Kind.OP)),
        listOf(Key("4", Kind.DIGIT), Key("5", Kind.DIGIT), Key("6", Kind.DIGIT), Key("−", Kind.OP)),
        listOf(Key("1", Kind.DIGIT), Key("2", Kind.DIGIT), Key("3", Kind.DIGIT), Key("+", Kind.OP)),
        listOf(Key("%", Kind.FUNC), Key("0", Kind.DIGIT), Key(".", Kind.DIGIT), Key("=", Kind.EQ)),
    )

    private val input get() = CalculatorState.input
    private val equationView: TextView
    private val exprView: TextView
    private val previewView: TextView

    init {
        CalculatorState.load(context)
        orientation = VERTICAL
        setBackgroundColor(Palette.BG)
        val pad = dp(if (compact) 6 else 14)
        setPadding(pad, pad / 2, pad, pad)

        // ---- display ----
        val display = LinearLayout(context).apply {
            orientation = VERTICAL
            gravity = Gravity.BOTTOM or Gravity.END
            setPadding(dp(6), 0, dp(6), dp(4))
        }
        equationView = TextView(context).apply {
            setTextColor(Palette.TEXT_DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 12f else 16f)
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
        }
        exprView = TextView(context).apply {
            setTextColor(Palette.TEXT)
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.END or Gravity.BOTTOM
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setAutoSizeTextTypeUniformWithConfiguration(
                if (compact) 14 else 22, if (compact) 40 else 64, 1, TypedValue.COMPLEX_UNIT_SP
            )
            setOnLongClickListener { copyResult(); true }
        }
        val previewRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        previewView = TextView(context).apply {
            setTextColor(Palette.TEXT_DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, if (compact) 14f else 20f)
            gravity = Gravity.END
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.START
            setOnLongClickListener { copyResult(); true }
        }
        val backspace = ImageView(context).apply {
            setImageResource(R.drawable.ic_backspace)
            imageTintList = ColorStateList.valueOf(Palette.ACCENT_SOFT)
            contentDescription = "Backspace"
            val p = dp(if (compact) 6 else 8)
            setPadding(p, p, p, p)
            background = android.graphics.drawable.RippleDrawable(
                ColorStateList.valueOf(Palette.RIPPLE), null, null
            )
            setOnClickListener { press("⌫") }
            setOnLongClickListener { press("AC"); true }
        }
        previewRow.addView(previewView, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        previewRow.addView(backspace, LayoutParams(dp(if (compact) 34 else 44), dp(if (compact) 34 else 44)))

        display.addView(equationView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        display.addView(exprView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        display.addView(previewRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(display, LayoutParams(LayoutParams.MATCH_PARENT, 0, if (compact) 1.5f else 1.6f))

        // ---- keypad ----
        val keypad = LinearLayout(context).apply { orientation = VERTICAL }
        val gap = dp(if (compact) 3 else 5)
        for (row in rows) {
            val r = LinearLayout(context).apply { orientation = HORIZONTAL }
            for (key in row) {
                val lp = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { setMargins(gap, gap, gap, gap) }
                r.addView(makeKey(key), lp)
            }
            keypad.addView(r, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        }
        addView(keypad, LayoutParams(LayoutParams.MATCH_PARENT, 0, 5f))

        refresh()
    }

    private fun makeKey(key: Key): TextView {
        val radius = dp(if (compact) 12 else 20).toFloat()
        return KeyView(context).apply {
            text = key.label
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = true
            contentDescription = when (key.label) {
                "÷" -> "divide"; "×" -> "multiply"; "−" -> "minus"; "+" -> "plus"
                "%" -> "percent"; "AC" -> "clear"; "=" -> "equals"; "." -> "point"
                else -> key.label
            }
            val (bg, fg) = when (key.kind) {
                Kind.DIGIT -> Palette.KEY_DIGIT to Palette.TEXT
                Kind.FUNC -> Palette.KEY_FUNC to (if (key.label == "AC") Palette.ACCENT_SOFT else Palette.TEXT)
                Kind.OP -> Palette.KEY_OP to Palette.ACCENT_SOFT
                Kind.EQ -> Palette.ACCENT to Palette.TEXT
            }
            background = rippleBg(bg, radius)
            setTextColor(fg)
            typeface = if (key.kind == Kind.DIGIT) Typeface.DEFAULT else Typeface.DEFAULT_BOLD
            setOnClickListener { press(key.label) }
        }
    }

    private fun press(label: String) {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        input.press(label)
        CalculatorState.save(context)
        refresh()
    }

    /** Re-read the shared state (call when the panel becomes visible again). */
    fun refresh() {
        equationView.text = if (input.justEvaluated) input.lastEquation else ""
        exprView.text = input.displayExpression()
        previewView.text = input.preview()
        previewView.setTextColor(if (input.error != null) Palette.ACCENT_SOFT else Palette.TEXT_DIM)
    }

    private fun copyResult() {
        val value = input.copyValue() ?: return
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Result", value))
        // Android 13+ shows its own clipboard confirmation
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied $value", Toast.LENGTH_SHORT).show()
    }

    /** A key whose label size follows the key size. */
    private class KeyView(context: Context) : TextView(context) {
        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            val base = minOf(w, h).toFloat()
            val factor = if (text.length > 1) 0.30f else 0.40f
            setTextSize(TypedValue.COMPLEX_UNIT_PX, base * factor)
        }
    }
}
