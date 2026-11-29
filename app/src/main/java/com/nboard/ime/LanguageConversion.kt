package com.nboard.ime

import java.util.Locale

internal enum class LanguageModelKind { CHINESE, JAPANESE, LATIN }

internal data class LanguageCandidate(val text: String, val consumed: Int, val reading: String)

/** Input is intercepted only when the selected downloadable dictionary is available. */
internal data class LanguageInput(
    val type: (String) -> Boolean,
    val backspace: () -> Boolean,
    val reset: () -> Unit,
    val contextChanged: () -> Unit
)

internal fun normalizePinyin(value: String): String = buildString(value.length) {
    for (ch in value.lowercase(Locale.ROOT)) when (ch) {
        'ü', 'v' -> append('v')
        ':' -> if (isNotEmpty() && last() == 'u') this[lastIndex] = 'v'
        in 'a'..'z' -> append(ch)
        in '0'..'9', ' ', '-', '\'' -> Unit
        else -> return@buildString
    }
}

/** Produces kana for complete romaji syllables, leaving incomplete input visible as Latin preedit. */
internal fun romajiToKana(input: String): String {
    val raw = input.lowercase(Locale.ROOT)
    val out = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val ch = raw[i]
        if (ch == '\'') { i++; continue }
        if (ch == 'n' && i + 1 < raw.length && raw[i + 1] == '\'') {
            out.append('ん'); i += 2; continue
        }
        if (i + 1 < raw.length && ch == raw[i + 1] && ch !in "aeioun" && ch in 'a'..'z') {
            out.append('っ'); i++; continue
        }
        if (ch == 'n' && i + 1 < raw.length && raw[i + 1] !in "aiueoyn") {
            out.append('ん'); i++; continue
        }
        val match = (minOf(3, raw.length - i) downTo 1).firstNotNullOfOrNull { length ->
            ROMAJI[raw.substring(i, i + length)]?.let { it to length }
        }
        if (match != null) {
            out.append(match.first); i += match.second
        } else {
            out.append(ch); i++
        }
    }
    return out.toString()
}

private val ROMAJI = mapOf(
    "a" to "あ", "i" to "い", "u" to "う", "e" to "え", "o" to "お",
    "ka" to "か", "ki" to "き", "ku" to "く", "ke" to "け", "ko" to "こ",
    "sa" to "さ", "shi" to "し", "su" to "す", "se" to "せ", "so" to "そ",
    "ta" to "た", "chi" to "ち", "tsu" to "つ", "te" to "て", "to" to "と",
    "na" to "な", "ni" to "に", "nu" to "ぬ", "ne" to "ね", "no" to "の",
    "ha" to "は", "hi" to "ひ", "fu" to "ふ", "he" to "へ", "ho" to "ほ",
    "ma" to "ま", "mi" to "み", "mu" to "む", "me" to "め", "mo" to "も",
    "ya" to "や", "yu" to "ゆ", "yo" to "よ", "ra" to "ら", "ri" to "り",
    "ru" to "る", "re" to "れ", "ro" to "ろ", "wa" to "わ", "wo" to "を", "n" to "ん",
    "ga" to "が", "gi" to "ぎ", "gu" to "ぐ", "ge" to "げ", "go" to "ご",
    "za" to "ざ", "ji" to "じ", "zu" to "ず", "ze" to "ぜ", "zo" to "ぞ",
    "da" to "だ", "di" to "ぢ", "du" to "づ", "de" to "で", "do" to "ど",
    "ba" to "ば", "bi" to "び", "bu" to "ぶ", "be" to "べ", "bo" to "ぼ",
    "pa" to "ぱ", "pi" to "ぴ", "pu" to "ぷ", "pe" to "ぺ", "po" to "ぽ",
    "kya" to "きゃ", "kyu" to "きゅ", "kyo" to "きょ",
    "sha" to "しゃ", "shu" to "しゅ", "sho" to "しょ",
    "cha" to "ちゃ", "chu" to "ちゅ", "cho" to "ちょ",
    "nya" to "にゃ", "nyu" to "にゅ", "nyo" to "にょ",
    "hya" to "ひゃ", "hyu" to "ひゅ", "hyo" to "ひょ",
    "mya" to "みゃ", "myu" to "みゅ", "myo" to "みょ",
    "rya" to "りゃ", "ryu" to "りゅ", "ryo" to "りょ",
    "gya" to "ぎゃ", "gyu" to "ぎゅ", "gyo" to "ぎょ",
    "ja" to "じゃ", "ju" to "じゅ", "jo" to "じょ",
    "bya" to "びゃ", "byu" to "びゅ", "byo" to "びょ",
    "pya" to "ぴゃ", "pyu" to "ぴゅ", "pyo" to "ぴょ",
    "fa" to "ふぁ", "fi" to "ふぃ", "fe" to "ふぇ", "fo" to "ふぉ",
    "she" to "しぇ", "che" to "ちぇ", "je" to "じぇ",
    "wi" to "うぃ", "we" to "うぇ", "va" to "ゔぁ", "vi" to "ゔぃ",
    "vu" to "ゔ", "ve" to "ゔぇ", "vo" to "ゔぉ",
    "la" to "ぁ", "li" to "ぃ", "lu" to "ぅ", "le" to "ぇ", "lo" to "ぉ",
    "lya" to "ゃ", "lyu" to "ゅ", "lyo" to "ょ", "ltu" to "っ",
    "xa" to "ぁ", "xi" to "ぃ", "xu" to "ぅ", "xe" to "ぇ", "xo" to "ぉ",
    "xya" to "ゃ", "xyu" to "ゅ", "xyo" to "ょ", "xtu" to "っ"
)

internal fun conversionReading(kind: LanguageModelKind, preedit: String): String = when (kind) {
    LanguageModelKind.CHINESE -> normalizePinyin(preedit)
    LanguageModelKind.JAPANESE -> romajiToKana(preedit)
    LanguageModelKind.LATIN -> preedit.lowercase(Locale.ROOT)
}

/** Longest matching phrase first; fallback reading is always available to avoid trapping text. */
internal fun conversionCandidates(
    kind: LanguageModelKind,
    preedit: String,
    lookup: (String, Int) -> List<String>
): List<LanguageCandidate> {
    if (preedit.isEmpty()) return emptyList()
    val reading = conversionReading(kind, preedit)
    val result = ArrayList<LanguageCandidate>(9)
    if (reading.isNotEmpty()) {
        for (end in reading.length downTo 1) {
            if (kind == LanguageModelKind.LATIN && end != reading.length) continue
            val segment = reading.substring(0, end)
            if (kind == LanguageModelKind.JAPANESE && segment.any { it in 'a'..'z' }) continue
            val consumed = (preedit.length downTo 1).firstOrNull { length ->
                conversionReading(kind, preedit.take(length)) == segment
            } ?: continue
            for (word in lookup(segment, 8)) {
                if (result.none { it.text == word && it.consumed == consumed })
                    result.add(LanguageCandidate(word, consumed, segment))
                if (result.size == 8) break
            }
            if (result.size == 8) break
        }
    }
    result.add(LanguageCandidate(if (kind == LanguageModelKind.LATIN) preedit else reading.ifEmpty { preedit }, preedit.length, reading))
    return result
}
