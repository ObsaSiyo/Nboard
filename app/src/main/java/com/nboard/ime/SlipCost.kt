package com.nboard.ime

/**
 * How believable it is that [typed] was meant to be [intended], as an edit cost: cheap for the slips fingers
 * actually make (a missing or extra doubled letter, a neighbouring key, two letters swapped), dearer for
 * arbitrary edits. Whole-number edit distance cannot tell "conaisance" -> "connaissance" (two missing
 * doubled letters) from "conaisance" -> "confiance" (two unrelated edits); this can.
 */
internal object SlipCost {
    private const val REPLACE_NEAR_KEY = 0.6
    private const val REPLACE = 1.0
    private const val EXTRA_DOUBLED = 0.5
    private const val EXTRA_NEAR_KEY = 0.7
    private const val EXTRA = 1.0
    private const val MISSING_DOUBLED = 0.5
    private const val MISSING = 0.9
    private const val SWAP = 0.7

    fun between(typed: String, intended: String): Double {
        val n = typed.length
        val m = intended.length
        val d = Array(n + 1) { DoubleArray(m + 1) }
        for (i in 1..n) d[i][0] = d[i - 1][0] + extra(typed, i - 1)
        for (j in 1..m) d[0][j] = d[0][j - 1] + missing(intended, j - 1)
        for (i in 1..n) for (j in 1..m) {
            val same = typed[i - 1] == intended[j - 1]
            var best = d[i - 1][j - 1] + if (same) 0.0 else if (KeyProximity.adjacent(typed[i - 1], intended[j - 1])) REPLACE_NEAR_KEY else REPLACE
            best = minOf(best, d[i - 1][j] + extra(typed, i - 1), d[i][j - 1] + missing(intended, j - 1))
            if (i > 1 && j > 1 && typed[i - 1] == intended[j - 2] && typed[i - 2] == intended[j - 1]) {
                best = minOf(best, d[i - 2][j - 2] + SWAP)
            }
            d[i][j] = best
        }
        return d[n][m]
    }

    /** The typist hit an extra key at [index]. */
    private fun extra(typed: String, index: Int): Double {
        val letter = typed[index]
        val before = typed.getOrNull(index - 1)
        val after = typed.getOrNull(index + 1)
        return when {
            letter == before || letter == after -> EXTRA_DOUBLED
            before?.let { KeyProximity.adjacent(letter, it) } == true ||
                after?.let { KeyProximity.adjacent(letter, it) } == true -> EXTRA_NEAR_KEY
            else -> EXTRA
        }
    }

    /** The typist skipped the key for [intended] at [index]. */
    private fun missing(intended: String, index: Int): Double {
        val letter = intended[index]
        return if (letter == intended.getOrNull(index - 1) || letter == intended.getOrNull(index + 1)) MISSING_DOUBLED else MISSING
    }
}
