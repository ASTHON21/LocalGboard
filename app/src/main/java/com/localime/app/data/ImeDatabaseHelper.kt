// File: app/src/main/java/com/localime/app/data/ImeDatabaseHelper.kt
package com.localime.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.net.Uri
import android.provider.OpenableColumns
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicLong

data class LexiconEntry(
    val word: String,
    val pinyin: String,
    val pinyinKey: String,
    val abbr: String,
    val freq: Int
)

data class UserDictEntry(
    val word: String,
    val pinyin: String,
    val pinyinKey: String,
    val abbr: String,
    val freq: Int,
    val lastUsed: Long
)

data class BigramEntry(
    val prev: String,
    val next: String,
    val freq: Int
)

data class DictStats(
    val lexiconCount: Int,
    val bigramCount: Int,
    val userDictCount: Int,
    val openCcCount: Int
)

data class CleanupReport(
    val removedLexicon: Int,
    val removedUserDict: Int,
    val removedBigrams: Int,
    val removedOpenCc: Int,
    val clampedFreqCount: Int
) {
    val totalRemoved: Int
        get() = removedLexicon + removedUserDict + removedBigrams + removedOpenCc
}

data class ImportReport(
    val acceptedLexicon: Int,
    val acceptedBigrams: Int,
    val acceptedOpenCc: Int,
    val blockedCount: Int,
    val sourceLabel: String
)

