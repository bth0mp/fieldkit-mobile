package com.bth0mp.fieldkit.mobile

import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import java.io.File
import java.security.MessageDigest
import java.math.BigInteger

internal enum class IndexStage { Empty, Paused, Ready, Invalid }
internal data class IndexStatus(val stage: IndexStage = IndexStage.Empty, val message: String = "Titles only", val saved: Int = 0,
                                val entry: Int = 0)

// What an index build shows: articles saved, percent of the title list, and an estimate once it means something.
internal data class IndexProgress(val articles: Int, val percent: Int, val left: String?) {
    val summary get() = "$articles articles · $percent%" + (left?.let { " · $it" } ?: "")
}

internal fun indexProgress(articles: Int, entry: Int, startEntry: Int, total: Int, elapsedNanos: Long): IndexProgress {
    val percent = if (total <= 0) 0 else (entry.toLong() * 100 / total).toInt().coerceIn(0, 100)
    val left = timeLeft(elapsedNanos / 1_000_000, (entry - startEntry).toLong(), (total - startEntry).toLong())
    return IndexProgress(articles, percent, left)
}

// Time left at this session's pace. Nothing is estimated before 5 % of the list and 20 seconds have passed.
internal fun timeLeft(elapsedMillis: Long, done: Long, total: Long): String? {
    if (done <= 0 || total <= done || elapsedMillis < 20_000 || done * 20 < total) return null
    val remaining = elapsedMillis * (total - done) / done
    val minutes = maxOf(1L, (remaining + 59_999) / 60_000)
    return when {
        minutes < 120 -> "about $minutes min left"
        minutes < 24 * 60 -> "about ${(minutes + 30) / 60} h left"
        else -> "more than a day left"
    }
}

// Private, rebuildable search data. Never use a provider filename as a database path.
internal class ArticleIndex(private val dir: File, key: String) {
    private val id = BigInteger(1, MessageDigest.getInstance("SHA-256").digest(key.toByteArray())).toString(16)
    private val file = File(dir, "$id.db")
    private val tmp = File(dir, "$id.part")
    private val flags = SQLiteDatabase.NO_LOCALIZED_COLLATORS

    private fun read() = SQLiteDatabase.openDatabase(file.path, null, flags or SQLiteDatabase.OPEN_READONLY)

    private fun coverage(db: SQLiteDatabase, archive: Archive): Archive.Coverage =
        db.rawQuery("SELECT stamp, articles, skipped FROM edition", null).use {
            check(it.moveToFirst() && it.getString(0) == archive.stamp())
            Archive.Coverage(it.getInt(1), it.getInt(2))
        }

    private fun draft(db: SQLiteDatabase, archive: Archive): Archive.Coverage =
        db.rawQuery("SELECT stamp, articles, skipped, nextEntry, (SELECT max(id) FROM articles) FROM edition", null).use {
            check(it.moveToFirst() && it.getString(0) == archive.stamp() && it.getInt(1) == it.getInt(4))
            Archive.Coverage(it.getInt(1), it.getInt(2), it.getInt(3))
        }.also(archive::validate)

    fun status(archive: Archive): IndexStatus {
        return try {
            when {
                file.isFile -> {
                    val stats = read().use { coverage(it, archive) }
                    val skipped = if (stats.skipped > 0) " · ${stats.skipped} skipped" else ""
                    IndexStatus(IndexStage.Ready, "${stats.count} articles indexed$skipped · ${file.length() / 1024} KB")
                }
                tmp.isFile -> {
                    // Open writable so SQLite can roll back an interrupted batch before reading its cursor.
                    val saved = SQLiteDatabase.openDatabase(tmp.path, null, flags).use { draft(it, archive) }
                    IndexStatus(IndexStage.Paused, "Paused · ${saved.count} articles saved", saved.count, saved.nextEntry)
                }
                else -> IndexStatus()
            }
        } catch (_: Exception) { IndexStatus(IndexStage.Invalid, "Index unavailable · remove and rebuild") }
    }

