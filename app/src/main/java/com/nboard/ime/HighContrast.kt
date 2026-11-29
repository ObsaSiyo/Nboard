package com.nboard.ime

import android.content.ContentResolver
import android.provider.Settings

/** The platform's "High contrast text" switch; the key is not in the public SDK. */
internal fun isHighContrastText(resolver: ContentResolver): Boolean =
    Settings.Secure.getInt(resolver, "high_text_contrast_enabled", 0) == 1
