// File: app/src/main/java/com/localime/app/ui/KeyboardTheme.kt
package com.localime.app.ui

import android.content.res.Configuration
import android.graphics.Color

data class KeyboardTheme(
    val isDark: Boolean,
    val isGlassBlurActive: Boolean,
    val backgroundColor: Int,
    val backgroundSheenTop: Int,
    val backgroundSheenBottom: Int,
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
    val keyCornerRadiusDp: Float = 6f
) {
    companion object {
        // Gboard Material Light base palette: bg #ECEFF1, key #FFFFFF, func #D8DDE3, text #1F1F1F
        fun light(glassBlurActive: Boolean = false): KeyboardTheme {
            return if (glassBlurActive) {
                KeyboardTheme(
                    isDark = false,
                    isGlassBlurActive = true,
                    backgroundColor = Color.argb(184, 0xEC, 0xEF, 0xF1),
                    backgroundSheenTop = Color.argb(96, 0xFF, 0xFF, 0xFF),
                    backgroundSheenBottom = Color.argb(32, 0xCF, 0xD8, 0xDC),
                    topDividerColor = Color.argb(165, 0xFF, 0xFF, 0xFF),
                    keyBgColor = Color.argb(216, 0xFF, 0xFF, 0xFF),
                    keyBgHighlightColor = Color.argb(242, 0xFF, 0xFF, 0xFF),
                    keyPressedColor = Color.argb(235, 0xD0, 0xD7, 0xDE),
                    funcKeyBgColor = Color.argb(188, 0xD8, 0xDD, 0xE3),
                    funcKeyBgHighlightColor = Color.argb(216, 0xE6, 0xEB, 0xF0),
                    funcKeyPressedColor = Color.argb(228, 0xC1, 0xC9, 0xD2),
                    accentKeyBgColor = Color.argb(238, 0x1A, 0x73, 0xE8),
                    accentKeyPressedColor = Color.argb(248, 0x15, 0x58, 0xB0),
                    accentKeyTextColor = Color.WHITE,
                    keyBorderTopColor = Color.argb(210, 0xFF, 0xFF, 0xFF),
                    keyBorderOuterColor = Color.argb(46, 0x1F, 0x29, 0x37),
                    keyShadowColor = Color.argb(44, 0x0F, 0x17, 0x2A),
                    textColor = Color.rgb(0x1F, 0x1F, 0x1F),
                    secondaryTextColor = Color.argb(175, 0x3C, 0x40, 0x43),
                    popupBgColor = Color.argb(242, 0xFF, 0xFF, 0xFF),
                    popupBorderColor = Color.argb(190, 0xFF, 0xFF, 0xFF),
                    popupTextColor = Color.rgb(0x1F, 0x1F, 0x1F),
                    stripBgColor = Color.argb(196, 0xEC, 0xEF, 0xF1),
                    stripBadgeBgColor = Color.argb(210, 0xFF, 0xFF, 0xFF),
                    stripBadgeTextColor = Color.rgb(0x1A, 0x73, 0xE8),
                    keyCornerRadiusDp = 6f
                )
            } else {
                KeyboardTheme(
                    isDark = false,
                    isGlassBlurActive = false,
                    backgroundColor = Color.argb(242, 0xEC, 0xEF, 0xF1),
                    backgroundSheenTop = Color.argb(88, 0xFF, 0xFF, 0xFF),
                    backgroundSheenBottom = Color.argb(24, 0xD8, 0xDD, 0xE3),
                    topDividerColor = Color.argb(180, 0xFF, 0xFF, 0xFF),
                    keyBgColor = Color.rgb(0xFF, 0xFF, 0xFF),
                    keyBgHighlightColor = Color.rgb(0xFF, 0xFF, 0xFF),
                    keyPressedColor = Color.rgb(0xD8, 0xDD, 0xE3),
                    funcKeyBgColor = Color.rgb(0xD8, 0xDD, 0xE3),
                    funcKeyBgHighlightColor = Color.rgb(0xE4, 0xE8, 0xED),
                    funcKeyPressedColor = Color.rgb(0xC3, 0xCB, 0xD4),
                    accentKeyBgColor = Color.rgb(0x1A, 0x73, 0xE8),
                    accentKeyPressedColor = Color.rgb(0x15, 0x58, 0xB0),
                    accentKeyTextColor = Color.WHITE,
                    keyBorderTopColor = Color.argb(220, 0xFF, 0xFF, 0xFF),
                    keyBorderOuterColor = Color.argb(32, 0x1F, 0x29, 0x37),
                    keyShadowColor = Color.argb(48, 0x0F, 0x17, 0x2A),
                    textColor = Color.rgb(0x1F, 0x1F, 0x1F),
                    secondaryTextColor = Color.rgb(0x5F, 0x63, 0x68),
                    popupBgColor = Color.argb(248, 0xFF, 0xFF, 0xFF),
                    popupBorderColor = Color.argb(60, 0x1F, 0x29, 0x37),
                    popupTextColor = Color.rgb(0x1F, 0x1F, 0x1F),
                    stripBgColor = Color.argb(244, 0xEC, 0xEF, 0xF1),
                    stripBadgeBgColor = Color.rgb(0xFF, 0xFF, 0xFF),
                    stripBadgeTextColor = Color.rgb(0x1A, 0x73, 0xE8),
                    keyCornerRadiusDp = 6f
                )
            }
        }

        // Gboard Material Dark base palette: bg #1B1C1E, key #2D2F31, func #232527, text #E8EAED
        fun dark(glassBlurActive: Boolean = false): KeyboardTheme {
            return if (glassBlurActive) {
                KeyboardTheme(
                    isDark = true,
                    isGlassBlurActive = true,
                    backgroundColor = Color.argb(182, 0x1B, 0x1C, 0x1E),
                    backgroundSheenTop = Color.argb(34, 0xFF, 0xFF, 0xFF),
                    backgroundSheenBottom = Color.argb(28, 0x00, 0x00, 0x00),
                    topDividerColor = Color.argb(54, 0xFF, 0xFF, 0xFF),
                    keyBgColor = Color.argb(202, 0x2D, 0x2F, 0x31),
                    keyBgHighlightColor = Color.argb(224, 0x3A, 0x3D, 0x41),
                    keyPressedColor = Color.argb(232, 0x4B, 0x4F, 0x54),
                    funcKeyBgColor = Color.argb(180, 0x23, 0x25, 0x27),
                    funcKeyBgHighlightColor = Color.argb(206, 0x2F, 0x32, 0x36),
                    funcKeyPressedColor = Color.argb(228, 0x3C, 0x40, 0x45),
                    accentKeyBgColor = Color.argb(234, 0x8A, 0xB4, 0xF8),
                    accentKeyPressedColor = Color.argb(248, 0x66, 0x9D, 0xF6),
                    accentKeyTextColor = Color.rgb(0x11, 0x1A, 0x2B),
                    keyBorderTopColor = Color.argb(56, 0xFF, 0xFF, 0xFF),
                    keyBorderOuterColor = Color.argb(28, 0xFF, 0xFF, 0xFF),
                    keyShadowColor = Color.argb(92, 0x00, 0x00, 0x00),
                    textColor = Color.rgb(0xE8, 0xEA, 0xED),
                    secondaryTextColor = Color.argb(176, 0xBD, 0xC1, 0xC6),
                    popupBgColor = Color.argb(240, 0x35, 0x38, 0x3C),
                    popupBorderColor = Color.argb(72, 0xFF, 0xFF, 0xFF),
                    popupTextColor = Color.rgb(0xE8, 0xEA, 0xED),
                    stripBgColor = Color.argb(192, 0x1B, 0x1C, 0x1E),
                    stripBadgeBgColor = Color.argb(196, 0x2D, 0x2F, 0x31),
                    stripBadgeTextColor = Color.rgb(0x8A, 0xB4, 0xF8),
                    keyCornerRadiusDp = 6f
                )
            } else {
                KeyboardTheme(
                    isDark = true,
                    isGlassBlurActive = false,
                    backgroundColor = Color.argb(245, 0x1B, 0x1C, 0x1E),
                    backgroundSheenTop = Color.argb(26, 0xFF, 0xFF, 0xFF),
                    backgroundSheenBottom = Color.argb(24, 0x00, 0x00, 0x00),
                    topDividerColor = Color.argb(40, 0xFF, 0xFF, 0xFF),
                    keyBgColor = Color.rgb(0x2D, 0x2F, 0x31),
                    keyBgHighlightColor = Color.rgb(0x36, 0x38, 0x3B),
                    keyPressedColor = Color.rgb(0x45, 0x48, 0x4C),
                    funcKeyBgColor = Color.rgb(0x23, 0x25, 0x27),
                    funcKeyBgHighlightColor = Color.rgb(0x2C, 0x2E, 0x31),
                    funcKeyPressedColor = Color.rgb(0x39, 0x3C, 0x40),
                    accentKeyBgColor = Color.rgb(0x8A, 0xB4, 0xF8),
                    accentKeyPressedColor = Color.rgb(0x66, 0x9D, 0xF6),
                    accentKeyTextColor = Color.rgb(0x11, 0x1A, 0x2B),
                    keyBorderTopColor = Color.argb(40, 0xFF, 0xFF, 0xFF),
                    keyBorderOuterColor = Color.argb(18, 0xFF, 0xFF, 0xFF),
                    keyShadowColor = Color.argb(104, 0x00, 0x00, 0x00),
                    textColor = Color.rgb(0xE8, 0xEA, 0xED),
                    secondaryTextColor = Color.rgb(0x9A, 0xA0, 0xA6),
                    popupBgColor = Color.argb(248, 0x35, 0x38, 0x3C),
                    popupBorderColor = Color.argb(54, 0xFF, 0xFF, 0xFF),
                    popupTextColor = Color.rgb(0xE8, 0xEA, 0xED),
                    stripBgColor = Color.argb(246, 0x1B, 0x1C, 0x1E),
                    stripBadgeBgColor = Color.rgb(0x2D, 0x2F, 0x31),
                    stripBadgeTextColor = Color.rgb(0x8A, 0xB4, 0xF8),
                    keyCornerRadiusDp = 6f
                )
            }
        }

        fun fromConfiguration(
            configuration: Configuration,
            glassBlurActive: Boolean = false
        ): KeyboardTheme {
            val isNight = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            return if (isNight) dark(glassBlurActive) else light(glassBlurActive)
        }
    }
}
