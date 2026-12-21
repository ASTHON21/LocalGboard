// File: app/src/main/java/com/localime/app/engine/InputStateController.kt
package com.localime.app.engine

import com.localime.app.data.DictSanitizer

enum class InputMode {
    ZH,
    EN
}

data class PendingSelectionCommit(
    val committedText: String,
    val remainingPinyin: String,
    val learnWord: String?,
    val learnPinyin: String?,
    val predictSeedWord: String?,
    val isTraditional: Boolean,
    val wasPredictionItem: Boolean
)

/**
 * Main-thread stateful controller for a single IME typing session.
 *
 * All mutable fields ([composingPinyin], [displayPinyin], [currentCandidates], etc.)
 * are mutated exclusively on the main thread, while heavy SQLite/DP operations run via
 * pure snapshot methods ([decodeSnapshot], [persistAndPredict]) on background dispatchers.
 */
class InputStateController(
    private val decoderEngine: PinyinDecoderEngine
) {
    var currentMode: InputMode = InputMode.ZH
        private set

    var isTraditional: Boolean = false
        private set

    val composingPinyin: StringBuilder = StringBuilder()

    var displayPinyin: String = ""
        private set

    var currentCandidates: List<Candidate> = emptyList()
        private set

    var isShowingPredictions: Boolean = false
        private set

    private val partialCommitWord = StringBuilder()
    private val partialCommitPinyin = StringBuilder()

    fun isComposing(): Boolean = composingPinyin.isNotEmpty()

    fun appendChar(ch: Char): Boolean {
        if (currentMode != InputMode.ZH) return false
        val normalized = when (val lower = ch.lowercaseChar()) {
            in 'a'..'z' -> lower
            'ü' -> 'v'
            else -> return false
        }
        if (composingPinyin.length >= DictSanitizer.MAX_COMPOSING_PINYIN_LEN) {
            return true
        }
        composingPinyin.append(normalized)
        isShowingPredictions = false
        return true
    }

    fun backspace(): Boolean {
        if (composingPinyin.isEmpty()) return false
        composingPinyin.deleteCharAt(composingPinyin.lastIndex)
        if (composingPinyin.isEmpty()) {
            displayPinyin = ""
            currentCandidates = emptyList()
            isShowingPredictions = false
            resetPartialLearningBuffer()
        }
        return true
    }

    /** Pure background-safe decode operating only on an immutable snapshot. */
    fun decodeSnapshot(
        rawSnapshot: String,
        traditionalSnapshot: Boolean,
        enableSelfLearning: Boolean = true
    ): DecodeResult {
        if (rawSnapshot.isEmpty()) {
            return DecodeResult("", emptyList())
        }
        return decoderEngine.decode(rawSnapshot, traditionalSnapshot, enableSelfLearning)
    }

    /** Applies a background decode result on the main thread if the snapshot is still fresh. */
    fun applyDecodeResult(
        rawSnapshot: String,
        traditionalSnapshot: Boolean,
        result: DecodeResult
    ): Boolean {
        if (composingPinyin.toString() != rawSnapshot || isTraditional != traditionalSnapshot) {
            return false
        }
        displayPinyin = result.displayPinyin
        currentCandidates = result.candidates
        isShowingPredictions = false
        return true
    }

    /**
     * Mutates composing state immediately on the main thread and returns a pure work item
     * describing any background persistence, partial re-decode, or next-word prediction.
     */
    fun beginSelectCandidate(candidate: Candidate): PendingSelectionCommit {
        val committedText = candidate.displayWord
        val tradSnapshot = isTraditional

        if (candidate.sourceType == CandidateSourceType.BIGRAM_PREDICT) {
            clear()
            return PendingSelectionCommit(
                committedText = committedText,
                remainingPinyin = "",
                learnWord = null,
                learnPinyin = null,
                predictSeedWord = candidate.rawSimpWord,
                isTraditional = tradSnapshot,
                wasPredictionItem = true
            )
        }

        if (candidate.sourceType == CandidateSourceType.PERSONAL_SHORTCUT) {
            clear()
            return PendingSelectionCommit(
                committedText = committedText,
                remainingPinyin = "",
                learnWord = null,
                learnPinyin = null,
                predictSeedWord = null,
                isTraditional = tradSnapshot,
                wasPredictionItem = false
            )
        }

        val consumeLen = candidate.matchedPinyinLength.coerceIn(0, composingPinyin.length)
        if (consumeLen > 0) {
            composingPinyin.delete(0, consumeLen)
        } else {
            composingPinyin.setLength(0)
        }

        if (candidate.pinyin.isNotBlank()) {
            partialCommitWord.append(candidate.rawSimpWord)
            if (partialCommitPinyin.isNotEmpty()) {
                partialCommitPinyin.append(' ')
            }
            partialCommitPinyin.append(candidate.pinyin)
        }

        return if (composingPinyin.isNotEmpty()) {
            isShowingPredictions = false
            PendingSelectionCommit(
                committedText = committedText,
                remainingPinyin = composingPinyin.toString(),
                learnWord = null,
                learnPinyin = null,
                predictSeedWord = null,
                isTraditional = tradSnapshot,
                wasPredictionItem = false
            )
        } else {
            val learnWord = partialCommitWord.toString().takeIf { it.isNotEmpty() }
            val learnPinyin = partialCommitPinyin.toString().takeIf { it.isNotEmpty() }
            resetPartialLearningBuffer()
            displayPinyin = ""
            currentCandidates = emptyList()
            isShowingPredictions = false
            PendingSelectionCommit(
                committedText = committedText,
                remainingPinyin = "",
                learnWord = learnWord,
                learnPinyin = learnPinyin,
                predictSeedWord = candidate.rawSimpWord,
                isTraditional = tradSnapshot,
                wasPredictionItem = false
            )
        }
    }

    /** Background-safe persistence & bigram next-word lookup. */
    fun persistAndPredict(
        pending: PendingSelectionCommit,
        allowSelfLearning: Boolean = true
    ): List<Candidate> {
        if (allowSelfLearning &&
            !pending.learnWord.isNullOrEmpty() &&
            !pending.learnPinyin.isNullOrEmpty()
        ) {
            decoderEngine.recordSelection(pending.learnWord, pending.learnPinyin)
        }
        val seed = pending.predictSeedWord ?: return emptyList()
        return decoderEngine.predictNextWords(seed, pending.isTraditional)
    }

    /** Applies background next-word predictions on the main thread if user hasn't started typing again. */
    fun applyPredictions(predictions: List<Candidate>): Boolean {
        if (isComposing()) return false
        displayPinyin = ""
        currentCandidates = predictions
        isShowingPredictions = predictions.isNotEmpty()
        return true
    }

    fun commitRawPinyin(): String {
        val raw = composingPinyin.toString()
        clear()
        return raw
    }

    fun setMode(mode: InputMode) {
        if (currentMode != mode) {
            currentMode = mode
            clear()
        }
    }

    fun toggleMode(): InputMode {
        currentMode = if (currentMode == InputMode.ZH) InputMode.EN else InputMode.ZH
        clear()
        return currentMode
    }

    fun toggleTraditional(): Boolean {
        isTraditional = !isTraditional
        return isTraditional
    }

    fun clear() {
        composingPinyin.setLength(0)
        displayPinyin = ""
        currentCandidates = emptyList()
        isShowingPredictions = false
        resetPartialLearningBuffer()
    }

    private fun resetPartialLearningBuffer() {
        partialCommitWord.setLength(0)
        partialCommitPinyin.setLength(0)
    }
}
