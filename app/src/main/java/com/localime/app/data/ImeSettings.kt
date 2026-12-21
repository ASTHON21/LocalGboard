// File: app/src/main/java/com/localime/app/data/ImeSettings.kt
package com.localime.app.data

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.text.InputType
import android.view.inputmethod.EditorInfo
import java.util.concurrent.atomic.AtomicLong

enum class OneHandedMode(val key: String, val label: String) {
    OFF("off", "关闭"),
    LEFT("left", "靠左"),
    RIGHT("right", "靠右");

    companion object {
        fun fromKey(key: String?): OneHandedMode =
            entries.firstOrNull { it.key == key } ?: OFF
    }
}

enum class HwBarMode(val key: String, val label: String) {
    DOCKED_BOTTOM("bottom", "原厂底部固定栏"),
    FLOATING_CURSOR("floating", "动态跟随光标上方");

    companion object {
        fun fromKey(key: String?): HwBarMode =
            entries.firstOrNull { it.key == key } ?: DOCKED_BOTTOM
    }
}

enum class HwLangShortcut(val key: String, val label: String) {
    SHIFT_SPACE("shift_space", "Shift + Space"),
    CTRL_SPACE("ctrl_space", "Ctrl + Space"),
    ALT_SPACE("alt_space", "Alt + Space"),
    CTRL_SHIFT("ctrl_shift", "Ctrl + Shift");

    companion object {
        fun fromKey(key: String?): HwLangShortcut =
            entries.firstOrNull { it.key == key } ?: SHIFT_SPACE
    }
}

enum class HwFloatShortcut(val key: String, val label: String) {
    CTRL_PERIOD("ctrl_period", "Ctrl + ."),
    ALT_F("alt_f", "Alt + F"),
    CTRL_SLASH("ctrl_slash", "Ctrl + /"),
    DISABLED("disabled", "禁用");

    companion object {
        fun fromKey(key: String?): HwFloatShortcut =
            entries.firstOrNull { it.key == key } ?: CTRL_PERIOD
    }
}

/**
 * Chromatic text cursor colors only — intentionally excludes pure black and pure white.
 */
enum class CursorColorPreset(
    val key: String,
    val label: String,
    val baseColor: Int,
    val brightColor: Int,
    val softColor: Int
) {
    OCEAN_BLUE("blue", "海湾蓝", Color.rgb(0x1A, 0x73, 0xE8), Color.rgb(0x5B, 0xA4, 0xFF), Color.rgb(0x42, 0x85, 0xC6)),
    EMERALD("green", "翡翠绿", Color.rgb(0x13, 0x8A, 0x62), Color.rgb(0x3F, 0xC8, 0x92), Color.rgb(0x48, 0x9E, 0x7E)),
    AMBER("amber", "琥珀橙", Color.rgb(0xD9, 0x6B, 0x16), Color.rgb(0xFF, 0x9E, 0x43), Color.rgb(0xC9, 0x80, 0x41)),
    ROSE("rose", "绯樱红", Color.rgb(0xC8, 0x37, 0x60), Color.rgb(0xFF, 0x6E, 0x96), Color.rgb(0xBD, 0x62, 0x7C)),
    IRIS("iris", "鸢尾紫", Color.rgb(0x6D, 0x4A, 0xCE), Color.rgb(0xA4, 0x82, 0xFF), Color.rgb(0x86, 0x6E, 0xC4)),
    TEAL("teal", "青碧色", Color.rgb(0x0F, 0x7F, 0x8C), Color.rgb(0x35, 0xC7, 0xD6), Color.rgb(0x4A, 0x96, 0x9E));

    companion object {
        fun fromKey(key: String?): CursorColorPreset =
            entries.firstOrNull { it.key == key } ?: OCEAN_BLUE
    }
}

enum class CursorBrightness(val key: String, val label: String) {
    AUTO("auto", "跟随明暗自动调节"),
    SOFT("soft", "柔和低亮"),
    STANDARD("standard", "标准亮度"),
    BRIGHT("bright", "明亮高对比");

    companion object {
        fun fromKey(key: String?): CursorBrightness =
            entries.firstOrNull { it.key == key } ?: AUTO
    }
}