class ImeDatabaseHelper private constructor(
    private val appContext: Context
) : SQLiteOpenHelper(appContext, DB_NAME, null, DB_VERSION) {

    private val revisionCounter = AtomicLong(1L)

    val dataRevision: Long
        get() = revisionCounter.get()

    private fun bumpRevision() {
        revisionCounter.incrementAndGet()
    }

    @Synchronized
    fun ensureReady() {
        ensureDatabaseSeededOrCopied()
        val db = writableDatabase
        ensureSchemaAndIndexes(db)
        if (countRows(db, TABLE_LEXICON) == 0) {
            seedBuiltInData(db)
            bumpRevision()
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        ensureSchemaAndIndexes(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        ensureSchemaAndIndexes(db)
    }

    private fun ensureDatabaseSeededOrCopied() {
        val dbFile = appContext.getDatabasePath(DB_NAME)
        if (dbFile.exists() && dbFile.length() > 0L) {
            return
        }
        val assetExists = try {
            appContext.assets.open(DB_NAME).use { true }
        } catch (_: Exception) {
            false
        }
        if (!assetExists) return

        dbFile.parentFile?.mkdirs()
        val tempFile = File(dbFile.parentFile, "$DB_NAME.asset.tmp")
        try {
            appContext.assets.open(DB_NAME).use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
            if (verifySqliteFile(tempFile)) {
                tempFile.renameTo(dbFile)
            } else {
                tempFile.delete()
            }
        } catch (_: Exception) {
            tempFile.delete()
        }
    }

    private fun ensureSchemaAndIndexes(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_LEXICON (
                id INTEGER PRIMARY KEY,
                word TEXT NOT NULL,
                pinyin TEXT NOT NULL,
                pinyin_key TEXT NOT NULL,
                abbr TEXT NOT NULL,
                freq INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_BIGRAM (
                id INTEGER PRIMARY KEY,
                prev TEXT NOT NULL,
                next TEXT NOT NULL,
                freq INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_USER_DICT (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                word TEXT NOT NULL,
                pinyin TEXT NOT NULL,
                pinyin_key TEXT NOT NULL,
                abbr TEXT NOT NULL,
                freq INTEGER NOT NULL DEFAULT 1,
                last_used INTEGER NOT NULL DEFAULT 0,
                UNIQUE(word, pinyin)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_OPENCC (
                simp TEXT PRIMARY KEY,
                trad TEXT NOT NULL
            ) WITHOUT ROWID
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_lexicon_pinyin_key_freq ON $TABLE_LEXICON(pinyin_key, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_lexicon_abbr_freq ON $TABLE_LEXICON(abbr, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_lexicon_pinyin ON $TABLE_LEXICON(pinyin)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bigram_prev_freq ON $TABLE_BIGRAM(prev, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_dict_pinyin_key_freq ON $TABLE_USER_DICT(pinyin_key, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_dict_abbr_freq ON $TABLE_USER_DICT(abbr, freq DESC)")
    }

    private fun seedBuiltInData(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            val lexStmt = db.compileStatement(
                "INSERT INTO $TABLE_LEXICON (word, pinyin, pinyin_key, abbr, freq) VALUES (?, ?, ?, ?, ?)"
            )
            for ((word, pinyin, freq) in DictSeedData.starterLexicon) {
                val clean = DictSanitizer.sanitizeLexiconEntry(word, pinyin, freq) ?: continue
                lexStmt.clearBindings()
                lexStmt.bindString(1, clean.word)
                lexStmt.bindString(2, clean.pinyin)
                lexStmt.bindString(3, clean.pinyinKey)
                lexStmt.bindString(4, clean.abbr)
                lexStmt.bindLong(5, clean.freq.toLong())
                lexStmt.executeInsert()
            }
            lexStmt.close()

            val bgStmt = db.compileStatement(
                "INSERT INTO $TABLE_BIGRAM (prev, next, freq) VALUES (?, ?, ?)"
            )
            for ((prev, next, freq) in DictSeedData.starterBigrams) {
                val clean = DictSanitizer.sanitizeBigramEntry(prev, next, freq) ?: continue
                bgStmt.clearBindings()
                bgStmt.bindString(1, clean.prev)
                bgStmt.bindString(2, clean.next)
                bgStmt.bindLong(3, clean.freq.toLong())
                bgStmt.executeInsert()
            }
            bgStmt.close()

            val occStmt = db.compileStatement(
                "INSERT OR REPLACE INTO $TABLE_OPENCC (simp, trad) VALUES (?, ?)"
            )
            for ((simp, trad) in DictSeedData.starterOpenCcS2t) {
                val clean = DictSanitizer.sanitizeOpenCcEntry(simp, trad) ?: continue
                occStmt.clearBindings()
                occStmt.bindString(1, clean.simp)
                occStmt.bindString(2, clean.trad)
                occStmt.executeInsert()
            }
            occStmt.close()

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---- Queries (strictly parameterized) ----

    fun queryExactByPinyinKey(pinyinKey: String, limit: Int = 40): List<LexiconEntry> {
        if (pinyinKey.isEmpty()) return emptyList()
        ensureReady()
        val results = ArrayList<LexiconEntry>()
        readableDatabase.rawQuery(
            "SELECT word, pinyin, pinyin_key, abbr, freq FROM $TABLE_LEXICON WHERE pinyin_key = ? ORDER BY freq DESC LIMIT ?",
            arrayOf(pinyinKey, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results.add(
                    LexiconEntry(
                        word = cursor.getString(0),
                        pinyin = cursor.getString(1),
                        pinyinKey = cursor.getString(2),
                        abbr = cursor.getString(3),
                        freq = cursor.getInt(4)
                    )
                )
            }
        }
        return results
    }

    fun queryByAbbr(abbr: String, limit: Int = 30): List<LexiconEntry> {
        if (abbr.isEmpty()) return emptyList()
        ensureReady()
        val results = ArrayList<LexiconEntry>()
        readableDatabase.rawQuery(
            "SELECT word, pinyin, pinyin_key, abbr, freq FROM $TABLE_LEXICON WHERE abbr = ? ORDER BY freq DESC LIMIT ?",
            arrayOf(abbr, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results.add(
                    LexiconEntry(
                        word = cursor.getString(0),
                        pinyin = cursor.getString(1),
                        pinyinKey = cursor.getString(2),
                        abbr = cursor.getString(3),
                        freq = cursor.getInt(4)
                    )
                )
            }
        }
        return results
    }

    fun queryPrefixByPinyinKey(prefix: String, limit: Int = 25): List<LexiconEntry> {
        if (prefix.isEmpty()) return emptyList()
        ensureReady()
        val upperBound = prefix + '\uffff'
        val results = ArrayList<LexiconEntry>()
        readableDatabase.rawQuery(
            "SELECT word, pinyin, pinyin_key, abbr, freq FROM $TABLE_LEXICON WHERE pinyin_key >= ? AND pinyin_key < ? ORDER BY freq DESC LIMIT ?",
            arrayOf(prefix, upperBound, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results.add(
                    LexiconEntry(
                        word = cursor.getString(0),
                        pinyin = cursor.getString(1),
                        pinyinKey = cursor.getString(2),
                        abbr = cursor.getString(3),
                        freq = cursor.getInt(4)
                    )
                )
            }
        }
        return results
    }

    fun queryUserDictByPinyinKey(pinyinKey: String, limit: Int = 20): List<UserDictEntry> {
        if (pinyinKey.isEmpty()) return emptyList()
        ensureReady()
        val results = ArrayList<UserDictEntry>()
        readableDatabase.rawQuery(
            "SELECT word, pinyin, pinyin_key, abbr, freq, last_used FROM $TABLE_USER_DICT WHERE pinyin_key = ? ORDER BY freq DESC, last_used DESC LIMIT ?",
            arrayOf(pinyinKey, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results.add(
                    UserDictEntry(
                        word = cursor.getString(0),
                        pinyin = cursor.getString(1),
                        pinyinKey = cursor.getString(2),
                        abbr = cursor.getString(3),
                        freq = cursor.getInt(4),
                        lastUsed = cursor.getLong(5)
                    )
                )
            }
        }
        return results
    }

    fun queryUserDictByAbbr(abbr: String, limit: Int = 15): List<UserDictEntry> {
        if (abbr.isEmpty()) return emptyList()
        ensureReady()
        val results = ArrayList<UserDictEntry>()
        readableDatabase.rawQuery(
            "SELECT word, pinyin, pinyin_key, abbr, freq, last_used FROM $TABLE_USER_DICT WHERE abbr = ? ORDER BY freq DESC, last_used DESC LIMIT ?",
            arrayOf(abbr, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results.add(
                    UserDictEntry(
                        word = cursor.getString(0),
                        pinyin = cursor.getString(1),
                        pinyinKey = cursor.getString(2),
                        abbr = cursor.getString(3),
                        freq = cursor.getInt(4),
                        lastUsed = cursor.getLong(5)
                    )
                )
            }
        }
        return results
    }

    fun queryBigrams(prevWord: String, limit: Int = 15): List<BigramEntry> {
        if (prevWord.isEmpty()) return emptyList()
        ensureReady()
        val results = ArrayList<BigramEntry>()
        readableDatabase.rawQuery(
            "SELECT prev, next, freq FROM $TABLE_BIGRAM WHERE prev = ? ORDER BY freq DESC LIMIT ?",
            arrayOf(prevWord, limit.toString())
        ).use { cursor ->
            while (cursor.moveToNext()) {
                results.add(
                    BigramEntry(
                        prev = cursor.getString(0),
                        next = cursor.getString(1),
                        freq = cursor.getInt(2)
                    )
                )
            }
        }
        return results
    }

    fun queryBigramScore(prevWord: String, nextWord: String): Int {
        if (prevWord.isEmpty() || nextWord.isEmpty()) return 0
        ensureReady()
        readableDatabase.rawQuery(
            "SELECT MAX(freq) FROM $TABLE_BIGRAM WHERE prev = ? AND next = ?",
            arrayOf(prevWord, nextWord)
        ).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) {
                return cursor.getInt(0)
            }
        }
        return 0
    }

    /**
     * Supplements sparse bigram tables by looking up common lexicon words that start
     * with [prevWord] (e.g. "你好" -> "你好吗", "你好漂亮" -> returns "吗", "漂亮").
     */
    fun queryPhraseContinuations(prevWord: String, limit: Int = 15): List<BigramEntry> {
        if (prevWord.isEmpty()) return emptyList()
        ensureReady()
        val upperBound = prevWord + '\uffff'
        val prevLen = prevWord.length
        val results = ArrayList<BigramEntry>()
        val seen = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT word, freq FROM $TABLE_LEXICON WHERE word > ? AND word < ? ORDER BY freq DESC LIMIT ?",
            arrayOf(prevWord, upperBound, (limit * 4).toString())
        ).use { cursor ->
            while (cursor.moveToNext() && results.size < limit) {
                val fullWord = cursor.getString(0)
                if (!fullWord.startsWith(prevWord) || fullWord.length <= prevLen) continue
                val suffix = fullWord.substring(prevLen)
                if (suffix.isEmpty() || suffix.length > 4 || !seen.add(suffix)) continue
                results.add(
                    BigramEntry(
                        prev = prevWord,
                        next = suffix,
                        freq = cursor.getInt(1)
                    )
                )
            }
        }
        return results
    }

    fun loadOpenCcS2tMap(): Map<String, String> {
        ensureReady()
        val map = HashMap<String, String>(256)
        readableDatabase.rawQuery("SELECT simp, trad FROM $TABLE_OPENCC", null).use { cursor ->
            while (cursor.moveToNext()) {
                val clean = DictSanitizer.sanitizeOpenCcEntry(cursor.getString(0), cursor.getString(1))
                if (clean != null) {
                    map[clean.simp] = clean.trad
                }
            }
        }
        return map
    }

    // ---- Self-learning (anti-poisoning guarded) ----

    fun recordUserSelection(word: String, pinyin: String) {
        val clean = DictSanitizer.sanitizeLexiconEntry(
            rawWord = word,
            rawPinyin = pinyin,
            rawFreq = 1,
            isUserDict = true
        ) ?: return

        ensureReady()
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            var existingFreq = 0
            db.rawQuery(
                "SELECT freq FROM $TABLE_USER_DICT WHERE word = ? AND pinyin = ?",
                arrayOf(clean.word, clean.pinyin)
            ).use { cursor ->
                if (cursor.moveToFirst()) {
                    existingFreq = cursor.getInt(0)
                }
            }

            if (existingFreq > 0) {
                val nextFreq = (existingFreq + 1).coerceAtMost(DictSanitizer.MAX_USER_FREQ)
                val cv = ContentValues().apply {
                    put("freq", nextFreq)
                    put("last_used", now)
                }
                db.update(
                    TABLE_USER_DICT,
                    cv,
                    "word = ? AND pinyin = ?",
                    arrayOf(clean.word, clean.pinyin)
                )
            } else {
                val cv = ContentValues().apply {
                    put("word", clean.word)
                    put("pinyin", clean.pinyin)
                    put("pinyin_key", clean.pinyinKey)
                    put("abbr", clean.abbr)
                    put("freq", 1)
                    put("last_used", now)
                }
                db.insertWithOnConflict(TABLE_USER_DICT, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }

            pruneUserDictIfOversized(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bumpRevision()
    }

    private fun pruneUserDictIfOversized(db: SQLiteDatabase) {
        val count = countRows(db, TABLE_USER_DICT)
        if (count <= DictSanitizer.MAX_USER_DICT_ROWS) return
        val toRemove = count - DictSanitizer.MAX_USER_DICT_ROWS
        db.execSQL(
            """
            DELETE FROM $TABLE_USER_DICT WHERE id IN (
                SELECT id FROM $TABLE_USER_DICT
                ORDER BY freq ASC, last_used ASC
                LIMIT ?
            )
            """.trimIndent(),
            arrayOf(toRemove.toString())
        )
    }

    // ---- In-app stats, cleanup & safe local file import ----

    fun getStats(): DictStats {
        ensureReady()
        val db = readableDatabase
        return DictStats(
            lexiconCount = countRows(db, TABLE_LEXICON),
            bigramCount = countRows(db, TABLE_BIGRAM),
            userDictCount = countRows(db, TABLE_USER_DICT),
            openCcCount = countRows(db, TABLE_OPENCC)
        )
    }

    fun sanitizeAndCleanDatabase(): CleanupReport {
        ensureReady()
        val db = writableDatabase
        var removedLexicon = 0
        var removedUserDict = 0
        var removedBigrams = 0
        var removedOpenCc = 0
        var clampedFreqCount = 0

        db.beginTransaction()
        try {
            // 1. Clean lexicon
            val badLexIds = ArrayList<Long>()
            val clampLex = ArrayList<Pair<Long, Int>>()
            db.rawQuery("SELECT id, word, pinyin, freq FROM $TABLE_LEXICON", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val word = cursor.getString(1)
                    val pinyin = cursor.getString(2)
                    val freq = cursor.getInt(3)
                    val clean = DictSanitizer.sanitizeLexiconEntry(word, pinyin, freq)
                    if (clean == null) {
                        badLexIds.add(id)
                    } else if (clean.freq != freq) {
                        clampLex.add(id to clean.freq)
                    }
                }
            }
            removedLexicon = deleteByIds(db, TABLE_LEXICON, badLexIds)
            for ((id, freq) in clampLex) {
                val cv = ContentValues().apply { put("freq", freq) }
                db.update(TABLE_LEXICON, cv, "id = ?", arrayOf(id.toString()))
                clampedFreqCount++
            }

            // 2. Clean user_dict
            val badUserIds = ArrayList<Long>()
            val clampUser = ArrayList<Pair<Long, Int>>()
            db.rawQuery("SELECT id, word, pinyin, freq FROM $TABLE_USER_DICT", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val word = cursor.getString(1)
                    val pinyin = cursor.getString(2)
                    val freq = cursor.getInt(3)
                    val clean = DictSanitizer.sanitizeLexiconEntry(word, pinyin, freq, isUserDict = true)
                    if (clean == null) {
                        badUserIds.add(id)
                    } else if (clean.freq != freq) {
                        clampUser.add(id to clean.freq)
                    }
                }
            }
            removedUserDict = deleteByIds(db, TABLE_USER_DICT, badUserIds)
            for ((id, freq) in clampUser) {
                val cv = ContentValues().apply { put("freq", freq) }
                db.update(TABLE_USER_DICT, cv, "id = ?", arrayOf(id.toString()))
                clampedFreqCount++
            }

            // 3. Clean bigram
            val badBigramIds = ArrayList<Long>()
            val clampBigram = ArrayList<Pair<Long, Int>>()
            db.rawQuery("SELECT id, prev, next, freq FROM $TABLE_BIGRAM", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(0)
                    val prev = cursor.getString(1)
                    val next = cursor.getString(2)
                    val freq = cursor.getInt(3)
                    val clean = DictSanitizer.sanitizeBigramEntry(prev, next, freq)
                    if (clean == null) {
                        badBigramIds.add(id)
                    } else if (clean.freq != freq) {
                        clampBigram.add(id to clean.freq)
                    }
                }
            }
            removedBigrams = deleteByIds(db, TABLE_BIGRAM, badBigramIds)
            for ((id, freq) in clampBigram) {
                val cv = ContentValues().apply { put("freq", freq) }
                db.update(TABLE_BIGRAM, cv, "id = ?", arrayOf(id.toString()))
                clampedFreqCount++
            }

            // 4. Clean opencc_s2t
            val badOpenCc = ArrayList<String>()
            db.rawQuery("SELECT simp, trad FROM $TABLE_OPENCC", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val simp = cursor.getString(0)
                    val trad = cursor.getString(1)
                    if (DictSanitizer.sanitizeOpenCcEntry(simp, trad) == null) {
                        badOpenCc.add(simp)
                    }
                }
            }
            for (simp in badOpenCc) {
                db.delete(TABLE_OPENCC, "simp = ?", arrayOf(simp))
                removedOpenCc++
            }

            pruneUserDictIfOversized(db)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        db.execSQL("ANALYZE")
        db.execSQL("VACUUM")
        bumpRevision()

        return CleanupReport(
            removedLexicon = removedLexicon,
            removedUserDict = removedUserDict,
            removedBigrams = removedBigrams,
            removedOpenCc = removedOpenCc,
            clampedFreqCount = clampedFreqCount
        )
    }

    fun importDictionaryFromUri(context: Context, uri: Uri): ImportReport {
        ensureReady()
        val displayName = resolveDisplayName(context, uri)
        val tempFile = File(context.cacheDir, "ime_import_${System.currentTimeMillis()}.tmp")

        try {
            val resolver = context.contentResolver
            var copiedBytes = 0L
            resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var read: Int
                    while (input.read(buffer).also { read = it } != -1) {
                        copiedBytes += read
                        if (copiedBytes > DictSanitizer.MAX_IMPORT_FILE_BYTES) {
                            throw IllegalArgumentException("词库文件超过 80MB 安全上限")
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            } ?: throw IllegalArgumentException("无法读取所选文件")

            if (copiedBytes <= 0L) {
                throw IllegalArgumentException("所选文件为空")
            }

            val header = ByteArray(16)
            val headerLen = tempFile.inputStream().use { it.read(header) }
            return if (DictSanitizer.isValidSqliteHeader(header, headerLen)) {
                importFromSqliteFile(tempFile, displayName)
            } else {
                importFromTextFile(tempFile, displayName)
            }
        } finally {
            tempFile.delete()
        }
    }

    private fun importFromSqliteFile(file: File, label: String): ImportReport {
        if (!verifySqliteFile(file)) {
            throw IllegalArgumentException("SQLite 文件完整性校验失败，已拒绝导入")
        }

        var acceptedLex = 0
        var acceptedBigram = 0
        var acceptedOpenCc = 0
        var blocked = 0

        val sourceDb = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        val targetDb = writableDatabase
        try {
            targetDb.beginTransaction()
            try {
                if (tableExists(sourceDb, TABLE_LEXICON)) {
                    val lexStmt = targetDb.compileStatement(
                        "INSERT INTO $TABLE_LEXICON (word, pinyin, pinyin_key, abbr, freq) VALUES (?, ?, ?, ?, ?)"
                    )
                    sourceDb.rawQuery(
                        "SELECT word, pinyin, freq FROM $TABLE_LEXICON LIMIT ?",
                        arrayOf(DictSanitizer.MAX_IMPORT_ROWS.toString())
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            val clean = DictSanitizer.sanitizeLexiconEntry(
                                cursor.getString(0),
                                cursor.getString(1),
                                cursor.getInt(2)
                            )
                            if (clean == null) {
                                blocked++
                                continue
                            }
                            lexStmt.clearBindings()
                            lexStmt.bindString(1, clean.word)
                            lexStmt.bindString(2, clean.pinyin)
                            lexStmt.bindString(3, clean.pinyinKey)
                            lexStmt.bindString(4, clean.abbr)
                            lexStmt.bindLong(5, clean.freq.toLong())
                            lexStmt.executeInsert()
                            acceptedLex++
                        }
                    }
                    lexStmt.close()
                }

                if (tableExists(sourceDb, TABLE_BIGRAM)) {
                    val bgStmt = targetDb.compileStatement(
                        "INSERT INTO $TABLE_BIGRAM (prev, next, freq) VALUES (?, ?, ?)"
                    )
                    sourceDb.rawQuery(
                        "SELECT prev, next, freq FROM $TABLE_BIGRAM LIMIT ?",
                        arrayOf(DictSanitizer.MAX_IMPORT_ROWS.toString())
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            val clean = DictSanitizer.sanitizeBigramEntry(
                                cursor.getString(0),
                                cursor.getString(1),
                                cursor.getInt(2)
                            )
                            if (clean == null) {
                                blocked++
                                continue
                            }
                            bgStmt.clearBindings()
                            bgStmt.bindString(1, clean.prev)
                            bgStmt.bindString(2, clean.next)
                            bgStmt.bindLong(3, clean.freq.toLong())
                            bgStmt.executeInsert()
                            acceptedBigram++
                        }
                    }
                    bgStmt.close()
                }

                if (tableExists(sourceDb, TABLE_OPENCC)) {
                    val occStmt = targetDb.compileStatement(
                        "INSERT OR REPLACE INTO $TABLE_OPENCC (simp, trad) VALUES (?, ?)"
                    )
                    sourceDb.rawQuery(
                        "SELECT simp, trad FROM $TABLE_OPENCC LIMIT ?",
                        arrayOf(DictSanitizer.MAX_IMPORT_ROWS.toString())
                    ).use { cursor ->
                        while (cursor.moveToNext()) {
                            val clean = DictSanitizer.sanitizeOpenCcEntry(
                                cursor.getString(0),
                                cursor.getString(1)
                            )
                            if (clean == null) {
                                blocked++
                                continue
                            }
                            occStmt.clearBindings()
                            occStmt.bindString(1, clean.simp)
                            occStmt.bindString(2, clean.trad)
                            occStmt.executeInsert()
                            acceptedOpenCc++
                        }
                    }
                    occStmt.close()
                }

                targetDb.setTransactionSuccessful()
            } finally {
                targetDb.endTransaction()
            }
        } finally {
            sourceDb.close()
        }

        targetDb.execSQL("ANALYZE")
        bumpRevision()
        return ImportReport(acceptedLex, acceptedBigram, acceptedOpenCc, blocked, label)
    }

    private fun importFromTextFile(file: File, label: String): ImportReport {
        val isYaml = label.endsWith(".yaml", ignoreCase = true) || label.endsWith(".yml", ignoreCase = true)
        var inBody = !isYaml
        var seenEllipsis = false
        var acceptedLex = 0
        var acceptedBigram = 0
        var acceptedOpenCc = 0
        var blocked = 0
        var processed = 0

        val targetDb = writableDatabase
        targetDb.beginTransaction()
        try {
            val lexStmt = targetDb.compileStatement(
                "INSERT INTO $TABLE_LEXICON (word, pinyin, pinyin_key, abbr, freq) VALUES (?, ?, ?, ?, ?)"
            )
            val bgStmt = targetDb.compileStatement(
                "INSERT INTO $TABLE_BIGRAM (prev, next, freq) VALUES (?, ?, ?)"
            )
            val occStmt = targetDb.compileStatement(
                "INSERT OR REPLACE INTO $TABLE_OPENCC (simp, trad) VALUES (?, ?)"
            )

            BufferedReader(InputStreamReader(file.inputStream(), Charsets.UTF_8)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    if (processed >= DictSanitizer.MAX_IMPORT_ROWS) break
                    val raw = line ?: continue
                    val trimmed = raw.trim()
                    if (!inBody) {
                        if (trimmed == "...") {
                            inBody = true
                            seenEllipsis = true
                        }
                        continue
                    }
                    if (trimmed.isEmpty() || trimmed.startsWith("#")) continue

                    val parts = raw.split('\t')
                    if (parts.size < 2) {
                        blocked++
                        continue
                    }
                    processed++

                    val col0 = parts[0].trim()
                    val col1 = parts[1].trim()
                    val col2 = parts.getOrNull(2)

                    // OpenCC format: simplified \t traditional (both Han-only)
                    val firstTradToken = col1.split(Regex("\\s+")).firstOrNull().orEmpty()
                    if (!isYaml && col2 == null && DictSanitizer.isCleanHanWord(col0, DictSanitizer.MAX_OPENCC_LEN) &&
                        DictSanitizer.isCleanHanWord(firstTradToken, DictSanitizer.MAX_OPENCC_LEN)
                    ) {
                        val occ = DictSanitizer.sanitizeOpenCcEntry(col0, col1)
                        if (occ != null) {
                            occStmt.clearBindings()
                            occStmt.bindString(1, occ.simp)
                            occStmt.bindString(2, occ.trad)
                            occStmt.executeInsert()
                            acceptedOpenCc++
                        } else {
                            blocked++
                        }
                        continue
                    }

                    val freq = DictSanitizer.parseFreqToken(col2)
                    val clean = DictSanitizer.sanitizeLexiconEntry(col0, col1, freq)
                    if (clean == null) {
                        blocked++
                        continue
                    }

                    lexStmt.clearBindings()
                    lexStmt.bindString(1, clean.word)
                    lexStmt.bindString(2, clean.pinyin)
                    lexStmt.bindString(3, clean.pinyinKey)
                    lexStmt.bindString(4, clean.abbr)
                    lexStmt.bindLong(5, clean.freq.toLong())
                    lexStmt.executeInsert()
                    acceptedLex++

                    if (clean.freq >= 500 && clean.word.length >= 4) {
                        val bg = DictSanitizer.sanitizeBigramEntry(
                            clean.word.substring(0, 2),
                            clean.word.substring(2),
                            clean.freq
                        )
                        if (bg != null) {
                            bgStmt.clearBindings()
                            bgStmt.bindString(1, bg.prev)
                            bgStmt.bindString(2, bg.next)
                            bgStmt.bindLong(3, bg.freq.toLong())
                            bgStmt.executeInsert()
                            acceptedBigram++
                        }
                    }
                }
            }

            lexStmt.close()
            bgStmt.close()
            occStmt.close()

            if (isYaml && !seenEllipsis) {
                throw IllegalArgumentException("YAML 词库缺少 '...' 分隔标记")
            }

            targetDb.setTransactionSuccessful()
        } finally {
            targetDb.endTransaction()
        }

        targetDb.execSQL("ANALYZE")
        bumpRevision()
        return ImportReport(acceptedLex, acceptedBigram, acceptedOpenCc, blocked, label)
    }

    private fun verifySqliteFile(file: File): Boolean {
        return try {
            val header = ByteArray(16)
            val len = file.inputStream().use { it.read(header) }
            if (!DictSanitizer.isValidSqliteHeader(header, len)) return false
            val db = SQLiteDatabase.openDatabase(
                file.absolutePath,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
            db.use {
                it.rawQuery("PRAGMA quick_check", null).use { cursor ->
                    cursor.moveToFirst() && cursor.getString(0).equals("ok", ignoreCase = true)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun tableExists(db: SQLiteDatabase, tableName: String): Boolean {
        db.rawQuery(
            "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?",
            arrayOf(tableName)
        ).use { cursor ->
            return cursor.moveToFirst()
        }
    }

    private fun countRows(db: SQLiteDatabase, tableName: String): Int {
        db.rawQuery("SELECT COUNT(*) FROM $tableName", null).use { cursor ->
            return if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }
    }

    private fun deleteByIds(db: SQLiteDatabase, tableName: String, ids: List<Long>): Int {
        var deleted = 0
        for (id in ids) {
            deleted += db.delete(tableName, "id = ?", arrayOf(id.toString()))
        }
        return deleted
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val name = cursor.getString(0)
                if (!name.isNullOrBlank()) return name
            }
        }
        return uri.lastPathSegment ?: "imported_dict"
    }

    companion object {
        const val DB_NAME = "ime_dict.db"
        private const val DB_VERSION = 1

        private const val TABLE_LEXICON = "lexicon"
        private const val TABLE_BIGRAM = "bigram"
        private const val TABLE_USER_DICT = "user_dict"
        private const val TABLE_OPENCC = "opencc_s2t"

        @Volatile
        private var instance: ImeDatabaseHelper? = null

        fun getInstance(context: Context): ImeDatabaseHelper {
            return instance ?: synchronized(this) {
                instance ?: ImeDatabaseHelper(context.applicationContext).also {
                    instance = it
                }
            }
        }
    }
}
