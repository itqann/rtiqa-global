package com.rtiqa.backend.games

/** Restricted grammar for the arithmetic expressions emitted by the Android math bank.
 * Never evaluates arbitrary code; bounded operands and exact division avoid truncation.
 */
object MathAnswerVerifier {
    private const val N = "(-?\\d{1,6})"
    private const val P = "(\\d{1,6})"
    fun canonical(expression: String): String = expression.trim().lowercase()
        .replace('−', '-').replace('×', '*').replace('÷', '/')
        .replace(Regex("\\s+"), "").replace("^2", "²")
        .removeSuffix("=?")

    private val missing = Regex("^$P\\*\\?=$N$")
    private val linear = Regex("^${P}x([+-])$P=$N→x$")
    private val divLinear = Regex("^\\(x/$P\\)([+-])$P=$N→x$")
    private val square = Regex("^$P²$")
    private val squareSum = Regex("^$P²\\+$N\\+$N$")
    private val root = Regex("^√$P\\+$N$")
    private val percentage = Regex("^$P%(?:\\*|of)$N$")
    private val mixedAddMul = Regex("^$N\\+$N\\*$N$")
    private val mixedMulSub = Regex("^$N\\*$N-$N$")
    private val parenthesized = Regex("^\\($N\\*$N\\)-$N$")
    private val mixedAddSub = Regex("^$N\\+$N-$N$")
    private val binary = Regex("^$N([+*/-])$N$")
    private fun exactDivide(a: Long, b: Long): Long? = if (b != 0L && a % b == 0L) a / b else null
    private fun bounded(value: Long?): Int? = value?.takeIf { it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong() }?.toInt()

    fun expected(expression: String): Int? {
        if (expression.length > 128) return null
        val s = canonical(expression)
        fun match(regex: Regex, calculate: (List<String>) -> Long?): Int? =
            regex.matchEntire(s)?.groupValues?.let(calculate)?.let(::bounded)
        fun List<String>.n(index: Int) = this[index].toLong()
        match(missing) { exactDivide(it.n(2), it.n(1)) }?.let { return it }
        match(linear) { exactDivide(it.n(4) + if (it[2] == "+") -it.n(3) else it.n(3), it.n(1)) }?.let { return it }
        match(divLinear) { if (it.n(1) == 0L) null else (it.n(4) + if (it[2] == "+") -it.n(3) else it.n(3)) * it.n(1) }?.let { return it }
        match(square) { it.n(1) * it.n(1) }?.let { return it }
        match(squareSum) { it.n(1) * it.n(1) + it.n(2) + it.n(3) }?.let { return it }
        match(root) { val r = kotlin.math.sqrt(it.n(1).toDouble()).toLong(); if (r * r == it.n(1)) r + it.n(2) else null }?.let { return it }
        match(percentage) { exactDivide(it.n(1) * it.n(2), 100L) }?.let { return it }
        match(mixedAddMul) { it.n(1) + it.n(2) * it.n(3) }?.let { return it }
        match(mixedMulSub) { it.n(1) * it.n(2) - it.n(3) }?.let { return it }
        match(parenthesized) { it.n(1) * it.n(2) - it.n(3) }?.let { return it }
        match(mixedAddSub) { it.n(1) + it.n(2) - it.n(3) }?.let { return it }
        return match(binary) {
            val a = it.n(1); val b = it.n(3)
            when (it[2]) { "+" -> a + b; "-" -> a - b; "*" -> a * b; "/" -> exactDivide(a, b); else -> null }
        }
    }

    fun verify(expression: String, answer: String): Boolean {
        val actual = answer.trim().toIntOrNull() ?: return false
        return expected(expression) == actual
    }
}
