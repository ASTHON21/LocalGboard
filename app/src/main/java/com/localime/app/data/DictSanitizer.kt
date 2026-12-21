// File: app/src/main/java/com/localime/app/data/DictSanitizer.kt
package com.localime.app.data

/**
 * In-app dictionary sanitizer and anti-poisoning guard.
 *
 * Ensures every entry entering `lexicon`, `user_dict`, `bigram`, or `opencc_s2t`
 * (whether from bundled assets, user-imported files, or live typing learning)
 * contains only safe, clean CJK Han characters, valid normalized pinyin, and
 * bounded frequency weights that cannot hijack candidate ranking.
 */
object DictSanitizer {

    const val MIN_WORD_LEN = 1
    const val MAX_WORD_LEN = 8
    const val MAX_OPENCC_LEN = 6
    const val MAX_BIGRAM_PART_LEN = 6
    const val MAX_SYLLABLE_LEN = 6
    const val MAX_COMPOSING_PINYIN_LEN = 48

    const val DEFAULT_IMPORT_FREQ = 100
    const val MIN_FREQ = 1
    const val MAX_LEXICON_FREQ = 1_000_000
    const val MAX_USER_FREQ = 500
    const val MAX_USER_DICT_ROWS = 8_000
    const val MAX_IMPORT_ROWS = 250_000
    const val MAX_IMPORT_FILE_BYTES = 80L * 1024L * 1024L // 80 MB safety cap

    private val HAN_CHAR_REGEX = Regex("^[\\u3400-\\u4DBF\\u4E00-\\u9FFF]{$MIN_WORD_LEN,$MAX_WORD_LEN}$")
    private val OPENCC_HAN_REGEX = Regex("^[\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF]{1,$MAX_OPENCC_LEN}$")
    private val SYLLABLE_REGEX = Regex("^[a-z]{1,$MAX_SYLLABLE_LEN}$")

    // Zero-width, directional override, and invisible spoofing characters
    private val FORBIDDEN_INVISIBLE_CHARS = setOf(
        '\u200B', '\u200C', '\u200D', '\u200E', '\u200F',
        '\u202A', '\u202B', '\u202C', '\u202D', '\u202E',
        '\u2060', '\u2066', '\u2067', '\u2068', '\u2069',
        '\uFEFF', '\u0000'
    )

    data class SanitizedLexiconEntry(
        val word: String,
        val pinyin: String,
        val pinyinKey: String,
        val abbr: String,
        val freq: Int
    )

    data class SanitizedBigramEntry(
        val prev: String,
        val next: String,
        val freq: Int
    )

    data class SanitizedOpenCcEntry(
        val simp: String,
        val trad: String
    )

    fun isCleanHanWord(raw: String, maxLen: Int = MAX_WORD_LEN): Boolean {
        if (raw.isEmpty() || raw.length > maxLen) return false
        if (containsForbiddenControl(raw)) return false
        return if (maxLen == MAX_WORD_LEN) {
            HAN_CHAR_REGEX.matches(raw)
        } else {
            raw.all { isCjkUnifiedIdeograph(it) }
        }
    }

    fun containsForbiddenControl(text: CharSequence): Boolean {
        for (i in 0 until text.length) {
            val ch = text[i]
            if (ch in FORBIDDEN_INVISIBLE_CHARS || ch.isISOControl()) {
                return true
            }
        }
        return false
    }

    fun isCjkUnifiedIdeograph(ch: Char): Boolean {
        val code = ch.code
        return code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF
    }

    fun normalizeSyllable(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (i in 0 until raw.length) {
            val ch = raw[i].lowercaseChar()
            when (ch) {
                'ü' -> sb.append('v')
                '\'', ' ', '\t', '\r', '\n' -> continue
                else -> sb.append(ch)
            }
        }
        return sb.toString().replace("u:", "v")
    }

    fun normalizeRawPinyinInput(raw: String): String {
        val sb = StringBuilder(raw.length.coerceAtMost(MAX_COMPOSING_PINYIN_LEN))
        for (i in 0 until raw.length) {
            if (sb.length >= MAX_COMPOSING_PINYIN_LEN) break
            val ch = raw[i].lowercaseChar()
            when {
                ch in 'a'..'z' -> sb.append(ch)
                ch == 'ü' -> sb.append('v')
                else -> continue
            }
        }
        return sb.toString()
    }