enum class ThemeCategory(val label: String) {
    SOLID("精选纯色"),
    GRADIENT("丰富渐变"),
    DYNAMIC("动态流动")
}

/**
 * Rich keyboard theme presets — intentionally avoids harsh pure white backgrounds.
 */
enum class KeyboardThemePreset(
    val key: String,
    val label: String,
    val category: ThemeCategory,
    val isDark: Boolean,
    val gradientColors: IntArray,
    val accentColor: Int,
    val keyBaseColor: Int,
    val funcKeyBaseColor: Int,
    val textColor: Int,
    val secondaryTextColor: Int,
    val previewStart: Int,
    val previewEnd: Int
) {
    // Solid (non-pure-white tinted surfaces)
    MIST_SLATE(
        key = "mist_slate",
        label = "雾霾蓝灰",
        category = ThemeCategory.SOLID,
        isDark = false,
        gradientColors = intArrayOf(Color.rgb(0xDE, 0xE5, 0xEC), Color.rgb(0xDE, 0xE5, 0xEC)),
        accentColor = Color.rgb(0x1A, 0x73, 0xE8),
        keyBaseColor = Color.argb(232, 0xF1, 0xF5, 0xF9),
        funcKeyBaseColor = Color.argb(218, 0xC8, 0xD3, 0xDF),
        textColor = Color.rgb(0x1B, 0x24, 0x30),
        secondaryTextColor = Color.rgb(0x52, 0x60, 0x72),
        previewStart = Color.rgb(0xDE, 0xE5, 0xEC),
        previewEnd = Color.rgb(0xC8, 0xD3, 0xDF)
    ),
    SAGE_MINT(
        key = "sage_mint",
        label = "鼠尾草绿",
        category = ThemeCategory.SOLID,
        isDark = false,
        gradientColors = intArrayOf(Color.rgb(0xD3, 0xE2, 0xDA), Color.rgb(0xD3, 0xE2, 0xDA)),
        accentColor = Color.rgb(0x1E, 0x7A, 0x5C),
        keyBaseColor = Color.argb(232, 0xEC, 0xF3, 0xEF),
        funcKeyBaseColor = Color.argb(218, 0xB9, 0xCE, 0xC3),
        textColor = Color.rgb(0x18, 0x2B, 0x24),
        secondaryTextColor = Color.rgb(0x47, 0x61, 0x56),
        previewStart = Color.rgb(0xD3, 0xE2, 0xDA),
        previewEnd = Color.rgb(0xB9, 0xCE, 0xC3)
    ),
    WARM_SAND(
        key = "warm_sand",
        label = "暖沙米棕",
        category = ThemeCategory.SOLID,
        isDark = false,
        gradientColors = intArrayOf(Color.rgb(0xE6, 0xDD, 0xD0), Color.rgb(0xE6, 0xDD, 0xD0)),
        accentColor = Color.rgb(0xB4, 0x60, 0x28),
        keyBaseColor = Color.argb(232, 0xF4, 0xEF, 0xE7),
        funcKeyBaseColor = Color.argb(218, 0xD3, 0xC5, 0xB2),
        textColor = Color.rgb(0x2B, 0x21, 0x18),
        secondaryTextColor = Color.rgb(0x63, 0x53, 0x43),
        previewStart = Color.rgb(0xE6, 0xDD, 0xD0),
        previewEnd = Color.rgb(0xD3, 0xC5, 0xB2)
    ),
    SAKURA_CLAY(
        key = "sakura_clay",
        label = "樱雾玫瑰",
        category = ThemeCategory.SOLID,
        isDark = false,
        gradientColors = intArrayOf(Color.rgb(0xE8, 0xD9, 0xDE), Color.rgb(0xE8, 0xD9, 0xDE)),
        accentColor = Color.rgb(0xB8, 0x3B, 0x64),
        keyBaseColor = Color.argb(232, 0xF5, 0xEE, 0xF0),
        funcKeyBaseColor = Color.argb(218, 0xD6, 0xC0, 0xC7),
        textColor = Color.rgb(0x30, 0x1D, 0x23),
        secondaryTextColor = Color.rgb(0x6B, 0x4B, 0x55),
        previewStart = Color.rgb(0xE8, 0xD9, 0xDE),
        previewEnd = Color.rgb(0xD6, 0xC0, 0xC7)
    ),
    TWILIGHT_INDIGO(
        key = "twilight_indigo",
        label = "暮色靛蓝",
        category = ThemeCategory.SOLID,
        isDark = true,
        gradientColors = intArrayOf(Color.rgb(0x1E, 0x24, 0x36), Color.rgb(0x1E, 0x24, 0x36)),
        accentColor = Color.rgb(0x7B, 0xA4, 0xFA),
        keyBaseColor = Color.argb(228, 0x2E, 0x36, 0x4F),
        funcKeyBaseColor = Color.argb(220, 0x25, 0x2C, 0x41),
        textColor = Color.rgb(0xE6, 0xEC, 0xF5),
        secondaryTextColor = Color.rgb(0x9C, 0xAA, 0xC4),
        previewStart = Color.rgb(0x1E, 0x24, 0x36),
        previewEnd = Color.rgb(0x2E, 0x36, 0x4F)
    ),
    DEEP_GRAPHITE(
        key = "deep_graphite",
        label = "深海石墨",
        category = ThemeCategory.SOLID,
        isDark = true,
        gradientColors = intArrayOf(Color.rgb(0x19, 0x1D, 0x22), Color.rgb(0x19, 0x1D, 0x22)),
        accentColor = Color.rgb(0x52, 0xC4, 0xB8),
        keyBaseColor = Color.argb(230, 0x2B, 0x30, 0x38),
        funcKeyBaseColor = Color.argb(220, 0x22, 0x26, 0x2D),
        textColor = Color.rgb(0xE6, 0xEA, 0xEE),
        secondaryTextColor = Color.rgb(0x98, 0xA2, 0xAE),
        previewStart = Color.rgb(0x19, 0x1D, 0x22),
        previewEnd = Color.rgb(0x2B, 0x30, 0x38)
    ),

    // Rich Gradients
    GRAD_AURORA(
        key = "grad_aurora",
        label = "极光青蓝",
        category = ThemeCategory.GRADIENT,
        isDark = false,
        gradientColors = intArrayOf(
            Color.rgb(0xC6, 0xE2, 0xEC),
            Color.rgb(0xCF, 0xE0, 0xF1),
            Color.rgb(0xD8, 0xEB, 0xE2)
        ),
        accentColor = Color.rgb(0x0D, 0x73, 0x99),
        keyBaseColor = Color.argb(208, 0xEE, 0xF4, 0xF8),
        funcKeyBaseColor = Color.argb(188, 0xB6, 0xCF, 0xDC),
        textColor = Color.rgb(0x16, 0x2A, 0x36),
        secondaryTextColor = Color.rgb(0x41, 0x5E, 0x6E),
        previewStart = Color.rgb(0xA6, 0xD4, 0xE6),
        previewEnd = Color.rgb(0xB8, 0xE0, 0xCF)
    ),
    GRAD_SUNSET(
        key = "grad_sunset",
        label = "日落琥珀",
        category = ThemeCategory.GRADIENT,
        isDark = false,
        gradientColors = intArrayOf(
            Color.rgb(0xEB, 0xD2, 0xC1),
            Color.rgb(0xE8, 0xC8, 0xCA),
            Color.rgb(0xDE, 0xCB, 0xDE)
        ),
        accentColor = Color.rgb(0xC4, 0x53, 0x2D),
        keyBaseColor = Color.argb(206, 0xF6, 0xEE, 0xEA),
        funcKeyBaseColor = Color.argb(188, 0xD7, 0xB7, 0xB0),
        textColor = Color.rgb(0x32, 0x1E, 0x1B),
        secondaryTextColor = Color.rgb(0x6C, 0x4A, 0x45),
        previewStart = Color.rgb(0xE8, 0xB9, 0x9A),
        previewEnd = Color.rgb(0xCF, 0xAF, 0xD1)
    ),
    GRAD_NEBULA(
        key = "grad_nebula",
        label = "紫霞星云",
        category = ThemeCategory.GRADIENT,
        isDark = true,
        gradientColors = intArrayOf(
            Color.rgb(0x1F, 0x1C, 0x38),
            Color.rgb(0x2F, 0x23, 0x4D),
            Color.rgb(0x1E, 0x2E, 0x4A)
        ),
        accentColor = Color.rgb(0xB0, 0x8E, 0xFA),
        keyBaseColor = Color.argb(185, 0x3C, 0x34, 0x5C),
        funcKeyBaseColor = Color.argb(175, 0x2C, 0x25, 0x46),
        textColor = Color.rgb(0xEC, 0xE8, 0xF7),
        secondaryTextColor = Color.rgb(0xB0, 0xA4, 0xD1),
        previewStart = Color.rgb(0x3B, 0x2C, 0x6A),
        previewEnd = Color.rgb(0x1F, 0x46, 0x6B)
    ),
    GRAD_OCEAN(
        key = "grad_ocean",
        label = "薄荷海洋",
        category = ThemeCategory.GRADIENT,
        isDark = true,
        gradientColors = intArrayOf(
            Color.rgb(0x12, 0x29, 0x34),
            Color.rgb(0x16, 0x39, 0x42),
            Color.rgb(0x1B, 0x3E, 0x37)
        ),
        accentColor = Color.rgb(0x47, 0xD1, 0xB8),
        keyBaseColor = Color.argb(184, 0x24, 0x47, 0x51),
        funcKeyBaseColor = Color.argb(172, 0x1A, 0x35, 0x3D),
        textColor = Color.rgb(0xE2, 0xF3, 0xF1),
        secondaryTextColor = Color.rgb(0x90, 0xBE, 0xB8),
        previewStart = Color.rgb(0x15, 0x4B, 0x5C),
        previewEnd = Color.rgb(0x1C, 0x5E, 0x4E)
    ),

    // Animated Dynamic Gradients
    DYN_AURORA(
        key = "dyn_aurora",
        label = "流动极光",
        category = ThemeCategory.DYNAMIC,
        isDark = true,
        gradientColors = intArrayOf(
            Color.rgb(0x13, 0x2F, 0x42),
            Color.rgb(0x1E, 0x49, 0x4A),
            Color.rgb(0x2F, 0x2C, 0x59),
            Color.rgb(0x13, 0x2F, 0x42)
        ),
        accentColor = Color.rgb(0x52, 0xE0, 0xC4),
        keyBaseColor = Color.argb(170, 0x26, 0x3B, 0x4C),
        funcKeyBaseColor = Color.argb(160, 0x1B, 0x2B, 0x38),
        textColor = Color.rgb(0xE9, 0xF6, 0xF4),
        secondaryTextColor = Color.rgb(0x9B, 0xC4, 0xC0),
        previewStart = Color.rgb(0x1A, 0x62, 0x6B),
        previewEnd = Color.rgb(0x46, 0x3C, 0x82)
    ),
    DYN_DUSK(
        key = "dyn_dusk",
        label = "霓虹暮色",
        category = ThemeCategory.DYNAMIC,
        isDark = true,
        gradientColors = intArrayOf(
            Color.rgb(0x2B, 0x1C, 0x3D),
            Color.rgb(0x4A, 0x21, 0x43),
            Color.rgb(0x1D, 0x2C, 0x4F),
            Color.rgb(0x2B, 0x1C, 0x3D)
        ),
        accentColor = Color.rgb(0xFF, 0x7A, 0xA8),
        keyBaseColor = Color.argb(172, 0x3E, 0x2D, 0x50),
        funcKeyBaseColor = Color.argb(162, 0x2B, 0x1F, 0x3B),
        textColor = Color.rgb(0xF3, 0xE9, 0xF5),
        secondaryTextColor = Color.rgb(0xC2, 0xA3, 0xC7),
        previewStart = Color.rgb(0x6E, 0x2B, 0x63),
        previewEnd = Color.rgb(0x25, 0x44, 0x7A)
    ),
    DYN_DAWN(
        key = "dyn_dawn",
        label = "晨曦微光",
        category = ThemeCategory.DYNAMIC,
        isDark = false,
        gradientColors = intArrayOf(
            Color.rgb(0xE4, 0xCC, 0xC4),
            Color.rgb(0xD2, 0xDB, 0xE8),
            Color.rgb(0xCB, 0xDF, 0xD6),
            Color.rgb(0xE4, 0xCC, 0xC4)
        ),
        accentColor = Color.rgb(0x1F, 0x6F, 0xA8),
        keyBaseColor = Color.argb(196, 0xF1, 0xEE, 0xEE),
        funcKeyBaseColor = Color.argb(178, 0xCB, 0xC9, 0xD3),
        textColor = Color.rgb(0x21, 0x27, 0x33),
        secondaryTextColor = Color.rgb(0x52, 0x5A, 0x6B),
        previewStart = Color.rgb(0xE8, 0xB8, 0xA8),
        previewEnd = Color.rgb(0xA4, 0xCF, 0xBE)
    );

    val isAnimated: Boolean
        get() = category == ThemeCategory.DYNAMIC

    companion object {
        fun fromKey(key: String?): KeyboardThemePreset =
            entries.firstOrNull { it.key == key } ?: MIST_SLATE
    }
}

