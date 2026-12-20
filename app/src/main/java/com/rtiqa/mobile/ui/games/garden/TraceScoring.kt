package com.rtiqa.mobile.ui.games.garden

internal const val TRACE_SIDE = 48

// Compare areas, not elapsed time or event count. Repeated taps never increase coverage.
internal fun traceAccepted(target: BooleanArray, ink: BooleanArray): Boolean {
    require(target.size == TRACE_SIDE * TRACE_SIDE && ink.size == target.size)
    fun near(i: Int, other: BooleanArray): Boolean {
        val x = i % TRACE_SIDE
        val y = i / TRACE_SIDE
        for (row in maxOf(0, y - 2)..minOf(TRACE_SIDE - 1, y + 2))
            for (col in maxOf(0, x - 2)..minOf(TRACE_SIDE - 1, x + 2))
                if (other[row * TRACE_SIDE + col]) return true
        return false
    }
    val marks = ink.count { it }
    val shape = target.count { it }
    if (marks < 8 || shape == 0) return false
    val coverage = target.indices.count { target[it] && near(it, ink) }
    val accurate = ink.indices.count { ink[it] && near(it, target) }
    if (coverage * 100 < shape * 78 || accurate * 100 < marks * 75) return false
    // Check disconnected parts separately: the dots in Arabic and the dot of i/j matter.
    val seen = BooleanArray(target.size)
    for (start in target.indices) {
        if (!target[start] || seen[start]) continue
        val queue = ArrayDeque<Int>()
        queue.addLast(start)
        seen[start] = true
        var componentSize = 0
        var componentCovered = 0
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            componentSize++
            if (near(i, ink)) componentCovered++
            for (y in maxOf(0, i / TRACE_SIDE - 1)..minOf(TRACE_SIDE - 1, i / TRACE_SIDE + 1)) {
                for (x in maxOf(0, i % TRACE_SIDE - 1)..minOf(TRACE_SIDE - 1, i % TRACE_SIDE + 1)) {
                    val j = y * TRACE_SIDE + x
                    if (target[j] && !seen[j]) {
                        seen[j] = true
                        queue.addLast(j)
                    }
                }
            }
        }
        if (componentSize >= 2 && componentCovered * 100 < componentSize * 60) return false
    }
    return true
}
