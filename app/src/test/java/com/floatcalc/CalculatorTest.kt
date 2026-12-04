package com.floatcalc

import org.junit.Assert.assertEquals
import org.junit.Test

class CalculatorTest {
    private fun eval(e: String) = CalculatorEngine.format(CalculatorEngine.evaluate(e))

    private fun type(vararg keys: String): CalculatorInput {
        val c = CalculatorInput()
        keys.forEach { k -> if (k.length > 1 && k != "AC") k.forEach { c.press(it.toString()) } else c.press(k) }
        return c
    }

    @Test fun basics() {
        assertEquals("0.3", eval("0.1+0.2"))
        assertEquals("14", eval("2+3×4"))
        assertEquals("20", eval("(2+3)×4"))
        assertEquals("0.333333333333", eval("1÷3"))
        assertEquals("−6", eval("−2×3"))
        assertEquals("6", eval("2(3)"))
        assertEquals("1,234,567", eval("1234567"))
    }

    @Test fun percent() {
        assertEquals("220", eval("200+10%"))
        assertEquals("180", eval("200−10%"))
        assertEquals("5", eval("50×10%"))
        assertEquals("0.1", eval("10%"))
    }

    @Test fun scientific() {
        assertEquals("1E15", eval("1000000×1000000000"))
        assertEquals("1E−9", eval("1÷1000000000"))
    }

    @Test(expected = CalcException::class) fun divZero() { CalculatorEngine.evaluate("5÷0") }

    @Test fun inputFlow() {
        val c = type("12", "+", "×", "3")          // operator replaced
        assertEquals("12×3", c.expression)
        assertEquals("= 36", c.preview())
        c.press("=")
        assertEquals("36", c.displayExpression())
        assertEquals("12×3 =", c.lastEquation)
        c.press("+"); c.press("4"); c.press("=")      // continue from result
        assertEquals("40", c.expression)
        c.press("7")                                  // digit after result starts fresh
        assertEquals("7", c.expression)
    }

    @Test fun parensAndDots() {
        val c = type("2", "(", "3", "+", "4", "=")   // auto-close + implicit ×
        assertEquals("14", c.expression)
        val d = type(".", ".", "5")
        assertEquals("0.5", d.expression)
        val e = type("−", "(", "−", "2")
        assertEquals("−(−2", e.expression)
        e.press("="); assertEquals("2", e.expression)
    }

    @Test fun errors() {
        val c = type("5", "÷", "0", "=")
        assertEquals(CalculatorEngine.DIV_ZERO, c.preview())
        assertEquals("5÷0", c.expression)
    }
}
