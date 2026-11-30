package com.nboard.ime

/** [commit] is text that is final; [composing] is the still-editable tail shown underlined. */
internal data class ComposerOutput(val commit: String, val composing: String)

/** Builds one script's syllables or words from key presses, with backspace that undoes one key. */
internal interface ScriptComposer {
    fun accepts(char: Char): Boolean
    fun feed(char: Char): ComposerOutput
    /** New composing text after removing the last key, or null when nothing was composing. */
    fun backspace(): String?
    fun reset()
    val composing: String
}

private const val KOREAN_PACK = "community.korean.dubeolsik"
private const val HINDI_PACK = "community.hindi.transliteration"
private const val ARABIC_PACK = "community.arabic.transliteration"

internal fun scriptComposerFor(layoutPackId: String): ScriptComposer? = when (layoutPackId) {
    KOREAN_PACK -> HangulComposer()
    HINDI_PACK -> DevanagariComposer()
    ARABIC_PACK -> ArabicComposer()
    else -> null
}

/** Korean two-set (dubeolsik) composition of compatibility jamo into syllables. */
internal class HangulComposer : ScriptComposer {
    private companion object {
        const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
        const val JUNG = "ㅏㅐㅑㅒㅓㅔㅕㅖㅗㅘㅙㅚㅛㅜㅝㅞㅟㅠㅡㅢㅣ"
        const val JONG = " ㄱㄲㄳㄴㄵㄶㄷㄹㄺㄻㄼㄽㄾㄿㅀㅁㅂㅄㅅㅆㅇㅈㅊㅋㅌㅍㅎ"
        val vowelPairs = mapOf(
            "ㅗㅏ" to 'ㅘ', "ㅗㅐ" to 'ㅙ', "ㅗㅣ" to 'ㅚ', "ㅜㅓ" to 'ㅝ', "ㅜㅔ" to 'ㅞ', "ㅜㅣ" to 'ㅟ', "ㅡㅣ" to 'ㅢ'
        )
        val finalPairs = mapOf(
            "ㄱㅅ" to 'ㄳ', "ㄴㅈ" to 'ㄵ', "ㄴㅎ" to 'ㄶ', "ㄹㄱ" to 'ㄺ', "ㄹㅁ" to 'ㄻ', "ㄹㅂ" to 'ㄼ',
            "ㄹㅅ" to 'ㄽ', "ㄹㅌ" to 'ㄾ', "ㄹㅍ" to 'ㄿ', "ㄹㅎ" to 'ㅀ', "ㅂㅅ" to 'ㅄ'
        )
        val splitFinal = finalPairs.entries.associate { it.value to it.key }
        val splitVowel = vowelPairs.entries.associate { it.value to it.key }
        fun isVowel(c: Char) = c in JUNG
        fun isConsonant(c: Char) = c in CHO || c in JONG
    }

    // Each slot holds a compatibility jamo, or null.
    private var lead: Char? = null
    private var vowel: Char? = null
    private var tail: Char? = null

    override fun accepts(char: Char) = isVowel(char) || isConsonant(char)

    override val composing: String get() = render()

    private fun render(): String {
        val l = lead
        val v = vowel
        val t = tail
        return when {
            l != null && v != null && CHO.indexOf(l) >= 0 ->
                (0xAC00 + (CHO.indexOf(l) * 21 + JUNG.indexOf(v)) * 28 + (if (t == null) 0 else JONG.indexOf(t))).toChar().toString()
            v != null -> v.toString()
            l != null -> l.toString()
            else -> ""
        }
    }

    override fun reset() { lead = null; vowel = null; tail = null }

    private fun startWith(consonant: Char?, v: Char?) { lead = consonant; vowel = v; tail = null }

