package com.nboard.ime

/** Extends repeated local trigrams only when each step has a clear winner. */
internal object LearnedPhraseCompletion {
    fun suggest(previousTwo: String, previousOne: String, counts: Map<String, Int>): String? {
        var left = previousTwo
        var right = previousOne
        val words = ArrayList<String>(4)
        repeat(4) {
            val prefix = "$left|$right|"
            var bestWord: String? = null
            var best = 0
            var runnerUp = 0
            for ((key, count) in counts) {
                if (!key.startsWith(prefix) || count < 2) continue
                val word = key.substring(prefix.length)
                if (word.length < 2 || !word.all { it.isLetter() || it == '\'' || it == '’' || it == '-' }) continue
                if (count > best) {
                    runnerUp = best
                    best = count
                    bestWord = word
                } else if (count > runnerUp) runnerUp = count
            }
            if (bestWord == null || best < runnerUp * 2) return if (words.size >= 2) words.joinToString(" ") else null
            words.add(bestWord)
            left = right
            right = bestWord
        }
        return words.joinToString(" ")
    }
}
