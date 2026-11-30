package com.nboard.ime

/**
 * Immutable word -> positive frequency trie stored in flat arrays (no node objects, no per-word Strings).
 * Children of a node are contiguous and sorted by character, so lookups are binary searches and a spelling
 * correction is a handful of short walks instead of tens of generated candidate strings.
 *
 * Node 0 is the root. Built once from a map; the source can be dropped afterwards.
 */
internal class CompactTrie private constructor(
    private val chars: CharArray,
    private val firstChild: IntArray,
    private val childCount: ShortArray,
    private val frequencies: IntArray,
    private val parents: IntArray,
    val size: Int
) {
    private fun child(node: Int, char: Char): Int {
        var low = firstChild[node]
        var high = low + childCount[node] - 1
        while (low <= high) {
            val mid = (low + high) ushr 1
            val candidate = chars[mid]
            when {
                candidate < char -> low = mid + 1
                candidate > char -> high = mid - 1
                else -> return mid
            }
        }
        return -1
    }

    private fun nodeOf(word: String): Int {
        var node = 0
        for (char in word) {
            node = child(node, char)
            if (node < 0) return -1
        }
        return node
    }

    /** 0 when [word] is not in the trie. */
    fun frequency(word: String): Int = nodeOf(word).let { if (it < 0) 0 else frequencies[it] }

    fun contains(word: String): Boolean = frequency(word) > 0

    fun wordAt(node: Int): String {
        var depth = 0
        var cursor = node
        while (cursor > 0) { depth++; cursor = parents[cursor] }
        val out = CharArray(depth)
        cursor = node
        while (cursor > 0) { out[--depth] = chars[cursor]; cursor = parents[cursor] }
        return String(out)
    }

    fun forEachWord(action: (String, Int) -> Unit) {
        for (node in 1 until chars.size) {
            val frequency = frequencies[node]
            if (frequency > 0) action(wordAt(node), frequency)
        }
    }

    /**
     * Visits every dictionary word exactly one edit from [word], reporting the node, its frequency, its length
     * and the edit that reaches it: [DELETE] removes the typed letter at `position`, [TRANSPOSE] swaps it with
     * the next one, [REPLACE] swaps it for `letter`, [INSERT] adds `letter` before it. Inserted and substituted
     * letters must satisfy [allowed]; deletions must leave at least [minLength] letters; insertions may not
     * exceed [maxLength]. A word reachable by several edits is reported once per edit.
     */
    fun forEachEditOne(
        word: String,
        minLength: Int,
        maxLength: Int,
        allowed: (Char) -> Boolean,
        visit: (node: Int, frequency: Int, length: Int, edit: Int, position: Int, letter: Char) -> Unit
    ) {
        val n = word.length
        val prefix = IntArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = if (prefix[i] < 0) -1 else child(prefix[i], word[i])

        fun finish(start: Int, from: Int, length: Int, edit: Int, position: Int, letter: Char) {
            var node = start
            var k = from
            while (k < n && node >= 0) { node = child(node, word[k]); k++ }
            if (node >= 0 && frequencies[node] > 0) visit(node, frequencies[node], length, edit, position, letter)
        }

        for (i in 0..n) {
            val at = prefix[i]
            if (at < 0) return // every remaining edit needs this prefix
            val first = firstChild[at]
            val last = first + childCount[at]
            if (i < n) {
                if (n - 1 >= minLength) finish(at, i + 1, n - 1, DELETE, i, word[i])
                if (i + 1 < n && word[i] != word[i + 1]) {
                    val a = child(at, word[i + 1])
                    if (a >= 0) {
                        val b = child(a, word[i])
                        if (b >= 0) finish(b, i + 2, n, TRANSPOSE, i, word[i + 1])
                    }
                }
                for (c in first until last) {
                    val letter = chars[c]
                    if (letter != word[i] && allowed(letter)) finish(c, i + 1, n, REPLACE, i, letter)
                }
            }
            if (n + 1 <= maxLength) {
                for (c in first until last) if (allowed(chars[c])) finish(c, i, n + 1, INSERT, i, chars[c])
            }
        }
    }

    /**
     * Visits every dictionary word within [maxDistance] edits of [word] (insert, delete, replace or adjacent
     * swap, each costing one), with its true distance. The distance table is extended one trie level at a time
     * and a whole subtree is dropped as soon as no prefix in it can still finish within the limit.
     */
    fun forEachWithin(
        word: String,
        maxDistance: Int,
        visit: (node: Int, frequency: Int, length: Int, distance: Int) -> Unit
    ) {
        val n = word.length
        val maxDepth = n + maxDistance
        val rows = Array(maxDepth + 1) { IntArray(n + 1) }
        for (j in 0..n) rows[0][j] = j
        val path = CharArray(maxDepth + 1)

        fun walk(node: Int, depth: Int) {
            if (depth >= maxDepth) return
            val previous = rows[depth]
            val current = rows[depth + 1]
            // A swap at the next level reads the row before this one, so keep subtrees that could still use it.
            val swapPossible = previous.min() + 1 <= maxDistance
            val first = firstChild[node]
            for (child in first until first + childCount[node]) {
                val letter = chars[child]
                path[depth] = letter
                current[0] = depth + 1
                var smallest = current[0]
                for (j in 1..n) {
                    val cost = if (word[j - 1] == letter) 0 else 1
                    var best = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                    if (depth >= 1 && j >= 2 && word[j - 1] == path[depth - 1] && word[j - 2] == letter) {
                        best = minOf(best, rows[depth - 1][j - 2] + 1)
                    }
                    current[j] = best
                    if (best < smallest) smallest = best
                }
                if (frequencies[child] > 0 && current[n] <= maxDistance) {
                    visit(child, frequencies[child], depth + 1, current[n])
                }
                if (smallest <= maxDistance || swapPossible) walk(child, depth + 1)
            }
        }
        walk(0, 0)
    }

    companion object {
        const val DELETE = 0
        const val TRANSPOSE = 1
        const val REPLACE = 2
        const val INSERT = 3
        val EMPTY = build(emptyMap())

        fun build(source: Map<String, Int>): CompactTrie {
            val words = source.keys.filter { it.isNotEmpty() && (source[it] ?: 0) > 0 }.sorted().toTypedArray()
            var capacity = words.size * 3 + 16
            var chars = CharArray(capacity)
            var firstChild = IntArray(capacity)
            var childCount = ShortArray(capacity)
            var frequencies = IntArray(capacity)
            var parents = IntArray(capacity)
            // Each node owns the sorted slice [lo, hi) of words that pass through it, at the given depth.
            var lo = IntArray(capacity)
            var hi = IntArray(capacity)
            var depth = IntArray(capacity)
            lo[0] = 0; hi[0] = words.size; depth[0] = 0
            var count = 1
            var node = 0
            while (node < count) {
                var k = lo[node]
                val end = hi[node]
                val d = depth[node]
                if (k < end && words[k].length == d) {
                    frequencies[node] = source.getValue(words[k])
                    k++
                }
                firstChild[node] = count
                var children = 0
                while (k < end) {
                    val letter = words[k][d]
                    var j = k
                    while (j < end && words[j][d] == letter) j++
                    if (count == capacity) {
                        capacity *= 2
                        chars = chars.copyOf(capacity); firstChild = firstChild.copyOf(capacity)
                        childCount = childCount.copyOf(capacity); frequencies = frequencies.copyOf(capacity)
                        parents = parents.copyOf(capacity); lo = lo.copyOf(capacity)
                        hi = hi.copyOf(capacity); depth = depth.copyOf(capacity)
                    }
                    chars[count] = letter
                    parents[count] = node
                    lo[count] = k; hi[count] = j; depth[count] = d + 1
                    count++
                    children++
                    k = j
                }
                childCount[node] = children.toShort()
                node++
            }
            return CompactTrie(
                chars.copyOf(count), firstChild.copyOf(count), childCount.copyOf(count),
                frequencies.copyOf(count), parents.copyOf(count), words.size
            )
        }
    }
}
