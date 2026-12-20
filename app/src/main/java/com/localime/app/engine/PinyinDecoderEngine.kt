// File: app/src/main/java/com/localime/app/engine/PinyinDecoderEngine.kt
package com.localime.app.engine

import android.util.LruCache
import com.localime.app.data.DictSanitizer
import com.localime.app.data.ImeDatabaseHelper
import kotlin.math.exp
import kotlin.math.ln

enum class CandidateSourceType {
    USER_DICT,
    SENTENCE,
    EXACT,
    ABBR,
    PREFIX,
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

    fun decode(rawPinyin: String, isTraditional: Boolean): DecodeResult {
        val normalized = DictSanitizer.normalizeRawPinyinInput(rawPinyin)
        if (normalized.isEmpty()) {
            return DecodeResult(displayPinyin = "", candidates = emptyList())
        }

        val cacheKey = "${if (isTraditional) '1' else '0'}:$normalized"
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

        // 1. User self-learning dictionary (weighted by freq * recency)
        val userExactEntries = dbHelper.queryUserDictByPinyinKey(normalized, limit = 12)
        val userAbbrEntries = if (normalized.length in 1..6) {
            dbHelper.queryUserDictByAbbr(normalized, limit = 8)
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

        // 2. Viterbi / DAG full-sentence decoding (top 1-2 multi-word sentences)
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

        // 3. Exact full-pinyin matches (lexicon)
        val exactEntries = dbHelper.queryExactByPinyinKey(normalized, limit = 30)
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

        // Also check prefix syllables from the primary DP split so partial selection works smoothly
        if (primaryTokens.size > 1) {
            val firstPrefix = StringBuilder()
            for (endIdx in (primaryTokens.size - 1) downTo 1) {
                firstPrefix.setLength(0)
                for (k in 0 until endIdx) {
                    firstPrefix.append(primaryTokens[k])
                }
                val prefixKey = firstPrefix.toString()
                val partialUser = dbHelper.queryUserDictByPinyinKey(prefixKey, limit = 4)
                for (entry in partialUser) {
                    addCandidate(
                        rankedMap,
                        word = entry.word,
                        pinyin = entry.pinyin,
                        matchedLen = prefixKey.length,
                        sourceType = CandidateSourceType.USER_DICT,
                        score = PARTIAL_USER_BASE_SCORE + computeUserWeight(entry.freq, entry.lastUsed, nowMs),
                        isTraditional = isTraditional
                    )
                }
                val partialExact = dbHelper.queryExactByPinyinKey(prefixKey, limit = 6)
                for (entry in partialExact) {
                    addCandidate(
                        rankedMap,
                        word = entry.word,
                        pinyin = entry.pinyin,
                        matchedLen = prefixKey.length,
                        sourceType = CandidateSourceType.EXACT,
                        score = PARTIAL_EXACT_BASE_SCORE + entry.freq * 0.5,
                        isTraditional = isTraditional
                    )
                }
            }
        }

        // 4. Initial abbreviation matches (e.g. "nh" -> "你好")
        val looksLikeAbbr = primaryTokens.all { it.length == 1 } || normalized.length in 2..6
        if (looksLikeAbbr) {
            val abbrEntries = dbHelper.queryByAbbr(normalized, limit = 20)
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

        // 5. Prefix-matched characters / phrases (helpful for incomplete trailing syllables)
        if (exactEntries.size < 12) {
            val prefixEntries = dbHelper.queryPrefixByPinyinKey(normalized, limit = 20)
            for (entry in prefixEntries) {
                addCandidate(
                    rankedMap,
                    word = entry.word,
                    pinyin = entry.pinyin,
                    matchedLen = normalized.length,
                    sourceType = CandidateSourceType.PREFIX,
                    score = PREFIX_BASE_SCORE + entry.freq * 0.4,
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

        val bigrams = dbHelper.queryBigrams(cleanPrev, limit = MAX_PREDICTIONS)
        if (bigrams.isEmpty()) return emptyList()

        val seen = HashSet<String>(bigrams.size)
        val out = ArrayList<Candidate>(bigrams.size)
        for (entry in bigrams) {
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
        // Smooth recency factor in [0.25, 1.0] decaying slowly over ~30 days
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

    private fun priorityRank(type: CandidateSourceType): Int = when (type) {
        CandidateSourceType.USER_DICT -> 5
        CandidateSourceType.SENTENCE -> 4
        CandidateSourceType.EXACT -> 3
        CandidateSourceType.ABBR -> 2
        CandidateSourceType.PREFIX -> 1
        CandidateSourceType.BIGRAM_PREDICT -> 0
    }

    companion object {
        private const val CACHE_CAPACITY = 500
        private const val MAX_CANDIDATES = 40
        private const val MAX_PREDICTIONS = 15
        private const val MAX_SENTENCES = 2
        private const val MAX_SPLITS_FOR_VITERBI = 3
        private const val MAX_PHRASE_SPAN = 4
        private const val BEAM_WIDTH = 4
        private const val MILLIS_PER_DAY = 86_400_000.0

        private const val USER_DICT_BASE_SCORE = 5_000_000.0
        private const val SENTENCE_BASE_SCORE = 3_000_000.0
        private const val EXACT_BASE_SCORE = 1_000_000.0
        private const val PARTIAL_USER_BASE_SCORE = 4_000_000.0
        private const val PARTIAL_EXACT_BASE_SCORE = 800_000.0
        private const val ABBR_BASE_SCORE = 500_000.0
        private const val PREFIX_BASE_SCORE = 100_000.0
    }
}
