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