    override fun feed(char: Char): ComposerOutput {
        var commit = ""
        if (isVowel(char)) {
            when {
                lead == null && vowel == null -> vowel = char
                lead != null && vowel == null -> vowel = char
                tail != null -> {
                    val t = tail!!
                    val split = splitFinal[t]
                    if (split != null) {
                        val keep = split[0]
                        val move = split[1]
                        tail = keep
                        commit = render()
                        startWith(move, char)
                    } else {
                        tail = null
                        commit = render()
                        startWith(t, char)
                    }
                }
                else -> {
                    val pair = vowelPairs[vowel.toString() + char]
                    if (pair != null) vowel = pair
                    else { commit = render(); startWith(null, char) }
                }
            }
        } else {
            when {
                lead == null && vowel == null -> lead = char
                vowel == null -> { commit = render(); startWith(char, null) }
                lead == null -> { commit = render(); startWith(char, null) }
                tail == null -> if (char in JONG && char != 'ㄸ' && char != 'ㅃ' && char != 'ㅉ') tail = char
                    else { commit = render(); startWith(char, null) }
                else -> {
                    val pair = finalPairs[tail.toString() + char]
                    if (pair != null) tail = pair
                    else { commit = render(); startWith(char, null) }
                }
            }
        }
        return ComposerOutput(commit, render())
    }

    override fun backspace(): String? {
        if (render().isEmpty()) return null
        when {
            tail != null -> tail = splitFinal[tail!!]?.get(0)
            vowel != null -> vowel = splitVowel[vowel!!]?.get(0)
            else -> lead = null
        }
        return render()
    }
}

/** Latin (ITRANS-like) to Devanagari, one word at a time; capitals select retroflex and aspirated forms. */
internal class DevanagariComposer : ScriptComposer {
    private val buffer = StringBuilder()
    override fun accepts(char: Char) = char in 'a'..'z' || char in 'A'..'Z'
    override val composing: String get() = transliterateDevanagari(buffer.toString())
    override fun feed(char: Char): ComposerOutput { buffer.append(char); return ComposerOutput("", composing) }
    override fun backspace(): String? {
        if (buffer.isEmpty()) return null
        buffer.setLength(buffer.length - 1)
        return composing
    }
    override fun reset() = buffer.setLength(0)
}

private val devaConsonants = mapOf(
    "chh" to "छ", "kh" to "ख", "gh" to "घ", "ch" to "च", "jh" to "झ", "Th" to "ठ", "Dh" to "ढ", "th" to "थ",
    "dh" to "ध", "ph" to "फ", "bh" to "भ", "sh" to "श", "Sh" to "ष", "ny" to "ञ", "ng" to "ङ", "GY" to "ज्ञ",
    "k" to "क", "g" to "ग", "c" to "च", "j" to "ज", "T" to "ट", "D" to "ड", "N" to "ण", "t" to "त", "d" to "द",
    "n" to "न", "p" to "प", "b" to "ब", "m" to "म", "y" to "य", "r" to "र", "l" to "ल", "v" to "व", "w" to "व",
    "s" to "स", "h" to "ह", "q" to "क", "x" to "क्ष", "f" to "फ", "z" to "ज"
)
private val devaVowels = mapOf(
    "aa" to ("आ" to "ा"), "ai" to ("ऐ" to "ै"), "au" to ("औ" to "ौ"), "ii" to ("ई" to "ी"), "ee" to ("ई" to "ी"),
    "uu" to ("ऊ" to "ू"), "oo" to ("ऊ" to "ू"), "R" to ("ऋ" to "ृ"),
    "a" to ("अ" to ""), "A" to ("आ" to "ा"), "i" to ("इ" to "ि"), "I" to ("ई" to "ी"), "u" to ("उ" to "ु"),
    "U" to ("ऊ" to "ू"), "e" to ("ए" to "े"), "o" to ("ओ" to "ो")
)
private const val VIRAMA = "्"

/** Greedy longest match; a consonant followed by a consonant gets a virama, a trailing one stays bare (inherent a). */
internal fun transliterateDevanagari(input: String): String {
    val out = StringBuilder()
    var i = 0
    var afterConsonant = false
    while (i < input.length) {
        var matched = false
        for (len in 3 downTo 1) {
            if (i + len > input.length) continue
            val token = input.substring(i, i + len)
            val vowel = devaVowels[token]
            val consonant = devaConsonants[token]
            if (vowel != null) {
                out.append(if (afterConsonant) vowel.second else vowel.first)
                afterConsonant = false
                i += len; matched = true; break
            }
            if (consonant != null) {
                if (afterConsonant) out.append(VIRAMA)
                out.append(consonant)
                afterConsonant = true
                i += len; matched = true; break
            }
        }
        if (!matched) { out.append(input[i]); afterConsonant = false; i++ }
    }
    return out.toString()
}

