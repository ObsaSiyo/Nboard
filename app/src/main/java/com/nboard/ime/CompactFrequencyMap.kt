package com.nboard.ime

/**
 * Read-only string -> positive Int table: open addressing over two flat arrays, so there is no node, boxed
 * Integer or per-entry object. Built once from a regular map; the source can then be dropped.
 * Absent keys read as 0, which is also what a word with no frequency means to callers.
 */
internal class CompactFrequencyMap(source: Map<String, Int>) {
    private val keys: Array<String?>
    private val values: IntArray
    private val mask: Int
    val size: Int = source.size

    init {
        // Load factor stays at or below one half, which keeps linear-probe chains short.
        var capacity = 16
        while (capacity < source.size * 2) capacity = capacity shl 1
        keys = arrayOfNulls(capacity)
        values = IntArray(capacity)
        mask = capacity - 1
        source.forEach { (word, frequency) ->
            var slot = slotOf(word)
            while (keys[slot] != null) slot = (slot + 1) and mask
            keys[slot] = word
            values[slot] = frequency
        }
    }

    private fun slotOf(key: String): Int {
        val hash = key.hashCode()
        return (hash xor (hash ushr 16)) and mask
    }

    private fun indexOf(key: String): Int {
        var slot = slotOf(key)
        while (true) {
            val candidate = keys[slot] ?: return -1
            if (candidate == key) return slot
            slot = (slot + 1) and mask
        }
    }

    operator fun get(key: String): Int = indexOf(key).let { if (it < 0) 0 else values[it] }

    fun containsKey(key: String): Boolean = indexOf(key) >= 0

    inline fun forEachEntry(action: (String, Int) -> Unit) {
        for (slot in 0 until capacity()) {
            val key = keyAt(slot) ?: continue
            action(key, valueAt(slot))
        }
    }

    fun capacity(): Int = keys.size
    fun keyAt(slot: Int): String? = keys[slot]
    fun valueAt(slot: Int): Int = values[slot]
}
