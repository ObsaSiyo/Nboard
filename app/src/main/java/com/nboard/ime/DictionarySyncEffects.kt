package com.nboard.ime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private const val MAX_SYNC_BODY = 1_048_576
private const val MAX_SYNC_PLAINTEXT = 524_288
private val SYNC_MAGIC = byteArrayOf(0x4e, 0x42, 0x44, 0x53, 1)

internal fun encodeDictionary(data: DictionaryData): ByteArray {
    val root = JSONObject().put("version", 1)
    fun counts(values: Map<String, Int>): JSONObject = JSONObject().apply {
        values.toSortedMap().forEach { (key, value) -> put(key, value) }
    }
    root.put("words", counts(data.words)).put("bigrams", counts(data.bigrams))
        .put("trigrams", counts(data.trigrams))
        .put("replacements", JSONObject(data.replacements.toSortedMap()))
    return root.toString().toByteArray(StandardCharsets.UTF_8).also {
        require(it.size <= MAX_SYNC_PLAINTEXT) { "Dictionary exceeds encrypted sync size limit" }
    }
}

internal fun decodeDictionary(bytes: ByteArray): DictionaryData {
    require(bytes.size <= MAX_SYNC_PLAINTEXT) { "Dictionary exceeds sync size limit" }
    val root = JSONObject(String(bytes, StandardCharsets.UTF_8))
    require(root.getInt("version") == 1) { "Unsupported dictionary version" }
    fun countMap(name: String): Map<String, Int> {
        val json = root.getJSONObject(name)
        require(json.length() <= 20_000) { "Too many dictionary entries" }
        return json.keys().asSequence().associateWith { key ->
            require(key.isNotBlank() && key.length <= 120) { "Invalid dictionary key" }
            json.getInt(key).also { require(it in 1..1_000_000) { "Invalid dictionary count" } }
        }
    }
    val replacements = root.getJSONObject("replacements")
    require(replacements.length() <= 5_000) { "Too many replacements" }
    val phrases = replacements.keys().asSequence().associateWith { key ->
        require(key.isNotBlank() && key.length <= 120) { "Invalid shortcut" }
        replacements.getString(key).also { require(it.isNotBlank() && it.length <= 4_096) { "Invalid phrase" } }
    }
    return DictionaryData(countMap("words"), countMap("bigrams"), countMap("trigrams"), phrases)
}

/** Versioned binary envelope: magic/version, random 16-byte salt, random 12-byte nonce, GCM ciphertext/tag. */
internal fun encryptDictionary(data: DictionaryData, passphrase: String): ByteArray {
    require(passphrase.length >= 12 && passphrase != "") { "Passphrase must be at least 12 characters" }
    val salt = ByteArray(16).also(SecureRandom()::nextBytes)
    val nonce = ByteArray(12).also(SecureRandom()::nextBytes)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    val key = dictionaryKey(passphrase, salt)
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
    cipher.updateAAD(SYNC_MAGIC)
    return SYNC_MAGIC + salt + nonce + cipher.doFinal(encodeDictionary(data))
}

internal fun decryptDictionary(body: ByteArray, passphrase: String): DictionaryData {
    require(body.size in (SYNC_MAGIC.size + 16 + 12 + 16)..MAX_SYNC_BODY &&
        body.copyOfRange(0, SYNC_MAGIC.size).contentEquals(SYNC_MAGIC)) { "Invalid encrypted dictionary" }
    val salt = body.copyOfRange(SYNC_MAGIC.size, SYNC_MAGIC.size + 16)
    val nonce = body.copyOfRange(SYNC_MAGIC.size + 16, SYNC_MAGIC.size + 28)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, dictionaryKey(passphrase, salt), GCMParameterSpec(128, nonce))
    cipher.updateAAD(SYNC_MAGIC)
    return decodeDictionary(cipher.doFinal(body, SYNC_MAGIC.size + 28, body.size - SYNC_MAGIC.size - 28))
}

private fun dictionaryKey(passphrase: String, salt: ByteArray): SecretKeySpec {
    val spec = PBEKeySpec(passphrase.toCharArray(), salt, 310_000, 256)
    return try {
        SecretKeySpec(SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded, "AES")
    } finally { spec.clearPassword() }
}

internal sealed interface WebDavRead {
    data class Found(val body: ByteArray, val etag: String) : WebDavRead
    data object Missing : WebDavRead
}
internal enum class WebDavWrite { SAVED, PRECONDITION_FAILED }

internal data class DictionarySyncPorts(
    val capture: suspend () -> DictionaryLocal,
    /** Compare current local data AND baseline with expected; commit both together and reload live IME maps. */
    val apply: suspend (expected: DictionaryLocal, merged: DictionaryData) -> Boolean,
    val read: suspend (DictionarySyncConfig) -> WebDavRead,
    val write: suspend (DictionarySyncConfig, ByteArray, String?) -> WebDavWrite,
    val savedPassword: suspend () -> String,
    val saveSettings: suspend (String, String, String?) -> Unit
)

