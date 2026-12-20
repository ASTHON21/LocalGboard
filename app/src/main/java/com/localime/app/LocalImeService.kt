// File: app/src/main/java/com/localime/app/LocalImeService.kt
package com.localime.app

import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.RippleDrawable
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.localime.app.data.ImeDatabaseHelper
import com.localime.app.databinding.ImeRootViewBinding
import com.localime.app.engine.Candidate
import com.localime.app.engine.InputMode
import com.localime.app.engine.InputStateController
import com.localime.app.engine.PinyinDecoderEngine
import com.localime.app.ui.CandidateAdapter
import com.localime.app.ui.CustomKeyboardView
import com.localime.app.ui.KeySpec
import com.localime.app.ui.KeyType
import com.localime.app.ui.KeyboardLayoutType
import com.localime.app.ui.KeyboardTheme
import com.localime.app.ui.ShiftState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

class LocalImeService : InputMethodService(), CustomKeyboardView.KeyboardActionListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var decodeJob: Job? = null

    private lateinit var dbHelper: ImeDatabaseHelper
    private lateinit var decoderEngine: PinyinDecoderEngine
    private lateinit var inputController: InputStateController

    private var binding: ImeRootViewBinding? = null
    private lateinit var horizontalCandidateAdapter: CandidateAdapter
    private lateinit var gridCandidateAdapter: CandidateAdapter

    private var currentAlphaLayout: KeyboardLayoutType = KeyboardLayoutType.ZH_PINYIN
    private var currentLayout: KeyboardLayoutType = KeyboardLayoutType.ZH_PINYIN
    private var currentTheme: KeyboardTheme = KeyboardTheme.light(glassBlurActive = false)

    private var isGridExpanded: Boolean = false
    private var isHardwareKeyboardConnected: Boolean = false
    private var forceShowSoftKeyboardWithHw: Boolean = false
    private var lastObservedDbRevision: Long = -1L
    private var lastDisplayPinyin: String = ""

    private var langPillBg: GradientDrawable? = null
    private var scriptPillBg: GradientDrawable? = null
    private var langPillRipple: RippleDrawable? = null
    private var scriptPillRipple: RippleDrawable? = null

    override fun onCreate() {
        super.onCreate()
        dbHelper = ImeDatabaseHelper.getInstance(this)
        decoderEngine = PinyinDecoderEngine(dbHelper)
        inputController = InputStateController(decoderEngine)

        horizontalCandidateAdapter = CandidateAdapter(
            style = CandidateAdapter.DisplayStyle.HORIZONTAL_STRIP,
            onCandidateClick = ::handleCandidateClicked
        )
        gridCandidateAdapter = CandidateAdapter(
            style = CandidateAdapter.DisplayStyle.GRID_EXPANDED,
            onCandidateClick = ::handleCandidateClicked
        )

        isHardwareKeyboardConnected = detectHardwareKeyboard(resources.configuration)

        serviceScope.launch(Dispatchers.IO) {
            dbHelper.ensureReady()
            decoderEngine.invalidateCache(reloadOpenCc = true)
            lastObservedDbRevision = dbHelper.dataRevision
        }
    }

    override fun onCreateInputView(): View {
        val inflated = ImeRootViewBinding.inflate(LayoutInflater.from(this))
        binding = inflated

        inflated.customKeyboardView.setKeyboardActionListener(this)
        inflated.customKeyboardView.setLayout(currentLayout)

        inflated.rvCandidatesHorizontal.layoutManager =
            LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        inflated.rvCandidatesHorizontal.adapter = horizontalCandidateAdapter
        inflated.rvCandidatesHorizontal.itemAnimator = null

        inflated.rvCandidatesGrid.layoutManager = GridLayoutManager(this, 4)
        inflated.rvCandidatesGrid.adapter = gridCandidateAdapter
        inflated.rvCandidatesGrid.itemAnimator = null

        initToolbarPillDrawables(inflated)

        inflated.btnToolbarLang.setOnClickListener {
            onSwitchLanguage()
        }

        inflated.btnToolbarScript.setOnClickListener {
            handleToggleTraditional()
        }

        inflated.btnExpandCandidates.setOnClickListener {
            toggleCandidateGrid()
        }

        inflated.btnToggleSoftKeyboard.setOnClickListener {
            if (isHardwareKeyboardConnected) {
                forceShowSoftKeyboardWithHw = !forceShowSoftKeyboardWithHw
                if (!forceShowSoftKeyboardWithHw && isGridExpanded) {
                    isGridExpanded = false
                }
                updateKeyboardAreaVisibility()
            }
        }

        inflated.btnHideKeyboard.setOnClickListener {
            resetSessionState(finishComposing = true)
            requestHideSelf(0)
        }

        ViewCompat.setOnApplyWindowInsetsListener(inflated.imeRootContainer) { view, insets ->
            val navInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(navInsets.left, 0, navInsets.right, navInsets.bottom)
            insets
        }

        applyThemeAndGlass()
        updateToolbarState()
        updateTopBarMode()
        updateKeyboardAreaVisibility()
        return inflated.root
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onEvaluateFullscreenMode(): Boolean {
        return false
    }

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        isHardwareKeyboardConnected = detectHardwareKeyboard(resources.configuration)
        if (!isHardwareKeyboardConnected) {
            forceShowSoftKeyboardWithHw = false
        }

        // Only reload OpenCC / evict LRU cache if the database was actually modified (import/cleanup)
        val latestRev = dbHelper.dataRevision
        if (latestRev != lastObservedDbRevision) {
            lastObservedDbRevision = latestRev
            serviceScope.launch(Dispatchers.IO) {
                decoderEngine.invalidateCache(reloadOpenCc = true)
            }
        }

        resetSessionState(finishComposing = false)
        applyGlassBlurToWindow()
        applyThemeAndGlass()
        updateEnterActionLabel(editorInfo)
        updateToolbarState()
        updateKeyboardAreaVisibility()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        resetSessionState(finishComposing = true)
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowShown() {
        super.onWindowShown()
        applyGlassBlurToWindow()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val hwConnected = detectHardwareKeyboard(newConfig)
        if (hwConnected != isHardwareKeyboardConnected) {
            isHardwareKeyboardConnected = hwConnected
            if (!hwConnected) {
                forceShowSoftKeyboardWithHw = false
            }
        }
        applyThemeAndGlass(newConfig)
        updateKeyboardAreaVisibility()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (inputController.currentMode == InputMode.ZH &&
            isHardwareKeyboardConnected &&
            !event.isCtrlPressed && !event.isAltPressed && !event.isMetaPressed
        ) {
            val unicode = event.unicodeChar
            if (unicode in 'a'.code..'z'.code || unicode in 'A'.code..'Z'.code) {
                if (handleChineseLetter(unicode.toChar().lowercaseChar())) {
                    return true
                }
            }

            if (unicode > 0) {
                val ch = unicode.toChar()
                val mapped = CHINESE_PUNCTUATION_MAP[ch]
                if (mapped != null) {
                    if (inputController.isComposing()) {
                        val first = inputController.currentCandidates.firstOrNull()
                        if (first != null && !inputController.isShowingPredictions) {
                            commitCandidateThenAppend(first, mapped)
                        } else {
                            commitRawComposing()
                            currentInputConnection?.commitText(mapped, 1)
                        }
                    } else {
                        currentInputConnection?.commitText(mapped, 1)
                        if (inputController.isShowingPredictions) {
                            clearCandidatesOnly()
                        }
                    }
                    return true
                }
            }

            if (inputController.isComposing()) {
                when (keyCode) {
                    KeyEvent.KEYCODE_DEL -> {
                        onBackspace()
                        return true
                    }
                    KeyEvent.KEYCODE_SPACE -> {
                        commitFirstCandidateOrRaw()
                        return true
                    }
                    KeyEvent.KEYCODE_ENTER -> {
                        commitRawComposing()
                        return true
                    }
                    KeyEvent.KEYCODE_ESCAPE -> {
                        resetSessionState(finishComposing = true)
                        return true
                    }
                    in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 -> {
                        val pickIndex = keyCode - KeyEvent.KEYCODE_1
                        val picked = inputController.currentCandidates.getOrNull(pickIndex)
                        if (picked != null) {
                            handleCandidateClicked(picked)
                            return true
                        }
                    }
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        decodeJob?.cancel()
        langPillBg = null
        scriptPillBg = null
        langPillRipple = null
        scriptPillRipple = null
        binding = null
        serviceScope.cancel()
        super.onDestroy()
    }

    // ---- CustomKeyboardView.KeyboardActionListener ----

    override fun onKey(key: KeySpec, committedText: String) {
        if (committedText.isEmpty()) return

        if (key.type == KeyType.SPACE &&
            inputController.currentMode == InputMode.ZH &&
            inputController.isComposing()
        ) {
            commitFirstCandidateOrRaw()
            return
        }

        if (currentLayout == KeyboardLayoutType.ZH_PINYIN &&
            inputController.currentMode == InputMode.ZH &&
            committedText.length == 1 &&
            committedText[0].lowercaseChar() in 'a'..'z' &&
            key.type == KeyType.CHAR
        ) {
            handleChineseLetter(committedText[0])
            return
        }

        val finalText = if (inputController.currentMode == InputMode.ZH &&
            currentLayout == KeyboardLayoutType.ZH_PINYIN
        ) {
            mapToChinesePunctuation(committedText)
        } else {
            committedText
        }

        if (inputController.isComposing()) {
            val first = inputController.currentCandidates.firstOrNull()
            if (first != null && !inputController.isShowingPredictions) {
                commitCandidateThenAppend(first, finalText)
                return
            } else {
                commitRawComposing()
            }
        }

        val ic = currentInputConnection ?: return
        ic.commitText(finalText, 1)
        if (inputController.isShowingPredictions) {
            clearCandidatesOnly()
        }
    }

    override fun onBackspace() {
        if (inputController.isComposing()) {
            decodeJob?.cancel()
            inputController.backspace()
            val ic = currentInputConnection
            if (!inputController.isComposing()) {
                lastDisplayPinyin = ""
                ic?.setComposingText("", 1)
                ic?.finishComposingText()
                isGridExpanded = false
                submitCandidates(emptyList(), predictionMode = false)
                updateKeyboardAreaVisibility()
            } else {
                val raw = inputController.composingPinyin.toString()
                lastDisplayPinyin = raw
                ic?.setComposingText(raw, 1)
                updateComposingPinyinBar(raw)
                triggerAsyncDecode()
            }
            return
        }

        if (inputController.isShowingPredictions) {
            clearCandidatesOnly()
        }

        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val deleted = ic.deleteSurroundingText(1, 0)
        if (!deleted) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
    }

    override fun onDeleteWord() {
        if (inputController.isComposing()) {
            resetSessionState(finishComposing = true)
            return
        }

        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            return
        }
        val beforeCursor = ic.getTextBeforeCursor(64, 0)
        if (beforeCursor.isNullOrEmpty()) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
            return
        }
        val deleteCount = calculatePreviousWordLength(beforeCursor)
        if (deleteCount > 0) {
            ic.deleteSurroundingText(deleteCount, 0)
        }
    }

    override fun onCursorMove(offset: Int) {
        if (offset == 0) return
        if (inputController.isComposing()) {
            commitRawComposing()
        }
        val keyCode = if (offset < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        sendDownUpKeyEvents(keyCode)
    }

    override fun onEnter() {
        if (inputController.isComposing()) {
            commitRawComposing()
            return
        }

        val ic = currentInputConnection ?: return
        val editorInfo = currentInputEditorInfo
        if (editorInfo != null) {
            val action = editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
            val noEnterAction = (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
            if (!noEnterAction && action in HANDLED_EDITOR_ACTIONS) {
                if (ic.performEditorAction(action)) {
                    clearCandidatesOnly()
                    return
                }
            }
            val isSingleLine = (editorInfo.inputType and EditorInfo.TYPE_TEXT_FLAG_MULTI_LINE) == 0
            if (isSingleLine && action == EditorInfo.IME_ACTION_UNSPECIFIED) {
                sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
                clearCandidatesOnly()
                return
            }
        }
        ic.commitText("\n", 1)
        clearCandidatesOnly()
    }

    override fun onSwitchLanguage() {
        if (inputController.isComposing()) {
            commitRawComposing()
        }
        val nextMode = inputController.toggleMode()
        currentAlphaLayout = if (nextMode == InputMode.ZH) {
            KeyboardLayoutType.ZH_PINYIN
        } else {
            KeyboardLayoutType.EN_QWERTY
        }
        currentLayout = currentAlphaLayout
        isGridExpanded = false
        binding?.customKeyboardView?.setLayout(currentLayout)
        submitCandidates(emptyList(), predictionMode = false)
        updateToolbarState()
        updateKeyboardAreaVisibility()
    }

    override fun onSwitchSymbolMode(target: KeyboardLayoutType) {
        if (inputController.isComposing()) {
            commitRawComposing()
        }
        currentLayout = target
        if (target == KeyboardLayoutType.EN_QWERTY) {
            currentAlphaLayout = KeyboardLayoutType.EN_QWERTY
            inputController.setMode(InputMode.EN)
        } else if (target == KeyboardLayoutType.ZH_PINYIN) {
            currentAlphaLayout = KeyboardLayoutType.ZH_PINYIN
            inputController.setMode(InputMode.ZH)
        }
        isGridExpanded = false
        binding?.customKeyboardView?.setLayout(currentLayout)
        updateToolbarState()
        updateKeyboardAreaVisibility()
    }

    override fun onShiftStateChanged(state: ShiftState) {
        // Shift visuals are rendered directly inside CustomKeyboardView.
    }

    // ---- Race-free async decoding & candidate selection ----

    private fun handleChineseLetter(ch: Char): Boolean {
        val appended = inputController.appendChar(ch)
        if (!appended) return false
        val raw = inputController.composingPinyin.toString()
        lastDisplayPinyin = raw
        currentInputConnection?.setComposingText(raw, 1)
        updateComposingPinyinBar(raw)
        updateTopBarMode()
        triggerAsyncDecode()
        return true
    }

    private fun triggerAsyncDecode() {
        decodeJob?.cancel()
        val rawSnapshot = inputController.composingPinyin.toString()
        val traditionalSnapshot = inputController.isTraditional

        if (rawSnapshot.isEmpty()) {
            submitCandidates(emptyList(), predictionMode = false)
            return
        }

        decodeJob = serviceScope.launch {
            val result = withContext(Dispatchers.Default) {
                inputController.decodeSnapshot(rawSnapshot, traditionalSnapshot)
            }
            if (!isActive) return@launch
            if (!inputController.applyDecodeResult(rawSnapshot, traditionalSnapshot, result)) {
                return@launch
            }
            val displayText = if (result.displayPinyin.isNotEmpty()) {
                result.displayPinyin
            } else {
                rawSnapshot
            }
            lastDisplayPinyin = displayText
            currentInputConnection?.setComposingText(displayText, 1)
            updateComposingPinyinBar(displayText)
            submitCandidates(result.candidates, predictionMode = false)
        }
    }

    private fun handleCandidateClicked(candidate: Candidate) {
        decodeJob?.cancel()
        val pending = inputController.beginSelectCandidate(candidate)
        val ic = currentInputConnection ?: return

        ic.commitText(pending.committedText, 1)

        if (pending.remainingPinyin.isNotEmpty()) {
            lastDisplayPinyin = pending.remainingPinyin
            ic.setComposingText(pending.remainingPinyin, 1)
            updateComposingPinyinBar(pending.remainingPinyin)
            triggerAsyncDecode()
            updateKeyboardAreaVisibility()
            return
        }

        ic.finishComposingText()
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
        updateKeyboardAreaVisibility()

        decodeJob = serviceScope.launch {
            val predictions = withContext(Dispatchers.IO) {
                val out = inputController.persistAndPredict(pending)
                lastObservedDbRevision = dbHelper.dataRevision
                out
            }
            if (!isActive) return@launch
            if (inputController.applyPredictions(predictions) && predictions.isNotEmpty()) {
                submitCandidates(predictions, predictionMode = true)
            }
        }
    }

    private fun commitCandidateThenAppend(candidate: Candidate, trailingText: String) {
        decodeJob?.cancel()
        val pending = inputController.beginSelectCandidate(candidate)
        // Ensure any unconsumed trailing pinyin letters are never silently dropped on punctuation
        val textToCommit = pending.committedText + pending.remainingPinyin + trailingText
        inputController.clear()

        val ic = currentInputConnection ?: return
        ic.commitText(textToCommit, 1)
        ic.finishComposingText()
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
        updateKeyboardAreaVisibility()

        if (!pending.learnWord.isNullOrEmpty() && !pending.learnPinyin.isNullOrEmpty()) {
            serviceScope.launch(Dispatchers.IO) {
                decoderEngine.recordSelection(pending.learnWord, pending.learnPinyin)
                lastObservedDbRevision = dbHelper.dataRevision
            }
        }
    }

    private fun commitFirstCandidateOrRaw() {
        val first = inputController.currentCandidates.firstOrNull()
        if (first != null && !inputController.isShowingPredictions) {
            handleCandidateClicked(first)
        } else {
            commitRawComposing()
        }
    }

    private fun commitRawComposing() {
        decodeJob?.cancel()
        val raw = inputController.commitRawPinyin()
        val ic = currentInputConnection
        if (raw.isNotEmpty()) {
            ic?.commitText(raw, 1)
        }
        ic?.finishComposingText()
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
        updateKeyboardAreaVisibility()
    }

    private fun handleToggleTraditional() {
        if (inputController.currentMode != InputMode.ZH) return
        inputController.toggleTraditional()
        updateToolbarState()
        if (inputController.isComposing()) {
            triggerAsyncDecode()
        }
    }

    private fun toggleCandidateGrid() {
        if (inputController.currentCandidates.isEmpty()) return
        isGridExpanded = !isGridExpanded
        updateKeyboardAreaVisibility()
        updateExpandArrowVisual()
    }

    private fun submitCandidates(list: List<Candidate>, predictionMode: Boolean) {
        horizontalCandidateAdapter.submitList(list, predictionMode)
        gridCandidateAdapter.submitList(list, predictionMode)
        if (list.isNotEmpty()) {
            binding?.rvCandidatesHorizontal?.scrollToPosition(0)
        } else {
            isGridExpanded = false
        }
        updateTopBarMode()
        updateExpandArrowVisual()
    }

    private fun clearCandidatesOnly() {
        decodeJob?.cancel()
        inputController.clear()
        lastDisplayPinyin = ""
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
        updateKeyboardAreaVisibility()
    }

    private fun resetSessionState(finishComposing: Boolean) {
        decodeJob?.cancel()
        if (finishComposing && inputController.isComposing()) {
            currentInputConnection?.finishComposingText()
        }
        inputController.clear()
        lastDisplayPinyin = ""
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
    }

    // ---- UI, Hardware Keyboard & Frosted Glass ----

    private fun updateComposingPinyinBar(displayPinyin: String) {
        val ui = binding ?: return
        val visible = inputController.isComposing() && displayPinyin.isNotEmpty()
        ui.tvComposingPinyin.visibility = if (visible) View.VISIBLE else View.GONE
        ui.composingDivider.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            ui.tvComposingPinyin.text = displayPinyin
        }
    }

    private fun updateTopBarMode() {
        val ui = binding ?: return
        val composing = inputController.isComposing()
        val hasCandidates = composing || inputController.currentCandidates.isNotEmpty()
        ui.toolbarRow.visibility = if (hasCandidates) View.GONE else View.VISIBLE
        ui.candidateBarRow.visibility = if (hasCandidates) View.VISIBLE else View.GONE
        if (composing) {
            val text = lastDisplayPinyin.ifEmpty { inputController.composingPinyin.toString() }
            updateComposingPinyinBar(text)
        } else {
            lastDisplayPinyin = ""
            ui.tvComposingPinyin.visibility = View.GONE
            ui.composingDivider.visibility = View.GONE
        }
    }

    private fun updateExpandArrowVisual() {
        val ui = binding ?: return
        val hasCandidates = inputController.currentCandidates.isNotEmpty()
        ui.btnExpandCandidates.isEnabled = hasCandidates
        ui.btnExpandCandidates.alpha = if (hasCandidates) 1f else 0.35f
        ui.btnExpandCandidates.text = if (isGridExpanded) "▴" else "▾"
    }

    private fun updateToolbarState() {
        val ui = binding ?: return
        val isZh = inputController.currentMode == InputMode.ZH
        val isTrad = inputController.isTraditional

        ui.btnToolbarLang.setText(
            if (isZh) R.string.ime_strip_mode_zh else R.string.ime_strip_mode_en
        )
        ui.btnToolbarScript.setText(
            if (isTrad) R.string.ime_strip_trad else R.string.ime_strip_simp
        )
        ui.btnToolbarScript.isEnabled = isZh
        ui.btnToolbarScript.alpha = if (isZh) 1f else 0.42f

        styleToolbarPills(isZh, isTrad)
    }

    private fun initToolbarPillDrawables(ui: ImeRootViewBinding) {
        val density = resources.displayMetrics.density
        val insetV = (8f * density).roundToInt() // Renders sleek 28dp pill inside full 44dp touch target
        val rippleColor = ColorStateList.valueOf(currentTheme.funcKeyPressedColor)

        val langBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
        }
        val langInset = InsetDrawable(langBg, 0, insetV, 0, insetV)
        val langRipple = RippleDrawable(rippleColor, langInset, langInset)
        langPillBg = langBg
        langPillRipple = langRipple
        ui.btnToolbarLang.background = langRipple

        val scriptBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
        }
        val scriptInset = InsetDrawable(scriptBg, 0, insetV, 0, insetV)
        val scriptRipple = RippleDrawable(rippleColor, scriptInset, scriptInset)
        scriptPillBg = scriptBg
        scriptPillRipple = scriptRipple
        ui.btnToolbarScript.background = scriptRipple
    }

    private fun styleToolbarPills(isZh: Boolean, isTrad: Boolean) {
        val ui = binding ?: return
        val density = resources.displayMetrics.density
        val strokePx = (0.8f * density).toInt().coerceAtLeast(1)
        val rippleColor = ColorStateList.valueOf(currentTheme.funcKeyPressedColor)

        langPillBg?.apply {
            setColor(if (isZh) currentTheme.stripBadgeBgColor else currentTheme.funcKeyBgColor)
            setStroke(strokePx, currentTheme.keyBorderOuterColor)
        }
        langPillRipple?.setColor(rippleColor)
        ui.btnToolbarLang.setTextColor(
            if (isZh) currentTheme.stripBadgeTextColor else currentTheme.textColor
        )

        val scriptHighlighted = isZh && isTrad
        scriptPillBg?.apply {
            setColor(
                when {
                    scriptHighlighted -> currentTheme.accentKeyBgColor
                    isZh -> currentTheme.stripBadgeBgColor
                    else -> currentTheme.funcKeyBgColor
                }
            )
            setStroke(strokePx, currentTheme.keyBorderOuterColor)
        }
        scriptPillRipple?.setColor(rippleColor)
        ui.btnToolbarScript.setTextColor(
            when {
                scriptHighlighted -> currentTheme.accentKeyTextColor
                isZh -> currentTheme.stripBadgeTextColor
                else -> currentTheme.secondaryTextColor
            }
        )
    }

    private fun detectHardwareKeyboard(config: Configuration): Boolean {
        val hasHardwareKeys = config.keyboard == Configuration.KEYBOARD_QWERTY ||
            config.keyboard == Configuration.KEYBOARD_12KEY
        return hasHardwareKeys && config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    private fun updateKeyboardAreaVisibility() {
        val ui = binding ?: return
        val showSoftKeyboard = !isHardwareKeyboardConnected || forceShowSoftKeyboardWithHw

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val targetGridHeightDp = if (isLandscape) 186f else 236f
        val targetGridHeightPx = (targetGridHeightDp * resources.displayMetrics.density).roundToInt()
        val gridParams = ui.expandedGridPanel.layoutParams
        if (gridParams != null && gridParams.height != targetGridHeightPx) {
            gridParams.height = targetGridHeightPx
            ui.expandedGridPanel.layoutParams = gridParams
        }

        ui.customKeyboardView.visibility = if (showSoftKeyboard && !isGridExpanded) {
            View.VISIBLE
        } else {
            View.GONE
        }
        ui.expandedGridPanel.visibility = if (isGridExpanded) View.VISIBLE else View.GONE
        ui.keyboardMainContainer.visibility = if (showSoftKeyboard || isGridExpanded) {
            View.VISIBLE
        } else {
            View.GONE
        }

        if (isHardwareKeyboardConnected) {
            ui.tvToolbarStatus.setText(R.string.ime_strip_hint_hw)
            ui.btnToggleSoftKeyboard.visibility = View.VISIBLE
            ui.btnToggleSoftKeyboard.setText(
                if (showSoftKeyboard) R.string.ime_strip_collapse_keyboard
                else R.string.ime_strip_expand_keyboard
            )
            ui.btnHideKeyboard.visibility = View.GONE
        } else {
            ui.tvToolbarStatus.setText(R.string.ime_strip_hint_soft)
            ui.btnToggleSoftKeyboard.visibility = View.GONE
            ui.btnHideKeyboard.visibility = View.VISIBLE
        }
    }

    private fun updateEnterActionLabel(editorInfo: EditorInfo?) {
        val ui = binding ?: return
        if (editorInfo == null) {
            ui.customKeyboardView.setEnterLabel(getString(R.string.ime_action_enter))
            return
        }
        val noEnterAction = (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0
        val action = editorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
        val labelRes = if (noEnterAction) {
            R.string.ime_action_enter
        } else {
            when (action) {
                EditorInfo.IME_ACTION_SEARCH -> R.string.ime_action_search
                EditorInfo.IME_ACTION_SEND -> R.string.ime_action_send
                EditorInfo.IME_ACTION_DONE -> R.string.ime_action_done
                EditorInfo.IME_ACTION_GO -> R.string.ime_action_go
                EditorInfo.IME_ACTION_NEXT -> R.string.ime_action_next
                else -> R.string.ime_action_enter
            }
        }
        ui.customKeyboardView.setEnterLabel(getString(labelRes))
    }

    private fun applyThemeAndGlass(config: Configuration = resources.configuration) {
        // Always use crisp self-contained frosted palette without fullscreen window blur
        val theme = KeyboardTheme.fromConfiguration(config, glassBlurActive = false)
        currentTheme = theme

        val ui = binding ?: return
        ui.imeRootContainer.setBackgroundColor(Color.TRANSPARENT)
        ui.tvComposingPinyin.setBackgroundColor(theme.stripBgColor)
        ui.tvComposingPinyin.setTextColor(theme.stripBadgeTextColor)
        ui.composingDivider.setBackgroundColor(theme.keyBorderOuterColor)
        ui.topBarContainer.setBackgroundColor(theme.stripBgColor)
        ui.stripDivider.setBackgroundColor(theme.topDividerColor)
        ui.expandDivider.setBackgroundColor(theme.keyBorderOuterColor)
        ui.expandedGridPanel.setBackgroundColor(theme.backgroundColor)

        ui.tvToolbarStatus.setTextColor(theme.secondaryTextColor)
        ui.btnToggleSoftKeyboard.setTextColor(theme.stripBadgeTextColor)
        ui.btnHideKeyboard.setTextColor(theme.stripBadgeTextColor)
        ui.btnExpandCandidates.setTextColor(theme.textColor)

        styleToolbarPills(
            isZh = inputController.currentMode == InputMode.ZH,
            isTrad = inputController.isTraditional
        )

        horizontalCandidateAdapter.updateTheme(theme)
        gridCandidateAdapter.updateTheme(theme)
        ui.customKeyboardView.updateTheme(theme)
    }

    private fun applyGlassBlurToWindow() {
        val imeWindow = window?.window ?: return
        imeWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        // Explicitly disable FLAG_BLUR_BEHIND so Android/HyperOS never fogs the entire app screen
        // behind the compact IME toolbar.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            imeWindow.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            val params = imeWindow.attributes
            if (params.blurBehindRadius != 0) {
                params.blurBehindRadius = 0
                imeWindow.attributes = params
            }
        }
    }

    private fun mapToChinesePunctuation(text: String): String {
        if (text.length != 1) return text
        return CHINESE_PUNCTUATION_MAP[text[0]] ?: text
    }

    private fun calculatePreviousWordLength(text: CharSequence): Int {
        var index = text.length
        while (index > 0 && text[index - 1].isWhitespace()) {
            index--
        }
        if (index == 0) {
            return text.length
        }
        val targetIsWordChar = isWordChar(text[index - 1])
        while (index > 0 && isWordChar(text[index - 1]) == targetIsWordChar && !text[index - 1].isWhitespace()) {
            index--
        }
        return text.length - index
    }

    private fun isWordChar(ch: Char): Boolean {
        return ch.isLetterOrDigit() || ch == '_'
    }

    companion object {
        private val HANDLED_EDITOR_ACTIONS = setOf(
            EditorInfo.IME_ACTION_SEARCH,
            EditorInfo.IME_ACTION_SEND,
            EditorInfo.IME_ACTION_DONE,
            EditorInfo.IME_ACTION_GO,
            EditorInfo.IME_ACTION_NEXT,
            EditorInfo.IME_ACTION_PREVIOUS
        )

        private val CHINESE_PUNCTUATION_MAP = mapOf(
            ',' to "，",
            '.' to "。",
            '?' to "？",
            '!' to "！",
            ':' to "：",
            ';' to "；",
            '(' to "（",
            ')' to "）",
            '<' to "《",
            '>' to "》"
        )
    }
}
