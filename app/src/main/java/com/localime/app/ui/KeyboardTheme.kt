// File: app/src/main/java/com/localime/app/ui/KeyboardTheme.kt
package com.localime.app.ui

import android.content.res.Configuration
import android.graphics.Color
import com.localime.app.data.KeyboardThemePreset

data class KeyboardTheme(
    val isDark: Boolean,
    val isGlassBlurActive: Boolean,
    val backgroundColor: Int,
    val backgroundSheenTop: Int,
    val backgroundSheenBottom: Int,
    val bgGradientColors: IntArray,
    val isAnimatedGradient: Boolean,
    val showKeyBorder: Boolean,
    val topDividerColor: Int,
    val keyBgColor: Int,
    val keyBgHighlightColor: Int,
    val keyPressedColor: Int,
    val funcKeyBgColor: Int,
    val funcKeyBgHighlightColor: Int,
    val funcKeyPressedColor: Int,
    val accentKeyBgColor: Int,
    val accentKeyPressedColor: Int,
    val accentKeyTextColor: Int,
    val keyBorderTopColor: Int,
    val keyBorderOuterColor: Int,
    val keyShadowColor: Int,
    val textColor: Int,
    val secondaryTextColor: Int,
    val popupBgColor: Int,
    val popupBorderColor: Int,
    val popupTextColor: Int,
    val stripBgColor: Int,
    val stripBadgeBgColor: Int,
    val stripBadgeTextColor: Int,
    val keyCornerRadiusDp: Float = 7f
) {
    companion object {
        fun fromPreset(
            preset: KeyboardThemePreset,
            showKeyBorder: Boolean = true,
            glassBlurActive: Boolean = false
        ): KeyboardTheme {
            val isDark = preset.isDark
            val bgPrimary = preset.gradientColors.firstOrNull() ?: Color.rgb(0xDE, 0xE5, 0xEC)
            val keyHighlight = shiftBrightness(preset.keyBaseColor, if (isDark) 0.08f else 0.04f)
            val funcHighlight = shiftBrightness(preset.funcKeyBaseColor, if (isDark) 0.06f else 0.04f)
            val keyPressed = shiftBrightness(preset.keyBaseColor, if (isDark) 0.16f else -0.10f)
            val funcPressed = shiftBrightness(preset.funcKeyBaseColor, if (isDark) 0.15f else -0.11f)
            val accentPressed = shiftBrightness(preset.accentColor, -0.12f)
            val accentText = if (isColorLight(preset.accentColor)) Color.rgb(0x12, 0x1A, 0x26) else Color.rgb(0xF6, 0xF8, 0xFB)

            val outerBorder = if (showKeyBorder) {
                if (isDark) Color.argb(68, 0xFF, 0xFF, 0xFF) else Color.argb(54, 0x1F, 0x29, 0x37)
            } else {
                Color.TRANSPARENT
            }
            val topRim = if (showKeyBorder) {
                if (isDark) Color.argb(64, 0xFF, 0xFF, 0xFF) else Color.argb(175, 0xF8, 0xFA, 0xFC)
            } else {
                Color.TRANSPARENT
            }

            val stripBg = Color.argb(
                if (glassBlurActive) 204 else 244,
                Color.red(bgPrimary),
                Color.green(bgPrimary),
                Color.blue(bgPrimary)
            )
            val popupBg = if (isDark) {
                Color.argb(246, 0x2C, 0x31, 0x3E)
            } else {
                Color.argb(246, 0xEA, 0xEF, 0xF4)
            }

            return KeyboardTheme(
                isDark = isDark,
                isGlassBlurActive = glassBlurActive,
                backgroundColor = bgPrimary,
                backgroundSheenTop = if (isDark) Color.argb(28, 0xFF, 0xFF, 0xFF) else Color.argb(52, 0xF8, 0xFA, 0xFC),
                backgroundSheenBottom = if (isDark) Color.argb(30, 0x00, 0x00, 0x00) else Color.argb(24, 0x64, 0x74, 0x8B),
                bgGradientColors = preset.gradientColors,
                isAnimatedGradient = preset.isAnimated,
                showKeyBorder = showKeyBorder,
                topDividerColor = if (isDark) Color.argb(46, 0xFF, 0xFF, 0xFF) else Color.argb(44, 0x1F, 0x29, 0x37),
                keyBgColor = preset.keyBaseColor,
                keyBgHighlightColor = keyHighlight,
                keyPressedColor = keyPressed,
                funcKeyBgColor = preset.funcKeyBaseColor,
                funcKeyBgHighlightColor = funcHighlight,
                funcKeyPressedColor = funcPressed,
                accentKeyBgColor = preset.accentColor,
                accentKeyPressedColor = accentPressed,
                accentKeyTextColor = accentText,
                keyBorderTopColor = topRim,
                keyBorderOuterColor = outerBorder,
                keyShadowColor = if (isDark) Color.argb(96, 0x00, 0x00, 0x00) else Color.argb(42, 0x0F, 0x17, 0x2A),
                textColor = preset.textColor,
                secondaryTextColor = preset.secondaryTextColor,
                popupBgColor = popupBg,
                popupBorderColor = if (isDark) Color.argb(72, 0xFF, 0xFF, 0xFF) else Color.argb(66, 0x1F, 0x29, 0x37),
                popupTextColor = preset.textColor,
                stripBgColor = stripBg,
                stripBadgeBgColor = preset.keyBaseColor,
                stripBadgeTextColor = preset.accentColor,
                keyCornerRadiusDp = 7f
            )
        }

        fun light(glassBlurActive: Boolean = false): KeyboardTheme =
            fromPreset(KeyboardThemePreset.MIST_SLATE, showKeyBorder = true, glassBlurActive = glassBlurActive)

        fun dark(glassBlurActive: Boolean = false): KeyboardTheme =
            fromPreset(KeyboardThemePreset.TWILIGHT_INDIGO, showKeyBorder = true, glassBlurActive = glassBlurActive)

        fun fromConfiguration(
            configuration: Configuration,
            glassBlurActive: Boolean = false
        ): KeyboardTheme {
            val isNight = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return if (isNight) dark(glassBlurActive) else light(glassBlurActive)
        }

        private fun shiftBrightness(color: Int, delta: Float): Int {
            val a = Color.alpha(color)
            val r = (Color.red(color) + (255 * delta)).toInt().coerceIn(0, 255)
            val g = (Color.green(color) + (255 * delta)).toInt().coerceIn(0, 255)
            val b = (Color.blue(color) + (255 * delta)).toInt().coerceIn(0, 255)
            return Color.argb(a, r, g, b)
        }

        private fun isColorLight(color: Int): Boolean {
            val lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0
            return lum > 0.62
        }
    }
}
