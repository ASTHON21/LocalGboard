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
    val openCcCount: Int,
    val personalCount: Int = 0,
    val importBatchCount: Int = 0,
    val clipboardCount: Int = 0,
    val unpinnedClipboardCount: Int = 0
)

data class ImportBatch(
    val id: Long,
    val sourceName: String,
    val importedAt: Long,
    val lexiconCount: Int,
    val bigramCount: Int,
    val openCcCount: Int,
    val blockedCount: Int,
    val duplicateCount: Int
)

data class PersonalShortcutEntry(
    val id: Long,
    val shortcut: String,
    val phrase: String,
    val note: String,
    val createdAt: Long
)

data class ClipboardItemEntry(
    val id: Long,
    val itemType: String, // "text" or "image"
    val textContent: String,
    val imagePath: String,
    val isPinned: Boolean,
    val createdAt: Long,
    val expiresAt: Long
) {
    val isImage: Boolean get() = itemType == "image"
}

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
    val batchId: Long,
    val acceptedLexicon: Int,
    val acceptedBigrams: Int,
    val acceptedOpenCc: Int,
    val blockedCount: Int,
    val duplicateCount: Int,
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
                freq INTEGER NOT NULL,
                batch_id INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_BIGRAM (
                id INTEGER PRIMARY KEY,
                prev TEXT NOT NULL,
                next TEXT NOT NULL,
                freq INTEGER NOT NULL,
                batch_id INTEGER NOT NULL DEFAULT 0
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
                trad TEXT NOT NULL,
                batch_id INTEGER NOT NULL DEFAULT 0
            ) WITHOUT ROWID
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_IMPORT_BATCHES (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                source_name TEXT NOT NULL,
                imported_at INTEGER NOT NULL,
                lexicon_count INTEGER NOT NULL DEFAULT 0,
                bigram_count INTEGER NOT NULL DEFAULT 0,
                opencc_count INTEGER NOT NULL DEFAULT 0,
                blocked_count INTEGER NOT NULL DEFAULT 0,
                duplicate_count INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_PERSONAL_DICT (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                shortcut TEXT NOT NULL,
                phrase TEXT NOT NULL,
                note TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                UNIQUE(shortcut, phrase)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CLIPBOARD (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                item_type TEXT NOT NULL,
                text_content TEXT NOT NULL DEFAULT '',
                image_path TEXT NOT NULL DEFAULT '',
                is_pinned INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        // Safe in-place migration for pre-existing v1 databases (O(1) metadata-only ALTER)
        ensureColumnExists(db, TABLE_LEXICON, "batch_id", "INTEGER NOT NULL DEFAULT 0")
        ensureColumnExists(db, TABLE_BIGRAM, "batch_id", "INTEGER NOT NULL DEFAULT 0")
        ensureColumnExists(db, TABLE_OPENCC, "batch_id", "INTEGER NOT NULL DEFAULT 0")

        db.execSQL("CREATE INDEX IF NOT EXISTS idx_lexicon_pinyin_key_freq ON $TABLE_LEXICON(pinyin_key, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_lexicon_abbr_freq ON $TABLE_LEXICON(abbr, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_lexicon_pinyin ON $TABLE_LEXICON(pinyin)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_bigram_prev_freq ON $TABLE_BIGRAM(prev, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_dict_pinyin_key_freq ON $TABLE_USER_DICT(pinyin_key, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_user_dict_abbr_freq ON $TABLE_USER_DICT(abbr, freq DESC)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_personal_shortcut ON $TABLE_PERSONAL_DICT(shortcut)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_clipboard_pinned_time ON $TABLE_CLIPBOARD(is_pinned DESC, created_at DESC)")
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

    // ---- Personal dictionary / custom shortcut phrases ----

    fun queryPersonalShortcutsExact(shortcut: String, limit: Int = 10): List<PersonalShortcutEntry> {
        val key = shortcut.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        ensureReady()
        val out = ArrayList<PersonalShortcutEntry>()
        readableDatabase.rawQuery(
            "SELECT id, shortcut, phrase, note, created_at FROM $TABLE_PERSONAL_DICT WHERE shortcut = ? ORDER BY created_at DESC LIMIT ?",
            arrayOf(key, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    PersonalShortcutEntry(
                        id = c.getLong(0),
                        shortcut = c.getString(1),
                        phrase = c.getString(2),
                        note = c.getString(3),
                        createdAt = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun queryPersonalShortcutsPrefix(prefix: String, limit: Int = 6): List<PersonalShortcutEntry> {
        val key = prefix.trim().lowercase()
        if (key.isEmpty()) return emptyList()
        ensureReady()
        val upper = key + '\uffff'
        val out = ArrayList<PersonalShortcutEntry>()
        readableDatabase.rawQuery(
            "SELECT id, shortcut, phrase, note, created_at FROM $TABLE_PERSONAL_DICT WHERE shortcut > ? AND shortcut < ? ORDER BY shortcut ASC LIMIT ?",
            arrayOf(key, upper, limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    PersonalShortcutEntry(
                        id = c.getLong(0),
                        shortcut = c.getString(1),
                        phrase = c.getString(2),
                        note = c.getString(3),
                        createdAt = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun listPersonalShortcuts(): List<PersonalShortcutEntry> {
        ensureReady()
        val out = ArrayList<PersonalShortcutEntry>()
        readableDatabase.rawQuery(
            "SELECT id, shortcut, phrase, note, created_at FROM $TABLE_PERSONAL_DICT ORDER BY created_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    PersonalShortcutEntry(
                        id = c.getLong(0),
                        shortcut = c.getString(1),
                        phrase = c.getString(2),
                        note = c.getString(3),
                        createdAt = c.getLong(4)
                    )
                )
            }
        }
        return out
    }

    fun addPersonalShortcut(rawShortcut: String, rawPhrase: String, rawNote: String = ""): Boolean {
        val shortcut = DictSanitizer.sanitizeShortcut(rawShortcut) ?: return false
        val phrase = DictSanitizer.sanitizePersonalPhrase(rawPhrase) ?: return false
        val note = rawNote.trim().take(40).let {
            if (DictSanitizer.containsForbiddenControl(it)) "" else it
        }
        ensureReady()
        val cv = ContentValues().apply {
            put("shortcut", shortcut)
            put("phrase", phrase)
            put("note", note)
            put("created_at", System.currentTimeMillis())
        }
        val rowId = writableDatabase.insertWithOnConflict(
            TABLE_PERSONAL_DICT,
            null,
            cv,
            SQLiteDatabase.CONFLICT_REPLACE
        )
        if (rowId != -1L) {
            bumpRevision()
            return true
        }
        return false
    }

    fun deletePersonalShortcut(id: Long): Int {
        ensureReady()
        val deleted = writableDatabase.delete(TABLE_PERSONAL_DICT, "id = ?", arrayOf(id.toString()))
        if (deleted > 0) bumpRevision()
        return deleted
    }

    fun clearUserSelfLearningDict(): Int {
        ensureReady()
        val deleted = writableDatabase.delete(TABLE_USER_DICT, null, null)
        bumpRevision()
        return deleted
    }

    // ---- Clipboard history (1-hour auto-expiry for unpinned items) ----

    fun saveClipboardText(rawText: String) {
        val clean = DictSanitizer.sanitizeClipboardText(rawText) ?: return
        ensureReady()
        purgeExpiredClipboardItems()
        val now = System.currentTimeMillis()
        val db = writableDatabase
        // Avoid inserting duplicate of the most recent item
        val existingId = db.rawQuery(
            "SELECT id, is_pinned FROM $TABLE_CLIPBOARD WHERE item_type = 'text' AND text_content = ? LIMIT 1",
            arrayOf(clean)
        ).use { c ->
            if (c.moveToFirst()) c.getLong(0) to (c.getInt(1) != 0) else null
        }

        if (existingId != null) {
            val cv = ContentValues().apply {
                put("created_at", now)
                put("expires_at", if (existingId.second) 0L else now + ImeSettingsStore.CLIPBOARD_EXPIRE_MS)
            }
            db.update(TABLE_CLIPBOARD, cv, "id = ?", arrayOf(existingId.first.toString()))
        } else {
            val cv = ContentValues().apply {
                put("item_type", "text")
                put("text_content", clean)
                put("image_path", "")
                put("is_pinned", 0)
                put("created_at", now)
                put("expires_at", now + ImeSettingsStore.CLIPBOARD_EXPIRE_MS)
            }
            db.insert(TABLE_CLIPBOARD, null, cv)
            trimClipboardUnpinned(db)
        }
    }

    fun saveClipboardImage(imagePath: String, label: String = "截图/图片") {
        if (imagePath.isBlank()) return
        ensureReady()
        purgeExpiredClipboardItems()
        val now = System.currentTimeMillis()
        val cv = ContentValues().apply {
            put("item_type", "image")
            put("text_content", label.take(60))
            put("image_path", imagePath)
            put("is_pinned", 0)
            put("created_at", now)
            put("expires_at", now + ImeSettingsStore.CLIPBOARD_EXPIRE_MS)
        }
        val db = writableDatabase
        db.insert(TABLE_CLIPBOARD, null, cv)
        trimClipboardUnpinned(db)
    }

    fun purgeExpiredClipboardItems(): Int {
        ensureReady()
        val now = System.currentTimeMillis()
        val db = writableDatabase
        val toDelete = ArrayList<Pair<Long, String>>()
        db.rawQuery(
            "SELECT id, image_path FROM $TABLE_CLIPBOARD WHERE is_pinned = 0 AND expires_at > 0 AND expires_at <= ?",
            arrayOf(now.toString())
        ).use { c ->
            while (c.moveToNext()) {
                toDelete.add(c.getLong(0) to c.getString(1))
            }
        }
        for ((id, imgPath) in toDelete) {
            db.delete(TABLE_CLIPBOARD, "id = ?", arrayOf(id.toString()))
            ClipboardStore.deleteImageFileQuietly(imgPath)
        }
        return toDelete.size
    }

    private fun trimClipboardUnpinned(db: SQLiteDatabase) {
        val excess = ArrayList<Pair<Long, String>>()
        db.rawQuery(
            "SELECT id, image_path FROM $TABLE_CLIPBOARD WHERE is_pinned = 0 ORDER BY created_at DESC LIMIT -1 OFFSET ?",
            arrayOf(MAX_UNPINNED_CLIPBOARD_ITEMS.toString())
        ).use { c ->
            while (c.moveToNext()) {
                excess.add(c.getLong(0) to c.getString(1))
            }
        }
        for ((id, imgPath) in excess) {
            db.delete(TABLE_CLIPBOARD, "id = ?", arrayOf(id.toString()))
            ClipboardStore.deleteImageFileQuietly(imgPath)
        }
    }

    fun listClipboardItems(): List<ClipboardItemEntry> {
        ensureReady()
        purgeExpiredClipboardItems()
        val out = ArrayList<ClipboardItemEntry>()
        readableDatabase.rawQuery(
            "SELECT id, item_type, text_content, image_path, is_pinned, created_at, expires_at FROM $TABLE_CLIPBOARD ORDER BY is_pinned DESC, created_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ClipboardItemEntry(
                        id = c.getLong(0),
                        itemType = c.getString(1),
                        textContent = c.getString(2),
                        imagePath = c.getString(3),
                        isPinned = c.getInt(4) != 0,
                        createdAt = c.getLong(5),
                        expiresAt = c.getLong(6)
                    )
                )
            }
        }
        return out
    }

    fun getLatestClipboardSuggestion(maxAgeMs: Long = 10L * 60L * 1000L): ClipboardItemEntry? {
        ensureReady()
        purgeExpiredClipboardItems()
        val cutoff = System.currentTimeMillis() - maxAgeMs
        readableDatabase.rawQuery(
            "SELECT id, item_type, text_content, image_path, is_pinned, created_at, expires_at FROM $TABLE_CLIPBOARD WHERE created_at >= ? ORDER BY created_at DESC LIMIT 1",
            arrayOf(cutoff.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                return ClipboardItemEntry(
                    id = c.getLong(0),
                    itemType = c.getString(1),
                    textContent = c.getString(2),
                    imagePath = c.getString(3),
                    isPinned = c.getInt(4) != 0,
                    createdAt = c.getLong(5),
                    expiresAt = c.getLong(6)
                )
            }
        }
        return null
    }

    fun setClipboardPinned(id: Long, pinned: Boolean) {
        ensureReady()
        val expiresAt = if (pinned) 0L else System.currentTimeMillis() + ImeSettingsStore.CLIPBOARD_EXPIRE_MS
        val cv = ContentValues().apply {
            put("is_pinned", if (pinned) 1 else 0)
            put("expires_at", expiresAt)
        }
        writableDatabase.update(TABLE_CLIPBOARD, cv, "id = ?", arrayOf(id.toString()))
    }

    fun deleteClipboardItem(id: Long) {
        ensureReady()
        val db = writableDatabase
        val imgPath = db.rawQuery(
            "SELECT image_path FROM $TABLE_CLIPBOARD WHERE id = ?",
            arrayOf(id.toString())
        ).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
        db.delete(TABLE_CLIPBOARD, "id = ?", arrayOf(id.toString()))
        ClipboardStore.deleteImageFileQuietly(imgPath)
    }

    fun clearUnpinnedClipboardItems(): Int {
        ensureReady()
        val db = writableDatabase
        val toDelete = ArrayList<Pair<Long, String>>()
        db.rawQuery(
            "SELECT id, image_path FROM $TABLE_CLIPBOARD WHERE is_pinned = 0",
            null
        ).use { c ->
            while (c.moveToNext()) {
                toDelete.add(c.getLong(0) to c.getString(1))
            }
        }
        for ((id, imgPath) in toDelete) {
            db.delete(TABLE_CLIPBOARD, "id = ?", arrayOf(id.toString()))
            ClipboardStore.deleteImageFileQuietly(imgPath)
        }
        return toDelete.size
    }

    fun clearAllClipboardItems(): Int {
        ensureReady()
        val db = writableDatabase
        val toDelete = ArrayList<Pair<Long, String>>()
        db.rawQuery("SELECT id, image_path FROM $TABLE_CLIPBOARD", null).use { c ->
            while (c.moveToNext()) {
                toDelete.add(c.getLong(0) to c.getString(1))
            }
        }
        db.delete(TABLE_CLIPBOARD, null, null)
        for ((_, imgPath) in toDelete) {
            ClipboardStore.deleteImageFileQuietly(imgPath)
        }
        return toDelete.size
    }

    // ---- Import batch management (selective deletion without touching built-in data) ----

    fun listImportBatches(): List<ImportBatch> {
        ensureReady()
        val out = ArrayList<ImportBatch>()
        readableDatabase.rawQuery(
            "SELECT id, source_name, imported_at, lexicon_count, bigram_count, opencc_count, blocked_count, duplicate_count FROM $TABLE_IMPORT_BATCHES ORDER BY imported_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    ImportBatch(
                        id = c.getLong(0),
                        sourceName = c.getString(1),
                        importedAt = c.getLong(2),
                        lexiconCount = c.getInt(3),
                        bigramCount = c.getInt(4),
                        openCcCount = c.getInt(5),
                        blockedCount = c.getInt(6),
                        duplicateCount = c.getInt(7)
                    )
                )
            }
        }
        return out
    }

    fun deleteImportBatch(batchId: Long): Int {
        if (batchId <= 0L) return 0
        ensureReady()
        val db = writableDatabase
        val arg = arrayOf(batchId.toString())
        var removed = 0
        db.beginTransaction()
        try {
            removed += db.delete(TABLE_LEXICON, "batch_id = ?", arg)
            removed += db.delete(TABLE_BIGRAM, "batch_id = ?", arg)
            removed += db.delete(TABLE_OPENCC, "batch_id = ?", arg)
            db.delete(TABLE_IMPORT_BATCHES, "id = ?", arg)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        bumpRevision()
        return removed
    }

    // ---- In-app stats, cleanup & safe local file import ----

    fun getStats(): DictStats {
        ensureReady()
        purgeExpiredClipboardItems()
        val db = readableDatabase
        val unpinnedClip = db.rawQuery(
            "SELECT COUNT(*) FROM $TABLE_CLIPBOARD WHERE is_pinned = 0",
            null
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        return DictStats(
            lexiconCount = countRows(db, TABLE_LEXICON),
            bigramCount = countRows(db, TABLE_BIGRAM),
            userDictCount = countRows(db, TABLE_USER_DICT),
            openCcCount = countRows(db, TABLE_OPENCC),
            personalCount = countRows(db, TABLE_PERSONAL_DICT),
            importBatchCount = countRows(db, TABLE_IMPORT_BATCHES),
            clipboardCount = countRows(db, TABLE_CLIPBOARD),
            unpinnedClipboardCount = unpinnedClip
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

    private fun createImportBatchRecord(db: SQLiteDatabase, label: String): Long {
        val cv = ContentValues().apply {
            put("source_name", label.take(80))
            put("imported_at", System.currentTimeMillis())
            put("lexicon_count", 0)
            put("bigram_count", 0)
            put("opencc_count", 0)
            put("blocked_count", 0)
            put("duplicate_count", 0)
        }
        return db.insert(TABLE_IMPORT_BATCHES, null, cv)
    }

    private fun finalizeOrDropBatchRecord(
        db: SQLiteDatabase,
        batchId: Long,
        lexCount: Int,
        bgCount: Int,
        occCount: Int,
        blocked: Int,
        duplicates: Int
    ): Long {
        if (lexCount + bgCount + occCount == 0) {
            db.delete(TABLE_IMPORT_BATCHES, "id = ?", arrayOf(batchId.toString()))
            return 0L
        }
        val cv = ContentValues().apply {
            put("lexicon_count", lexCount)
            put("bigram_count", bgCount)
            put("opencc_count", occCount)
            put("blocked_count", blocked)
            put("duplicate_count", duplicates)
        }
        db.update(TABLE_IMPORT_BATCHES, cv, "id = ?", arrayOf(batchId.toString()))
        return batchId
    }

    private fun lexiconExists(db: SQLiteDatabase, pinyinKey: String, word: String, pinyin: String): Boolean {
        return db.rawQuery(
            "SELECT 1 FROM $TABLE_LEXICON WHERE pinyin_key = ? AND word = ? AND pinyin = ? LIMIT 1",
            arrayOf(pinyinKey, word, pinyin)
        ).use { it.moveToFirst() }
    }

    private fun bigramExists(db: SQLiteDatabase, prev: String, next: String): Boolean {
        return db.rawQuery(
            "SELECT 1 FROM $TABLE_BIGRAM WHERE prev = ? AND next = ? LIMIT 1",
            arrayOf(prev, next)
        ).use { it.moveToFirst() }
    }

    private fun openCcExists(db: SQLiteDatabase, simp: String): Boolean {
        return db.rawQuery(
            "SELECT 1 FROM $TABLE_OPENCC WHERE simp = ? LIMIT 1",
            arrayOf(simp)
        ).use { it.moveToFirst() }
    }

    private fun importFromSqliteFile(file: File, label: String): ImportReport {
        if (!verifySqliteFile(file)) {
            throw IllegalArgumentException("SQLite 文件完整性校验失败，已拒绝导入")
        }

        var acceptedLex = 0
        var acceptedBigram = 0
        var acceptedOpenCc = 0
        var blocked = 0
        var duplicates = 0
        var batchId = 0L

        val sourceDb = SQLiteDatabase.openDatabase(
            file.absolutePath,
            null,
            SQLiteDatabase.OPEN_READONLY
        )
        val targetDb = writableDatabase
        try {
            targetDb.beginTransaction()
            try {
                batchId = createImportBatchRecord(targetDb, label)

                if (tableExists(sourceDb, TABLE_LEXICON)) {
                    val lexStmt = targetDb.compileStatement(
                        "INSERT INTO $TABLE_LEXICON (word, pinyin, pinyin_key, abbr, freq, batch_id) VALUES (?, ?, ?, ?, ?, ?)"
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
                            if (lexiconExists(targetDb, clean.pinyinKey, clean.word, clean.pinyin)) {
                                duplicates++
                                continue
                            }
                            lexStmt.clearBindings()
                            lexStmt.bindString(1, clean.word)
                            lexStmt.bindString(2, clean.pinyin)
                            lexStmt.bindString(3, clean.pinyinKey)
                            lexStmt.bindString(4, clean.abbr)
                            lexStmt.bindLong(5, clean.freq.toLong())
                            lexStmt.bindLong(6, batchId)
                            lexStmt.executeInsert()
                            acceptedLex++
                        }
                    }
                    lexStmt.close()
                }

                if (tableExists(sourceDb, TABLE_BIGRAM)) {
                    val bgStmt = targetDb.compileStatement(
                        "INSERT INTO $TABLE_BIGRAM (prev, next, freq, batch_id) VALUES (?, ?, ?, ?)"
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
                            if (bigramExists(targetDb, clean.prev, clean.next)) {
                                duplicates++
                                continue
                            }
                            bgStmt.clearBindings()
                            bgStmt.bindString(1, clean.prev)
                            bgStmt.bindString(2, clean.next)
                            bgStmt.bindLong(3, clean.freq.toLong())
                            bgStmt.bindLong(4, batchId)
                            bgStmt.executeInsert()
                            acceptedBigram++
                        }
                    }
                    bgStmt.close()
                }

                if (tableExists(sourceDb, TABLE_OPENCC)) {
                    val occStmt = targetDb.compileStatement(
                        "INSERT INTO $TABLE_OPENCC (simp, trad, batch_id) VALUES (?, ?, ?)"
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
                            if (openCcExists(targetDb, clean.simp)) {
                                duplicates++
                                continue
                            }
                            occStmt.clearBindings()
                            occStmt.bindString(1, clean.simp)
                            occStmt.bindString(2, clean.trad)
                            occStmt.bindLong(3, batchId)
                            occStmt.executeInsert()
                            acceptedOpenCc++
                        }
                    }
                    occStmt.close()
                }

                batchId = finalizeOrDropBatchRecord(
                    targetDb,
                    batchId,
                    acceptedLex,
                    acceptedBigram,
                    acceptedOpenCc,
                    blocked,
                    duplicates
                )
                targetDb.setTransactionSuccessful()
            } finally {
                targetDb.endTransaction()
            }
        } finally {
            sourceDb.close()
        }

        if (batchId > 0L) {
            targetDb.execSQL("ANALYZE")
            bumpRevision()
        }
        return ImportReport(batchId, acceptedLex, acceptedBigram, acceptedOpenCc, blocked, duplicates, label)
    }

    private fun importFromTextFile(file: File, label: String): ImportReport {
        val isYaml = label.endsWith(".yaml", ignoreCase = true) || label.endsWith(".yml", ignoreCase = true)
        var inBody = !isYaml
        var seenEllipsis = false
        var acceptedLex = 0
        var acceptedBigram = 0
        var acceptedOpenCc = 0
        var blocked = 0
        var duplicates = 0
        var processed = 0
        var batchId = 0L

        val targetDb = writableDatabase
        targetDb.beginTransaction()
        try {
            batchId = createImportBatchRecord(targetDb, label)
            val lexStmt = targetDb.compileStatement(
                "INSERT INTO $TABLE_LEXICON (word, pinyin, pinyin_key, abbr, freq, batch_id) VALUES (?, ?, ?, ?, ?, ?)"
            )
            val bgStmt = targetDb.compileStatement(
                "INSERT INTO $TABLE_BIGRAM (prev, next, freq, batch_id) VALUES (?, ?, ?, ?)"
            )
            val occStmt = targetDb.compileStatement(
                "INSERT INTO $TABLE_OPENCC (simp, trad, batch_id) VALUES (?, ?, ?)"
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

                    val firstTradToken = col1.split(Regex("\\s+")).firstOrNull().orEmpty()
                    if (!isYaml && col2 == null && DictSanitizer.isCleanHanWord(col0, DictSanitizer.MAX_OPENCC_LEN) &&
                        DictSanitizer.isCleanHanWord(firstTradToken, DictSanitizer.MAX_OPENCC_LEN)
                    ) {
                        val occ = DictSanitizer.sanitizeOpenCcEntry(col0, col1)
                        if (occ == null) {
                            blocked++
                        } else if (openCcExists(targetDb, occ.simp)) {
                            duplicates++
                        } else {
                            occStmt.clearBindings()
                            occStmt.bindString(1, occ.simp)
                            occStmt.bindString(2, occ.trad)
                            occStmt.bindLong(3, batchId)
                            occStmt.executeInsert()
                            acceptedOpenCc++
                        }
                        continue
                    }

                    val freq = DictSanitizer.parseFreqToken(col2)
                    val clean = DictSanitizer.sanitizeLexiconEntry(col0, col1, freq)
                    if (clean == null) {
                        blocked++
                        continue
                    }
                    if (lexiconExists(targetDb, clean.pinyinKey, clean.word, clean.pinyin)) {
                        duplicates++
                        continue
                    }

                    lexStmt.clearBindings()
                    lexStmt.bindString(1, clean.word)
                    lexStmt.bindString(2, clean.pinyin)
                    lexStmt.bindString(3, clean.pinyinKey)
                    lexStmt.bindString(4, clean.abbr)
                    lexStmt.bindLong(5, clean.freq.toLong())
                    lexStmt.bindLong(6, batchId)
                    lexStmt.executeInsert()
                    acceptedLex++

                    if (clean.freq >= 500 && clean.word.length >= 4) {
                        val bg = DictSanitizer.sanitizeBigramEntry(
                            clean.word.substring(0, 2),
                            clean.word.substring(2),
                            clean.freq
                        )
                        if (bg != null && !bigramExists(targetDb, bg.prev, bg.next)) {
                            bgStmt.clearBindings()
                            bgStmt.bindString(1, bg.prev)
                            bgStmt.bindString(2, bg.next)
                            bgStmt.bindLong(3, bg.freq.toLong())
                            bgStmt.bindLong(4, batchId)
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

            batchId = finalizeOrDropBatchRecord(
                targetDb,
                batchId,
                acceptedLex,
                acceptedBigram,
                acceptedOpenCc,
                blocked,
                duplicates
            )
            targetDb.setTransactionSuccessful()
        } finally {
            targetDb.endTransaction()
        }

        if (batchId > 0L) {
            targetDb.execSQL("ANALYZE")
            bumpRevision()
        }
        return ImportReport(batchId, acceptedLex, acceptedBigram, acceptedOpenCc, blocked, duplicates, label)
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

    private fun ensureColumnExists(db: SQLiteDatabase, tableName: String, columnName: String, columnDef: String) {
        var found = false
        db.rawQuery("PRAGMA table_info($tableName)", null).use { cursor ->
            val nameIdx = cursor.getColumnIndex("name")
            while (cursor.moveToNext()) {
                if (nameIdx >= 0 && cursor.getString(nameIdx) == columnName) {
                    found = true
                    break
                }
            }
        }
        if (!found) {
            db.execSQL("ALTER TABLE $tableName ADD COLUMN $columnName $columnDef")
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
        private const val DB_VERSION = 2
        private const val MAX_UNPINNED_CLIPBOARD_ITEMS = 30

        private const val TABLE_LEXICON = "lexicon"
        private const val TABLE_BIGRAM = "bigram"
        private const val TABLE_USER_DICT = "user_dict"
        private const val TABLE_OPENCC = "opencc_s2t"
        private const val TABLE_IMPORT_BATCHES = "import_batches"
        private const val TABLE_PERSONAL_DICT = "personal_dict"
        private const val TABLE_CLIPBOARD = "clipboard_items"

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
