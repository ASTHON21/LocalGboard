// File: app/src/main/java/com/localime/app/LocalImeService.kt
package com.localime.app

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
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
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import com.localime.app.data.ClipboardItemEntry
import com.localime.app.data.ClipboardStore
import com.localime.app.data.HwBarMode
import com.localime.app.data.HwFloatShortcut
import com.localime.app.data.HwLangShortcut
import com.localime.app.data.ImeDatabaseHelper
import com.localime.app.data.ImeSettings
import com.localime.app.data.ImeSettingsStore
import com.localime.app.data.OneHandedMode
import com.localime.app.databinding.ImeRootViewBinding
import com.localime.app.engine.Candidate
import com.localime.app.engine.InputMode
import com.localime.app.engine.InputStateController
import com.localime.app.engine.PinyinDecoderEngine
import com.localime.app.engine.TextCorrectionEngine
import com.localime.app.ui.CandidateAdapter
import com.localime.app.ui.CustomKeyboardView
import com.localime.app.ui.FloatingCandidatePopup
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
import java.io.File
import kotlin.math.roundToInt

class LocalImeService : InputMethodService(), CustomKeyboardView.KeyboardActionListener {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var decodeJob: Job? = null

    private lateinit var dbHelper: ImeDatabaseHelper
    private lateinit var settingsStore: ImeSettingsStore
    private lateinit var decoderEngine: PinyinDecoderEngine
    private lateinit var inputController: InputStateController
    private lateinit var floatingPopup: FloatingCandidatePopup

    private var binding: ImeRootViewBinding? = null
    private lateinit var horizontalCandidateAdapter: CandidateAdapter
    private lateinit var gridCandidateAdapter: CandidateAdapter

    private var currentSettings: ImeSettings = ImeSettings()
    private var lastSettingsRevision: Long = -1L
    private var currentAlphaLayout: KeyboardLayoutType = KeyboardLayoutType.ZH_PINYIN
    private var currentLayout: KeyboardLayoutType = KeyboardLayoutType.ZH_PINYIN
    private var currentTheme: KeyboardTheme = KeyboardTheme.light(glassBlurActive = false)

    private var isGridExpanded: Boolean = false
    private var isHardwareKeyboardConnected: Boolean = false
    private var forceShowSoftKeyboardWithHw: Boolean = false
    private var isSensitiveField: Boolean = false
    @Volatile
    private var lastObservedDbRevision: Long = -1L
    private var lastDisplayPinyin: String = ""

    // Floating cursor coordinates (screen coords)
    private var hasCursorAnchor: Boolean = false
    private var cursorScreenX: Float = 0f
    private var cursorTopY: Float = 0f
    private var cursorBottomY: Float = 0f

    // Correction, spellcheck, clipboard & shortcut tracking
    private var lastSpaceTapTimeMs: Long = 0L
    private var lastAutoCorrection: TextCorrectionEngine.UndoRecord? = null
    private var activeSpellIssue: TextCorrectionEngine.TextIssue? = null
    private var latestClipboardSuggestion: ClipboardItemEntry? = null
    @Volatile
    private var cachedClipThumbPath: String? = null
    @Volatile
    private var cachedClipThumbBitmap: Bitmap? = null
    private var autoCapsApplied: Boolean = false
    private var ctrlShiftDownCandidate: Boolean = false

    private var clipboardManager: ClipboardManager? = null
    private val clipChangedListener = ClipboardManager.OnPrimaryClipChangedListener {
        if (!isSensitiveField) {
            serviceScope.launch(Dispatchers.IO) {
                ClipboardStore.captureCurrentPrimaryClip(this@LocalImeService, dbHelper)
                val latest = dbHelper.getLatestClipboardSuggestion()
                val thumb = decodeClipThumbIfNeeded(latest)
                withContext(Dispatchers.Main) {
                    if (currentSettings.clipboardShowInStrip && !isSensitiveField) {
                        updateClipboardSuggestionState(latest, thumb)
                        updateToolbarDynamicChips()
                    }
                }
            }
        }
    }

    // Reused pill drawables (prevents click flicker/reset on HyperOS)
    private var langPillBg: GradientDrawable? = null
    private var scriptPillBg: GradientDrawable? = null
    private var langPillRipple: RippleDrawable? = null
    private var scriptPillRipple: RippleDrawable? = null
    private var clipChipBg: GradientDrawable? = null
    private var spellChipBg: GradientDrawable? = null

