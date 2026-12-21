// File: app/src/main/java/com/localime/app/SettingsActivity.kt
package com.localime.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.localime.app.SettingsUiHelper.addButton
import com.localime.app.SettingsUiHelper.addChipChoiceRow
import com.localime.app.SettingsUiHelper.addDivider
import com.localime.app.SettingsUiHelper.addInfoText
import com.localime.app.SettingsUiHelper.addNavItem
import com.localime.app.SettingsUiHelper.addSectionLabel
import com.localime.app.SettingsUiHelper.addSliderRow
import com.localime.app.SettingsUiHelper.addSwitchRow
import com.localime.app.SettingsUiHelper.createCard
import com.localime.app.SettingsUiHelper.createDangerButtonDrawable
import com.localime.app.SettingsUiHelper.createNeutralRowRipple
import com.localime.app.SettingsUiHelper.createRippleDrawable
import com.localime.app.SettingsUiHelper.dp
import com.localime.app.data.ClipboardItemEntry
import com.localime.app.data.ClipboardStore
import com.localime.app.data.CursorBrightness
import com.localime.app.data.CursorColorPreset
import com.localime.app.data.HwBarMode
import com.localime.app.data.HwFloatShortcut
import com.localime.app.data.HwLangShortcut
import com.localime.app.data.ImeDatabaseHelper
import com.localime.app.data.ImeSettingsStore
import com.localime.app.data.KeyboardThemePreset
import com.localime.app.data.OneHandedMode
import com.localime.app.data.PersonalShortcutEntry
import com.localime.app.data.ThemeCategory
import com.localime.app.databinding.ActivitySettingsBinding
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SettingsActivity : AppCompatActivity() {

    private enum class Page(val title: String) {
        HOME("LocalGboard 设置"),
        LANGUAGES("语言"),
        PREFERENCES("偏好设置"),
        THEME("主题"),
        CORRECTION("文字更正"),
        CLIPBOARD("剪贴板"),
        DICTIONARY("字典"),
        PRIVACY("隐私")
    }

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var settingsStore: ImeSettingsStore
    private lateinit var dbHelper: ImeDatabaseHelper
    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val pageInterpolator = DecelerateInterpolator(1.6f)
    private val dateFormat = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())

    private var currentPage: Page = Page.HOME
    private var pendingNavRunnable: Runnable? = null
    private val pendingSliderFlushes = ArrayList<() -> Unit>()

    // Live handles for partial in-place updates (no full-page teardown)
    private var languagesStatsTv: TextView? = null
    private var languagesBatchHost: LinearLayout? = null
    private var clipboardListHost: LinearLayout? = null
    private val clipboardItems = ArrayList<ClipboardItemEntry>()
    private val clipboardThumbs = HashMap<Long, Bitmap>()
    private var dictionaryListHost: LinearLayout? = null
    private var privacyStatsTv: TextView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        settingsStore = ImeSettingsStore.getInstance(this)
        dbHelper = ImeDatabaseHelper.getInstance(this)

        applySystemBarInsets()

        binding.btnSettingsBack.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            navigateBack()
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                navigateBack()
            }
        })

        renderPage(Page.HOME, animate = false)
    }

    override fun onPause() {
        flushPendingSliders()
        super.onPause()
    }

    override fun onDestroy() {
        cancelPendingNav()
        flushPendingSliders()
        binding.settingsContent.animate().cancel()
        clipboardThumbs.clear()
        uiScope.cancel()
        super.onDestroy()
    }

    private fun cancelPendingNav() {
        pendingNavRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingNavRunnable = null
    }

    private fun flushPendingSliders() {
        for (flush in pendingSliderFlushes) {
            flush()
        }
    }

    private fun clearPageHandles() {
        languagesStatsTv = null
        languagesBatchHost = null
        clipboardListHost = null
        dictionaryListHost = null
        privacyStatsTv = null
        pendingSliderFlushes.clear()
        if (currentPage != Page.CLIPBOARD) {
            clipboardItems.clear()
            clipboardThumbs.clear()
        }
    }

    private fun applySystemBarInsets() {
        val baseLeft = binding.settingsContent.paddingLeft
        val baseTop = binding.settingsContent.paddingTop
        val baseRight = binding.settingsContent.paddingRight
        val baseBottom = binding.settingsContent.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(binding.settingsRoot) { view, insets ->
            val sysBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val bottomBars = insets.getInsets(
                WindowInsetsCompat.Type.navigationBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(sysBars.left, sysBars.top, sysBars.right, 0)
            binding.settingsContent.setPadding(
                baseLeft,
                baseTop,
                baseRight,
                baseBottom + bottomBars.bottom
            )
            insets
        }
    }

    private fun navigateBack() {
        cancelPendingNav()
        if (currentPage == Page.HOME) {
            finish()
        } else {
            renderPage(Page.HOME, animate = true, fromSubPage = true)
        }
    }

    private fun navigateToSubPage(page: Page) {
        cancelPendingNav()
        if (currentPage == page) return
        // Allow the card ripple to bloom visibly before swapping page content
        val runnable = Runnable {
            pendingNavRunnable = null
            if (!isFinishing && !isDestroyed && currentPage != page) {
                renderPage(page, animate = true, fromSubPage = false)
            }
        }
        pendingNavRunnable = runnable
        mainHandler.postDelayed(runnable, NAV_RIPPLE_DELAY_MS)
    }

    private fun renderPage(page: Page, animate: Boolean = true, fromSubPage: Boolean = false) {
        cancelPendingNav()
        flushPendingSliders()

        val content = binding.settingsContent
        content.animate().cancel()

        currentPage = page
        clearPageHandles()
        binding.tvSettingsTitle.text = page.title
        content.removeAllViews()
        binding.settingsScrollView.scrollTo(0, 0)

        when (page) {
            Page.HOME -> renderHome()
            Page.LANGUAGES -> renderLanguages()
            Page.PREFERENCES -> renderPreferences()
            Page.THEME -> renderTheme()
            Page.CORRECTION -> renderCorrection()
            Page.CLIPBOARD -> renderClipboard()
            Page.DICTIONARY -> renderDictionary()
            Page.PRIVACY -> renderPrivacy()
        }

        if (animate) {
            val offsetPx = dp(this, if (fromSubPage) -6f else 8f).toFloat()
            content.alpha = 0.45f
            content.translationY = offsetPx
            content.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(PAGE_ENTER_ANIM_MS)
                .setInterpolator(pageInterpolator)
                .start()
        } else {
            content.alpha = 1f
            content.translationY = 0f
        }
    }

    // ---- HOME ----
    private fun renderHome() {
        val container = binding.settingsContent
        val s = settingsStore.load()

        addNavItem(
            container, "语", "1. 语言 (Languages)",
            "已启用：${buildList { if (s.enableZh) add("中文拼音"); if (s.enableEn) add("English") }.joinToString(" / ")} · 词库导入与批次删除"
        ) { navigateToSubPage(Page.LANGUAGES) }

        addNavItem(
            container, "偏", "2. 偏好设置 (Preferences)",
            "单手模式(${s.oneHandedMode.label}) · 高度 ${s.keyboardHeightPercent}% · 物理键盘浮动与快捷键 · 光标样式"
        ) { navigateToSubPage(Page.PREFERENCES) }

        addNavItem(
            container, "题", "3. 主题 (Theme)",
            "${s.themePreset.label}（${s.themePreset.category.label}） · 按键边框${if (s.showKeyBorder) "开启" else "隐藏"}"
        ) { navigateToSubPage(Page.THEME) }

        addNavItem(
            container, "校", "4. 文字更正 (Text correction)",
            "自动更正${if (s.autoCorrect) "开启" else "关闭"} · 拼写语法检查${if (s.spellAndGrammarCheck) "开启" else "关闭"}"
        ) { navigateToSubPage(Page.CORRECTION) }

        addNavItem(
            container, "剪", "5. 剪贴板 (Clipboard)",
            "建议条显示${if (s.clipboardShowInStrip) "开启" else "关闭"} · 未固定 1 小时自动清除"
        ) { navigateToSubPage(Page.CLIPBOARD) }

        addNavItem(
            container, "典", "6. 字典 (Dictionary)",
            "自定义快捷短语（如 dz → 地址，yx → 邮箱）"
        ) { navigateToSubPage(Page.DICTIONARY) }

        addNavItem(
            container, "隐", "7. 隐私 (Privacy)",
            "零网络权限 · 防反向渗透隔离 · 自学习${if (s.enableSelfLearning) "开启" else "关闭"}"
        ) { navigateToSubPage(Page.PRIVACY) }
    }

    // ---- 1. LANGUAGES ----
    private fun renderLanguages() {
        val container = binding.settingsContent
        val s = settingsStore.load()

        addSectionLabel(container, "已安装语言与开关", topMarginDp = 4f)
        val langCard = createCard(container, topMarginDp = 6f)

        lateinit var zhHandle: SettingsUiHelper.SwitchRowHandle
        lateinit var enHandle: SettingsUiHelper.SwitchRowHandle

        zhHandle = addSwitchRow(
            langCard,
            "中文（拼音 · zh_CN）",
            "全拼 / 简拼 / 简繁转换 / 词库联想",
            checked = s.enableZh
        ) { enabled ->
            if (!enabled && !settingsStore.load().enableEn) {
                toast("至少需保留一种输入语言")
                zhHandle.setCheckedSilently(true)
            } else {
                settingsStore.setEnableZh(enabled)
            }
        }
        addDivider(langCard)
        enHandle = addSwitchRow(
            langCard,
            "English (US · en_US)",
            "标准 QWERTY · 自动大写 / 自动更正支持",
            checked = s.enableEn
        ) { enabled ->
            if (!enabled && !settingsStore.load().enableZh) {
                toast("至少需保留一种输入语言")
                enHandle.setCheckedSilently(true)
            } else {
                settingsStore.setEnableEn(enabled)
            }
        }

        val statsTv = addInfoText(langCard, "正在读取本地词库详情…", textSizeSp = 12.5f, isBold = true, topMarginDp = 12f)
        languagesStatsTv = statsTv
        container.addView(langCard)

        addSectionLabel(container, "词库导入（自动去重与防投毒）")
        val importCard = createCard(container, topMarginDp = 6f)
        addInfoText(
            importCard,
            "支持导入 .db / .dict.yaml / .txt。导入时自动过滤非汉字、控制/双向欺骗字符、异常音节数、超高词频投毒及重复词条，并按批次记录以便单独删除而不影响已有数据。",
            topMarginDp = 0f
        )
        addButton(importCard, "选择文件导入词库", isPrimary = true, topMarginDp = 12f) {
            openDictionaryPicker()
        }
        addButton(importCard, "一键校验与清理异常词条", topMarginDp = 8f) {
            uiScope.launch {
                val report = withContext(Dispatchers.IO) { dbHelper.sanitizeAndCleanDatabase() }
                toast("已清理异常 ${report.totalRemoved} 条，修正词频 ${report.clampedFreqCount} 条")
                refreshLanguagesDynamic()
            }
        }
        container.addView(importCard)

        addSectionLabel(container, "已导入词库批次（可单独删除）")
        val batchContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        languagesBatchHost = batchContainer
        container.addView(batchContainer)

        refreshLanguagesDynamic()
    }

    private fun refreshLanguagesDynamic() {
        val statsTv = languagesStatsTv ?: return
        val batchContainer = languagesBatchHost ?: return

        uiScope.launch {
            val (stats, batches) = withContext(Dispatchers.IO) {
                dbHelper.getStats() to dbHelper.listImportBatches()
            }
            if (currentPage != Page.LANGUAGES || languagesBatchHost !== batchContainer) return@launch
            statsTv.text = "内置+已导入：词条 ${stats.lexiconCount} · 联想 ${stats.bigramCount} · 简繁 ${stats.openCcCount} · 自学习 ${stats.userDictCount} · 快捷短语 ${stats.personalCount}"

            batchContainer.removeAllViews()
            if (batches.isEmpty()) {
                val emptyCard = createCard(batchContainer, topMarginDp = 6f)
                addInfoText(emptyCard, "暂无手动导入的词库批次。内置词库与其它数据受保护不会被误删。", topMarginDp = 0f)
                batchContainer.addView(emptyCard)
            } else {
                for (batch in batches) {
                    val bCard = createCard(batchContainer, topMarginDp = 8f)
                    addInfoText(bCard, batch.sourceName, textSizeSp = 14f, isSecondary = false, isBold = true, topMarginDp = 0f)
                    addInfoText(
                        bCard,
                        "${dateFormat.format(Date(batch.importedAt))} · 新增词条 ${batch.lexiconCount} / 联想 ${batch.bigramCount} / 简繁 ${batch.openCcCount} · 去重 ${batch.duplicateCount} · 拦截 ${batch.blockedCount}",
                        textSizeSp = 12f
                    )
                    addButton(bCard, "删除此批次（保留其它数据）", isDanger = true, topMarginDp = 8f) {
                        confirmDeleteBatch(batch.id, batch.sourceName, bCard)
                    }
                    batchContainer.addView(bCard)
                }
            }
        }
    }

    private fun confirmDeleteBatch(batchId: Long, name: String, cardView: View) {
        AlertDialog.Builder(this)
            .setTitle("删除导入批次")
            .setMessage("仅删除「$name」本次导入的词条、联想与简繁记录，内置词库、其它批次与自学习数据完全保留。")
            .setNegativeButton("取消", null)
            .setPositiveButton("删除") { _, _ ->
                uiScope.launch {
                    val removed = withContext(Dispatchers.IO) { dbHelper.deleteImportBatch(batchId) }
                    toast("已删除该批次 $removed 条数据")
                    removeViewWithFade(cardView) {
                        refreshLanguagesDynamic()
                    }
                }
            }
            .show()
    }

    // ---- 2. PREFERENCES ----
    private fun renderPreferences() {
        val container = binding.settingsContent
        val s = settingsStore.load()

        addSectionLabel(container, "无物理键盘布局与模式", topMarginDp = 4f)
        val softCard = createCard(container, topMarginDp = 6f)
        addChipChoiceRow(
            softCard,
            "单手模式（缩小靠边，方便单手大拇指）",
            OneHandedMode.entries.map { it.key to it.label },
            s.oneHandedMode.key
        ) { key ->
            settingsStore.setOneHandedMode(OneHandedMode.fromKey(key))
        }
        addDivider(softCard)
        addSliderRow(
            softCard,
            "键盘高度",
            formatHeightLabel(s.keyboardHeightPercent),
            min = 78,
            max = 126,
            current = s.keyboardHeightPercent,
            formatValue = ::formatHeightLabel,
            flushRegistry = pendingSliderFlushes
        ) { value ->
            settingsStore.setKeyboardHeightPercent(value)
        }
        container.addView(softCard)

        addSectionLabel(container, "物理键盘布局与模式")
        val hwCard = createCard(container, topMarginDp = 6f)
        addChipChoiceRow(
            hwCard,
            "预测词栏显示模式（可用快捷键直接切换）",
            HwBarMode.entries.map { it.key to it.label },
            s.hwBarMode.key
        ) { key ->
            settingsStore.setHwBarMode(HwBarMode.fromKey(key))
        }
        addDivider(hwCard)
        addSliderRow(
            hwCard,
            "预测词栏高度",
            "${s.hwBarHeightDp} dp",
            min = 36,
            max = 58,
            current = s.hwBarHeightDp,
            formatValue = { "$it dp" },
            flushRegistry = pendingSliderFlushes
        ) { value ->
            settingsStore.setHwBarHeightDp(value)
        }
        addDivider(hwCard)
        addSliderRow(
            hwCard,
            "预测词字体大小",
            "${s.hwCandidateFontSp.toInt()} sp",
            min = 13,
            max = 22,
            current = s.hwCandidateFontSp.toInt(),
            formatValue = { "$it sp" },
            flushRegistry = pendingSliderFlushes
        ) { value ->
            settingsStore.setHwCandidateFontSp(value.toFloat())
        }
        addDivider(hwCard)
        addSliderRow(
            hwCard,
            "动态浮动栏缩放",
            "${s.hwFloatingScalePercent}%",
            min = 80,
            max = 140,
            current = s.hwFloatingScalePercent,
            formatValue = { "$it%" },
            flushRegistry = pendingSliderFlushes
        ) { value ->
            settingsStore.setHwFloatingScalePercent(value)
        }
        addDivider(hwCard)
        addSwitchRow(
            hwCard,
            "中文拼音右上角显示数字序号（1–9）",
            "仅在输入拼音当下生效；点选后留下的联想词不显示序号，防止误按数字 1 连续选词",
            checked = s.hwShowNumberBadges
        ) { checked ->
            settingsStore.setHwShowNumberBadges(checked)
        }
        container.addView(hwCard)

        addSectionLabel(container, "物理键盘快捷键")
        val shortcutCard = createCard(container, topMarginDp = 6f)
        addChipChoiceRow(
            shortcutCard,
            "切换语言组合键",
            HwLangShortcut.entries.map { it.key to it.label },
            s.hwLangShortcut.key
        ) { key ->
            settingsStore.setHwLangShortcut(HwLangShortcut.fromKey(key))
        }
        addDivider(shortcutCard)
        addChipChoiceRow(
            shortcutCard,
            "切换「底部固定 ↔ 动态跟随光标」快捷键",
            HwFloatShortcut.entries.map { it.key to it.label },
            s.hwFloatShortcut.key
        ) { key ->
            settingsStore.setHwFloatShortcut(HwFloatShortcut.fromKey(key))
        }
        container.addView(shortcutCard)

        addSectionLabel(container, "文本光标样式（不含黑/白色）")
        val cursorCard = createCard(container, topMarginDp = 6f)
        val previewBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_input)
            setPadding(dp(this@SettingsActivity, 14f), dp(this@SettingsActivity, 12f), dp(this@SettingsActivity, 14f), dp(this@SettingsActivity, 12f))
        }
        val previewText = TextView(this).apply {
            text = "光标预览 Text"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
        }
        val cursorBarBg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(this@SettingsActivity, 2f).toFloat()
        }
        val cursorBarParams = LinearLayout.LayoutParams(
            dp(this@SettingsActivity, s.cursorWidthDp).coerceAtLeast(2),
            dp(this@SettingsActivity, 22f)
        ).apply {
            marginStart = dp(this@SettingsActivity, 3f)
        }
        val cursorBar = View(this).apply {
            background = cursorBarBg
            layoutParams = cursorBarParams
        }
        previewBox.addView(previewText)
        previewBox.addView(cursorBar)
        cursorCard.addView(previewBox)

        var previewWidthDp = s.cursorWidthDp
        var previewPreset = s.cursorColorPreset
        var previewBrightness = s.cursorBrightness
        val isNight = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        fun refreshCursorPreview() {
            val col = when (previewBrightness) {
                CursorBrightness.SOFT -> previewPreset.softColor
                CursorBrightness.STANDARD -> previewPreset.baseColor
                CursorBrightness.BRIGHT -> previewPreset.brightColor
                CursorBrightness.AUTO -> if (isNight) previewPreset.brightColor else previewPreset.baseColor
            }
            cursorBarBg.setColor(col)
            val targetW = dp(this@SettingsActivity, previewWidthDp).coerceAtLeast(2)
            if (cursorBarParams.width != targetW) {
                cursorBarParams.width = targetW
                cursorBar.requestLayout()
            }
            cursorBar.invalidate()
        }
        refreshCursorPreview()

        addInfoText(
            cursorCard,
            "说明：因 Android 安全隔离，第三方应用输入框光标由各应用自行绘制；此处设置的粗细、彩色与亮度条件会实时应用于本应用打字测试区及键盘内光标提示。",
            topMarginDp = 8f
        )
        addDivider(cursorCard)
        addSliderRow(
            cursorCard,
            "光标粗细",
            String.format(Locale.US, "%.1f dp", s.cursorWidthDp),
            min = 10,
            max = 50,
            current = (s.cursorWidthDp * 10).toInt(),
            formatValue = { String.format(Locale.US, "%.1f dp", it / 10f) },
            flushRegistry = pendingSliderFlushes,
            onPreview = { value ->
                previewWidthDp = value / 10f
                refreshCursorPreview()
            },
            onCommit = { value ->
                previewWidthDp = value / 10f
                settingsStore.setCursorWidthDp(previewWidthDp)
            }
        )
        addDivider(cursorCard)
        addTextColorSwatches(cursorCard, s.cursorColorPreset) { preset ->
            previewPreset = preset
            settingsStore.setCursorColorPreset(preset)
            refreshCursorPreview()
        }
        addDivider(cursorCard)
        addChipChoiceRow(
            cursorCard,
            "亮度条件自适应",
            CursorBrightness.entries.map { it.key to it.label },
            s.cursorBrightness.key
        ) { key ->
            val next = CursorBrightness.fromKey(key)
            previewBrightness = next
            settingsStore.setCursorBrightness(next)
            refreshCursorPreview()
        }
        container.addView(cursorCard)
    }

    private data class SwatchSlot(
        val preset: CursorColorPreset,
        val bg: GradientDrawable
    )

    private fun addTextColorSwatches(
        parent: LinearLayout,
        selected: CursorColorPreset,
        onPick: (CursorColorPreset) -> Unit
    ) {
        parent.addView(TextView(this).apply {
            text = "光标颜色（纯彩色方案，不含黑白）"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
        })

        val selectedBg = ContextCompat.getColor(this, R.color.brand_secondary_bg)
        val idleBg = ContextCompat.getColor(this, R.color.surface_input)
        val idleStroke = ContextCompat.getColor(this, R.color.surface_border)
        val rippleColor = ContextCompat.getColor(this, R.color.ripple_neutral)

        var activePreset = selected
        val slots = ArrayList<SwatchSlot>(CursorColorPreset.entries.size)

        fun applySwatchStyle(slot: SwatchSlot, isSel: Boolean) {
            slot.bg.setColor(if (isSel) selectedBg else idleBg)
            slot.bg.setStroke(
                dp(this@SettingsActivity, if (isSel) 2f else 1f).coerceAtLeast(1),
                if (isSel) slot.preset.baseColor else idleStroke
            )
        }

        val row1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(this@SettingsActivity, 8f) }
        }
        val row2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(this@SettingsActivity, 6f) }
        }

        CursorColorPreset.entries.forEachIndexed { idx, preset ->
            val targetRow = if (idx < 3) row1 else row2
            val bg = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(this@SettingsActivity, 10f).toFloat()
            }
            val slot = SwatchSlot(preset, bg)
            applySwatchStyle(slot, preset == activePreset)
            slots.add(slot)

            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(this@SettingsActivity, 48f)
                setPadding(dp(this@SettingsActivity, 8f), dp(this@SettingsActivity, 6f), dp(this@SettingsActivity, 8f), dp(this@SettingsActivity, 6f))
                background = createRippleDrawable(this@SettingsActivity, bg, 10f, rippleColor)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (idx % 3 > 0) marginStart = dp(this@SettingsActivity, 6f)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { view ->
                    if (activePreset == preset) return@setOnClickListener
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    val prev = activePreset
                    activePreset = preset
                    for (s in slots) {
                        if (s.preset == prev) applySwatchStyle(s, false)
                        else if (s.preset == activePreset) applySwatchStyle(s, true)
                    }
                    onPick(preset)
                }
            }
            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(preset.baseColor)
                }
                layoutParams = LinearLayout.LayoutParams(dp(this@SettingsActivity, 16f), dp(this@SettingsActivity, 16f))
            }
            val label = TextView(this).apply {
                text = preset.label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(this@SettingsActivity, 6f)
                }
            }
            item.addView(dot)
            item.addView(label)
            targetRow.addView(item)
        }
        parent.addView(row1)
        parent.addView(row2)
    }

    private fun formatHeightLabel(percent: Int): String = when {
        percent <= 82 -> "极矮 ($percent%)"
        percent <= 90 -> "较矮 ($percent%)"
        percent <= 96 -> "偏矮 ($percent%)"
        percent <= 104 -> "标准 ($percent%)"
        percent <= 112 -> "偏高 ($percent%)"
        percent <= 120 -> "较高 ($percent%)"
        else -> "极高 ($percent%)"
    }

    // ---- 3. THEME ----
    private data class ThemeTileSlot(
        val preset: KeyboardThemePreset,
        val bg: GradientDrawable,
        val titleTv: TextView
    )

    private fun renderTheme() {
        val container = binding.settingsContent
        val s = settingsStore.load()
        val brandPrimary = ContextCompat.getColor(this, R.color.brand_primary)
        val idleBorder = Color.argb(48, 0, 0, 0)
        val tileRipple = ContextCompat.getColor(this, R.color.ripple_neutral)

        val borderCard = createCard(container, topMarginDp = 4f)
        addSwitchRow(
            borderCard,
            "显示按键边框轮廓",
            "关闭后呈现无边框悬浮按键风格，开启后轮廓更清晰",
            checked = s.showKeyBorder
        ) { checked ->
            settingsStore.setShowKeyBorder(checked)
        }
        addInfoText(
            borderCard,
            "所有主题均采用柔和色调、多段渐变或动态流光背景，不包含刺眼的纯白背景。",
            topMarginDp = 8f
        )
        container.addView(borderCard)

        var activePreset = s.themePreset
        val slots = ArrayList<ThemeTileSlot>(KeyboardThemePreset.entries.size)

        fun applyTileStyle(slot: ThemeTileSlot, isSelected: Boolean) {
            slot.bg.setStroke(
                dp(this@SettingsActivity, if (isSelected) 2.5f else 1f).coerceAtLeast(1),
                if (isSelected) brandPrimary else idleBorder
            )
            slot.titleTv.text = if (isSelected) "✓ ${slot.preset.label}" else slot.preset.label
        }

        for (category in ThemeCategory.entries) {
            val presets = KeyboardThemePreset.entries.filter { it.category == category }
            addSectionLabel(container, category.label)
            val card = createCard(container, topMarginDp = 6f)
            var currentRow: LinearLayout? = null
            presets.forEachIndexed { idx, preset ->
                if (idx % 2 == 0) {
                    currentRow = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT
                        ).apply { if (idx > 0) topMargin = dp(this@SettingsActivity, 10f) }
                    }
                    card.addView(currentRow)
                }
                val bg = GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    intArrayOf(preset.previewStart, preset.previewEnd)
                ).apply {
                    cornerRadius = dp(this@SettingsActivity, 12f).toFloat()
                }
                val titleTv = TextView(this).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(preset.textColor)
                }
                val slot = ThemeTileSlot(preset, bg, titleTv)
                applyTileStyle(slot, preset == activePreset)
                slots.add(slot)

                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(this@SettingsActivity, 10f), dp(this@SettingsActivity, 10f), dp(this@SettingsActivity, 10f), dp(this@SettingsActivity, 10f))
                    background = createRippleDrawable(this@SettingsActivity, bg, 12f, tileRipple)
                    minimumHeight = dp(this@SettingsActivity, 68f)
                    gravity = Gravity.BOTTOM
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx % 2 == 1) marginStart = dp(this@SettingsActivity, 10f)
                    }
                    isClickable = true
                    isFocusable = true
                    setOnClickListener { view ->
                        if (activePreset == preset) return@setOnClickListener
                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        val prev = activePreset
                        activePreset = preset
                        for (t in slots) {
                            if (t.preset == prev) applyTileStyle(t, false)
                            else if (t.preset == activePreset) applyTileStyle(t, true)
                        }
                        settingsStore.setThemePreset(preset)
                    }
                }
                tile.addView(titleTv)
                if (preset.isAnimated) {
                    tile.addView(TextView(this).apply {
                        text = "动态渐变"
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                        setTextColor(preset.secondaryTextColor)
                    })
                }
                currentRow?.addView(tile)
            }
            if (presets.size % 2 == 1) {
                currentRow?.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(0, 1, 1f).apply {
                        marginStart = dp(this@SettingsActivity, 10f)
                    }
                })
            }
            container.addView(card)
        }
    }

    // ---- 4. TEXT CORRECTION ----
    private fun renderCorrection() {
        val container = binding.settingsContent
        val s = settingsStore.load()

        addSectionLabel(container, "更正（默认全部关闭）", topMarginDp = 4f)
        val card = createCard(container, topMarginDp = 6f)
        addSwitchRow(
            card,
            "开启自动更正",
            "英文输入后按空格或标点时自动修正明显拼写错误（如 teh → the）",
            checked = s.autoCorrect
        ) { checked -> settingsStore.setAutoCorrect(checked) }
        addDivider(card)
        addSwitchRow(
            card,
            "按退格键时撤销自动更正",
            "刚发生自动更正后立刻按退格，可恢复原始输入单词",
            checked = s.undoAutoCorrectOnBackspace
        ) { checked -> settingsStore.setUndoAutoCorrectOnBackspace(checked) }
        addDivider(card)
        addSwitchRow(
            card,
            "自动大写（句首字母自动大写）",
            "英文模式下在句子开头、换行或句末标点后自动切换首字母大写",
            checked = s.autoCapitalize
        ) { checked -> settingsStore.setAutoCapitalize(checked) }
        addDivider(card)
        addSwitchRow(
            card,
            "双击空格输入句号",
            "连续快速按两次空格键，自动替换为英文句号「. 」或中文「。」",
            checked = s.doubleSpacePeriod
        ) { checked -> settingsStore.setDoubleSpacePeriod(checked) }
        container.addView(card)

        addSectionLabel(container, "拼写与语法检查")
        val spellCard = createCard(container, topMarginDp = 6f)
        addSwitchRow(
            spellCard,
            "拼写与语法检查（下划线 + 一键修正）",
            "离线检测英文拼写错误、重复单词、a/an 冠词搭配、独立小写 i 及中文重复标点，测试区下划线标记并在工具栏提供一键修正",
            checked = s.spellAndGrammarCheck
        ) { checked -> settingsStore.setSpellAndGrammarCheck(checked) }
        container.addView(spellCard)
    }

    // ---- 5. CLIPBOARD ----
    private fun renderClipboard() {
        val container = binding.settingsContent
        val s = settingsStore.load()

        val tipCard = createCard(container, topMarginDp = 4f)
        addInfoText(
            tipCard,
            "重要提示：未「固定（Pin）」的复制内容会在 1 小时后自动彻底清除（包含图片缩略图）。常用地址、邮箱、发票抬头等可点击「固定」长期保留在剪贴板里随时粘贴。",
            textSizeSp = 12.5f,
            isSecondary = false,
            topMarginDp = 0f
        )
        addDivider(tipCard)
        addSwitchRow(
            tipCard,
            "在建议条中显示近期复制的文字和图片",
            "复制后唤起键盘时，工具栏显示一键粘贴建议气泡（密码/敏感标记内容自动跳过）",
            checked = s.clipboardShowInStrip
        ) { checked -> settingsStore.setClipboardShowInStrip(checked) }
        addButton(tipCard, "读取并保存当前系统剪贴板", isPrimary = true, topMarginDp = 12f) {
            uiScope.launch {
                val ok = withContext(Dispatchers.IO) {
                    ClipboardStore.captureCurrentPrimaryClip(this@SettingsActivity, dbHelper)
                }
                toast(if (ok) "已保存到本地剪贴板" else "当前剪贴板为空或标记为敏感内容")
                if (ok) refreshClipboardList()
            }
        }
        addButton(tipCard, "清空所有未固定条目", topMarginDp = 8f) {
            uiScope.launch {
                val count = withContext(Dispatchers.IO) { dbHelper.clearUnpinnedClipboardItems() }
                toast("已清理 $count 条未固定内容")
                refreshClipboardList()
            }
        }
        addButton(tipCard, "全部清空（含固定条目）", isDanger = true, topMarginDp = 8f) {
            AlertDialog.Builder(this)
                .setTitle("清空剪贴板")
                .setMessage("确认清空全部本地剪贴板记录（包含已固定条目与缩略图）？")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空") { _, _ ->
                    uiScope.launch {
                        withContext(Dispatchers.IO) { dbHelper.clearAllClipboardItems() }
                        toast("已全部清空")
                        clipboardThumbs.clear()
                        clipboardItems.clear()
                        bindClipboardList()
                    }
                }
                .show()
        }
        container.addView(tipCard)

        addSectionLabel(container, "已保存的剪贴板内容")
        val listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clipboardListHost = listHost
        container.addView(listHost)

        refreshClipboardList()
    }

    private fun refreshClipboardList() {
        val listHost = clipboardListHost ?: return
        uiScope.launch {
            val cachedIds = HashSet(clipboardThumbs.keys)
            val (items, newThumbs) = withContext(Dispatchers.IO) {
                val list = dbHelper.listClipboardItems()
                val decoded = HashMap<Long, Bitmap>()
                for (item in list) {
                    if (item.isImage && item.imagePath.isNotBlank() && item.id !in cachedIds) {
                        val imgFile = File(item.imagePath)
                        if (imgFile.exists()) {
                            BitmapFactory.decodeFile(imgFile.absolutePath)?.let { bmp ->
                                decoded[item.id] = bmp
                            }
                        }
                    }
                }
                list to decoded
            }
            if (currentPage != Page.CLIPBOARD || clipboardListHost !== listHost) return@launch
            val aliveIds = items.mapTo(HashSet()) { it.id }
            clipboardThumbs.keys.retainAll(aliveIds)
            clipboardThumbs.putAll(newThumbs)
            clipboardItems.clear()
            clipboardItems.addAll(items)
            bindClipboardList()
        }
    }

    private fun bindClipboardList() {
        val listHost = clipboardListHost ?: return
        listHost.removeAllViews()
        if (clipboardItems.isEmpty()) {
            val empty = createCard(listHost, topMarginDp = 6f)
            addInfoText(empty, "暂无保存的剪贴板内容。", topMarginDp = 0f)
            listHost.addView(empty)
            return
        }
        for (item in clipboardItems) {
            listHost.addView(buildClipboardCard(listHost, item))
        }
    }

    private fun formatClipboardMeta(isPinned: Boolean, expiresAt: Long): String =
        if (isPinned) {
            "📌 已固定 · 不会自动过期"
        } else {
            val remainMin = ((expiresAt - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L)
            "未固定 · 约 $remainMin 分钟后自动清除"
        }

    private fun buildClipboardCard(listHost: LinearLayout, item: ClipboardItemEntry): LinearLayout {
        val card = createCard(listHost, topMarginDp = 8f)
        if (item.isImage) {
            val bmp = clipboardThumbs[item.id]
            if (bmp != null) {
                val iv = ImageView(this).apply {
                    setImageBitmap(bmp)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    adjustViewBounds = true
                    maxHeight = dp(this@SettingsActivity, 140f)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                card.addView(iv)
            }
            addInfoText(card, "🖼 ${item.textContent}", textSizeSp = 13f, isSecondary = false, isBold = true, topMarginDp = 6f)
        } else {
            addInfoText(card, item.textContent, textSizeSp = 14f, isSecondary = false, topMarginDp = 0f)
        }

        var pinnedState = item.isPinned
        val metaTv = addInfoText(card, formatClipboardMeta(pinnedState, item.expiresAt), textSizeSp = 11.5f, topMarginDp = 6f)

        val actionRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(this@SettingsActivity, 8f) }
        }
        val pinBtn = TextView(this).apply {
            text = if (pinnedState) "取消固定" else "固定"
            gravity = Gravity.CENTER
            minHeight = dp(this@SettingsActivity, 48f)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_secondary_text))
            setBackgroundResource(R.drawable.bg_button_secondary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
            isFocusable = true
            setOnClickListener { view ->
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                val nextPinned = !pinnedState
                pinnedState = nextPinned
                val nextExpires = if (nextPinned) 0L else System.currentTimeMillis() + ImeSettingsStore.CLIPBOARD_EXPIRE_MS
                // Instant in-place visual update — no teleport or bitmap re-decode
                text = if (nextPinned) "取消固定" else "固定"
                metaTv.text = formatClipboardMeta(nextPinned, nextExpires)
                val idx = clipboardItems.indexOfFirst { it.id == item.id }
                if (idx >= 0) {
                    clipboardItems[idx] = clipboardItems[idx].copy(isPinned = nextPinned, expiresAt = nextExpires)
                }
                uiScope.launch(Dispatchers.IO) {
                    dbHelper.setClipboardPinned(item.id, nextPinned)
                }
            }
        }
        actionRow.addView(pinBtn)
        if (!item.isImage) {
            val copyBtn = TextView(this).apply {
                text = "复制"
                gravity = Gravity.CENTER
                minHeight = dp(this@SettingsActivity, 48f)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_secondary_text))
                setBackgroundResource(R.drawable.bg_button_secondary)
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(this@SettingsActivity, 6f)
                }
                isClickable = true
                isFocusable = true
                setOnClickListener { view ->
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    ClipboardStore.copyTextToSystemClipboard(this@SettingsActivity, item.textContent)
                    toast("已复制到系统剪贴板")
                }
            }
            actionRow.addView(copyBtn)
        }
        val delBtn = TextView(this).apply {
            text = "删除"
            gravity = Gravity.CENTER
            minHeight = dp(this@SettingsActivity, 48f)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.danger_text))
            background = createDangerButtonDrawable(this@SettingsActivity, 12f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(this@SettingsActivity, 6f)
            }
            isClickable = true
            isFocusable = true
            setOnClickListener { view ->
                if (!view.isEnabled) return@setOnClickListener
                view.isEnabled = false
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                uiScope.launch {
                    withContext(Dispatchers.IO) { dbHelper.deleteClipboardItem(item.id) }
                    clipboardThumbs.remove(item.id)
                    clipboardItems.removeAll { it.id == item.id }
                    removeViewWithFade(card) {
                        if (clipboardItems.isEmpty() && currentPage == Page.CLIPBOARD) {
                            bindClipboardList()
                        }
                    }
                }
            }
        }
        actionRow.addView(delBtn)
        card.addView(actionRow)
        return card
    }

    // ---- 6. DICTIONARY ----
    private fun renderDictionary() {
        val container = binding.settingsContent

        addSectionLabel(container, "添加自定义快捷短语", topMarginDp = 4f)
        val formCard = createCard(container, topMarginDp = 6f)
        addInfoText(
            formCard,
            "设置快捷码（仅支持 1–16 位英文字母，如 dz、yx），在中文拼音输入时将自动置顶联想对应完整内容。例如：dz → 家庭住址，yx → 电子邮箱。",
            topMarginDp = 0f
        )

        val etShortcut = EditText(this).apply {
            hint = "快捷码（例如：dz 或 yx）"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_secondary))
            setPadding(dp(this@SettingsActivity, 12f), dp(this@SettingsActivity, 10f), dp(this@SettingsActivity, 12f), dp(this@SettingsActivity, 10f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@SettingsActivity, 10f)
            }
        }
        val etPhrase = EditText(this).apply {
            hint = "完整短语 / 地址 / 邮箱"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            gravity = Gravity.TOP or Gravity.START
            setBackgroundResource(R.drawable.bg_input)
            setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
            setHintTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_secondary))
            setPadding(dp(this@SettingsActivity, 12f), dp(this@SettingsActivity, 10f), dp(this@SettingsActivity, 12f), dp(this@SettingsActivity, 10f))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(this@SettingsActivity, 8f)
            }
        }
        formCard.addView(etShortcut)
        formCard.addView(etPhrase)
        addButton(formCard, "保存到个人字典", isPrimary = true, topMarginDp = 10f) {
            val shortcut = etShortcut.text.toString()
            val phrase = etPhrase.text.toString()
            uiScope.launch {
                val ok = withContext(Dispatchers.IO) { dbHelper.addPersonalShortcut(shortcut, phrase) }
                if (ok) {
                    etShortcut.text?.clear()
                    etPhrase.text?.clear()
                    toast("已添加快捷短语")
                    refreshDictionaryList()
                } else {
                    toast("格式无效：快捷码仅限 1–16 位英文字母（a–z），短语不可为空")
                }
            }
        }
        container.addView(formCard)

        addSectionLabel(container, "已保存的个人短语")
        val listHost = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        dictionaryListHost = listHost
        container.addView(listHost)

        refreshDictionaryList()
    }

    private fun refreshDictionaryList() {
        val listHost = dictionaryListHost ?: return
        uiScope.launch {
            val entries = withContext(Dispatchers.IO) { dbHelper.listPersonalShortcuts() }
            if (currentPage != Page.DICTIONARY || dictionaryListHost !== listHost) return@launch
            bindDictionaryList(listHost, entries)
        }
    }

    private fun bindDictionaryList(listHost: LinearLayout, entries: List<PersonalShortcutEntry>) {
        listHost.removeAllViews()
        if (entries.isEmpty()) {
            val empty = createCard(listHost, topMarginDp = 6f)
            addInfoText(empty, "还没有自定义快捷短语，可在上方添加。", topMarginDp = 0f)
            listHost.addView(empty)
            return
        }
        for (entry in entries) {
            val card = createCard(listHost, topMarginDp = 8f).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(this@SettingsActivity, 8f)
                }
            }
            col.addView(TextView(this).apply {
                text = entry.shortcut
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.brand_primary))
            })
            col.addView(TextView(this).apply {
                text = entry.phrase
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.text_primary))
                layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(this@SettingsActivity, 2f)
                }
            })
            val delBtn = TextView(this).apply {
                text = "删除"
                gravity = Gravity.CENTER
                minWidth = dp(this@SettingsActivity, 56f)
                minHeight = dp(this@SettingsActivity, 48f)
                setPadding(dp(this@SettingsActivity, 10f), 0, dp(this@SettingsActivity, 10f), 0)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(ContextCompat.getColor(this@SettingsActivity, R.color.danger_text))
                background = createNeutralRowRipple(this@SettingsActivity, 10f)
                isClickable = true
                isFocusable = true
                setOnClickListener { view ->
                    if (!view.isEnabled) return@setOnClickListener
                    view.isEnabled = false
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    uiScope.launch {
                        withContext(Dispatchers.IO) { dbHelper.deletePersonalShortcut(entry.id) }
                        removeViewWithFade(card) {
                            if (listHost.childCount == 0 && currentPage == Page.DICTIONARY) {
                                bindDictionaryList(listHost, emptyList())
                            }
                        }
                    }
                }
            }
            card.addView(col)
            card.addView(delBtn)
            listHost.addView(card)
        }
    }

    // ---- 7. PRIVACY ----
    private fun renderPrivacy() {
        val container = binding.settingsContent
        val s = settingsStore.load()

        addSectionLabel(container, "离线隐私与防反向渗透声明", topMarginDp = 4f)
        val statementCard = createCard(container, topMarginDp = 6f)
        addInfoText(
            statementCard,
            "1. 零网络通道：本应用在系统清单中仅声明 VIBRATE 震动权限，不包含 INTERNET 权限，没有任何途径将你的输入内容、词库、剪贴板或设置主动传输、上传或分享给任何服务器或第三方。\n\n" +
                "2. 防反向渗透与沙盒隔离：\n" +
                "• 设置页已设为 exported=\"false\"，外部应用或网页无法直接调起或篡改设置；\n" +
                "• 不内置 WebView，不执行任何外部动态代码（DEX/SO）；\n" +
                "• 全部 SQLite 查询使用参数化绑定，杜绝 SQL 注入；\n" +
                "• 密码框/隐私框（含 NO_PERSONALIZED_LEARNING 标记）自动暂停自学习、剪贴板记录、自动更正与拼写检查；\n" +
                "• 剪贴板自动忽略系统敏感标记内容，未固定条目 1 小时自动彻底销毁；\n" +
                "• 已禁用 Android 云备份与设备迁移规则，防止本地词库与剪贴板离开本机；\n" +
                "• 导入词库严格执行文件上限、控制/双向欺骗字符过滤、音节校验与词频封顶。",
            textSizeSp = 13f,
            isSecondary = false,
            topMarginDp = 0f
        )
        container.addView(statementCard)

        addSectionLabel(container, "个性化与自学习数据")
        val controlCard = createCard(container, topMarginDp = 6f)
        val statsTv = addInfoText(controlCard, "正在统计本地自学习词条…", textSizeSp = 13f, isBold = true, topMarginDp = 0f)
        privacyStatsTv = statsTv
        addDivider(controlCard)
        addSwitchRow(
            controlCard,
            "启用自学习个性化",
            "关闭后将停止记录输入习惯，且候选词不再使用历史自学习权重",
            checked = s.enableSelfLearning
        ) { checked -> settingsStore.setEnableSelfLearning(checked) }
        addButton(controlCard, "删除全部自学习数据", isDanger = true, topMarginDp = 12f) {
            AlertDialog.Builder(this)
                .setTitle("删除自学习数据")
                .setMessage("将清空你在打字过程中累积的全部自学习词频记录（不会影响内置词库和手动添加的个人字典）。")
                .setNegativeButton("取消", null)
                .setPositiveButton("确定删除") { _, _ ->
                    uiScope.launch {
                        val removed = withContext(Dispatchers.IO) { dbHelper.clearUserSelfLearningDict() }
                        toast("已删除 $removed 条自学习数据")
                        refreshPrivacyStats()
                    }
                }
                .show()
        }
        container.addView(controlCard)

        refreshPrivacyStats()
    }

    private fun refreshPrivacyStats() {
        val statsTv = privacyStatsTv ?: return
        uiScope.launch {
            val stats = withContext(Dispatchers.IO) { dbHelper.getStats() }
            if (currentPage != Page.PRIVACY || privacyStatsTv !== statsTv) return@launch
            statsTv.text = "当前自学习词条：${stats.userDictCount} · 本地剪贴板：${stats.clipboardCount}（待过期 ${stats.unpinnedClipboardCount}）"
        }
    }

    private fun removeViewWithFade(view: View, onAfterRemove: (() -> Unit)? = null) {
        val parent = view.parent as? ViewGroup ?: run {
            onAfterRemove?.invoke()
            return
        }
        view.animate()
            .alpha(0f)
            .translationX(-dp(this, 18f).toFloat())
            .setDuration(ITEM_REMOVE_ANIM_MS)
            .setInterpolator(pageInterpolator)
            .withEndAction {
                if (view.parent === parent) {
                    parent.removeView(view)
                }
                onAfterRemove?.invoke()
            }
            .start()
    }

    @Suppress("DEPRECATION")
    private fun openDictionaryPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        try {
            startActivityForResult(intent, REQ_CODE_IMPORT_DICT)
        } catch (_: ActivityNotFoundException) {
            toast(getString(R.string.dict_picker_unavailable))
        }
    }

    @Deprecated("Using AppCompatActivity result callback to stay strictly within dependency whitelist")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CODE_IMPORT_DICT && resultCode == Activity.RESULT_OK) {
            val uri: Uri = data?.data ?: return
            toast("正在校验、去重并导入词库…")
            uiScope.launch {
                val res = runCatching {
                    withContext(Dispatchers.IO) {
                        dbHelper.importDictionaryFromUri(this@SettingsActivity, uri)
                    }
                }
                res.onSuccess { report ->
                    toast(
                        "导入完成：新增词条 ${report.acceptedLexicon}，去重 ${report.duplicateCount}，拦截 ${report.blockedCount}"
                    )
                    if (currentPage == Page.LANGUAGES) refreshLanguagesDynamic()
                }.onFailure { err ->
                    toast("导入失败：${err.message ?: "未知错误"}")
                }
            }
        }
    }

    private fun toast(msg: String) {
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val REQ_CODE_IMPORT_DICT = 2001
        private const val NAV_RIPPLE_DELAY_MS = 55L
        private const val PAGE_ENTER_ANIM_MS = 120L
        private const val ITEM_REMOVE_ANIM_MS = 130L
    }
}
