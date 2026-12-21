// File: app/src/main/java/com/localime/app/engine/PinyinDecoderEngine.kt
package com.localime.app.engine

import android.util.LruCache
import com.localime.app.data.DictSanitizer
import com.localime.app.data.ImeDatabaseHelper
import kotlin.math.exp
import kotlin.math.ln

enum class CandidateSourceType {
    PERSONAL_SHORTCUT,
    USER_DICT,
    EXACT,
    PREFIX,
    SENTENCE,
    PARTIAL_EXACT,
    ABBR,
    BIGRAM_PREDICT
}

data class Candidate(
    val displayWord: String,
    val rawSimpWord: String,
    val matchedPinyinLength: Int,
    val sourceType: CandidateSourceType,
    val pinyin: String = "",
    val score: Double = 0.0
)

data class DecodeResult(
    val displayPinyin: String,
    val candidates: List<Candidate>
)

class PinyinDecoderEngine(
    private val dbHelper: ImeDatabaseHelper,
    private val openCcConverter: OpenCcConverter = OpenCcConverter(dbHelper)
) {
    private val decodeCache = LruCache<String, DecodeResult>(CACHE_CAPACITY)

    fun invalidateCache(reloadOpenCc: Boolean = true) {
        decodeCache.evictAll()
        if (reloadOpenCc) {
            openCcConverter.reload()
        }
    }

    fun recordSelection(rawSimpWord: String, pinyin: String) {
        if (rawSimpWord.isBlank() || pinyin.isBlank()) return
        dbHelper.recordUserSelection(rawSimpWord, pinyin)
        decodeCache.evictAll()
    }

    fun decode(
        rawPinyin: String,
        isTraditional: Boolean,
        enableSelfLearning: Boolean = true
    ): DecodeResult {
        val normalized = DictSanitizer.normalizeRawPinyinInput(rawPinyin)
        if (normalized.isEmpty()) {
            return DecodeResult(displayPinyin = "", candidates = emptyList())
        }

        val cacheKey = "${if (isTraditional) '1' else '0'}:${if (enableSelfLearning) '1' else '0'}:$normalized"
        decodeCache.get(cacheKey)?.let { return it }

        val splits = PinyinSplitter.split(normalized)
        val primaryTokens = splits.firstOrNull().orEmpty()
        val displayPinyin = if (primaryTokens.isNotEmpty()) {
            primaryTokens.joinToString("'")
        } else {
            normalized
        }

        val nowMs = System.currentTimeMillis()
        val rankedMap = LinkedHashMap<String, Candidate>()

        // 0. Personal dictionary / custom shortcut phrases (e.g. "dz" -> address, "yx" -> email)
        val personalExact = dbHelper.queryPersonalShortcutsExact(normalized, limit = 8)
        for ((idx, entry) in personalExact.withIndex()) {
            addRawCandidate(
                rankedMap,
                displayWord = entry.phrase,
                rawSimpWord = entry.phrase,
                pinyin = entry.shortcut,
                matchedLen = normalized.length,
                sourceType = CandidateSourceType.PERSONAL_SHORTCUT,
                score = PERSONAL_BASE_SCORE + (100 - idx)
            )
        }
        if (normalized.length in 1..10) {
            val personalPrefix = dbHelper.queryPersonalShortcutsPrefix(normalized, limit = 4)
            for ((idx, entry) in personalPrefix.withIndex()) {
                addRawCandidate(
                    rankedMap,
                    displayWord = entry.phrase,
                    rawSimpWord = entry.phrase,
                    pinyin = entry.shortcut,
                    matchedLen = normalized.length,
                    sourceType = CandidateSourceType.PERSONAL_SHORTCUT,
                    score = PERSONAL_BASE_SCORE - 500 + (50 - idx)
                )
            }
        }

        // 1. User self-learning dictionary (weighted by freq * recency; skipped if privacy toggle OFF)
        if (enableSelfLearning) {
            val userExactEntries = dbHelper.queryUserDictByPinyinKey(normalized, limit = 10)
            val userAbbrEntries = if (normalized.length in 1..6) {
                dbHelper.queryUserDictByAbbr(normalized, limit = 6)
            } else {
                emptyList()
            }
            val userSorted = (userExactEntries + userAbbrEntries)
                .distinctBy { it.word to it.pinyin }
                .sortedByDescending { computeUserWeight(it.freq, it.lastUsed, nowMs) }

            for (entry in userSorted) {
                val weight = computeUserWeight(entry.freq, entry.lastUsed, nowMs)
                addCandidate(
                    rankedMap,
                    word = entry.word,
                    pinyin = entry.pinyin,
                    matchedLen = normalized.length,
                    sourceType = CandidateSourceType.USER_DICT,
                    score = USER_DICT_BASE_SCORE + weight,
                    isTraditional = isTraditional
                )
            }
        }

        // 2. Exact full-pinyin matches from lexicon (high-frequency real words come FIRST)
        val exactEntries = dbHelper.queryExactByPinyinKey(normalized, limit = 24)
        val topExactFreq = exactEntries.firstOrNull()?.freq ?: 0
        for (entry in exactEntries) {
            addCandidate(
                rankedMap,
                word = entry.word,
                pinyin = entry.pinyin,
                matchedLen = normalized.length,
                sourceType = CandidateSourceType.EXACT,
                score = EXACT_BASE_SCORE + entry.freq,
                isTraditional = isTraditional
            )
        }

        // 3. Only add Viterbi/DAG multi-word sentences when they are genuinely useful
        // (avoid noisy splits like "ni'ha'o" -> "尼毫呢" overriding real words like "你好吗").
        val shouldRunViterbi = primaryTokens.size >= 2 && (exactEntries.isEmpty() || primaryTokens.size >= 3 || topExactFreq < 2500)
        if (shouldRunViterbi) {
            val sentenceCandidates = decodeSentencesWithViterbi(splits, normalized.length)
            for ((idx, sentence) in sentenceCandidates.withIndex()) {
                addCandidate(
                    rankedMap,
                    word = sentence.word,
                    pinyin = sentence.pinyin,
                    matchedLen = sentence.matchedLen,
                    sourceType = CandidateSourceType.SENTENCE,
                    score = SENTENCE_BASE_SCORE - idx * 5.0 + sentence.score,
                    isTraditional = isTraditional
                )
            }
        }

        // 4. Longer phrases starting with the full typed pinyin (e.g. "nihao" -> "你好吗", "你好漂亮")
        val prefixEntries = dbHelper.queryPrefixByPinyinKey(normalized, limit = 20)
        for (entry in prefixEntries) {
            if (entry.pinyinKey == normalized) continue
            addCandidate(
                rankedMap,
                word = entry.word,
                pinyin = entry.pinyin,
                matchedLen = normalized.length,
                sourceType = CandidateSourceType.PREFIX,
                score = PREFIX_BASE_SCORE + entry.freq,
                isTraditional = isTraditional
            )
        }

        // 5. Prefix-syllable partial matches (single chars/short words, e.g. "ni" -> "你" / "尼")
        // Placed cleanly AFTER full-input words and phrases so they don't bury "你好吗".
        if (primaryTokens.size > 1) {
            val firstPrefix = StringBuilder()
            for (endIdx in (primaryTokens.size - 1) downTo 1) {
                firstPrefix.setLength(0)
                for (k in 0 until endIdx) {
                    firstPrefix.append(primaryTokens[k])
                }
                val prefixKey = firstPrefix.toString()
                if (enableSelfLearning) {
                    val partialUser = dbHelper.queryUserDictByPinyinKey(prefixKey, limit = 3)
                    for (entry in partialUser) {
                        addCandidate(
                            rankedMap,
                            word = entry.word,
                            pinyin = entry.pinyin,
                            matchedLen = prefixKey.length,
                            sourceType = CandidateSourceType.PARTIAL_EXACT,
                            score = PARTIAL_USER_BASE_SCORE + computeUserWeight(entry.freq, entry.lastUsed, nowMs),
                            isTraditional = isTraditional
                        )
                    }
                }
                val partialExact = dbHelper.queryExactByPinyinKey(prefixKey, limit = 6)
                for (entry in partialExact) {
                    addCandidate(
                        rankedMap,
                        word = entry.word,
                        pinyin = entry.pinyin,
                        matchedLen = prefixKey.length,
                        sourceType = CandidateSourceType.PARTIAL_EXACT,
                        score = PARTIAL_EXACT_BASE_SCORE + entry.freq * 0.5,
                        isTraditional = isTraditional
                    )
                }
            }
        }

        // 6. Initial abbreviation matches (e.g. "nh" -> "你好")
        val looksLikeAbbr = primaryTokens.all { it.length == 1 } || normalized.length in 2..6
        if (looksLikeAbbr && exactEntries.size < 10) {
            val abbrEntries = dbHelper.queryByAbbr(normalized, limit = 16)
            for (entry in abbrEntries) {
                addCandidate(
                    rankedMap,
                    word = entry.word,
                    pinyin = entry.pinyin,
                    matchedLen = normalized.length,
                    sourceType = CandidateSourceType.ABBR,
                    score = ABBR_BASE_SCORE + entry.freq * 0.6,
                    isTraditional = isTraditional
                )
            }
        }

        val sortedCandidates = rankedMap.values
            .sortedWith(
                compareByDescending<Candidate> { priorityRank(it.sourceType) }
                    .thenByDescending { it.score }
            )
            .take(MAX_CANDIDATES)

        val result = DecodeResult(
            displayPinyin = displayPinyin,
            candidates = sortedCandidates
        )
        decodeCache.put(cacheKey, result)
        return result
    }

    fun predictNextWords(committedWord: String, isTraditional: Boolean): List<Candidate> {
        val cleanPrev = committedWord.trim()
        if (cleanPrev.isEmpty()) return emptyList()

        val combined = ArrayList(dbHelper.queryBigrams(cleanPrev, limit = MAX_PREDICTIONS))
        if (combined.size < 10) {
            val continuations = dbHelper.queryPhraseContinuations(
                prevWord = cleanPrev,
                limit = MAX_PREDICTIONS - combined.size
            )
            combined.addAll(continuations)
        }
        if (combined.isEmpty()) return emptyList()

        val seen = HashSet<String>(combined.size)
        val out = ArrayList<Candidate>(combined.size)
        for (entry in combined) {
            if (!seen.add(entry.next)) continue
            val display = if (isTraditional) {
                openCcConverter.convertToTraditional(entry.next)
            } else {
                entry.next
            }
            out.add(
                Candidate(
                    displayWord = display,
                    rawSimpWord = entry.next,
                    matchedPinyinLength = 0,
                    sourceType = CandidateSourceType.BIGRAM_PREDICT,
                    pinyin = "",
                    score = entry.freq.toDouble()
                )
            )
            if (out.size >= MAX_PREDICTIONS) break
        }
        return out
    }

    private data class ViterbiState(
        val word: String,
        val pinyin: String,
        val lastWord: String,
        val score: Double,
        val segmentCount: Int,
        val matchedLen: Int
    )

    private fun decodeSentencesWithViterbi(
        splits: List<List<String>>,
        fullLength: Int
    ): List<ViterbiState> {
        val results = LinkedHashMap<String, ViterbiState>()

        for (tokens in splits.take(MAX_SPLITS_FOR_VITERBI)) {
            if (tokens.size < 2) continue
            // Skip noisy splits that introduce bare single-vowel "o"/"a"/"e" fragments inside short inputs
            if (tokens.size <= 3 && tokens.any { it.length == 1 }) continue

            val count = tokens.size
            val dp = Array<ArrayList<ViterbiState>>(count + 1) { ArrayList() }
            dp[0].add(ViterbiState(word = "", pinyin = "", lastWord = "", score = 0.0, segmentCount = 0, matchedLen = 0))

            for (i in 0 until count) {
                val prevStates = dp[i]
                if (prevStates.isEmpty()) continue

                val maxSpan = minOf(MAX_PHRASE_SPAN, count - i)
                for (span in maxSpan downTo 1) {
                    val end = i + span
                    val spanKey = buildString {
                        for (k in i until end) append(tokens[k])
                    }
                    val lexChoices = dbHelper.queryExactByPinyinKey(spanKey, limit = 3)
                    if (lexChoices.isEmpty()) continue

                    for (choice in lexChoices) {
                        val emission = ln(choice.freq.toDouble() + 1.0) + span * 1.15
                        for (prev in prevStates) {
                            val bigramFreq = if (prev.lastWord.isNotEmpty()) {
                                dbHelper.queryBigramScore(prev.lastWord, choice.word)
                            } else {
                                0
                            }
                            val transition = if (bigramFreq > 0) {
                                ln(bigramFreq.toDouble() + 1.0) * 1.35
                            } else {
                                -0.35
                            }
                            val combinedPinyin = if (prev.pinyin.isEmpty()) {
                                choice.pinyin
                            } else {
                                "${prev.pinyin} ${choice.pinyin}"
                            }
                            dp[end].add(
                                ViterbiState(
                                    word = prev.word + choice.word,
                                    pinyin = combinedPinyin,
                                    lastWord = choice.word,
                                    score = prev.score + emission + transition,
                                    segmentCount = prev.segmentCount + 1,
                                    matchedLen = prev.matchedLen + spanKey.length
                                )
                            )
                        }
                    }

                    if (dp[end].size > BEAM_WIDTH * 2) {
                        dp[end].sortByDescending { it.score }
                        while (dp[end].size > BEAM_WIDTH) {
                            dp[end].removeAt(dp[end].lastIndex)
                        }
                    }
                }
            }

            val finalStates = dp[count]
            finalStates.sortByDescending { it.score }
            for (state in finalStates.take(2)) {
                if (state.word.length >= 2 && state.matchedLen == fullLength) {
                    val existing = results[state.word]
                    if (existing == null || state.score > existing.score) {
                        results[state.word] = state
                    }
                }
            }
        }

        return results.values
            .sortedByDescending { it.score }
            .take(MAX_SENTENCES)
    }

    private fun computeUserWeight(freq: Int, lastUsedMs: Long, nowMs: Long): Double {
        val ageDays = ((nowMs - lastUsedMs).coerceAtLeast(0L)) / MILLIS_PER_DAY
        val recency = 0.25 + 0.75 * exp(-ageDays / 30.0)
        val boundedFreq = freq.coerceIn(1, DictSanitizer.MAX_USER_FREQ)
        return boundedFreq * recency * 100.0
    }

    private fun addCandidate(
        map: LinkedHashMap<String, Candidate>,
        word: String,
        pinyin: String,
        matchedLen: Int,
        sourceType: CandidateSourceType,
        score: Double,
        isTraditional: Boolean
    ) {
        val existing = map[word]
        if (existing != null) {
            val newRank = priorityRank(sourceType)
            val oldRank = priorityRank(existing.sourceType)
            if (newRank < oldRank || (newRank == oldRank && score <= existing.score)) {
                return
            }
        }
        val display = if (isTraditional) {
            openCcConverter.convertToTraditional(word)
        } else {
            word
        }
        map[word] = Candidate(
            displayWord = display,
            rawSimpWord = word,
            matchedPinyinLength = matchedLen,
            sourceType = sourceType,
            pinyin = pinyin,
            score = score
        )
    }

    private fun addRawCandidate(
        map: LinkedHashMap<String, Candidate>,
        displayWord: String,
        rawSimpWord: String,
        pinyin: String,
        matchedLen: Int,
        sourceType: CandidateSourceType,
        score: Double
    ) {
        val existing = map[displayWord]
        if (existing != null) {
            val newRank = priorityRank(sourceType)
            val oldRank = priorityRank(existing.sourceType)
            if (newRank < oldRank || (newRank == oldRank && score <= existing.score)) {
                return
            }
        }
        map[displayWord] = Candidate(
            displayWord = displayWord,
            rawSimpWord = rawSimpWord,
            matchedPinyinLength = matchedLen,
            sourceType = sourceType,
            pinyin = pinyin,
            score = score
        )
    }

    private fun priorityRank(type: CandidateSourceType): Int = when (type) {
        CandidateSourceType.PERSONAL_SHORTCUT -> 7
        CandidateSourceType.USER_DICT -> 6
        CandidateSourceType.EXACT -> 5
        CandidateSourceType.SENTENCE -> 4
        CandidateSourceType.PREFIX -> 3
        CandidateSourceType.PARTIAL_EXACT -> 2
        CandidateSourceType.ABBR -> 1
        CandidateSourceType.BIGRAM_PREDICT -> 0
    }

    companion object {
        private const val CACHE_CAPACITY = 500
        private const val MAX_CANDIDATES = 40
        private const val MAX_PREDICTIONS = 15
        private const val MAX_SENTENCES = 2
        private const val MAX_SPLITS_FOR_VITERBI = 2
        private const val MAX_PHRASE_SPAN = 4
        private const val BEAM_WIDTH = 4
        private const val MILLIS_PER_DAY = 86_400_000.0

        private const val PERSONAL_BASE_SCORE = 9_000_000.0
        private const val USER_DICT_BASE_SCORE = 6_000_000.0
        private const val EXACT_BASE_SCORE = 4_000_000.0
        private const val SENTENCE_BASE_SCORE = 3_000_000.0
        private const val PREFIX_BASE_SCORE = 2_000_000.0
        private const val PARTIAL_USER_BASE_SCORE = 1_500_000.0
        private const val PARTIAL_EXACT_BASE_SCORE = 1_000_000.0
        private const val ABBR_BASE_SCORE = 500_000.0
    }
}