    fun sanitizeLexiconEntry(
        rawWord: String,
        rawPinyin: String,
        rawFreq: Int,
        isUserDict: Boolean = false
    ): SanitizedLexiconEntry? {
        val word = rawWord.trim()
        if (!isCleanHanWord(word, MAX_WORD_LEN)) return null

        val cleanedPinyin = rawPinyin.substringBefore('#').trim()
        if (cleanedPinyin.isEmpty() || containsForbiddenControl(cleanedPinyin)) return null

        val rawTokens = cleanedPinyin.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (rawTokens.isEmpty() || rawTokens.size > MAX_WORD_LEN) return null

        val syllables = ArrayList<String>(rawTokens.size)
        for (token in rawTokens) {
            val normalized = normalizeSyllable(token)
            if (!SYLLABLE_REGEX.matches(normalized)) return null
            syllables.add(normalized)
        }

        // Guard against syllable-count poisoning (e.g. 1-char word claiming 6 syllables)
        if (syllables.size != word.length) return null

        val pinyin = syllables.joinToString(" ")
        val pinyinKey = syllables.joinToString("")
        val abbr = buildString(syllables.size) {
            for (syl in syllables) {
                append(syl[0])
            }
        }
        val maxCap = if (isUserDict) MAX_USER_FREQ else MAX_LEXICON_FREQ
        val safeFreq = rawFreq.coerceIn(MIN_FREQ, maxCap)

        return SanitizedLexiconEntry(
            word = word,
            pinyin = pinyin,
            pinyinKey = pinyinKey,
            abbr = abbr,
            freq = safeFreq
        )
    }

    fun sanitizeBigramEntry(
        rawPrev: String,
        rawNext: String,
        rawFreq: Int
    ): SanitizedBigramEntry? {
        val prev = rawPrev.trim()
        val next = rawNext.trim()
        if (!isCleanHanWord(prev, MAX_BIGRAM_PART_LEN)) return null
        if (!isCleanHanWord(next, MAX_BIGRAM_PART_LEN)) return null
        val safeFreq = rawFreq.coerceIn(MIN_FREQ, MAX_LEXICON_FREQ)
        return SanitizedBigramEntry(prev = prev, next = next, freq = safeFreq)
    }

    fun sanitizeOpenCcEntry(rawSimp: String, rawTrad: String): SanitizedOpenCcEntry? {
        val simp = rawSimp.trim()
        val trad = rawTrad.trim().split(Regex("\\s+")).firstOrNull()?.trim().orEmpty()
        if (simp.isEmpty() || trad.isEmpty()) return null
        if (containsForbiddenControl(simp) || containsForbiddenControl(trad)) return null
        if (!OPENCC_HAN_REGEX.matches(simp) || !OPENCC_HAN_REGEX.matches(trad)) return null
        if (simp.length != trad.length) return null
        return SanitizedOpenCcEntry(simp = simp, trad = trad)
    }

    fun parseFreqToken(rawFreq: String?): Int {
        if (rawFreq.isNullOrBlank()) return DEFAULT_IMPORT_FREQ
        val token = rawFreq.substringBefore('#').trim().removeSuffix("%").trim()
        val parsed = token.toDoubleOrNull() ?: return DEFAULT_IMPORT_FREQ
        if (!parsed.isFinite() || parsed < 0.0) return DEFAULT_IMPORT_FREQ
        return parsed.toInt().coerceIn(MIN_FREQ, MAX_LEXICON_FREQ)
    }

    fun sanitizeShortcut(raw: String): String? {
        val clean = raw.trim().lowercase()
        if (clean.isEmpty() || clean.length > MAX_SHORTCUT_LEN) return null
        if (containsForbiddenControl(clean)) return null
        if (!SHORTCUT_REGEX.matches(clean)) return null
        return clean
    }

    fun sanitizePersonalPhrase(raw: String): String? {
        val clean = raw.trim()
        if (clean.isEmpty() || clean.length > MAX_PERSONAL_PHRASE_LEN) return null
        if (containsForbiddenControl(clean)) return null
        return clean
    }

    fun sanitizeClipboardText(raw: String): String? {
        if (raw.isEmpty() || raw.length > MAX_CLIPBOARD_TEXT_LEN) return null
        if (containsForbiddenControl(raw.replace("\n", "").replace("\r", "").replace("\t", ""))) return null
        return raw
    }

    fun isValidSqliteHeader(headerBytes: ByteArray, length: Int): Boolean {
        if (length < SQLITE_HEADER_MAGIC.size) return false
        for (i in SQLITE_HEADER_MAGIC.indices) {
            if (headerBytes[i] != SQLITE_HEADER_MAGIC[i]) return false
        }
        return true
    }

    const val MAX_SHORTCUT_LEN = 16
    const val MAX_PERSONAL_PHRASE_LEN = 200
    const val MAX_CLIPBOARD_TEXT_LEN = 2000

    private val SHORTCUT_REGEX = Regex("^[a-z0-9_]{1,$MAX_SHORTCUT_LEN}$")
    private val SQLITE_HEADER_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)
}
