// File: app/src/main/java/com/localime/app/engine/TextCorrectionEngine.kt
package com.localime.app.engine

/**
 * Pure offline spelling, typo auto-correction, and basic grammar checker.
 * Designed for low-latency execution without network access or external libraries.
 */
object TextCorrectionEngine {

    data class TextIssue(
        val originalText: String,
        val suggestedText: String,
        val deleteBeforeCount: Int,
        val reason: String,
        val startOffsetFromEnd: Int = deleteBeforeCount
    )

    data class UndoRecord(
        val insertedText: String,
        val originalText: String
    )

    // Common high-confidence offline typo & contraction map
    private val TYPO_MAP: Map<String, String> = mapOf(
        "teh" to "the",
        "hte" to "the",
        "adn" to "and",
        "nad" to "and",
        "taht" to "that",
        "thta" to "that",
        "wiht" to "with",
        "wtih" to "with",
        "wih" to "with",
        "fo" to "of",
        "ot" to "to",
        "yu" to "you",
        "yuo" to "you",
        "youre" to "you're",
        "ur" to "your",
        "recieve" to "receive",
        "beleive" to "believe",
        "seperate" to "separate",
        "definately" to "definitely",
        "definatly" to "definitely",
        "occured" to "occurred",
        "untill" to "until",
        "adress" to "address",
        "becuase" to "because",
        "beacuse" to "because",
        "wich" to "which",
        "whcih" to "which",
        "thier" to "their",
        "freind" to "friend",
        "goverment" to "government",
        "enviroment" to "environment",
        "tommorow" to "tomorrow",
        "tomorow" to "tomorrow",
        "realy" to "really",
        "begining" to "beginning",
        "succesful" to "successful",
        "langauge" to "language",
        "keybaord" to "keyboard",
        "andorid" to "Android",
        "gamil" to "gmail",
        "dont" to "don't",
        "cant" to "can't",
        "wont" to "won't",
        "didnt" to "didn't",
        "doesnt" to "doesn't",
        "isnt" to "isn't",
        "arent" to "aren't",
        "wasnt" to "wasn't",
        "werent" to "weren't",
        "shouldnt" to "shouldn't",
        "wouldnt" to "wouldn't",
        "couldnt" to "couldn't",
        "havent" to "haven't",
        "hasnt" to "hasn't",
        "im" to "I'm",
        "ive" to "I've",
        "id" to "I'd",
        "ill" to "I'll",
        "thats" to "that's",
        "whats" to "what's",
        "heres" to "here's",
        "theres" to "there's",
        "its'" to "it's",
        "wierd" to "weird",
        "accomodate" to "accommodate",
        "calender" to "calendar",
        "collegue" to "colleague",
        "commitee" to "committee",
        "embarass" to "embarrass",
        "existance" to "existence",
        "foriegn" to "foreign",
        "guarentee" to "guarantee",
        "immediatly" to "immediately",
        "independant" to "independent",
        "knowlege" to "knowledge",
        "maintainance" to "maintenance",
        "neccessary" to "necessary",
        "necesary" to "necessary",
        "noticable" to "noticeable",
        "persistant" to "persistent",
        "posible" to "possible",
        "privelege" to "privilege",
        "publically" to "publicly",
        "recomend" to "recommend",
        "refered" to "referred",
        "rythm" to "rhythm",
        "similiar" to "similar",
        "suprise" to "surprise",
        "truely" to "truly",
        "writting" to "writing",
        "messege" to "message",
        "emial" to "email",
        "helllo" to "hello",
        "helo" to "hello",
        "thx" to "thanks",
        "pls" to "please"
    )

    private val VOWEL_ARTICLE_EXCEPTIONS = setOf(
        "hour", "hours", "honest", "honor", "heir", "herb"
    )

    private val CONSONANT_SOUND_VOWEL_WORDS = setOf(
        "use", "user", "useful", "unit", "union", "unique", "university", "uniform",
        "one", "once", "euro", "european"
    )

    private val DUPLICATE_ZH_PUNCT = listOf("，，", "。。", "？？", "！！", "：：", "；；")

    private val TRAILING_WORD_REGEX = Regex("([A-Za-z']{1,32})$")
    private val REPEATED_WORD_REGEX = Regex("\\b([A-Za-z]{2,16})\\s+\\1$", RegexOption.IGNORE_CASE)
    private val ARTICLE_A_REGEX = Regex("\\b(a)\\s+([A-Za-z]{2,20})$", RegexOption.IGNORE_CASE)
    private val STANDALONE_LOWER_I_REGEX = Regex("(?:^|[\\s(\\[])(i)$")

    /**
     * Checks the single word immediately preceding the cursor for auto-correction on space/punctuation.
     */
    fun getAutoCorrectionForWord(word: String): String? {
        if (word.isEmpty() || word.length > 32) return null
        val lower = word.lowercase()
        val replacement = TYPO_MAP[lower] ?: return null
        return preserveCase(word, replacement)
    }

    /**
     * Extracts the trailing English word before the cursor (without trailing spaces).
     */
    fun extractTrailingWord(beforeCursor: CharSequence?): String {
        if (beforeCursor.isNullOrEmpty()) return ""
        val match = TRAILING_WORD_REGEX.find(beforeCursor) ?: return ""
        return match.groupValues[1]
    }

