// File: app/src/main/java/com/localime/app/engine/OpenCcConverter.kt
package com.localime.app.engine

import com.localime.app.data.ImeDatabaseHelper

/**
 * Simplified-to-Traditional Chinese converter powered by OpenCC dictionary mappings
 * loaded from [ImeDatabaseHelper] using Maximum Forward Matching (up to 6 chars).
 */
class OpenCcConverter(
    private val dbHelper: ImeDatabaseHelper
) {
    @Volatile
    private var s2tMap: Map<String, String> = emptyMap()

    @Volatile
    private var isLoaded: Boolean = false

    fun reload() {
        s2tMap = dbHelper.loadOpenCcS2tMap()
        isLoaded = true
    }

    private fun ensureLoaded() {
        if (!isLoaded) {
            synchronized(this) {
                if (!isLoaded) {
                    s2tMap = dbHelper.loadOpenCcS2tMap()
                    isLoaded = true
                }
            }
        }
    }

    fun convertToTraditional(text: String): String {
        if (text.isEmpty()) return text
        ensureLoaded()
        val map = s2tMap
        if (map.isEmpty()) return text

        val n = text.length
        val result = StringBuilder(n)
        var i = 0
        while (i < n) {
            var matched = false
            val maxLen = minOf(MAX_PHRASE_LEN, n - i)
            for (len in maxLen downTo 1) {
                val segment = text.substring(i, i + len)
                val converted = map[segment]
                if (converted != null) {
                    result.append(converted)
                    i += len
                    matched = true
                    break
                }
            }
            if (!matched) {
                result.append(text[i])
                i++
            }
        }
        return result.toString()
    }

    companion object {
        const val MAX_PHRASE_LEN = 6
    }
}