data class ImeSettings(
    // 1. Languages
    val enableZh: Boolean = true,
    val enableEn: Boolean = true,

    // 2. Preferences - Soft keyboard
    val oneHandedMode: OneHandedMode = OneHandedMode.OFF,
    val keyboardHeightPercent: Int = 100, // 78..126

    // 2. Preferences - Hardware keyboard
    val hwBarHeightDp: Int = 44, // 36..58
    val hwCandidateFontSp: Float = 16f, // 13..22
    val hwBarMode: HwBarMode = HwBarMode.DOCKED_BOTTOM,
    val hwFloatingScalePercent: Int = 100, // 80..140
    val hwShowNumberBadges: Boolean = true,
    val hwLangShortcut: HwLangShortcut = HwLangShortcut.SHIFT_SPACE,
    val hwFloatShortcut: HwFloatShortcut = HwFloatShortcut.CTRL_PERIOD,

    // 2. Preferences - Text cursor
    val cursorWidthDp: Float = 2.5f, // 1.0..5.0
    val cursorColorPreset: CursorColorPreset = CursorColorPreset.OCEAN_BLUE,
    val cursorBrightness: CursorBrightness = CursorBrightness.AUTO,

    // 3. Theme
    val themePreset: KeyboardThemePreset = KeyboardThemePreset.MIST_SLATE,
    val followSystemNightForSolid: Boolean = true,
    val showKeyBorder: Boolean = true,

    // 4. Text correction (defaults OFF per user spec)
    val autoCorrect: Boolean = false,
    val undoAutoCorrectOnBackspace: Boolean = false,
    val autoCapitalize: Boolean = false,
    val doubleSpacePeriod: Boolean = false,
    val spellAndGrammarCheck: Boolean = false,

    // 5. Clipboard
    val clipboardShowInStrip: Boolean = true,

    // 7. Privacy
    val enableSelfLearning: Boolean = true
) {
    fun resolveCursorColor(isNightMode: Boolean): Int = when (cursorBrightness) {
        CursorBrightness.SOFT -> cursorColorPreset.softColor
        CursorBrightness.STANDARD -> cursorColorPreset.baseColor
        CursorBrightness.BRIGHT -> cursorColorPreset.brightColor
        CursorBrightness.AUTO -> if (isNightMode) cursorColorPreset.brightColor else cursorColorPreset.baseColor
    }
}