/** The composer for the active layout pack, or null for ordinary layouts. */
internal fun NboardImeService.activeScriptComposer(): ScriptComposer? {
    val id = activeLayoutPack.id
    if (id != scriptComposerPackId) {
        scriptComposer?.reset()
        scriptComposer = scriptComposerFor(id)
        scriptComposerPackId = id
    }
    return scriptComposer
}

/** Returns true when [text] was consumed as composing input. */
internal fun NboardImeService.composeScriptKey(text: String): Boolean {
    if (isAiMode || isClipboardOpen || isEmojiMode || !allowsEditorPrediction()) return false
    val composer = activeScriptComposer() ?: return false
    val connection = currentInputConnection ?: return false
    val char = text.singleOrNull()
    if (char == null || !composer.accepts(char)) {
        if (composer.composing.isNotEmpty()) { connection.finishComposingText(); composer.reset() }
        return false
    }
    val output = composer.feed(char)
    connection.beginBatchEdit()
    try {
        if (output.commit.isNotEmpty()) connection.commitText(output.commit, 1)
        connection.setComposingText(output.composing, 1)
    } finally {
        connection.endBatchEdit()
    }
    typingSession.pendingReplacement = null
    pendingAutoCorrection = null
    return true
}

/** Backspace inside composing text removes one key; true when handled. */
internal fun NboardImeService.backspaceScriptComposition(): Boolean {
    if (isAiPromptInputActive() || isEmojiSearchInputActive()) return false
    val remaining = activeScriptComposer()?.backspace() ?: return false
    val connection = currentInputConnection ?: return false
    connection.setComposingText(remaining, 1)
    if (remaining.isEmpty()) connection.finishComposingText()
    return true
}

/** Latin letters to Arabic script, one word at a time (chat-alphabet style, vowels mostly implied). */
internal class ArabicComposer : ScriptComposer {
    private val buffer = StringBuilder()
    override fun accepts(char: Char) = char in 'a'..'z' || char in 'A'..'Z'
    override val composing: String get() = transliterateArabic(buffer.toString())
    override fun feed(char: Char): ComposerOutput { buffer.append(char); return ComposerOutput("", composing) }
    override fun backspace(): String? {
        if (buffer.isEmpty()) return null
        buffer.setLength(buffer.length - 1)
        return composing
    }
    override fun reset() = buffer.setLength(0)
}

private val arabicDigraphs = mapOf(
    "sh" to "ش", "kh" to "خ", "gh" to "غ", "th" to "ث", "dh" to "ذ", "ch" to "تش",
    "aa" to "ا", "ee" to "ي", "ii" to "ي", "oo" to "و", "uu" to "و", "ou" to "و"
)
private val arabicLetters = mapOf(
    'b' to "ب", 't' to "ت", 'j' to "ج", 'H' to "ح", 'h' to "ه", 'd' to "د", 'r' to "ر", 'z' to "ز", 's' to "س",
    'S' to "ص", 'D' to "ض", 'T' to "ط", 'Z' to "ظ", 'f' to "ف", 'q' to "ق", 'k' to "ك", 'l' to "ل", 'm' to "م",
    'n' to "ن", 'w' to "و", 'y' to "ي", 'g' to "غ", 'p' to "ب", 'v' to "ف", 'c' to "ك", 'x' to "كس", 'K' to "خ",
    'A' to "ع", 'E' to "ء"
)
private val shortVowels = setOf('a', 'e', 'i', 'o', 'u')

internal fun transliterateArabic(input: String): String {
    val out = StringBuilder()
    var i = 0
    while (i < input.length) {
        val pair = if (i + 2 <= input.length) arabicDigraphs[input.substring(i, i + 2)] else null
        if (pair != null) { out.append(pair); i += 2; continue }
        val c = input[i]
        val letter = arabicLetters[c]
        when {
            letter != null -> out.append(letter)
            c in shortVowels && (i == 0) -> out.append("ا")
            c in shortVowels && i == input.length - 1 ->
                out.append(when (c) { 'a' -> "ا"; 'i', 'e' -> "ي"; else -> "و" })
            c in shortVowels -> Unit // short vowels are not written inside a word
            else -> out.append(c)
        }
        i++
    }
    return out.toString()
}
