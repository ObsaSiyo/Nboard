package com.nboard.ime

/** Hashed character features, never learned from or sent with user text. Mirrors generate_vector_index.py. */
internal object CharacterVector {
    fun encode(word: String): ByteArray {
        val bits = ByteArray(64)
        for (i in word.indices) {
            feature(word, bits, '1', i)
            if (i + 1 < word.length) feature(word, bits, '2', i, i + 1)
            if (i + 2 < word.length) {
                feature(word, bits, '3', i, i + 1, i + 2)
                feature(word, bits, 's', i, i + 2)
            }
        }
        return bits
    }

    private fun mix(hash: Long, byte: Int): Long = ((hash xor byte.toLong()) * 16777619L) and 0xffffffffL

    private fun append(hash: Long, char: Char): Long {
        val code = char.code
        return when {
            code < 0x80 -> mix(hash, code)
            code < 0x800 -> mix(mix(hash, 0xc0 or (code ushr 6)), 0x80 or (code and 0x3f))
            else -> mix(mix(mix(hash, 0xe0 or (code ushr 12)),
                0x80 or (code ushr 6 and 0x3f)), 0x80 or (code and 0x3f))
        }
    }

    private fun feature(word: String, bits: ByteArray, kind: Char, first: Int, second: Int = -1, third: Int = -1) {
        var hash = append(2166136261L, kind)
        hash = append(hash, word[first])
        if (second >= 0) hash = append(hash, word[second])
        if (third >= 0) hash = append(hash, word[third])
        val bit = hash.toInt() and 511
        bits[bit ushr 3] = (bits[bit ushr 3].toInt() or (1 shl (bit and 7))).toByte()
    }
}