    fun search(archive: Archive, terms: Set<String>): BodyMatches? {
        if (!file.isFile) return null
        if (terms.isEmpty() || terms.size > 32 || terms.any { it.length > 128 }) return BodyMatches(emptyList(), true)
        // Bind the expression, and quote each token so FTS operators are never interpreted.
        val query = terms.joinToString(" ") { "\"${it.replace("\"", "\"\"")}\"" }
        return read().use { db ->
            val stats = coverage(db, archive)
            val sql = "SELECT title, cluster, blobnum, html FROM articles WHERE id IN " +
                "(SELECT docid FROM tokens WHERE tokens MATCH ? LIMIT 13)"
            val items = db.rawQuery(sql, arrayOf(query)).use { rows ->
                buildList {
                    while (rows.moveToNext()) add(Archive.Article(rows.getString(0), rows.getInt(1), rows.getInt(2), rows.getInt(3) != 0))
                }
            }
            BodyMatches(items.take(12), items.size > 12 || stats.skipped > 0)
        }
    }

    // Contentless FTS4 stores positions for the existing normalized token stream.
    // Read one extra posting, not one extra article, to detect continuation.
    fun phrase(archive: Archive, tokens: List<String>, after: Int): PhrasePage? {
        if (!file.isFile) return null
        require(tokens.size in 1..32 && tokens.all { it.length in 1..128 } && after >= 0)
        return read().use { db ->
            val stats = coverage(db, archive)
            val sql = "SELECT id, title, cluster, blobnum, html FROM articles WHERE id IN " +
                "(SELECT docid FROM tokens WHERE tokens MATCH ? AND docid > CAST(? AS INTEGER) " +
                "ORDER BY docid LIMIT ${PHRASE_BATCH + 1}) ORDER BY id"
            val args = arrayOf(phraseExpression(tokens), after.toString())
            db.rawQuery(sql, args).use { rows ->
                val items = buildList {
                    while (rows.moveToNext()) add(rows.getInt(0) to Archive.Article(rows.getString(1),
                        rows.getInt(2), rows.getInt(3), rows.getInt(4) != 0))
                }
                phrasePage(items, stats.skipped)
            }
        }
    }

    fun remove() = synchronized(writer) {
        if (dir.isDirectory) {
            SQLiteDatabase.deleteDatabase(tmp)
            SQLiteDatabase.deleteDatabase(file)
            check(!tmp.exists() && !file.exists())
        }
    }

    private fun initialize(db: SQLiteDatabase, stamp: String) {
        db.transaction {
            db.execSQL("CREATE TABLE edition(stamp TEXT, articles INTEGER, skipped INTEGER, nextEntry INTEGER)")
            db.execSQL("INSERT INTO edition VALUES(?,0,0,0)", arrayOf(stamp))
            db.execSQL("CREATE TABLE articles(id INTEGER PRIMARY KEY, title TEXT, cluster INTEGER, blobnum INTEGER, html INTEGER)")
            db.execSQL("CREATE VIRTUAL TABLE tokens USING fts4(body, content='', tokenize=unicode61)")
        }
    }

    // The article rows, FTS postings and next directory pointer commit together.
    private fun writeBatches(db: SQLiteDatabase, archive: Archive, stamp: String, checkActive: () -> Unit,
                             pause: () -> Boolean, progress: (Archive.Coverage) -> Unit): Boolean {
        var cursor = draft(db, archive)
        progress(cursor)
        fun commit() {
            db.execSQL("UPDATE edition SET articles=?, skipped=?, nextEntry=?",
                arrayOf(cursor.count, cursor.skipped, cursor.nextEntry))
            checkActive()
            db.setTransactionSuccessful()
            db.endTransaction()
        }
        db.beginTransaction()
        try {
            try {
                cursor = archive.visitBodies(checkActive = {
                    checkActive()
                    if (pause()) throw PauseRequested()
                }, resume = cursor, checkpoint = { next ->
                    cursor = next
                    val processed = next.count + next.skipped
                    if (processed % 16 == 0) {
                        check(dir.usableSpace > 150_000_000L)
                        progress(next)
                    }
                    if (processed % 64 == 0) {
                        commit()
                        db.beginTransaction()
                    }
                }) { article, body ->
                    val row = cursor.count + 1
                    db.execSQL("INSERT INTO articles VALUES(?,?,?,?,?)",
                        arrayOf<Any>(row, article.name, article.cluster, article.blob, if (article.html) 1 else 0))
                    val normalized = indexWords(body).joinToString(" ")
                    db.execSQL("INSERT INTO tokens(docid,body) VALUES(?,?)", arrayOf<Any>(row, normalized))
                }
            } catch (_: PauseRequested) {
                commit()
                return false
            }
            check(cursor.count > 0 && archive.stamp() == stamp)
            commit()
            return true
        } finally {
            if (db.inTransaction()) db.endTransaction()
        }
    }

    fun build(archive: Archive, checkActive: () -> Unit, pause: () -> Boolean, progress: (Archive.Coverage) -> Unit,
              expected: String) = synchronized(writer) {
        checkActive()
        check(!file.exists() && (dir.isDirectory || dir.mkdirs()))
        check(dir.usableSpace > STORAGE_RESERVE)
        val stamp = archive.stamp()
        check(stamp == expected)
        val fresh = !tmp.exists()
        val complete = try { SQLiteDatabase.openDatabase(tmp.path, null, flags or SQLiteDatabase.CREATE_IF_NECESSARY).use { db ->
            db.disableWriteAheadLogging()
            db.rawQuery("PRAGMA journal_mode=DELETE", null).use {
                check(it.moveToFirst() && it.getString(0).equals("delete", true))
            }
            if (fresh) initialize(db, stamp)
            writeBatches(db, archive, stamp, checkActive, pause, progress)
        } } catch (e: ArchiveRefusal) {
            // Nothing in a partial index of an unreadable archive can be used.
            SQLiteDatabase.deleteDatabase(tmp)
            throw e
        }
        if (complete) {
            checkActive()
            check(!File(tmp.path + "-wal").exists() && tmp.renameTo(file))
        }
    }

    private class PauseRequested : RuntimeException()
    private companion object { val writer = Any() }
}