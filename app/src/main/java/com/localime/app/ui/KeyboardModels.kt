// File: app/src/main/java/com/localime/app/ui/KeyboardModels.kt
package com.localime.app.ui

enum class KeyType {
    CHAR,
    SHIFT,
    BACKSPACE,
    MODE_SYMBOL,
    MODE_SYMBOL_MORE,
    LANG_SWITCH,
    SPACE,
    ENTER,
    COMMA,
    PERIOD
}

enum class ShiftState {
    OFF,
    SINGLE_CAPS,
    CAPS_LOCK
}

enum class KeyboardLayoutType {
    EN_QWERTY,
    ZH_PINYIN,
    SYMBOL_PAGE_1,
    SYMBOL_PAGE_2
}

data class KeySpec(
    val label: String,
    val secondaryLabel: String? = null,
    val code: Int = 0,
    val weight: Float = 1f,
    val type: KeyType = KeyType.CHAR
)

object KeyboardLayouts {

    private val enRow1 = listOf(
        KeySpec("q", "1", 'q'.code),
        KeySpec("w", "2", 'w'.code),
        KeySpec("e", "3", 'e'.code),
        KeySpec("r", "4", 'r'.code),
        KeySpec("t", "5", 't'.code),
        KeySpec("y", "6", 'y'.code),
        KeySpec("u", "7", 'u'.code),
        KeySpec("i", "8", 'i'.code),
        KeySpec("o", "9", 'o'.code),
        KeySpec("p", "0", 'p'.code)
    )

    private val enRow2 = listOf(
        KeySpec("a", null, 'a'.code),
        KeySpec("s", null, 's'.code),
        KeySpec("d", null, 'd'.code),
        KeySpec("f", null, 'f'.code),
        KeySpec("g", null, 'g'.code),
        KeySpec("h", null, 'h'.code),
        KeySpec("j", null, 'j'.code),
        KeySpec("k", null, 'k'.code),
        KeySpec("l", null, 'l'.code)
    )

    private val enRow3 = listOf(
        KeySpec("⇧", null, -1, weight = 1.5f, type = KeyType.SHIFT),
        KeySpec("z", null, 'z'.code),
        KeySpec("x", null, 'x'.code),
        KeySpec("c", null, 'c'.code),
        KeySpec("v", null, 'v'.code),
        KeySpec("b", null, 'b'.code),
        KeySpec("n", null, 'n'.code),
        KeySpec("m", null, 'm'.code),
        KeySpec("⌫", null, -5, weight = 1.5f, type = KeyType.BACKSPACE)
    )

    private val enRow4 = listOf(
        KeySpec("?123", null, -2, weight = 1.5f, type = KeyType.MODE_SYMBOL),
        KeySpec(",", null, ','.code, weight = 0.9f, type = KeyType.COMMA),
        KeySpec("EN", null, -10, weight = 1.0f, type = KeyType.LANG_SWITCH),
        KeySpec("English", null, ' '.code, weight = 4.2f, type = KeyType.SPACE),
        KeySpec(".", null, '.'.code, weight = 0.9f, type = KeyType.PERIOD),
        KeySpec("↵", null, -4, weight = 1.5f, type = KeyType.ENTER)
    )

    private val zhRow4 = listOf(
        KeySpec("?123", null, -2, weight = 1.5f, type = KeyType.MODE_SYMBOL),
        KeySpec("，", ",", '，'.code, weight = 0.9f, type = KeyType.COMMA),
        KeySpec("中", null, -10, weight = 1.0f, type = KeyType.LANG_SWITCH),
        KeySpec("拼音", null, ' '.code, weight = 4.2f, type = KeyType.SPACE),
        KeySpec("。", ".", '。'.code, weight = 0.9f, type = KeyType.PERIOD),
        KeySpec("↵", null, -4, weight = 1.5f, type = KeyType.ENTER)
    )

    private val symbol1Row1 = listOf(
        KeySpec("1", null, '1'.code),
        KeySpec("2", null, '2'.code),
        KeySpec("3", null, '3'.code),
        KeySpec("4", null, '4'.code),
        KeySpec("5", null, '5'.code),
        KeySpec("6", null, '6'.code),
        KeySpec("7", null, '7'.code),
        KeySpec("8", null, '8'.code),
        KeySpec("9", null, '9'.code),
        KeySpec("0", null, '0'.code)
    )

    private val symbol1Row2 = listOf(
        KeySpec("@", null, '@'.code),
        KeySpec("#", null, '#'.code),
        KeySpec("¥", "$", '¥'.code),
        KeySpec("_", null, '_'.code),
        KeySpec("&", null, '&'.code),
        KeySpec("-", null, '-'.code),
        KeySpec("+", null, '+'.code),
        KeySpec("(", "（", '('.code),
        KeySpec(")", "）", ')'.code),
        KeySpec("/", null, '/'.code)
    )