    override fun onCreate() {
        super.onCreate()
        dbHelper = ImeDatabaseHelper.getInstance(this)
        settingsStore = ImeSettingsStore.getInstance(this)
        currentSettings = settingsStore.load()
        lastSettingsRevision = settingsStore.revision.get()

        decoderEngine = PinyinDecoderEngine(dbHelper)
        inputController = InputStateController(decoderEngine)
        floatingPopup = FloatingCandidatePopup(this, ::handleCandidateClicked)

        horizontalCandidateAdapter = CandidateAdapter(
            style = CandidateAdapter.DisplayStyle.HORIZONTAL_STRIP,
            onCandidateClick = ::handleCandidateClicked
        )
        gridCandidateAdapter = CandidateAdapter(
            style = CandidateAdapter.DisplayStyle.GRID_EXPANDED,
            onCandidateClick = ::handleCandidateClicked
        )

        isHardwareKeyboardConnected = detectHardwareKeyboard(resources.configuration)

        clipboardManager = (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)?.also {
            it.addPrimaryClipChangedListener(clipChangedListener)
        }

        serviceScope.launch(Dispatchers.IO) {
            dbHelper.ensureReady()
            dbHelper.purgeExpiredClipboardItems()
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

        initReusedPillDrawables(inflated)

        inflated.btnToolbarLang.setOnClickListener { onSwitchLanguage() }
        inflated.btnToolbarScript.setOnClickListener { handleToggleTraditional() }
        inflated.btnToolbarSettings.setOnClickListener { openSettingsScreen() }
        inflated.btnExpandCandidates.setOnClickListener { toggleCandidateGrid() }

        inflated.btnClipboardChip.setOnClickListener { handlePasteClipboardSuggestion() }
        inflated.btnSpellFixChip.setOnClickListener { applyActiveSpellFix() }

        inflated.btnDockSwapRight.setOnClickListener {
            currentSettings = settingsStore.update { it.copy(oneHandedMode = OneHandedMode.RIGHT) }
            lastSettingsRevision = settingsStore.revision.get()
            updateKeyboardAreaVisibility()
        }
        inflated.btnDockSwapLeft.setOnClickListener {
            currentSettings = settingsStore.update { it.copy(oneHandedMode = OneHandedMode.LEFT) }
            lastSettingsRevision = settingsStore.revision.get()
            updateKeyboardAreaVisibility()
        }
        val expandAction = View.OnClickListener {
            currentSettings = settingsStore.update { it.copy(oneHandedMode = OneHandedMode.OFF) }
            lastSettingsRevision = settingsStore.revision.get()
            updateKeyboardAreaVisibility()
        }
        inflated.btnDockExpandFromLeft.setOnClickListener(expandAction)
        inflated.btnDockExpandFromRight.setOnClickListener(expandAction)

        inflated.btnToggleSoftKeyboard.setOnClickListener {
            if (isHardwareKeyboardConnected) {
                forceShowSoftKeyboardWithHw = !forceShowSoftKeyboardWithHw
                if (!forceShowSoftKeyboardWithHw && isGridExpanded) {
                    isGridExpanded = false
                }
                updateKeyboardAreaVisibility()
                syncFloatingOrDockedCandidates()
            }
        }

        inflated.btnHideKeyboard.setOnClickListener {
            resetSessionState(finishComposing = true)
            floatingPopup.dismiss()
            requestHideSelf(0)
        }

        ViewCompat.setOnApplyWindowInsetsListener(inflated.imeRootContainer) { view, insets ->
            val navInsets = insets.getInsets(WindowInsetsCompat.Type.navigationBars())
            view.setPadding(navInsets.left, 0, navInsets.right, navInsets.bottom)
            insets
        }

        applyAllSettingsToViews()
        updateToolbarState()
        updateTopBarMode()
        updateKeyboardAreaVisibility()
        return inflated.root
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(editorInfo: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(editorInfo, restarting)
        reloadSettingsIfChanged()
        isHardwareKeyboardConnected = detectHardwareKeyboard(resources.configuration)
        isSensitiveField = ImeSettingsStore.isSensitiveEditor(editorInfo)
        if (!isHardwareKeyboardConnected) {
            forceShowSoftKeyboardWithHw = false
        }
        enforceEnabledLanguages()

        val latestRev = dbHelper.dataRevision
        if (latestRev != lastObservedDbRevision) {
            lastObservedDbRevision = latestRev
            serviceScope.launch(Dispatchers.IO) {
                decoderEngine.invalidateCache(reloadOpenCc = true)
            }
        }

        resetSessionState(finishComposing = false)
        lastAutoCorrection = null
        activeSpellIssue = null
        hasCursorAnchor = false

        if (isHardwareKeyboardConnected) {
            currentInputConnection?.requestCursorUpdates(
                InputConnection.CURSOR_UPDATE_IMMEDIATE or InputConnection.CURSOR_UPDATE_MONITOR
            )
        }

        applyGlassBlurToWindow()
        applyAllSettingsToViews()
        updateEnterActionLabel(editorInfo)
        updateToolbarState()
        updateKeyboardAreaVisibility()
        maybeApplyAutoCapitalization(editorInfo)
        refreshClipboardSuggestionAsync()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        ctrlShiftDownCandidate = false
        autoCapsApplied = false
        floatingPopup.dismiss()
        resetSessionState(finishComposing = true)
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowShown() {
        super.onWindowShown()
        reloadSettingsIfChanged()
        applyGlassBlurToWindow()
        applyAllSettingsToViews()
        updateKeyboardAreaVisibility()
        refreshClipboardSuggestionAsync()
    }

    override fun onWindowHidden() {
        floatingPopup.dismiss()
        super.onWindowHidden()
    }

    override fun onUpdateCursorAnchorInfo(cursorAnchorInfo: CursorAnchorInfo) {
        super.onUpdateCursorAnchorInfo(cursorAnchorInfo)
        val rawX = cursorAnchorInfo.insertionMarkerHorizontal
        val rawTop = cursorAnchorInfo.insertionMarkerTop
        val rawBottom = cursorAnchorInfo.insertionMarkerBottom
        if (!rawX.isNaN() && !rawTop.isNaN() && !rawBottom.isNaN()) {
            val pts = floatArrayOf(rawX, rawTop, rawX, rawBottom)
            cursorAnchorInfo.matrix.mapPoints(pts)
            cursorScreenX = pts[0]
            cursorTopY = pts[1]
            cursorBottomY = pts[3]
            hasCursorAnchor = true
            if (floatingPopup.isShowing()) {
                syncFloatingOrDockedCandidates()
            }
        }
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
        applyAllSettingsToViews(newConfig)
        updateKeyboardAreaVisibility()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // 1. Hardware keyboard shortcut: toggle language
        if (matchesLangShortcut(keyCode, event)) {
            onSwitchLanguage()
            return true
        }
        // Track Ctrl+Shift combo release trigger (ignore auto-repeats so Ctrl+Shift+key never re-arms)
        if (currentSettings.hwLangShortcut == HwLangShortcut.CTRL_SHIFT) {
            val isCtrlOrShift = keyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT ||
                keyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
                keyCode == KeyEvent.KEYCODE_CTRL_RIGHT
            if (isCtrlOrShift && event.repeatCount == 0 &&
                ((keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) && event.isCtrlPressed ||
                    (keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT) && event.isShiftPressed)
            ) {
                ctrlShiftDownCandidate = true
            } else if (!isCtrlOrShift) {
                ctrlShiftDownCandidate = false
            }
        }

        // 2. Hardware keyboard shortcut: toggle docked <-> floating cursor-following bar
        if (matchesFloatShortcut(keyCode, event)) {
            toggleHardwareBarMode()
            return true
        }

        // 3. Chinese hardware keyboard pinyin input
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

            // Strictly ONLY intercept space/del/enter/esc/1..9 while actively composing pinyin!
            // After picking candidate 1, remaining predictions will NOT re-intercept digit 1.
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
                        if (!inputController.isShowingPredictions) {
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
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (currentSettings.hwLangShortcut == HwLangShortcut.CTRL_SHIFT && ctrlShiftDownCandidate) {
            if (keyCode == KeyEvent.KEYCODE_SHIFT_LEFT || keyCode == KeyEvent.KEYCODE_SHIFT_RIGHT ||
                keyCode == KeyEvent.KEYCODE_CTRL_LEFT || keyCode == KeyEvent.KEYCODE_CTRL_RIGHT
            ) {
                ctrlShiftDownCandidate = false
                onSwitchLanguage()
                return true
            }
        }
        return super.onKeyUp(keyCode, event)
    }

    override fun onDestroy() {
        decodeJob?.cancel()
        floatingPopup.dismiss()
        clipboardManager?.removePrimaryClipChangedListener(clipChangedListener)
        clipboardManager = null
        langPillBg = null
        scriptPillBg = null
        langPillRipple = null
        scriptPillRipple = null
        clipChipBg = null
        spellChipBg = null
        cachedClipThumbBitmap = null
        cachedClipThumbPath = null
        binding = null
        serviceScope.cancel()
        super.onDestroy()
    }

    // ---- CustomKeyboardView.KeyboardActionListener ----

    override fun onKey(key: KeySpec, committedText: String) {
        if (committedText.isEmpty()) return

        // Space key handling: commit pinyin, double-space period, or English auto-correct
        if (key.type == KeyType.SPACE) {
            if (inputController.currentMode == InputMode.ZH && inputController.isComposing()) {
                commitFirstCandidateOrRaw()
                return
            }
            handleSpacePressed()
            return
        }

        lastSpaceTapTimeMs = 0L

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

        // Apply auto-correct before English punctuation when enabled
        if (inputController.currentMode == InputMode.EN &&
            currentSettings.autoCorrect &&
            !isSensitiveField &&
            finalText.length == 1 &&
            finalText[0] in charArrayOf('.', ',', '!', '?', ';', ':')
        ) {
            tryAutoCorrectBeforeDelimiter(finalText)
        } else {
            lastAutoCorrection = null
            currentInputConnection?.commitText(finalText, 1)
        }

        if (inputController.isShowingPredictions) {
            clearCandidatesOnly()
        }
        maybeApplyAutoCapitalization(currentInputEditorInfo)
        refreshSpellCheckAsync()
    }

    private fun handleSpacePressed() {
        val ic = currentInputConnection ?: return
        val now = System.currentTimeMillis()
        val isDoubleTap = currentSettings.doubleSpacePeriod &&
            (now - lastSpaceTapTimeMs) <= DOUBLE_SPACE_INTERVAL_MS

        if (isDoubleTap) {
            lastSpaceTapTimeMs = 0L
            val before = ic.getTextBeforeCursor(3, 0)?.toString().orEmpty()
            if (before.endsWith(" ") && before.length >= 2 && before[before.length - 2].isLetterOrDigit()) {
                ic.deleteSurroundingText(1, 0)
                val periodText = if (inputController.currentMode == InputMode.ZH) "。" else ". "
                ic.commitText(periodText, 1)
                lastAutoCorrection = null
                maybeApplyAutoCapitalization(currentInputEditorInfo)
                refreshSpellCheckAsync()
                return
            }
        }

        lastSpaceTapTimeMs = now
        if (inputController.isShowingPredictions) {
            clearCandidatesOnly()
        }

        if (inputController.currentMode == InputMode.EN &&
            currentSettings.autoCorrect &&
            !isSensitiveField
        ) {
            tryAutoCorrectBeforeDelimiter(" ")
        } else {
            lastAutoCorrection = null
            ic.commitText(" ", 1)
        }
        maybeApplyAutoCapitalization(currentInputEditorInfo)
        refreshSpellCheckAsync()
    }

    private fun tryAutoCorrectBeforeDelimiter(delimiter: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(40, 0)
        val word = TextCorrectionEngine.extractTrailingWord(before)
        val corrected = TextCorrectionEngine.getAutoCorrectionForWord(word)
        if (corrected != null && corrected != word) {
            ic.deleteSurroundingText(word.length, 0)
            val inserted = corrected + delimiter
            ic.commitText(inserted, 1)
            lastAutoCorrection = if (currentSettings.undoAutoCorrectOnBackspace) {
                TextCorrectionEngine.UndoRecord(
                    insertedText = inserted,
                    originalText = word + delimiter
                )
            } else {
                null
            }
        } else {
            lastAutoCorrection = null
            ic.commitText(delimiter, 1)
        }
    }

    override fun onBackspace() {
        lastSpaceTapTimeMs = 0L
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

        // Undo last auto-correction when enabled
        val undo = lastAutoCorrection
        if (undo != null && currentSettings.undoAutoCorrectOnBackspace) {
            val before = ic.getTextBeforeCursor(undo.insertedText.length, 0)?.toString()
            if (before == undo.insertedText) {
                ic.deleteSurroundingText(undo.insertedText.length, 0)
                ic.commitText(undo.originalText, 1)
                lastAutoCorrection = null
                refreshSpellCheckAsync()
                return
            }
        }
        lastAutoCorrection = null

        val selected = ic.getSelectedText(0)
        if (!selected.isNullOrEmpty()) {
            ic.commitText("", 1)
            refreshSpellCheckAsync()
            return
        }
        val deleted = ic.deleteSurroundingText(1, 0)
        if (!deleted) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        maybeApplyAutoCapitalization(currentInputEditorInfo)
        refreshSpellCheckAsync()
    }

    override fun onDeleteWord() {
        lastAutoCorrection = null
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
        lastAutoCorrection = null
        if (activeSpellIssue != null) {
            activeSpellIssue = null
            updateToolbarDynamicChips()
        }
        if (inputController.isComposing()) {
            commitRawComposing()
        }
        val keyCode = if (offset < 0) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT
        sendDownUpKeyEvents(keyCode)
    }

    override fun onEnter() {
        lastSpaceTapTimeMs = 0L
        lastAutoCorrection = null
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
        maybeApplyAutoCapitalization(editorInfo)
    }

    override fun onSwitchLanguage() {
        if (inputController.isComposing()) {
            commitRawComposing()
        }
        if (!currentSettings.enableZh || !currentSettings.enableEn) {
            enforceEnabledLanguages()
            return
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
        maybeApplyAutoCapitalization(currentInputEditorInfo)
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
        if (state == ShiftState.OFF || state == ShiftState.CAPS_LOCK) {
            autoCapsApplied = false
        }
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
        val allowLearning = currentSettings.enableSelfLearning && !isSensitiveField

        if (rawSnapshot.isEmpty()) {
            submitCandidates(emptyList(), predictionMode = false)
            return
        }

        decodeJob = serviceScope.launch {
            val result = withContext(Dispatchers.Default) {
                inputController.decodeSnapshot(rawSnapshot, traditionalSnapshot, allowLearning)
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
        lastDisplayPinyin = ""
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
        updateKeyboardAreaVisibility()

        val allowLearning = currentSettings.enableSelfLearning && !isSensitiveField
        decodeJob = serviceScope.launch {
            val predictions = withContext(Dispatchers.IO) {
                val out = inputController.persistAndPredict(pending, allowLearning)
                lastObservedDbRevision = dbHelper.dataRevision
                out
            }
            if (!isActive) return@launch
            if (inputController.applyPredictions(predictions) && predictions.isNotEmpty()) {
                submitCandidates(predictions, predictionMode = true)
            }
            refreshSpellCheckAsync()
        }
    }

    private fun commitCandidateThenAppend(candidate: Candidate, trailingText: String) {
        decodeJob?.cancel()
        val pending = inputController.beginSelectCandidate(candidate)
        val textToCommit = pending.committedText + pending.remainingPinyin + trailingText
        inputController.clear()
        lastDisplayPinyin = ""

        val ic = currentInputConnection ?: return
        ic.commitText(textToCommit, 1)
        ic.finishComposingText()
        isGridExpanded = false
        submitCandidates(emptyList(), predictionMode = false)
        updateKeyboardAreaVisibility()

        if (currentSettings.enableSelfLearning &&
            !isSensitiveField &&
            !pending.learnWord.isNullOrEmpty() &&
            !pending.learnPinyin.isNullOrEmpty()
        ) {
            serviceScope.launch(Dispatchers.IO) {
                decoderEngine.recordSelection(pending.learnWord, pending.learnPinyin)
                lastObservedDbRevision = dbHelper.dataRevision
            }
        }
        refreshSpellCheckAsync()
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
        lastDisplayPinyin = ""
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
        val showBadges = currentSettings.hwShowNumberBadges &&
            inputController.currentMode == InputMode.ZH &&
            inputController.isComposing() &&
            !predictionMode

        horizontalCandidateAdapter.submitList(list, predictionMode, showBadges)
        gridCandidateAdapter.submitList(list, predictionMode, showBadges)
        if (list.isNotEmpty()) {
            binding?.rvCandidatesHorizontal?.scrollToPosition(0)
        } else {
            isGridExpanded = false
        }
        updateTopBarMode()
        updateExpandArrowVisual()
        syncFloatingOrDockedCandidates()
    }

    private fun syncFloatingOrDockedCandidates() {
        val ui = binding ?: return
        val showSoftKeyboard = !isHardwareKeyboardConnected || forceShowSoftKeyboardWithHw
        val useFloating = currentSettings.hwBarMode == HwBarMode.FLOATING_CURSOR &&
            isHardwareKeyboardConnected &&
            !showSoftKeyboard &&
            hasCursorAnchor &&
            (inputController.isComposing() || inputController.currentCandidates.isNotEmpty())

        if (useFloating) {
            val showBadges = currentSettings.hwShowNumberBadges &&
                inputController.currentMode == InputMode.ZH &&
                inputController.isComposing() &&
                !inputController.isShowingPredictions
            floatingPopup.showOrUpdate(
                anchor = ui.imeRootContainer,
                screenX = cursorScreenX,
                cursorTopY = cursorTopY,
                cursorBottomY = cursorBottomY,
                pinyin = if (inputController.isComposing()) lastDisplayPinyin else "",
                candidates = inputController.currentCandidates,
                theme = currentTheme,
                scalePercent = currentSettings.hwFloatingScalePercent,
                fontSp = currentSettings.hwCandidateFontSp,
                showIndexBadges = showBadges
            )
            // Keep compact toolbar visible when floating popup owns the candidates
            ui.tvComposingPinyin.visibility = View.GONE
            ui.composingDivider.visibility = View.GONE
            ui.toolbarRow.visibility = View.VISIBLE
            ui.candidateBarRow.visibility = View.GONE
        } else {
            floatingPopup.dismiss()
            updateTopBarMode()
        }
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

    // ---- Clipboard & Spellcheck chips ----

    private fun decodeClipThumbIfNeeded(item: ClipboardItemEntry?): Bitmap? {
        if (item == null || !item.isImage || item.imagePath.isBlank()) return null
        if (item.imagePath == cachedClipThumbPath && cachedClipThumbBitmap != null) {
            return cachedClipThumbBitmap
        }
        val file = File(item.imagePath)
        return if (file.exists()) {
            BitmapFactory.decodeFile(file.absolutePath)
        } else {
            null
        }
    }

    private fun updateClipboardSuggestionState(item: ClipboardItemEntry?, thumb: Bitmap?) {
        latestClipboardSuggestion = item
        if (item != null && item.isImage && thumb != null) {
            cachedClipThumbPath = item.imagePath
            cachedClipThumbBitmap = thumb
        } else {
            cachedClipThumbPath = null
            cachedClipThumbBitmap = null
        }
    }

    private fun refreshClipboardSuggestionAsync() {
        if (!currentSettings.clipboardShowInStrip || isSensitiveField) {
            updateClipboardSuggestionState(null, null)
            updateToolbarDynamicChips()
            return
        }
        serviceScope.launch {
            val (item, thumb) = withContext(Dispatchers.IO) {
                ClipboardStore.captureCurrentPrimaryClip(this@LocalImeService, dbHelper)
                val latest = dbHelper.getLatestClipboardSuggestion()
                latest to decodeClipThumbIfNeeded(latest)
            }
            if (!currentSettings.clipboardShowInStrip || isSensitiveField) {
                updateClipboardSuggestionState(null, null)
                updateToolbarDynamicChips()
                return@launch
            }
            updateClipboardSuggestionState(item, thumb)
            updateToolbarDynamicChips()
        }
    }

    private fun handlePasteClipboardSuggestion() {
        val item = latestClipboardSuggestion ?: return
        val ic = currentInputConnection ?: return
        if (item.isImage) {
            Toast.makeText(
                this,
                "图片缩略图已保存在「设置 → 剪贴板」中，当前输入框暂不支持直接插入图片",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            ic.commitText(item.textContent, 1)
        }
        updateClipboardSuggestionState(null, null)
        updateToolbarDynamicChips()
    }

    private fun refreshSpellCheckAsync() {
        if (!currentSettings.spellAndGrammarCheck || isSensitiveField || inputController.isComposing()) {
            activeSpellIssue = null
            updateToolbarDynamicChips()
            return
        }
        val before = currentInputConnection?.getTextBeforeCursor(96, 0)
        val issue = TextCorrectionEngine.detectIssue(before)
        activeSpellIssue = issue
        updateToolbarDynamicChips()
    }

    private fun applyActiveSpellFix() {
        val issue = activeSpellIssue ?: return
        val ic = currentInputConnection ?: return
        val beforeNow = ic.getTextBeforeCursor(issue.deleteBeforeCount, 0)?.toString().orEmpty()
        val expectedTrimmed = issue.originalText.trimEnd(' ')
        if (beforeNow.length < issue.deleteBeforeCount ||
            !beforeNow.trimEnd(' ').endsWith(expectedTrimmed)
        ) {
            activeSpellIssue = null
            updateToolbarDynamicChips()
            return
        }
        ic.deleteSurroundingText(issue.deleteBeforeCount, 0)
        ic.commitText(issue.suggestedText, 1)
        activeSpellIssue = null
        updateToolbarDynamicChips()
    }

    private fun maybeApplyAutoCapitalization(editorInfo: EditorInfo?) {
        if (!currentSettings.autoCapitalize ||
            inputController.currentMode != InputMode.EN ||
            isSensitiveField
        ) {
            return
        }
        val kb = binding?.customKeyboardView ?: return
        if (kb.getShiftState() == ShiftState.CAPS_LOCK) return
        val type = editorInfo?.inputType ?: return
        val caps = currentInputConnection?.getCursorCapsMode(type) ?: 0
        if (caps != 0) {
            if (kb.getShiftState() == ShiftState.OFF) {
                autoCapsApplied = true
                kb.setShiftState(ShiftState.SINGLE_CAPS)
            }
        } else if (autoCapsApplied && kb.getShiftState() == ShiftState.SINGLE_CAPS) {
            autoCapsApplied = false
            kb.setShiftState(ShiftState.OFF)
        }
    }

    private fun updateToolbarDynamicChips() {
        val ui = binding ?: return
        val issue = activeSpellIssue
        val clip = latestClipboardSuggestion

        when {
            issue != null && currentSettings.spellAndGrammarCheck && !isSensitiveField -> {
                ui.btnSpellFixChip.visibility = View.VISIBLE
                ui.btnSpellFixChip.text = "修正：${issue.suggestedText.trim()}"
                ui.btnSpellFixChip.paintFlags = ui.btnSpellFixChip.paintFlags or Paint.UNDERLINE_TEXT_FLAG
                ui.btnClipboardChip.visibility = View.GONE
                ui.tvToolbarStatus.visibility = View.GONE
            }
            clip != null && currentSettings.clipboardShowInStrip && !isSensitiveField -> {
                ui.btnSpellFixChip.visibility = View.GONE
                ui.btnClipboardChip.visibility = View.VISIBLE
                ui.tvToolbarStatus.visibility = View.GONE
                val thumb = cachedClipThumbBitmap
                if (clip.isImage && thumb != null && clip.imagePath == cachedClipThumbPath) {
                    ui.ivClipThumb.visibility = View.VISIBLE
                    ui.ivClipThumb.setImageBitmap(thumb)
                } else {
                    ui.ivClipThumb.visibility = View.GONE
                }
                ui.tvClipChipLabel.text = if (clip.isImage) {
                    clip.textContent
                } else {
                    clip.textContent.replace('\n', ' ').trim()
                }
            }
            else -> {
                ui.btnSpellFixChip.visibility = View.GONE
                ui.btnClipboardChip.visibility = View.GONE
                ui.tvToolbarStatus.visibility = View.VISIBLE
            }
        }
    }

    // ---- Shortcuts & Navigation ----

    private fun matchesLangShortcut(keyCode: Int, event: KeyEvent): Boolean {
        return when (currentSettings.hwLangShortcut) {
            HwLangShortcut.SHIFT_SPACE -> keyCode == KeyEvent.KEYCODE_SPACE && event.isShiftPressed && !event.isCtrlPressed && !event.isAltPressed
            HwLangShortcut.CTRL_SPACE -> keyCode == KeyEvent.KEYCODE_SPACE && event.isCtrlPressed && !event.isAltPressed
            HwLangShortcut.ALT_SPACE -> keyCode == KeyEvent.KEYCODE_SPACE && event.isAltPressed && !event.isCtrlPressed
            HwLangShortcut.CTRL_SHIFT -> false
        }
    }

    private fun matchesFloatShortcut(keyCode: Int, event: KeyEvent): Boolean {
        return when (currentSettings.hwFloatShortcut) {
            HwFloatShortcut.CTRL_PERIOD -> keyCode == KeyEvent.KEYCODE_PERIOD && event.isCtrlPressed
            HwFloatShortcut.ALT_F -> keyCode == KeyEvent.KEYCODE_F && event.isAltPressed
            HwFloatShortcut.CTRL_SLASH -> keyCode == KeyEvent.KEYCODE_SLASH && event.isCtrlPressed
            HwFloatShortcut.DISABLED -> false
        }
    }

    private fun toggleHardwareBarMode() {
        val next = if (currentSettings.hwBarMode == HwBarMode.DOCKED_BOTTOM) {
            HwBarMode.FLOATING_CURSOR
        } else {
            HwBarMode.DOCKED_BOTTOM
        }
        currentSettings = settingsStore.update { it.copy(hwBarMode = next) }
        lastSettingsRevision = settingsStore.revision.get()
        updateKeyboardAreaVisibility()
        syncFloatingOrDockedCandidates()
        val hint = if (next == HwBarMode.FLOATING_CURSOR) {
            if (hasCursorAnchor) "已切换为：动态跟随光标上方"
            else "已切换为：动态跟随光标上方（当前输入框未提供光标位置时暂驻底部）"
        } else {
            "已切换为：原厂底部固定栏"
        }
        Toast.makeText(this, hint, Toast.LENGTH_SHORT).show()
    }

    private fun openSettingsScreen() {
        val intent = Intent(this, SettingsActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            startActivity(intent)
        } catch (_: RuntimeException) {
            // Safe ignore
        }
    }

    private fun enforceEnabledLanguages() {
        if (!currentSettings.enableZh && currentSettings.enableEn && inputController.currentMode == InputMode.ZH) {
            inputController.setMode(InputMode.EN)
            currentAlphaLayout = KeyboardLayoutType.EN_QWERTY
            currentLayout = KeyboardLayoutType.EN_QWERTY
            binding?.customKeyboardView?.setLayout(currentLayout)
        } else if (currentSettings.enableZh && !currentSettings.enableEn && inputController.currentMode == InputMode.EN) {
            inputController.setMode(InputMode.ZH)
            currentAlphaLayout = KeyboardLayoutType.ZH_PINYIN
            currentLayout = KeyboardLayoutType.ZH_PINYIN
            binding?.customKeyboardView?.setLayout(currentLayout)
        }
    }

    private fun reloadSettingsIfChanged() {
        val rev = settingsStore.revision.get()
        if (rev != lastSettingsRevision) {
            lastSettingsRevision = rev
            currentSettings = settingsStore.load()
            decoderEngine.invalidateCache(reloadOpenCc = false)
            enforceEnabledLanguages()
        }
    }

    // ---- UI, One-Handed Mode & Theme ----

    private fun updateComposingPinyinBar(displayPinyin: String) {
        val ui = binding ?: return
        val floatingActive = floatingPopup.isShowing()
        val visible = !floatingActive && inputController.isComposing() && displayPinyin.isNotEmpty()
        ui.tvComposingPinyin.visibility = if (visible) View.VISIBLE else View.GONE
        ui.composingDivider.visibility = if (visible) View.VISIBLE else View.GONE
        if (visible) {
            ui.tvComposingPinyin.text = displayPinyin
        }
    }

    private fun updateTopBarMode() {
        val ui = binding ?: return
        val composing = inputController.isComposing()
        if (floatingPopup.isShowing()) {
            ui.toolbarRow.visibility = View.VISIBLE
            ui.btnToolbarSettings.visibility = if (composing) View.GONE else View.VISIBLE
            ui.candidateBarRow.visibility = View.GONE
            ui.tvComposingPinyin.visibility = View.GONE
            ui.composingDivider.visibility = View.GONE
            return
        }
        val hasCandidates = composing || inputController.currentCandidates.isNotEmpty()
        ui.toolbarRow.visibility = if (hasCandidates) View.GONE else View.VISIBLE
        ui.btnToolbarSettings.visibility = if (composing || hasCandidates) View.GONE else View.VISIBLE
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

        ui.btnToolbarLang.setText(if (isZh) R.string.ime_strip_mode_zh else R.string.ime_strip_mode_en)
        ui.btnToolbarScript.setText(if (isTrad) R.string.ime_strip_trad else R.string.ime_strip_simp)
        ui.btnToolbarScript.isEnabled = isZh
        ui.btnToolbarScript.alpha = if (isZh) 1f else 0.42f

        styleToolbarPills(isZh, isTrad)
        updateToolbarDynamicChips()
    }

    private fun initReusedPillDrawables(ui: ImeRootViewBinding) {
        val density = resources.displayMetrics.density
        val insetV = (8f * density).roundToInt()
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

        val clipBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
        }
        clipChipBg = clipBg
        ui.btnClipboardChip.background = clipBg

        val spellBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 999f
        }
        spellChipBg = spellBg
        ui.btnSpellFixChip.background = spellBg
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
        ui.btnToolbarLang.setTextColor(if (isZh) currentTheme.stripBadgeTextColor else currentTheme.textColor)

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

        clipChipBg?.apply {
            setColor(currentTheme.stripBadgeBgColor)
            setStroke(strokePx, currentTheme.keyBorderOuterColor)
        }
        ui.tvClipChipLabel.setTextColor(currentTheme.textColor)

        spellChipBg?.apply {
            setColor(Color.argb(46, 0xD9, 0x6B, 0x16))
            setStroke(strokePx, Color.argb(140, 0xD9, 0x6B, 0x16))
        }
        ui.btnSpellFixChip.setTextColor(if (currentTheme.isDark) Color.rgb(0xFF, 0xB8, 0x6B) else Color.rgb(0xA6, 0x4A, 0x0A))
    }

    private fun detectHardwareKeyboard(config: Configuration): Boolean {
        val hasHardwareKeys = config.keyboard == Configuration.KEYBOARD_QWERTY ||
            config.keyboard == Configuration.KEYBOARD_12KEY
        return hasHardwareKeys && config.hardKeyboardHidden == Configuration.HARDKEYBOARDHIDDEN_NO
    }

    private fun updateKeyboardAreaVisibility() {
        val ui = binding ?: return
        val density = resources.displayMetrics.density
        val showSoftKeyboard = !isHardwareKeyboardConnected || forceShowSoftKeyboardWithHw

        val barHeightPx = (currentSettings.hwBarHeightDp * density).roundToInt()
        val barParams = ui.topBarContainer.layoutParams
        if (barParams != null && barParams.height != barHeightPx) {
            barParams.height = barHeightPx
            ui.topBarContainer.layoutParams = barParams
        }

        val isLandscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val targetGridHeightDp = if (isLandscape) 186f else 236f
        val targetGridHeightPx = (targetGridHeightDp * density).roundToInt()
        val gridParams = ui.expandedGridPanel.layoutParams
        if (gridParams != null && gridParams.height != targetGridHeightPx) {
            gridParams.height = targetGridHeightPx
            ui.expandedGridPanel.layoutParams = gridParams
        }

        ui.oneHandedRow.visibility = if (showSoftKeyboard && !isGridExpanded) View.VISIBLE else View.GONE
        ui.expandedGridPanel.visibility = if (isGridExpanded) View.VISIBLE else View.GONE
        ui.keyboardMainContainer.visibility = if (showSoftKeyboard || isGridExpanded) View.VISIBLE else View.GONE

        // One-handed side dock
        val oneHand = if (showSoftKeyboard) currentSettings.oneHandedMode else OneHandedMode.OFF
        ui.oneHandedDockLeft.visibility = if (oneHand == OneHandedMode.RIGHT) View.VISIBLE else View.GONE
        ui.oneHandedDockRight.visibility = if (oneHand == OneHandedMode.LEFT) View.VISIBLE else View.GONE

        if (isHardwareKeyboardConnected) {
            ui.tvToolbarStatus.setText(
                if (currentSettings.hwBarMode == HwBarMode.FLOATING_CURSOR) {
                    R.string.ime_strip_hint_hw_floating
                } else {
                    R.string.ime_strip_hint_hw
                }
            )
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

    private fun applyAllSettingsToViews(config: Configuration = resources.configuration) {
        val theme = KeyboardTheme.fromPreset(
            preset = currentSettings.themePreset,
            showKeyBorder = currentSettings.showKeyBorder,
            glassBlurActive = false
        )
        currentTheme = theme

        val ui = binding ?: return
        ui.imeRootContainer.setBackgroundColor(Color.TRANSPARENT)
        ui.tvComposingPinyin.setBackgroundColor(theme.stripBgColor)
        ui.tvComposingPinyin.setTextColor(theme.stripBadgeTextColor)
        ui.composingDivider.setBackgroundColor(theme.topDividerColor)
        ui.topBarContainer.setBackgroundColor(theme.stripBgColor)
        ui.stripDivider.setBackgroundColor(theme.topDividerColor)
        ui.expandDivider.setBackgroundColor(theme.topDividerColor)
        ui.expandedGridPanel.setBackgroundColor(theme.backgroundColor)
        ui.oneHandedDockLeft.setBackgroundColor(theme.backgroundColor)
        ui.oneHandedDockRight.setBackgroundColor(theme.backgroundColor)

        ui.tvToolbarStatus.setTextColor(theme.secondaryTextColor)
        ui.btnToggleSoftKeyboard.setTextColor(theme.stripBadgeTextColor)
        ui.btnHideKeyboard.setTextColor(theme.stripBadgeTextColor)
        ui.btnExpandCandidates.setTextColor(theme.textColor)
        ui.btnToolbarSettings.setColorFilter(theme.secondaryTextColor)
        ui.btnDockSwapLeft.setTextColor(theme.textColor)
        ui.btnDockSwapRight.setTextColor(theme.textColor)
        ui.btnDockExpandFromLeft.setTextColor(theme.stripBadgeTextColor)
        ui.btnDockExpandFromRight.setTextColor(theme.stripBadgeTextColor)

        styleToolbarPills(
            isZh = inputController.currentMode == InputMode.ZH,
            isTrad = inputController.isTraditional
        )

        horizontalCandidateAdapter.setFontSizeSp(currentSettings.hwCandidateFontSp)
        gridCandidateAdapter.setFontSizeSp(currentSettings.hwCandidateFontSp)
        horizontalCandidateAdapter.updateTheme(theme)
        gridCandidateAdapter.updateTheme(theme)
        ui.customKeyboardView.setHeightScale(currentSettings.keyboardHeightPercent)
        ui.customKeyboardView.updateTheme(theme)
    }

    private fun applyGlassBlurToWindow() {
        val imeWindow = window?.window ?: return
        imeWindow.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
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
        while (index > 0 && text[index - 1].isWhitespace()) index--
        if (index == 0) return text.length
        val targetIsWordChar = text[index - 1].isLetterOrDigit() || text[index - 1] == '_'
        while (index > 0 && (text[index - 1].isLetterOrDigit() || text[index - 1] == '_') == targetIsWordChar && !text[index - 1].isWhitespace()) {
            index--
        }
        return text.length - index
    }

    companion object {
        private const val DOUBLE_SPACE_INTERVAL_MS = 450L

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
