package de.minipc.appopsshizuku.vault

import java.math.BigDecimal
import java.math.MathContext

/**
 * Taschenrechner der Vault-Tarnung: Eingabezeile + Auswertung mit Punkt-vor-Strich.
 * Intern immer '.' als Dezimaltrenner und die Zeichen + − × ÷ %; die Anzeige ersetzt den Trenner.
 */
class Calculator {
    var expr = ""
        private set
    /** Nach "=" beginnt eine Ziffer eine neue Rechnung, ein Operator rechnet mit dem Ergebnis weiter. */
    private var showingResult = false

    fun press(key: Char) {
        if (showingResult && (key.isDigit() || key == '.')) expr = ""
        showingResult = false
        val last = expr.lastOrNull()
        when (key) {
            in '0'..'9' -> if (last != '%') expr += key
            '.' -> if (!lastNumber().contains('.') && last != '%') expr += if (last?.isDigit() == true) "." else "0."
            '%' -> if (last?.isDigit() == true) expr += '%'
            '+', '−', '×', '÷' -> when {
                last == null -> if (key == '−') expr = "−"
                last in OPS -> if (expr.length > 1) expr = expr.dropLast(1) + key
                last == '.' -> expr = expr.dropLast(1) + key
                else -> expr += key
            }
            '±' -> toggleSign()
        }
    }

    fun clear() { expr = ""; showingResult = false }

    fun backspace() { expr = expr.dropLast(1); showingResult = false }

    /** Rechnet aus; null = ungueltig (z.B. Division durch null), die Eingabe bleibt dann stehen. */
    fun evaluate(): String? {
        val result = eval(expr) ?: return null
        expr = format(result)
        showingResult = true
        return expr
    }

    private fun lastNumber(): String = expr.takeLastWhile { it.isDigit() || it == '.' }

    private fun toggleSign() {
        val start = expr.length - expr.takeLastWhile { it.isDigit() || it == '.' || it == '%' }.length
        if (start == expr.length) return
        val before = expr.getOrNull(start - 1)
        // Ein '−' am Anfang oder direkt nach einem Operator ist ein Vorzeichen, sonst eine Subtraktion
        val isSign = before == '−' && (start == 1 || expr[start - 2] in OPS)
        expr = if (isSign) expr.removeRange(start - 1, start) else expr.substring(0, start) + '−' + expr.substring(start)
    }

    companion object {
        private val OPS = setOf('+', '−', '×', '÷')
        private val MC = MathContext.DECIMAL64

        /** Wertet einen Ausdruck aus; null bei Syntaxfehler oder Division durch null. */
        fun eval(input: String): BigDecimal? {
            if (input.isEmpty()) return null
            val p = Parser(input)
            val v = runCatching { p.sum() }.getOrNull() ?: return null
            return if (p.pos == input.length) v else null
        }

        fun format(v: BigDecimal): String {
            val s = v.round(MathContext(12)).stripTrailingZeros()
            // shortcut: sehr grosse/kleine Zahlen in E-Schreibweise statt Ziffernflut, reicht fuer einen Tarn-Rechner
            val plain = if (s.abs() >= BigDecimal("1e15") || (s.signum() != 0 && s.abs() < BigDecimal("1e-9")))
                s.toString() else s.toPlainString()
            return plain.replace('-', '−')
        }

        private class Parser(val s: String) {
            var pos = 0

            fun sum(): BigDecimal? {
                var v = product() ?: return null
                while (pos < s.length && (s[pos] == '+' || s[pos] == '−')) {
                    val op = s[pos++]
                    val r = product() ?: return null
                    v = if (op == '+') v.add(r, MC) else v.subtract(r, MC)
                }
                return v
            }

            fun product(): BigDecimal? {
                var v = factor() ?: return null
                while (pos < s.length && (s[pos] == '×' || s[pos] == '÷')) {
                    val op = s[pos++]
                    val r = factor() ?: return null
                    v = if (op == '×') v.multiply(r, MC) else {
                        if (r.signum() == 0) return null
                        v.divide(r, MC)
                    }
                }
                return v
            }

            fun factor(): BigDecimal? {
                if (pos < s.length && s[pos] == '−') { pos++; return factor()?.negate() }
                val start = pos
                while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                var v = s.substring(start, pos).toBigDecimalOrNull() ?: return null
                while (pos < s.length && s[pos] == '%') { pos++; v = v.divide(BigDecimal(100), MC) }
                return v
            }
        }
    }
}
