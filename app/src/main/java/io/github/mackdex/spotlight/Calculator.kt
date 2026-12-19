package io.github.mackdex.spotlight

import java.math.BigDecimal
import java.math.RoundingMode

/** A small arithmetic parser for Spotlight: + - * / ^ % and brackets. Null if it is not a sum. */
object Calculator {
    private const val MAX_LENGTH = 200
    fun evaluate(text: String): String? {
        val source = text.replace('x', '*').replace('×', '*').replace('÷', '/').replace(" ", "").replace(",", "")
        // Only things that look like a calculation: at least one operator and one digit.
        if (!source.any { it.isDigit() } || !source.any { it in "+-*/^%" }) return null
        if (!source.all { it.isDigit() || it in "+-*/^%.()" }) return null
        // The parser calls itself once per sign or bracket; a pasted wall of them must not overflow the stack.
        if (source.length > MAX_LENGTH) return null
        return try {
            val parser = Parser(source)
            val value = parser.parseExpression()
            if (!parser.atEnd() || value.isNaN() || value.isInfinite()) null else format(value)
        } catch (_: Exception) {
            null
        }
    }

    private fun format(value: Double): String {
        val decimal = BigDecimal(value).setScale(10, RoundingMode.HALF_UP).stripTrailingZeros()
        return decimal.toPlainString()
    }

    private class Parser(private val s: String) {
        private var i = 0
        fun atEnd() = i >= s.length

        fun parseExpression(): Double {
            var v = parseTerm()
            while (i < s.length && (s[i] == '+' || s[i] == '-')) {
                val op = s[i++]
                val r = parseTerm()
                v = if (op == '+') v + r else v - r
            }
            return v
        }

        private fun parseTerm(): Double {
            var v = parsePower()
            while (i < s.length && (s[i] == '*' || s[i] == '/' || s[i] == '%')) {
                val op = s[i++]
                val r = parsePower()
                v = when (op) { '*' -> v * r; '/' -> v / r; else -> v % r }
            }
            return v
        }

        private fun parsePower(): Double {
            val base = parseUnary()
            return if (i < s.length && s[i] == '^') { i++; Math.pow(base, parsePower()) } else base
        }

        private fun parseUnary(): Double {
            if (i < s.length && s[i] == '-') { i++; return -parseUnary() }
            if (i < s.length && s[i] == '+') { i++; return parseUnary() }
            if (i < s.length && s[i] == '(') {
                i++
                val v = parseExpression()
                if (i >= s.length || s[i] != ')') throw IllegalArgumentException()
                i++
                return v
            }
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
            if (start == i) throw IllegalArgumentException()
            return s.substring(start, i).toDouble()
        }
    }
}
