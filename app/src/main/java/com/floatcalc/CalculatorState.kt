package com.floatcalc

import android.content.Context

/**
 * One calculation shared by the full-screen app and the floating window,
 * so you can switch between them without losing what you typed. Survives process death.
 */
object CalculatorState {
    val input = CalculatorInput()
    private var loaded = false

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = ctx.getSharedPreferences("calc_state", Context.MODE_PRIVATE)
        input.restore(
            p.getString("expr", "") ?: "",
            p.getBoolean("evaluated", false),
            p.getString("equation", "") ?: ""
        )
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("calc_state", Context.MODE_PRIVATE).edit()
            .putString("expr", input.expression)
            .putBoolean("evaluated", input.justEvaluated)
            .putString("equation", input.lastEquation)
            .apply()
    }
}