    /**
     * Scans the text immediately before the cursor for spelling and simple grammar issues.
     */
    fun detectIssue(beforeCursor: CharSequence?): TextIssue? {
        if (beforeCursor.isNullOrEmpty()) return null
        val sample = if (beforeCursor.length > 96) {
            beforeCursor.subSequence(beforeCursor.length - 96, beforeCursor.length).toString()
        } else {
            beforeCursor.toString()
        }

        // 1. Duplicate Chinese punctuation (e.g. "，，" -> "，")
        for (dup in DUPLICATE_ZH_PUNCT) {
            if (sample.endsWith(dup)) {
                return TextIssue(
                    originalText = dup,
                    suggestedText = dup.substring(0, 1),
                    deleteBeforeCount = dup.length,
                    reason = "重复标点"
                )
            }
        }

        val trimmedEnd = sample.trimEnd(' ')
        val trailingSpaces = sample.length - trimmedEnd.length
        if (trimmedEnd.isEmpty()) return null

        // 2. Repeated English word (e.g. "the the" -> "the")
        val dupMatch = REPEATED_WORD_REGEX.find(trimmedEnd)
        if (dupMatch != null) {
            val fullSpan = dupMatch.value
            val singleWord = dupMatch.groupValues[1]
            return TextIssue(
                originalText = fullSpan,
                suggestedText = singleWord,
                deleteBeforeCount = fullSpan.length + trailingSpaces,
                reason = "重复单词"
            )
        }

        // 3. Article mismatch: "a apple" -> "an apple"
        val articleMatch = ARTICLE_A_REGEX.find(trimmedEnd)
        if (articleMatch != null) {
            val rawArticle = articleMatch.groupValues[1]
            val nextWord = articleMatch.groupValues[2]
            if (shouldUseAn(nextWord)) {
                val fixedArticle = if (rawArticle[0].isUpperCase()) "An" else "an"
                val originalSpan = articleMatch.value
                val fixedSpan = "$fixedArticle $nextWord"
                val keepTrailing = if (trailingSpaces > 0) " ".repeat(trailingSpaces) else ""
                return TextIssue(
                    originalText = originalSpan,
                    suggestedText = fixedSpan + keepTrailing,
                    deleteBeforeCount = originalSpan.length + trailingSpaces,
                    reason = "冠词搭配"
                )
            }
        }

        // 4. Standalone lowercase "i" -> "I"
        if (trailingSpaces == 0) {
            val iMatch = STANDALONE_LOWER_I_REGEX.find(trimmedEnd)
            if (iMatch != null) {
                return TextIssue(
                    originalText = "i",
                    suggestedText = "I",
                    deleteBeforeCount = 1,
                    reason = "人称代词大写"
                )
            }
        }

        // 5. Trailing English typo
        val wordMatch = TRAILING_WORD_REGEX.find(trimmedEnd)
        if (wordMatch != null) {
            val word = wordMatch.groupValues[1]
            val corrected = getAutoCorrectionForWord(word)
            if (corrected != null && corrected != word) {
                val keepTrailing = if (trailingSpaces > 0) " ".repeat(trailingSpaces) else ""
                return TextIssue(
                    originalText = word,
                    suggestedText = corrected + keepTrailing,
                    deleteBeforeCount = word.length + trailingSpaces,
                    reason = "拼写建议"
                )
            }
        }

        return null
    }

    /**
     * Finds all detectable typo ranges inside an arbitrary editor buffer (used for live underlines
     * inside LocalGboard's own test EditText).
     */
    fun findAllIssuesInText(text: CharSequence): List<Pair<Int, Int>> {
        if (text.isEmpty()) return emptyList()
        val str = text.toString()
        val ranges = ArrayList<Pair<Int, Int>>()

        val wordRegex = Regex("\\b[A-Za-z']{2,32}\\b")
        for (match in wordRegex.findAll(str)) {
            val word = match.value
            val corrected = getAutoCorrectionForWord(word)
            if (corrected != null && corrected != word) {
                ranges.add(match.range.first to (match.range.last + 1))
            }
        }

        val repeatedRegex = Regex("\\b([A-Za-z]{2,16})\\s+\\1\\b", RegexOption.IGNORE_CASE)
        for (match in repeatedRegex.findAll(str)) {
            ranges.add(match.range.first to (match.range.last + 1))
        }

        val articleRegex = Regex("\\b(a)\\s+([A-Za-z]{2,20})\\b", RegexOption.IGNORE_CASE)
        for (match in articleRegex.findAll(str)) {
            if (shouldUseAn(match.groupValues[2])) {
                ranges.add(match.range.first to (match.range.last + 1))
            }
        }

        for (dup in DUPLICATE_ZH_PUNCT) {
            var idx = str.indexOf(dup)
            while (idx >= 0) {
                ranges.add(idx to (idx + dup.length))
                idx = str.indexOf(dup, idx + 1)
            }
        }
        return ranges
    }

    private fun shouldUseAn(word: String): Boolean {
        val lower = word.lowercase()
        if (lower in VOWEL_ARTICLE_EXCEPTIONS) return true
        if (lower in CONSONANT_SOUND_VOWEL_WORDS) return false
        return lower[0] in charArrayOf('a', 'e', 'i', 'o', 'u')
    }

    private fun preserveCase(original: String, replacement: String): String {
        if (replacement.startsWith("I'") || replacement == "Android") return replacement
        return when {
            original.length > 1 && original.all { it.isUpperCase() } -> replacement.uppercase()
            original[0].isUpperCase() -> replacement.replaceFirstChar { it.uppercaseChar() }
            else -> replacement
        }
    }
}
