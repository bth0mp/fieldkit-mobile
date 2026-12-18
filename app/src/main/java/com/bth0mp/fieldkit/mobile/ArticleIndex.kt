package com.bth0mp.fieldkit.mobile

import android.database.sqlite.SQLiteDatabase
import java.io.File
import java.security.MessageDigest
import java.math.BigInteger

// Private, rebuildable search data. Never use a provider filename as a database path.
internal class ArticleIndex(private val dir: File, key: String) {
    private val id = BigInteger(1, MessageDigest.getInstance("SHA-256").digest(key.toByteArray())).toString(16)
    private val file = File(dir, "$id.db")
    private val flags = SQLiteDatabase.NO_LOCALIZED_COLLATORS

    private fun read() = SQLiteDatabase.openDatabase(file.path, null, flags or SQLiteDatabase.OPEN_READONLY)

    private fun coverage(db: SQLiteDatabase, archive: Archive): Archive.Coverage =
        db.rawQuery("SELECT stamp, articles, skipped FROM edition", null).use {
            check(it.moveToFirst() && it.getString(0) == archive.stamp())
            Archive.Coverage(it.getInt(1), it.getInt(2))
        }

    fun status(archive: Archive): String {
        if (!file.isFile) return "Titles only"
        return try {
            val stats = read().use { coverage(it, archive) }
            val skipped = if (stats.skipped > 0) " · ${stats.skipped} skipped" else ""
            "${stats.count} articles indexed$skipped · ${file.length() / 1024} KB"
        } catch (_: Exception) { "Index unavailable · remove and rebuild" }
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

    fun remove() {
        if (!dir.isDirectory) return
        SQLiteDatabase.deleteDatabase(File(dir, "$id.part"))
        if (file.exists()) check(SQLiteDatabase.deleteDatabase(file))
        check(!file.exists())
    }

    fun build(archive: Archive, checkActive: () -> Unit, progress: (Int) -> Unit) {
        check(dir.isDirectory || dir.mkdirs())
        val stamp = archive.stamp()
        val tmp = File(dir, "$id.part")
        SQLiteDatabase.deleteDatabase(tmp)
        check(!tmp.exists())
        try {
            check(dir.usableSpace > 150_000_000L)
            SQLiteDatabase.openDatabase(tmp.path, null, flags or SQLiteDatabase.CREATE_IF_NECESSARY).use { db ->
                db.disableWriteAheadLogging()
                db.rawQuery("PRAGMA journal_mode=DELETE", null).use {
                    check(it.moveToFirst() && it.getString(0).equals("delete", true))
                }
                db.execSQL("CREATE TABLE edition(stamp TEXT, articles INTEGER, skipped INTEGER)")
                db.execSQL("CREATE TABLE articles(id INTEGER PRIMARY KEY, title TEXT, cluster INTEGER, blobnum INTEGER, html INTEGER)")
                db.execSQL("CREATE VIRTUAL TABLE tokens USING fts4(body, content='', tokenize=unicode61)")
                db.beginTransaction()
                try {
                    var id = 0
                    val stats = archive.visitBodies(checkActive) { article, body ->
                        if (id % 16 == 0) {
                            check(dir.usableSpace > 150_000_000L)
                            progress(id)
                        }
                        id++
                        db.execSQL("INSERT INTO articles VALUES(?,?,?,?,?)", arrayOf<Any>(id, article.name, article.cluster, article.blob, if (article.html) 1 else 0))
                        val normalized = indexWords(body).joinToString(" ")
                        db.execSQL("INSERT INTO tokens(docid,body) VALUES(?,?)", arrayOf<Any>(id, normalized))
                    }
                    check(stats.count > 0 && archive.stamp() == stamp)
                    db.execSQL("INSERT INTO edition VALUES(?,?,?)", arrayOf<Any>(stamp, stats.count, stats.skipped))
                    checkActive()
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
            checkActive()
            check(!File(tmp.path + "-wal").exists())
            check(tmp.renameTo(file))
        } finally { SQLiteDatabase.deleteDatabase(tmp) }
    }
}