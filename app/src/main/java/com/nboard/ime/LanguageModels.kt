package com.nboard.ime

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabase.OPEN_READONLY
import android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE
import java.io.BufferedReader
import java.io.File
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.zip.GZIPInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** SQLite indexes live on disk, not in a duplicate in-memory lexicon. */
internal fun languageModelFile(context: Context, id: String): File {
    require(id.matches(Regex("[a-z]{2,12}")))
    return File(context.noBackupFilesDir, "language-model-$id.sqlite")
}

internal fun installedLanguageModels(context: Context, sources: List<LanguageModelSource>): Set<String> =
    sources.mapNotNull { if (languageModelFile(context, it.id).isFile) it.id else null }.toSet()

internal fun deleteLanguageModel(context: Context, id: String): Boolean =
    !languageModelFile(context, id).exists() || languageModelFile(context, id).delete()

internal fun lookupLanguageModel(
    context: Context, id: String, reading: String, max: Int = 8, prefix: Boolean = false
): List<String> {
    if (reading.isEmpty() || reading.length > 64 || max !in 1..32) return emptyList()
    val file = languageModelFile(context, id)
    if (!file.isFile) return emptyList()
    return SQLiteDatabase.openDatabase(file.path, null, OPEN_READONLY).use { db ->
        val query = if (prefix)
            "SELECT surface FROM entries WHERE reading>=? AND reading<? ORDER BY rank ASC LIMIT ?"
        else "SELECT surface FROM entries WHERE reading=? ORDER BY rank ASC LIMIT ?"
        val arguments = if (prefix) arrayOf(reading, "$reading\uffff", max.toString())
            else arrayOf(reading, max.toString())
        db.rawQuery(query, arguments).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
    }
}

private class ByteCapStream(
    private val upstream: InputStream, private val cap: Long, private val deadline: Long
) : InputStream() {
    var bytesRead = 0L
        private set
    private fun requireTime() {
        if (android.os.SystemClock.elapsedRealtime() > deadline)
            throw IllegalArgumentException("Dictionary installation timed out")
    }
    override fun read(): Int {
        requireTime()
        val value = upstream.read()
        if (value >= 0 && ++bytesRead > cap) throw IllegalArgumentException("Dictionary exceeds size limit")
        return value
    }
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        requireTime()
        val count = upstream.read(buffer, offset, length)
        if (count > 0 && (bytesRead + count).also { bytesRead = it } > cap)
            throw IllegalArgumentException("Dictionary exceeds size limit")
        return count
    }
    override fun close() = upstream.close()
}

