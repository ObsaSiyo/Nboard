package com.nboard.ime

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Emoji tags are compared without variation selectors and skin tones, so 👍🏽 finds a 👍 sticker. */
internal fun normalizeEmojiTag(emoji: String): String = buildString {
    emoji.codePoints().forEach { cp ->
        if (cp != 0xFE0F && cp != 0xFE0E && cp !in 0x1F3FB..0x1F3FF) appendCodePoint(cp)
    }
}

private fun isEmojiBase(cp: Int) = cp in 0x1F000..0x1FAFF || cp in 0x2190..0x2BFF || cp in 0x2600..0x27BF ||
    cp == 0x00A9 || cp == 0x00AE || cp in 0x2122..0x2139 || cp in 0x3030..0x303D

private fun isModifier(cp: Int) = cp == 0xFE0F || cp == 0xFE0E || cp in 0x1F3FB..0x1F3FF

/** The emoji (including ZWJ sequences and modifiers) that ends [text], or null if it ends in anything else. */
internal fun trailingEmoji(text: String): String? {
    val points = text.codePoints().toArray()
    var start = points.size
    fun skipModifiers() { while (start > 0 && isModifier(points[start - 1])) start-- }
    while (true) {
        skipModifiers()
        if (start == 0 || !isEmojiBase(points[start - 1])) return null
        val base = points[--start]
        if (base in 0x1F1E6..0x1F1FF && start > 0 && points[start - 1] in 0x1F1E6..0x1F1FF) start--
        if (start > 0 && points[start - 1] == 0x200D) { start--; continue }
        return String(points, start, points.size - start)
    }
}

/** Stickers whose tags include [emoji], most recently listed first; unknown or deleted files are dropped. */
internal fun stickersTaggedWith(tags: Map<String, Set<String>>, emoji: String, library: List<File>): List<File> {
    val wanted = normalizeEmojiTag(emoji)
    return library.filter { file -> tags[file.name]?.any { normalizeEmojiTag(it) == wanted } == true }
}

internal object StickerTags {
    private const val PREFS = "sticker_tags"
    private const val KEY = "tags"

    fun load(context: Context): Map<String, Set<String>> = runCatching {
        val json = JSONObject(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null) ?: return emptyMap())
        json.keys().asSequence().associateWith { name ->
            val array = json.getJSONArray(name)
            (0 until array.length()).map(array::getString).toSet()
        }
    }.getOrDefault(emptyMap())

    @Synchronized fun tag(context: Context, sticker: File, emoji: List<String>) {
        val wanted = emoji.map(::normalizeEmojiTag).filter { it.isNotEmpty() }.toSet()
        if (wanted.isEmpty()) return
        val all = load(context).toMutableMap()
        all[sticker.name] = (all[sticker.name].orEmpty() + wanted)
        save(context, all)
    }

    @Synchronized fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }

    @Synchronized fun forget(context: Context, sticker: File) {
        val all = load(context)
        if (sticker.name in all) save(context, all - sticker.name)
    }

    private fun save(context: Context, tags: Map<String, Set<String>>) {
        val json = JSONObject()
        tags.forEach { (name, set) -> json.put(name, JSONArray(set.toList())) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, json.toString()).apply()
    }
}