/** Network errors never disclose response bodies, passphrases, passwords, or dictionary contents. */
internal suspend fun runDictionarySyncEffect(effect: DictionarySyncEffect, ports: DictionarySyncPorts): DictionarySyncAction {
    effect as DictionarySyncEffect.Execute
    try {
        val password = effect.config.password.ifEmpty { ports.savedPassword() }
        require(password.isNotEmpty()) { "WebDAV password is required" }
        require(effect.passphrase.length >= 12 && effect.passphrase != password) {
            "Choose an encryption passphrase different from the WebDAV password"
        }
        val config = effect.config.copy(password = password)
        validateWebDavUrl(config.url)
        val original = ports.capture()
        // A previous conflict resolution must re-fetch and re-check every precondition.
        val downloaded = ports.read(config)
        val remote = when (downloaded) {
            is WebDavRead.Found -> DictionaryRemote(decryptDictionary(downloaded.body, effect.passphrase), downloaded.etag)
            WebDavRead.Missing -> DictionaryRemote(null, null)
        }
        if (effect.pending != null && (effect.pending.original != original || effect.pending.remote != remote))
            return DictionarySyncAction.Completed(effect.request, "Dictionary changed since conflict review. Sync again.")
        val merged = mergeDictionary(original.baseline, original.data, remote.data ?: DictionaryData(), effect.useLocal)
        if (merged.conflicts.isNotEmpty() && effect.useLocal == null)
            return DictionarySyncAction.Prepared(effect.request, DictionaryPending(original, remote, merged.conflicts))
        if (ports.capture() != original)
            return DictionarySyncAction.Completed(effect.request, "Local dictionary changed during sync. Sync again.")
        // If-Match uses the GET's strong entity tag; an absent object uses If-None-Match: *.
        if (ports.write(config, encryptDictionary(merged.data, effect.passphrase), remote.etag) == WebDavWrite.PRECONDITION_FAILED)
            return DictionarySyncAction.Completed(effect.request, "Remote dictionary changed during upload. Nothing was applied locally; sync again.")
        if (!ports.apply(original, merged.data))
            return DictionarySyncAction.Completed(effect.request, "Remote saved, but local dictionary changed. Sync again to reconcile.")
        ports.saveSettings(config.url, config.username, effect.config.password.takeIf { it.isNotEmpty() })
        return DictionarySyncAction.Completed(effect.request, "Encrypted dictionary synced.")
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return DictionarySyncAction.Completed(effect.request, "Sync failed. Check URL, credentials, passphrase, connectivity and remote file; sync again to reconcile.")
    }
}

internal fun validateWebDavUrl(raw: String): URL {
    val uri = URI(raw)
    require(uri.scheme == "https" && !uri.host.isNullOrBlank() && uri.rawUserInfo == null &&
        uri.rawQuery == null && uri.rawFragment == null && uri.rawPath?.isNotBlank() == true) {
        "HTTPS WebDAV file URL required without embedded credentials"
    }
    return uri.toURL()
}

/** Explicit HTTP adapter: redirects are rejected to prevent credential forwarding. */
internal suspend fun webDavRead(config: DictionarySyncConfig): WebDavRead = withContext(Dispatchers.IO) {
    val connection = webDavConnection(config, "GET")
    try {
        when (connection.responseCode) {
            404 -> WebDavRead.Missing
            200 -> {
                val etag = connection.getHeaderField("ETag")
                require(etag != null && etag.length in 2..256 && etag.first() == '"' &&
                    etag.last() == '"' && etag.none { it == '\r' || it == '\n' }) { "Strong ETag required" }
                require(connection.contentLengthLong <= MAX_SYNC_BODY) { "Remote dictionary too large" }
                val bytes = connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        require(output.size() + n <= MAX_SYNC_BODY) { "Remote dictionary too large" }
                        output.write(buffer, 0, n)
                    }
                    output.toByteArray()
                }
                WebDavRead.Found(bytes, etag)
            }
            else -> error("WebDAV GET failed")
        }
    } finally { connection.disconnect() }
}

internal suspend fun webDavWrite(config: DictionarySyncConfig, body: ByteArray, etag: String?): WebDavWrite =
    withContext(Dispatchers.IO) {
        require(body.size <= MAX_SYNC_BODY)
        val connection = webDavConnection(config, "PUT")
        try {
            connection.setRequestProperty("Content-Type", "application/octet-stream")
            if (etag == null) connection.setRequestProperty("If-None-Match", "*")
            else connection.setRequestProperty("If-Match", etag)
            connection.doOutput = true
            connection.setFixedLengthStreamingMode(body.size)
            connection.outputStream.use { it.write(body) }
            when (connection.responseCode) {
                200, 201, 204 -> WebDavWrite.SAVED
                409, 412 -> WebDavWrite.PRECONDITION_FAILED
                else -> error("WebDAV PUT failed")
            }
        } finally { connection.disconnect() }
    }

private fun webDavConnection(config: DictionarySyncConfig, method: String): HttpURLConnection {
    val connection = validateWebDavUrl(config.url).openConnection() as HttpURLConnection
    connection.instanceFollowRedirects = false
    connection.connectTimeout = 15_000
    connection.readTimeout = 15_000
    connection.requestMethod = method
    val credentials = "${config.username}:${config.password}".toByteArray(StandardCharsets.UTF_8)
    connection.setRequestProperty("Authorization", "Basic ${Base64.getEncoder().encodeToString(credentials)}")
    credentials.fill(0)
    return connection
}
