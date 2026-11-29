package com.nboard.ime

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val FEATURE_SECRET_ALIAS = "nboard_feature_secrets_v1"
private const val FEATURE_SECRET_PREFIX = "feature_secret_v1_"
private const val FEATURE_SECRET_MAX = 16_384

/** Only ciphertext and nonce live in nboard_settings (excluded from Android backup). */
internal fun readFeatureSecret(context: Context, key: String): String {
    require(key.matches(Regex("[a-zA-Z0-9_]{1,64}")))
    val raw = context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
        .getString(FEATURE_SECRET_PREFIX + key, null) ?: return ""
    val body = Base64.decode(raw, Base64.NO_WRAP)
    require(body.size in 29..(FEATURE_SECRET_MAX + 28)) { "Invalid encrypted secret" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.DECRYPT_MODE, featureSecretKey(create = false), GCMParameterSpec(128, body, 0, 12))
    cipher.updateAAD(key.toByteArray(Charsets.UTF_8))
    return String(cipher.doFinal(body, 12, body.size - 12), Charsets.UTF_8)
}

internal fun writeFeatureSecret(context: Context, key: String, value: String) {
    require(key.matches(Regex("[a-zA-Z0-9_]{1,64}")))
    val prefs = context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE)
    val name = FEATURE_SECRET_PREFIX + key
    if (value.isEmpty()) {
        check(prefs.edit().remove(name).commit()) { "Could not remove encrypted secret" }
        return
    }
    val plain = value.toByteArray(Charsets.UTF_8)
    require(plain.size <= FEATURE_SECRET_MAX) { "Secret too large" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    // Android Keystore requires the provider to generate the encryption IV.
    cipher.init(Cipher.ENCRYPT_MODE, featureSecretKey(create = true))
    cipher.updateAAD(key.toByteArray(Charsets.UTF_8))
    val encoded = Base64.encodeToString(cipher.iv + cipher.doFinal(plain), Base64.NO_WRAP)
    plain.fill(0)
    check(prefs.edit().putString(name, encoded).commit()) { "Could not save encrypted secret" }
}

@Synchronized
private fun featureSecretKey(create: Boolean): SecretKey {
    val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
    (store.getKey(FEATURE_SECRET_ALIAS, null) as? SecretKey)?.let { return it }
    check(create) { "Encryption key unavailable; encrypted secret cannot be recovered" }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
    generator.init(KeyGenParameterSpec.Builder(FEATURE_SECRET_ALIAS,
        KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
        .setKeySize(256)
        .build())
    return generator.generateKey()
}
