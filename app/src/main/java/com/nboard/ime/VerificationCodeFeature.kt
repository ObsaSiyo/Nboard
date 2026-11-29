package com.nboard.ime

private val verificationContext = Regex("(?i)\\b(?:(?:verification|security|authentication|auth|login|one[- ]time)\\s+code|passcode|otp|code(?:\\s+de\\s+(?:vérification|connexion|sécurité))?)\\b")
private val verificationNumber = Regex("^(?:\\s|:|=|–|—)*(?:(?:is|est)\\b[\\s:]*)?([0-9]{3}[ -][0-9]{3}|[0-9]{4}[ -][0-9]{4}|[0-9]{4,8})(?![\\p{L}\\p{N}]|[ -][0-9])", RegexOption.IGNORE_CASE)
private val bareVerificationNumber = Regex("(?:[0-9]{3}[ -][0-9]{3}|[0-9]{4}[ -][0-9]{4}|[0-9]{4,8})")

/** Deliberately conservative: numbers need a code label unless the entire pasted value is a code. */
internal fun extractVerificationCodes(source: String): List<String> {
    val text = source.take(8192).trim()
    if (bareVerificationNumber.matches(text)) return listOf(text.filter(Char::isDigit))
    return verificationContext.findAll(text).flatMap { label ->
        val tail = text.substring(label.range.last + 1, minOf(text.length, label.range.last + 97))
            .substringBefore('\n').substringBefore(';')
        verificationNumber.findAll(tail).take(1).map { it.groupValues[1].filter(Char::isDigit) }
    }.distinct().take(8).toList()
}

/** A copied message with exactly one labelled code offers just that code; bare codes paste as-is. */
internal fun clipboardVerificationCode(text: String): String? =
    extractVerificationCodes(text).singleOrNull()?.takeIf { it != text.trim() }

internal data class VerificationCodeState(
    val editor: FeatureEditorSnapshot?,
    val source: String = "",
    val codes: List<String> = emptyList(),
    val status: String? = null,
    val reading: Boolean = false,
    val request: Long = 0
)
internal sealed interface VerificationCodeAction {
    data class Edit(val text: String) : VerificationCodeAction
    data object Paste : VerificationCodeAction
    data class Pasted(val request: Long, val text: String?) : VerificationCodeAction
    data class Choose(val code: String) : VerificationCodeAction
    data class Inserted(val success: Boolean) : VerificationCodeAction
}
internal sealed interface VerificationCodeEffect {
    data class ReadClipboard(val request: Long) : VerificationCodeEffect
    data class Insert(val editor: FeatureEditorSnapshot, val code: String) : VerificationCodeEffect
}
internal fun reduceVerificationCode(state: VerificationCodeState, action: VerificationCodeAction): FeatureTransition<VerificationCodeState, VerificationCodeEffect> =
    when (action) {
        is VerificationCodeAction.Edit -> FeatureTransition(state.copy(source = action.text.take(8192),
            codes = extractVerificationCodes(action.text), status = null, reading = false, request = state.request + 1))
        VerificationCodeAction.Paste -> FeatureTransition(state.copy(reading = true, status = null, request = state.request + 1),
            listOf(VerificationCodeEffect.ReadClipboard(state.request + 1)))
        is VerificationCodeAction.Pasted -> if (action.request != state.request) FeatureTransition(state) else {
            val source = action.text.orEmpty().take(8192)
            val codes = extractVerificationCodes(source)
            FeatureTransition(state.copy(source = source, codes = codes, reading = false,
                status = if (source.isEmpty()) "Clipboard has no readable text." else if (codes.isEmpty()) "No clearly identified numeric code found. Paste just the code to use it." else null))
        }
        is VerificationCodeAction.Choose -> {
            if (state.editor == null || action.code !in state.codes) FeatureTransition(state)
            else FeatureTransition(state.copy(status = null), listOf(VerificationCodeEffect.Insert(state.editor, action.code)))
        }
        is VerificationCodeAction.Inserted -> FeatureTransition(state.copy(
            source = if (action.success) "" else state.source,
            codes = if (action.success) emptyList() else state.codes,
            status = if (action.success) "Code inserted." else "The editor changed. Reopen Codes before inserting."))
    }

internal fun runVerificationCodeEffect(effect: VerificationCodeEffect, editor: FeatureEditorPorts): VerificationCodeAction =
    when (effect) {
        is VerificationCodeEffect.ReadClipboard -> VerificationCodeAction.Pasted(effect.request, editor.readClipboard())
        is VerificationCodeEffect.Insert -> VerificationCodeAction.Inserted(editor.insertText(effect.editor, effect.code))
    }
