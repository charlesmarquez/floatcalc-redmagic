package com.floatcalc

import java.math.BigDecimal
import java.math.MathContext
import java.math.RoundingMode

class CalcException(message: String) : Exception(message)

/**
 * Evaluates calculator expressions using BigDecimal (no floating-point drift: 0.1 + 0.2 = 0.3).
 * Supports + − × ÷, parentheses (auto-closed), unary minus, implicit multiplication "2(3)",
 * and phone-style percent: "200 + 10%" = 220, "50 × 10%" = 5, "10%" = 0.1.
 */
object CalculatorEngine {
    const val DIV_ZERO = "Can't divide by 0"
    const val SYNTAX = "Error"

    private val MC = MathContext(34, RoundingMode.HALF_EVEN)
    private val HUNDRED = BigDecimal(100)
    private val SCI_HIGH = BigDecimal("1E12")
    private val SCI_LOW = BigDecimal("1E-6")

    fun normalize(expr: String): String =
        expr.replace('×', '*').replace('÷', '/').replace('−', '-').replace(",", "").replace(" ", "")

    fun evaluate(expr: String): BigDecimal {
        val s = normalize(expr)
        if (s.isEmpty()) throw CalcException(SYNTAX)
        try {
            val p = Parser(s)
            val v = p.parseExpression()
            if (!p.atEnd()) throw CalcException(SYNTAX)
            return v
        } catch (e: NumberFormatException) {
            throw CalcException(SYNTAX)
        } catch (e: ArithmeticException) {
            throw CalcException(SYNTAX)
        }
    }

    private fun rounded(v: BigDecimal): BigDecimal =
        v.round(MathContext(12, RoundingMode.HALF_UP)).stripTrailingZeros()

    /** Plain, re-parseable form (used when the result becomes the new expression). */
    fun toPlain(v: BigDecimal): String {
        val r = rounded(v)
        if (r.signum() == 0) return "0"
        return r.toPlainString().replace('-', '−')
    }

    /** Pretty form for display: digit grouping, scientific notation for huge/tiny values. */
    fun format(v: BigDecimal): String {
        val r = rounded(v)
        if (r.signum() == 0) return "0"
        val abs = r.abs()
        if (abs >= SCI_HIGH || abs < SCI_LOW) {
            val digits = r.unscaledValue().abs().toString().trimEnd('0').ifEmpty { "0" }
            val exp = r.precision() - r.scale() - 1
            val mant = if (digits.length > 1) digits[0] + "." + digits.substring(1) else digits
            return (if (r.signum() < 0) "−" else "") + mant + "E" + exp.toString().replace('-', '−')
        }
        return groupNumbers(r.toPlainString().replace('-', '−'))
    }

    private val NUMBER = Regex("\\d+")

    /** Adds thousands separators to the integer part of every number in an expression. */
    fun groupNumbers(expr: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < expr.length) {
            val c = expr[i]
            if (c.isDigit()) {
                var j = i
                while (j < expr.length && expr[j].isDigit()) j++
                val run = expr.substring(i, j)
                val afterDot = i > 0 && expr[i - 1] == '.'
                sb.append(if (afterDot) run else groupDigits(run))
                i = j
            } else {
                sb.append(c); i++
            }
        }
        return sb.toString()
    }

    private fun groupDigits(run: String): String {
        if (run.length <= 3 || !NUMBER.matches(run)) return run
        val sb = StringBuilder()
        val first = run.length % 3
        if (first > 0) sb.append(run, 0, first)
        var k = first
        while (k < run.length) {
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(run, k, k + 3); k += 3
        }
        return sb.toString()
    }

    private class Parser(val s: String) {
        var i = 0
        fun atEnd() = i >= s.length
        fun peek(): Char? = if (i < s.length) s[i] else null

        fun parseExpression(): BigDecimal {
            var v = parseTerm().first
            while (true) {
                val c = peek()
                if (c == '+' || c == '-') {
                    i++
                    val (r, isPct) = parseTerm()
                    val rr = if (isPct) v.multiply(r, MC) else r
                    v = if (c == '+') v.add(rr, MC) else v.subtract(rr, MC)
                } else return v
            }
        }

        fun parseTerm(): Pair<BigDecimal, Boolean> {
            var (v, pct) = parseUnary()
            while (true) {
                val c = peek()
                when {
                    c == '*' -> { i++; v = v.multiply(parseUnary().first, MC); pct = false }
                    c == '/' -> {
                        i++
                        val d = parseUnary().first
                        if (d.signum() == 0) throw CalcException(DIV_ZERO)
                        v = v.divide(d, MC); pct = false
                    }
                    // implicit multiplication: 2(3), (2)(3), (2)3
                    c == '(' || (c != null && (c.isDigit() || c == '.')) -> {
                        v = v.multiply(parseUnary().first, MC); pct = false
                    }
                    else -> return v to pct
                }
            }
        }

        fun parseUnary(): Pair<BigDecimal, Boolean> {
            return when (peek()) {
                '-' -> { i++; val (v, p) = parseUnary(); v.negate() to p }
                '+' -> { i++; parseUnary() }
                else -> parsePostfix()
            }
        }

        fun parsePostfix(): Pair<BigDecimal, Boolean> {
            var v = parsePrimary()
            var pct = false
            while (peek() == '%') { i++; v = v.divide(HUNDRED, MC); pct = true }
            return v to pct
        }

        fun parsePrimary(): BigDecimal {
            val c = peek() ?: throw CalcException(SYNTAX)
            if (c == '(') {
                i++
                val v = parseExpression()
                if (peek() == ')') i++ else if (!atEnd()) throw CalcException(SYNTAX)
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (start == i) throw CalcException(SYNTAX)
            val t = s.substring(start, i)
            if (t == ".") throw CalcException(SYNTAX)
            return BigDecimal(t)
        }
    }
}
