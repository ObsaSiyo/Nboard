package com.nboard.ime

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FeatureSecretsTest {
    @Test fun keystoreRoundTripNeverStoresThePlaintextAndSupportsReplacementAndRemoval() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val key = "test_" + UUID.randomUUID().toString().replace('-', '_')
        val first = "private_token_" + UUID.randomUUID()
        val second = "replacement_" + UUID.randomUUID()
        try {
            writeFeatureSecret(context, key, first)
            assertEquals(first, readFeatureSecret(context, key))
            val values = context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).all.values
            assertFalse(values.filterIsInstance<String>().any { first in it })
            writeFeatureSecret(context, key, second)
            assertEquals(second, readFeatureSecret(context, key))
            writeFeatureSecret(context, key, "")
            assertEquals("", readFeatureSecret(context, key))
        } finally {
            writeFeatureSecret(context, key, "")
        }
    }
}
