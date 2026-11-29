package com.nboard.ime

import android.content.Context

internal enum class SkinTone(val label: String, val modifier: Int?) {
    DEFAULT("Default (yellow)", null),
    LIGHT("Light", 0x1F3FB),
    MEDIUM_LIGHT("Medium-light", 0x1F3FC),
    MEDIUM("Medium", 0x1F3FD),
    MEDIUM_DARK("Medium-dark", 0x1F3FE),
    DARK("Dark", 0x1F3FF)
}

private val modifierBaseRanges = listOf(
    0x261D..0x261D, 0x26F9..0x26F9, 0x270A..0x270D, 0x1F385..0x1F385, 0x1F3C2..0x1F3C4, 0x1F3C7..0x1F3C7,
    0x1F3CA..0x1F3CC, 0x1F442..0x1F443, 0x1F446..0x1F450, 0x1F466..0x1F469, 0x1F46B..0x1F46E,
    0x1F470..0x1F478, 0x1F47C..0x1F47C, 0x1F481..0x1F483, 0x1F485..0x1F487, 0x1F48F..0x1F48F,
    0x1F491..0x1F491, 0x1F4AA..0x1F4AA, 0x1F574..0x1F575, 0x1F57A..0x1F57A, 0x1F590..0x1F590,
    0x1F595..0x1F596, 0x1F645..0x1F647, 0x1F64B..0x1F64F, 0x1F6A3..0x1F6A3, 0x1F6B4..0x1F6B6,
    0x1F6C0..0x1F6C0, 0x1F6CC..0x1F6CC, 0x1F90C..0x1F90C, 0x1F90F..0x1F90F, 0x1F918..0x1F91F,
    0x1F926..0x1F926, 0x1F930..0x1F939, 0x1F93C..0x1F93E, 0x1F977..0x1F977, 0x1F9B5..0x1F9B6,
    0x1F9B8..0x1F9B9, 0x1F9BB..0x1F9BB, 0x1F9CD..0x1F9CF, 0x1F9D1..0x1F9DD, 0x1FAC3..0x1FAC5,
    0x1FAF0..0x1FAF8
)

private fun isModifierBase(cp: Int) = modifierBaseRanges.any { cp in it }

/** Inserts [tone] after every person/hand base; emoji that already carry a tone or have no base are unchanged. */
internal fun applySkinTone(emoji: String, tone: SkinTone): String {
    val modifier = tone.modifier ?: return emoji
    val points = emoji.codePoints().toArray()
    if (points.any { it in 0x1F3FB..0x1F3FF }) return emoji
    val tint = String(Character.toChars(modifier))
    return buildString {
        points.forEachIndexed { index, cp ->
            appendCodePoint(cp)
            if (isModifierBase(cp)) {
                // The tone must directly follow the base, before any variation selector.
                if (points.getOrNull(index + 1) == 0xFE0F) return@forEachIndexed
                append(tint)
            } else if (cp == 0xFE0F && index > 0 && isModifierBase(points[index - 1])) {
                append(tint)
            }
        }
    }.replace("\uFE0F$tint", tint)
}

internal data class Kaomoji(val text: String, val keywords: String)

internal val kaomojiCatalog = listOf(
    Kaomoji("¯\\_(ツ)_/¯", "shrug idk whatever"),
    Kaomoji("(╯°□°)╯︵ ┻━┻", "table flip angry rage"),
    Kaomoji("┬─┬ ノ( ゜-゜ノ)", "table unflip calm"),
    Kaomoji("(•‿•)", "smile happy cute"),
    Kaomoji("(ಥ﹏ಥ)", "cry sad tears"),
    Kaomoji("ʕ•ᴥ•ʔ", "bear cute animal"),
    Kaomoji("(づ｡◕‿‿◕｡)づ", "hug love"),
    Kaomoji("ಠ_ಠ", "disapproval look stare"),
    Kaomoji("(｡♥‿♥｡)", "love heart eyes"),
    Kaomoji("(¬‿¬)", "smirk sly"),
    Kaomoji("\\(^o^)/", "cheer yay happy celebrate"),
    Kaomoji("( ˘ ³˘)♥", "kiss love")
)

internal fun matchingKaomoji(query: String): List<String> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return kaomojiCatalog.filter { q in it.keywords || q == "kaomoji" }.map { it.text }
}

internal object SkinToneSetting {
    private const val KEY = "emoji_skin_tone"
    fun load(context: Context): SkinTone =
        runCatching { SkinTone.valueOf(context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).getString(KEY, null) ?: "") }
            .getOrDefault(SkinTone.DEFAULT)

    fun save(context: Context, tone: SkinTone) {
        context.getSharedPreferences(KeyboardModeSettings.PREFS_NAME, Context.MODE_PRIVATE).edit().putString(KEY, tone.name).apply()
    }
}