class ImeSettingsStore private constructor(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    val revision: AtomicLong = AtomicLong(1L)

    fun load(): ImeSettings {
        val enableZh = prefs.getBoolean(KEY_ENABLE_ZH, true)
        val enableEn = prefs.getBoolean(KEY_ENABLE_EN, true)
        return ImeSettings(
            enableZh = if (!enableZh && !enableEn) true else enableZh,
            enableEn = enableEn,
            oneHandedMode = OneHandedMode.fromKey(prefs.getString(KEY_ONE_HANDED, null)),
            keyboardHeightPercent = prefs.getInt(KEY_KB_HEIGHT, 100).coerceIn(78, 126),
            hwBarHeightDp = prefs.getInt(KEY_HW_BAR_HEIGHT, 44).coerceIn(36, 58),
            hwCandidateFontSp = prefs.getFloat(KEY_HW_FONT_SP, 16f).coerceIn(13f, 22f),
            hwBarMode = HwBarMode.fromKey(prefs.getString(KEY_HW_BAR_MODE, null)),
            hwFloatingScalePercent = prefs.getInt(KEY_HW_FLOAT_SCALE, 100).coerceIn(80, 140),
            hwShowNumberBadges = prefs.getBoolean(KEY_HW_NUMBER_BADGES, true),
            hwLangShortcut = HwLangShortcut.fromKey(prefs.getString(KEY_HW_LANG_SHORTCUT, null)),
            hwFloatShortcut = HwFloatShortcut.fromKey(prefs.getString(KEY_HW_FLOAT_SHORTCUT, null)),
            cursorWidthDp = prefs.getFloat(KEY_CURSOR_WIDTH, 2.5f).coerceIn(1f, 5f),
            cursorColorPreset = CursorColorPreset.fromKey(prefs.getString(KEY_CURSOR_COLOR, null)),
            cursorBrightness = CursorBrightness.fromKey(prefs.getString(KEY_CURSOR_BRIGHTNESS, null)),
            themePreset = KeyboardThemePreset.fromKey(prefs.getString(KEY_THEME_PRESET, null)),
            followSystemNightForSolid = prefs.getBoolean(KEY_THEME_FOLLOW_NIGHT, true),
            showKeyBorder = prefs.getBoolean(KEY_SHOW_KEY_BORDER, true),
            autoCorrect = prefs.getBoolean(KEY_AUTO_CORRECT, false),
            undoAutoCorrectOnBackspace = prefs.getBoolean(KEY_UNDO_AUTO_CORRECT, false),
            autoCapitalize = prefs.getBoolean(KEY_AUTO_CAP, false),
            doubleSpacePeriod = prefs.getBoolean(KEY_DOUBLE_SPACE_PERIOD, false),
            spellAndGrammarCheck = prefs.getBoolean(KEY_SPELL_CHECK, false),
            clipboardShowInStrip = prefs.getBoolean(KEY_CLIP_IN_STRIP, true),
            enableSelfLearning = prefs.getBoolean(KEY_SELF_LEARNING, true)
        )
    }

    fun update(transform: (ImeSettings) -> ImeSettings): ImeSettings {
        val next = transform(load())
        save(next)
        return next
    }

    fun save(settings: ImeSettings) {
        val safeZh = if (!settings.enableZh && !settings.enableEn) true else settings.enableZh
        prefs.edit()
            .putBoolean(KEY_ENABLE_ZH, safeZh)
            .putBoolean(KEY_ENABLE_EN, settings.enableEn)
            .putString(KEY_ONE_HANDED, settings.oneHandedMode.key)
            .putInt(KEY_KB_HEIGHT, settings.keyboardHeightPercent.coerceIn(78, 126))
            .putInt(KEY_HW_BAR_HEIGHT, settings.hwBarHeightDp.coerceIn(36, 58))
            .putFloat(KEY_HW_FONT_SP, settings.hwCandidateFontSp.coerceIn(13f, 22f))
            .putString(KEY_HW_BAR_MODE, settings.hwBarMode.key)
            .putInt(KEY_HW_FLOAT_SCALE, settings.hwFloatingScalePercent.coerceIn(80, 140))
            .putBoolean(KEY_HW_NUMBER_BADGES, settings.hwShowNumberBadges)
            .putString(KEY_HW_LANG_SHORTCUT, settings.hwLangShortcut.key)
            .putString(KEY_HW_FLOAT_SHORTCUT, settings.hwFloatShortcut.key)
            .putFloat(KEY_CURSOR_WIDTH, settings.cursorWidthDp.coerceIn(1f, 5f))
            .putString(KEY_CURSOR_COLOR, settings.cursorColorPreset.key)
            .putString(KEY_CURSOR_BRIGHTNESS, settings.cursorBrightness.key)
            .putString(KEY_THEME_PRESET, settings.themePreset.key)
            .putBoolean(KEY_THEME_FOLLOW_NIGHT, settings.followSystemNightForSolid)
            .putBoolean(KEY_SHOW_KEY_BORDER, settings.showKeyBorder)
            .putBoolean(KEY_AUTO_CORRECT, settings.autoCorrect)
            .putBoolean(KEY_UNDO_AUTO_CORRECT, settings.undoAutoCorrectOnBackspace)
            .putBoolean(KEY_AUTO_CAP, settings.autoCapitalize)
            .putBoolean(KEY_DOUBLE_SPACE_PERIOD, settings.doubleSpacePeriod)
            .putBoolean(KEY_SPELL_CHECK, settings.spellAndGrammarCheck)
            .putBoolean(KEY_CLIP_IN_STRIP, settings.clipboardShowInStrip)
            .putBoolean(KEY_SELF_LEARNING, settings.enableSelfLearning)
            .apply()
        revision.incrementAndGet()
    }

    fun setEnableZh(enabled: Boolean) {
        if (!enabled && !prefs.getBoolean(KEY_ENABLE_EN, true)) return
        prefs.edit().putBoolean(KEY_ENABLE_ZH, enabled).apply()
        revision.incrementAndGet()
    }

    fun setEnableEn(enabled: Boolean) {
        if (!enabled && !prefs.getBoolean(KEY_ENABLE_ZH, true)) return
        prefs.edit().putBoolean(KEY_ENABLE_EN, enabled).apply()
        revision.incrementAndGet()
    }

    fun setOneHandedMode(mode: OneHandedMode) = putString(KEY_ONE_HANDED, mode.key)
    fun setKeyboardHeightPercent(percent: Int) = putInt(KEY_KB_HEIGHT, percent.coerceIn(78, 126))
    fun setHwBarHeightDp(dp: Int) = putInt(KEY_HW_BAR_HEIGHT, dp.coerceIn(36, 58))
    fun setHwCandidateFontSp(sp: Float) = putFloat(KEY_HW_FONT_SP, sp.coerceIn(13f, 22f))
    fun setHwBarMode(mode: HwBarMode) = putString(KEY_HW_BAR_MODE, mode.key)
    fun setHwFloatingScalePercent(percent: Int) = putInt(KEY_HW_FLOAT_SCALE, percent.coerceIn(80, 140))
    fun setHwShowNumberBadges(show: Boolean) = putBoolean(KEY_HW_NUMBER_BADGES, show)
    fun setHwLangShortcut(shortcut: HwLangShortcut) = putString(KEY_HW_LANG_SHORTCUT, shortcut.key)
    fun setHwFloatShortcut(shortcut: HwFloatShortcut) = putString(KEY_HW_FLOAT_SHORTCUT, shortcut.key)
    fun setCursorWidthDp(widthDp: Float) = putFloat(KEY_CURSOR_WIDTH, widthDp.coerceIn(1f, 5f))
    fun setCursorColorPreset(preset: CursorColorPreset) = putString(KEY_CURSOR_COLOR, preset.key)
    fun setCursorBrightness(brightness: CursorBrightness) = putString(KEY_CURSOR_BRIGHTNESS, brightness.key)
    fun setThemePreset(preset: KeyboardThemePreset) = putString(KEY_THEME_PRESET, preset.key)
    fun setShowKeyBorder(show: Boolean) = putBoolean(KEY_SHOW_KEY_BORDER, show)
    fun setAutoCorrect(enabled: Boolean) = putBoolean(KEY_AUTO_CORRECT, enabled)
    fun setUndoAutoCorrectOnBackspace(enabled: Boolean) = putBoolean(KEY_UNDO_AUTO_CORRECT, enabled)
    fun setAutoCapitalize(enabled: Boolean) = putBoolean(KEY_AUTO_CAP, enabled)
    fun setDoubleSpacePeriod(enabled: Boolean) = putBoolean(KEY_DOUBLE_SPACE_PERIOD, enabled)
    fun setSpellAndGrammarCheck(enabled: Boolean) = putBoolean(KEY_SPELL_CHECK, enabled)
    fun setClipboardShowInStrip(enabled: Boolean) = putBoolean(KEY_CLIP_IN_STRIP, enabled)
    fun setEnableSelfLearning(enabled: Boolean) = putBoolean(KEY_SELF_LEARNING, enabled)

    private fun putBoolean(key: String, value: Boolean) {
        prefs.edit().putBoolean(key, value).apply()
        revision.incrementAndGet()
    }

    private fun putInt(key: String, value: Int) {
        prefs.edit().putInt(key, value).apply()
        revision.incrementAndGet()
    }

    private fun putFloat(key: String, value: Float) {
        prefs.edit().putFloat(key, value).apply()
        revision.incrementAndGet()
    }

    private fun putString(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
        revision.incrementAndGet()
    }

    companion object {
        const val PREFS_NAME = "local_ime_settings"
        const val CLIPBOARD_EXPIRE_MS = 60L * 60L * 1000L // 1 hour

        private const val KEY_ENABLE_ZH = "enable_zh"
        private const val KEY_ENABLE_EN = "enable_en"
        private const val KEY_ONE_HANDED = "one_handed_mode"
        private const val KEY_KB_HEIGHT = "keyboard_height_percent"
        private const val KEY_HW_BAR_HEIGHT = "hw_bar_height_dp"
        private const val KEY_HW_FONT_SP = "hw_candidate_font_sp"
        private const val KEY_HW_BAR_MODE = "hw_bar_mode"
        private const val KEY_HW_FLOAT_SCALE = "hw_floating_scale_percent"
        private const val KEY_HW_NUMBER_BADGES = "hw_show_number_badges"
        private const val KEY_HW_LANG_SHORTCUT = "hw_lang_shortcut"
        private const val KEY_HW_FLOAT_SHORTCUT = "hw_float_shortcut"
        private const val KEY_CURSOR_WIDTH = "cursor_width_dp"
        private const val KEY_CURSOR_COLOR = "cursor_color_preset"
        private const val KEY_CURSOR_BRIGHTNESS = "cursor_brightness"
        private const val KEY_THEME_PRESET = "theme_preset"
        private const val KEY_THEME_FOLLOW_NIGHT = "theme_follow_night"
        private const val KEY_SHOW_KEY_BORDER = "show_key_border"
        private const val KEY_AUTO_CORRECT = "auto_correct"
        private const val KEY_UNDO_AUTO_CORRECT = "undo_auto_correct"
        private const val KEY_AUTO_CAP = "auto_capitalize"
        private const val KEY_DOUBLE_SPACE_PERIOD = "double_space_period"
        private const val KEY_SPELL_CHECK = "spell_grammar_check"
        private const val KEY_CLIP_IN_STRIP = "clipboard_show_in_strip"
        private const val KEY_SELF_LEARNING = "enable_self_learning"

        @Volatile
        private var instance: ImeSettingsStore? = null

        fun getInstance(context: Context): ImeSettingsStore {
            return instance ?: synchronized(this) {
                instance ?: ImeSettingsStore(context.applicationContext).also { instance = it }
            }
        }

        /**
         * Detects password, OTP, or explicitly incognito/private input fields so
         * self-learning, clipboard recording, auto-correction, and spellcheck are suspended.
         */
        fun isSensitiveEditor(editorInfo: EditorInfo?): Boolean {
            if (editorInfo == null) return false
            val inputType = editorInfo.inputType
            val clazz = inputType and InputType.TYPE_MASK_CLASS
            val variation = inputType and InputType.TYPE_MASK_VARIATION
            val isPassword = (clazz == InputType.TYPE_CLASS_TEXT && (
                variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                    variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD
                )) || (clazz == InputType.TYPE_CLASS_NUMBER &&
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)
            val isNoPersonalized =
                (editorInfo.imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0
            return isPassword || isNoPersonalized
        }
    }
}