    private val symbol1Row3 = listOf(
        KeySpec("=\\<", null, -3, weight = 1.5f, type = KeyType.MODE_SYMBOL_MORE),
        KeySpec("*", null, '*'.code),
        KeySpec("\"", "“", '"'.code),
        KeySpec("'", "”", '\''.code),
        KeySpec(":", "：", ':'.code),
        KeySpec(";", "；", ';'.code),
        KeySpec("!", "！", '!'.code),
        KeySpec("?", "？", '?'.code),
        KeySpec("⌫", null, -5, weight = 1.5f, type = KeyType.BACKSPACE)
    )

    private val symbol1Row4 = listOf(
        KeySpec("ABC", null, -2, weight = 1.5f, type = KeyType.MODE_SYMBOL),
        KeySpec("，", ",", '，'.code, weight = 0.9f, type = KeyType.COMMA),
        KeySpec("中/EN", null, -10, weight = 1.0f, type = KeyType.LANG_SWITCH),
        KeySpec("空格", null, ' '.code, weight = 4.2f, type = KeyType.SPACE),
        KeySpec("。", ".", '。'.code, weight = 0.9f, type = KeyType.PERIOD),
        KeySpec("↵", null, -4, weight = 1.5f, type = KeyType.ENTER)
    )

    private val symbol2Row1 = listOf(
        KeySpec("±", null, '±'.code),
        KeySpec("×", null, '×'.code),
        KeySpec("÷", null, '÷'.code),
        KeySpec("=", null, '='.code),
        KeySpec("≠", null, '≠'.code),
        KeySpec("≤", null, '≤'.code),
        KeySpec("≥", null, '≥'.code),
        KeySpec("√", null, '√'.code),
        KeySpec("π", null, 'π'.code),
        KeySpec("∞", null, '∞'.code)
    )

    private val symbol2Row2 = listOf(
        KeySpec("€", null, '€'.code),
        KeySpec("£", null, '£'.code),
        KeySpec("$", null, '$'.code),
        KeySpec("¢", null, '¢'.code),
        KeySpec("^", null, '^'.code),
        KeySpec("°", null, '°'.code),
        KeySpec("~", null, '~'.code),
        KeySpec("{", null, '{'.code),
        KeySpec("}", null, '}'.code),
        KeySpec("|", null, '|'.code)
    )

    private val symbol2Row3 = listOf(
        KeySpec("?123", null, -2, weight = 1.5f, type = KeyType.MODE_SYMBOL),
        KeySpec("%", null, '%'.code),
        KeySpec("《", "<", '《'.code),
        KeySpec("》", ">", '》'.code),
        KeySpec("【", "[", '【'.code),
        KeySpec("】", "]", '】'.code),
        KeySpec("、", "\\", '、'.code),
        KeySpec("…", null, '…'.code),
        KeySpec("⌫", null, -5, weight = 1.5f, type = KeyType.BACKSPACE)
    )

    private val symbol2Row4 = listOf(
        KeySpec("ABC", null, -2, weight = 1.5f, type = KeyType.MODE_SYMBOL),
        KeySpec("<", null, '<'.code, weight = 0.9f, type = KeyType.COMMA),
        KeySpec("中/EN", null, -10, weight = 1.0f, type = KeyType.LANG_SWITCH),
        KeySpec("空格", null, ' '.code, weight = 4.2f, type = KeyType.SPACE),
        KeySpec(">", null, '>'.code, weight = 0.9f, type = KeyType.PERIOD),
        KeySpec("↵", null, -4, weight = 1.5f, type = KeyType.ENTER)
    )

    private val enQwertyLayout: List<List<KeySpec>> = listOf(enRow1, enRow2, enRow3, enRow4)
    private val zhPinyinLayout: List<List<KeySpec>> = listOf(enRow1, enRow2, enRow3, zhRow4)
    private val symbolPage1Layout: List<List<KeySpec>> = listOf(
        symbol1Row1,
        symbol1Row2,
        symbol1Row3,
        symbol1Row4
    )
    private val symbolPage2Layout: List<List<KeySpec>> = listOf(
        symbol2Row1,
        symbol2Row2,
        symbol2Row3,
        symbol2Row4
    )

    fun getLayout(type: KeyboardLayoutType): List<List<KeySpec>> = when (type) {
        KeyboardLayoutType.EN_QWERTY -> enQwertyLayout
        KeyboardLayoutType.ZH_PINYIN -> zhPinyinLayout
        KeyboardLayoutType.SYMBOL_PAGE_1 -> symbolPage1Layout
        KeyboardLayoutType.SYMBOL_PAGE_2 -> symbolPage2Layout
    }
}
