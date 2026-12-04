package com.floatcalc

/** Keypad input state machine. Pure Kotlin so it can be unit-tested and shared by every window. */
class CalculatorInput {
    var expression = ""
        private set
    var justEvaluated = false
        private set
    var lastEquation = ""
        private set
    var error: String? = null
        private set

    companion object {
        const val OPS = "+−×÷"
        const val MAX_LEN = 120
        val KEYS = setOf("0","1","2","3","4","5","6","7","8","9",".","+","−","×","÷","(",")","%","=","AC","⌫")
    }

    fun restore(expr: String, evaluated: Boolean, equation: String) {
        expression = expr; justEvaluated = evaluated; lastEquation = equation; error = null
    }

    private val last: Char? get() = expression.lastOrNull()

    fun press(key: String) {
        error = null
        when (key) {
            "AC" -> { expression = ""; justEvaluated = false; lastEquation = "" }
            "⌫" -> { justEvaluated = false; expression = expression.dropLast(1) }
            "=" -> equals()
            "." -> dot()
            "(" -> openParen()
            ")" -> closeParen()
            "%" -> percent()
            else -> when {
                key.length == 1 && key[0].isDigit() -> digit(key[0])
                key.length == 1 && key[0] in OPS -> operator(key[0])
            }
        }
    }

    private fun append(s: String) {
        if (expression.length + s.length <= MAX_LEN) expression += s
    }

    private fun currentNumber(): String = expression.takeLastWhile { it.isDigit() || it == '.' }

    private fun startFreshIfEvaluated() {
        if (justEvaluated) { expression = ""; justEvaluated = false }
    }

    private fun digit(d: Char) {
        startFreshIfEvaluated()
        val l = last
        if (l == ')' || l == '%') append("×")
        if (currentNumber() == "0") expression = expression.dropLast(1)
        append(d.toString())
    }

    private fun operator(op: Char) {
        justEvaluated = false
        val l = last
        when {
            l == null -> if (op == '−') append("−")
            l in OPS -> {
                val before = expression.getOrNull(expression.length - 2)
                if (before == null || before == '(') {
                    // only a leading minus is allowed here; swapping to another op makes no sense
                    if (op == '−') expression = expression.dropLast(1) + op
                } else expression = expression.dropLast(1) + op
            }
            l == '(' -> if (op == '−') append("−")
            l == '.' -> expression = expression.dropLast(1) + op
            else -> append(op.toString())
        }
    }

    private fun dot() {
        startFreshIfEvaluated()
        val num = currentNumber()
        if (num.contains('.')) return
        if (num.isEmpty()) {
            val l = last
            if (l == ')' || l == '%') append("×")
            append("0.")
        } else append(".")
    }

    private fun openParen() {
        startFreshIfEvaluated()
        val l = last
        if (l != null && (l.isDigit() || l == ')' || l == '%' || l == '.')) append("×(") else append("(")
    }

    private fun closeParen() {
        val opens = expression.count { it == '(' }
        val closes = expression.count { it == ')' }
        val l = last ?: return
        if (opens > closes && l !in OPS && l != '(') { justEvaluated = false; append(")") }
    }

    private fun percent() {
        val l = last ?: return
        if (l.isDigit() || l == ')' || l == '.') { justEvaluated = false; append("%") }
    }

    /** Expression with dangling operators removed and missing ')' added. */
    private fun completed(): String {
        var e = expression.trimEnd { it in OPS || it == '(' }
        while (e.isNotEmpty() && (e.last() in OPS || e.last() == '(')) e = e.dropLast(1).trimEnd { it in OPS || it == '(' }
        val missing = e.count { it == '(' } - e.count { it == ')' }
        if (missing > 0) e += ")".repeat(missing)
        return e
    }

    private fun equals() {
        if (expression.isEmpty() || justEvaluated) return
        val e = completed()
        if (e.isEmpty()) return
        try {
            val v = CalculatorEngine.evaluate(e)
            lastEquation = CalculatorEngine.groupNumbers(e) + " ="
            expression = CalculatorEngine.toPlain(v)
            justEvaluated = true
        } catch (ex: CalcException) {
            error = ex.message
        }
    }

    /** Text for the big line. */
    fun displayExpression(): String {
        if (expression.isEmpty()) return "0"
        if (justEvaluated) {
            return try { CalculatorEngine.format(CalculatorEngine.evaluate(expression)) } catch (e: CalcException) { expression }
        }
        return CalculatorEngine.groupNumbers(expression)
    }

    /** Live result preview shown under the expression while typing. */
    fun preview(): String {
        error?.let { return it }
        if (justEvaluated || expression.isEmpty()) return ""
        val e = completed()
        // A lone number (optionally negative) has nothing to preview.
        if (e.drop(1).none { it in OPS || it == '%' || it == '(' }) return ""
        return try { "= " + CalculatorEngine.format(CalculatorEngine.evaluate(e)) } catch (ex: CalcException) { "" }
    }

    /** Value to copy to the clipboard. */
    fun copyValue(): String? {
        if (expression.isEmpty()) return null
        return try { CalculatorEngine.toPlain(CalculatorEngine.evaluate(completed())).replace('−', '-') } catch (e: CalcException) { null }
    }
}
