package com.nboard.ime

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.Locale

/** Indexes only previous words and byte offsets; the bigram rows stay in the mapped file. */
internal class MappedBigramDictionary(buffer: ByteBuffer) {
    private val data = buffer.asReadOnlyBuffer()
    private val offsetsByPrevious: Map<String, IntArray>
    private val frequenciesSorted: Boolean

    init {
        val offsets = HashMap<String, OffsetList>()
        var lineStart = 0
        var lastFrequency = Long.MAX_VALUE
        var sorted = true
        while (lineStart < data.limit()) {
            var lineEnd = lineStart
            while (lineEnd < data.limit() && data.get(lineEnd) != NEWLINE) lineEnd++
            val previousStart = skipSpaces(lineStart, lineEnd)
            val previousEnd = tokenEnd(previousStart, lineEnd)
            if (previousEnd > previousStart && previousEnd < lineEnd) {
                val previous = normalize(decode(previousStart, previousEnd))
                if (previous.length in 1..MAX_WORD_LENGTH) {
                    offsets.getOrPut(previous) { OffsetList() }.add(lineStart)
                }
            }
            val nextStart = skipSpaces(previousEnd, lineEnd)
            val nextEnd = tokenEnd(nextStart, lineEnd)
            val frequencyStart = skipSpaces(nextEnd, lineEnd)
            val frequency = parsePositiveLong(frequencyStart, tokenEnd(frequencyStart, lineEnd))
            if (frequency == null) sorted = false
            else {
                if (frequency > lastFrequency) sorted = false
                lastFrequency = frequency
            }
            lineStart = lineEnd + 1
        }
        offsetsByPrevious = offsets.mapValues { it.value.toArray() }
        frequenciesSorted = sorted
    }

    fun hasContext(previous: String): Boolean = offsetsByPrevious.containsKey(normalize(previous))

    fun topMatches(previous: String, prefix: String, limit: Int): List<Pair<String, Long>> {
        if (limit <= 0) return emptyList()
        val offsets = offsetsByPrevious[normalize(previous)] ?: return emptyList()
        val normalizedPrefix = normalize(prefix)
        val best = ArrayList<Pair<String, Long>>(minOf(limit, offsets.size))
        for (offset in offsets) {
            val lineEnd = lineEnd(offset)
            val previousEnd = tokenEnd(skipSpaces(offset, lineEnd), lineEnd)
            var start = skipSpaces(previousEnd, lineEnd)
            val currentEnd = tokenEnd(start, lineEnd)
            if (start == currentEnd) continue
            val wordStart = start
            start = skipSpaces(currentEnd, lineEnd)
            val frequencyEnd = tokenEnd(start, lineEnd)
            if (start == frequencyEnd) continue
            val frequency = parsePositiveLong(start, frequencyEnd) ?: continue
            if (frequenciesSorted && best.size == limit && frequency < best.last().second) break
            val word = normalize(decode(wordStart, currentEnd))
            if (word.length !in 1..MAX_WORD_LENGTH || !word.startsWith(normalizedPrefix)) continue

            val oldIndex = best.indexOfFirst { it.first == word }
            if (oldIndex >= 0) {
                if (best[oldIndex].second >= frequency) continue
                best.removeAt(oldIndex)
            }
            val entry = word to frequency
            val index = best.indexOfFirst { compare(entry, it) < 0 }
            if (index < 0) {
                if (best.size < limit) best.add(entry)
            } else {
                best.add(index, entry)
                if (best.size > limit) best.removeAt(limit)
            }
        }
        return best
    }

    private fun lineEnd(start: Int): Int {
        var end = start
        while (end < data.limit() && data.get(end) != NEWLINE) end++
        return end
    }

    private fun tokenEnd(start: Int, end: Int): Int {
        var index = start
        while (index < end && !isSpace(data.get(index))) index++
        return index
    }

    private fun skipSpaces(start: Int, end: Int): Int {
        var index = start
        while (index < end && isSpace(data.get(index))) index++
        return index
    }

    private fun decode(start: Int, end: Int): String {
        val view = data.asReadOnlyBuffer()
        view.position(start)
        view.limit(end)
        return StandardCharsets.UTF_8.decode(view).toString()
    }

    private fun parsePositiveLong(start: Int, end: Int): Long? {
        var value = 0L
        for (i in start until end) {
            val digit = data.get(i).toInt() - '0'.code
            if (digit !in 0..9 || value > (Long.MAX_VALUE - digit) / 10) return null
            value = value * 10 + digit
        }
        return value.takeIf { it > 0L }
    }

    private class OffsetList {
        private var values = IntArray(8)
        private var size = 0

        fun add(offset: Int) {
            if (size == values.size) values = values.copyOf(values.size * 2)
            values[size++] = offset
        }

        fun toArray(): IntArray = values.copyOf(size)
    }

    private companion object {
        const val NEWLINE: Byte = 10
        const val MAX_WORD_LENGTH = 32

        fun isSpace(byte: Byte): Boolean = byte == 32.toByte() || byte == 9.toByte() || byte == 13.toByte()

        fun normalize(raw: String): String = raw.lowercase(Locale.US)
            .replace('’', '\'')
            .replace('‘', '\'')
            .replace('ʼ', '\'')
            .replace('`', '\'')
            .replace('´', '\'')
            .replace('‛', '\'')
            .replace('＇', '\'')

        fun compare(first: Pair<String, Long>, second: Pair<String, Long>): Int {
            val frequency = second.second.compareTo(first.second)
            if (frequency != 0) return frequency
            val length = first.first.length.compareTo(second.first.length)
            return if (length != 0) length else first.first.compareTo(second.first)
        }
    }
}