/** Download is explicit; corruption or failure never replaces the previous installed model. */
internal fun installLanguageModel(context: Context, source: LanguageModelSource): Int {
    require(source.id.matches(Regex("[a-z]{2,12}")))
    require(publicLanguageDownloadUrl(source.url)) { "Use a public HTTPS dictionary URL without credentials or query parameters" }
    require(source.attribution.isNotBlank() && publicLanguageReferenceUrl(source.licenseUrl))
    val target = languageModelFile(context, source.id)
    val temp = File(target.parentFile, "${target.name}.install")
    temp.delete()
    var count = 0
    val deadline = android.os.SystemClock.elapsedRealtime() + 10 * 60 * 1000L
    try {
        val connection = URL(source.url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.instanceFollowRedirects = false
        try {
            check(connection.responseCode == 200) { "Dictionary download failed: HTTP ${connection.responseCode}" }
            val db = SQLiteDatabase.openOrCreateDatabase(temp, null)
            try {
                db.execSQL("PRAGMA max_page_count=179200")
                db.execSQL("CREATE TABLE entries(reading TEXT NOT NULL, surface TEXT NOT NULL, rank INTEGER NOT NULL, UNIQUE(reading,surface))")
                db.beginTransaction()
                try {
                    connection.inputStream.use { network ->
                        ByteCapStream(network, 100L * 1024 * 1024, deadline).use { compressed ->
                            val decoded = if (source.gzip) GZIPInputStream(compressed) else compressed
                            ByteCapStream(decoded, 300L * 1024 * 1024, deadline).use { data ->
                                val row = android.content.ContentValues(3)
                                fun insert(reading: String, surface: String, rank: Int) {
                                    if (reading.length !in 1..64 || surface.length !in 1..128) return
                                    row.put("reading", reading)
                                    row.put("surface", surface)
                                    row.put("rank", rank)
                                    if (db.insertWithOnConflict("entries", null, row, CONFLICT_IGNORE) != -1L) count++
                                    if (count > 2_000_000 || temp.length() > 700L * 1024 * 1024)
                                        throw IllegalArgumentException("Dictionary exceeds entry limit")
                                }
                                when (source.kind) {
                                    LanguageModelKind.CHINESE -> parseCedict(data, ::insert)
                                    LanguageModelKind.JAPANESE -> parseJmdict(data, ::insert)
                                    LanguageModelKind.LATIN -> parseLatinWords(data, ::insert)
                                }
                            }
                            if (connection.contentLengthLong >= 0 && compressed.bytesRead != connection.contentLengthLong)
                                throw IllegalArgumentException("Incomplete dictionary download")
                        }
                    }
                    check(count >= when (source.kind) {
                        LanguageModelKind.CHINESE -> 10_000
                        LanguageModelKind.JAPANESE -> 100_000
                        LanguageModelKind.LATIN -> 1
                    }) { "Dictionary contains too few usable entries" }
                    db.execSQL("CREATE INDEX reading_rank ON entries(reading,rank)")
                    check(temp.length() <= 700L * 1024 * 1024) { "Dictionary index exceeds size limit" }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            } finally { db.close() }
            check(temp.renameTo(target)) { "Could not activate downloaded dictionary" }
            return count
        } finally { connection.disconnect() }
    } finally { temp.delete() }
}

/** Never let a malformed line grow unbounded while downloading an untrusted dictionary. */
private inline fun boundedLines(input: InputStream, maximum: Int, block: (String) -> Unit) {
    BufferedReader(InputStreamReader(input, Charsets.UTF_8)).use { reader ->
        val line = StringBuilder()
        while (true) {
            val value = reader.read()
            if (value == -1) {
                if (line.isNotEmpty()) block(line.toString())
                break
            }
            if (value == '\n'.code) {
                block(line.toString())
                line.setLength(0)
            } else if (value != '\r'.code) {
                if (line.length >= maximum) throw IllegalArgumentException("Oversized dictionary line")
                line.append(value.toChar())
            }
        }
    }
}

internal fun parseCedict(input: InputStream, insert: (String, String, Int) -> Unit) {
    val pattern = Regex("^([^\\s]+) ([^\\s]+) \\[([^]]+)] /")
    var rank = 0
    boundedLines(input, 8192) { line ->
        if (!line.startsWith('#')) {
            val match = pattern.find(line)
            if (match != null) {
                val reading = normalizePinyin(match.groupValues[3])
                val simplified = match.groupValues[2]
                insert(reading, simplified, rank++)
                val traditional = match.groupValues[1]
                if (traditional != simplified) insert(reading, traditional, rank++)
            }
        }
    }
}


internal fun parseLatinWords(input: InputStream, insert: (String, String, Int) -> Unit) {
    var rank = 0
    boundedLines(input, 256) { line ->
        if (!line.startsWith('#')) {
            val word = line.takeWhile { !it.isWhitespace() }
            if (word.length in 1..64 && word.all { it.isLetter() || it == '\'' || it == '-' })
                insert(word.lowercase(Locale.ROOT), word, rank++)
        }
    }
}


private val COMMON_JMDICT_PRIORITIES = setOf("ichi1", "ichi2", "news1", "news2", "spec1")

/** SAX consumes JMdict once; only the current entry's readings and written forms are held. */
internal fun parseJmdict(input: InputStream, insert: (String, String, Int) -> Unit) {
    val factory = SAXParserFactory.newInstance().apply {
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
    }
    val parser = factory.newSAXParser()
    parser.parse(InputSource(input), object : DefaultHandler() {
        override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
            InputSource(java.io.StringReader(""))
        private var element = ""
        private val chars = StringBuilder()
        private val readings = ArrayList<Pair<String, Set<String>>>()
        private val surfaces = ArrayList<String>()
        private val restricted = LinkedHashSet<String>()
        private var currentReading = ""
        private var priority = false
        private var rank = 0
        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes?) {
            element = qName
            if (qName == "entry") { readings.clear(); surfaces.clear(); priority = false }
            if (qName == "r_ele") { restricted.clear(); currentReading = "" }
            chars.setLength(0)
        }
        override fun characters(ch: CharArray, start: Int, length: Int) {
            if (element == "reb" || element == "keb" || element == "re_restr" ||
                element == "ke_pri" || element == "re_pri") {
                if (chars.length + length > 512) throw IllegalArgumentException("Oversized dictionary entry")
                chars.append(ch, start, length)
            }
        }
        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName) {
                "reb" -> currentReading = chars.toString()
                "keb" -> if (chars.isNotEmpty() && surfaces.size < 24) surfaces.add(chars.toString())
                "re_restr" -> if (chars.isNotEmpty() && restricted.size < 24) restricted.add(chars.toString())
                "ke_pri", "re_pri" -> if (chars.toString() in COMMON_JMDICT_PRIORITIES)
                    priority = true
                "r_ele" -> if (currentReading.isNotEmpty() && readings.size < 24)
                    readings.add(currentReading to restricted.toSet())
                "entry" -> {
                    for ((reading, allowed) in readings) {
                        for (surface in surfaces) if (allowed.isEmpty() || surface in allowed)
                            insert(reading, surface, (if (priority) 0 else 1_000_000) + rank++)
                        insert(reading, reading, (if (priority) 0 else 1_000_000) + rank++)
                    }
                }
            }
            element = ""
            chars.setLength(0)
        }
    })
}
