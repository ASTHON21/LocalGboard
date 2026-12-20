// File: app/src/main/java/com/localime/app/engine/PinyinSyllableTable.kt
package com.localime.app.engine

import com.localime.app.data.DictSanitizer

object PinyinSyllableTable {

    val VALID_INITIALS: Set<String> = setOf(
        "b", "p", "m", "f",
        "d", "t", "n", "l",
        "g", "k", "h",
        "j", "q", "x",
        "zh", "ch", "sh", "r",
        "z", "c", "s",
        "y", "w"
    )

    // Complete standard Mandarin toneless syllables (410+ entries, a..zuo + keyboard v-forms)
    val VALID_SYLLABLES: Set<String> = setOf(
        // a
        "a", "ai", "an", "ang", "ao",
        // b
        "ba", "bai", "ban", "bang", "bao", "bei", "ben", "beng", "bi", "bian", "biao", "bie", "bin", "bing", "bo", "bu",
        // c
        "ca", "cai", "can", "cang", "cao", "ce", "cei", "cen", "ceng",
        "cha", "chai", "chan", "chang", "chao", "che", "chen", "cheng", "chi", "chong", "chou", "chu", "chua", "chuai", "chuan", "chuang", "chui", "chun", "chuo",
        "ci", "cong", "cou", "cu", "cuan", "cui", "cun", "cuo",
        // d
        "da", "dai", "dan", "dang", "dao", "de", "dei", "den", "deng", "di", "dia", "dian", "diao", "die", "ding", "diu", "dong", "dou", "du", "duan", "dui", "dun", "duo",
        // e
        "e", "ei", "en", "eng", "er",
        // f
        "fa", "fan", "fang", "fei", "fen", "feng", "fiao", "fo", "fou", "fu",
        // g
        "ga", "gai", "gan", "gang", "gao", "ge", "gei", "gen", "geng", "gong", "gou", "gu", "gua", "guai", "guan", "guang", "gui", "gun", "guo",
        // h
        "ha", "hai", "han", "hang", "hao", "he", "hei", "hen", "heng", "hm", "hng", "hong", "hou", "hu", "hua", "huai", "huan", "huang", "hui", "hun", "huo",
        // j
        "ji", "jia", "jian", "jiang", "jiao", "jie", "jin", "jing", "jiong", "jiu", "ju", "juan", "jue", "jun",
        // k
        "ka", "kai", "kan", "kang", "kao", "ke", "kei", "ken", "keng", "kong", "kou", "ku", "kua", "kuai", "kuan", "kuang", "kui", "kun", "kuo",
        // l
        "la", "lai", "lan", "lang", "lao", "le", "lei", "leng", "li", "lia", "lian", "liang", "liao", "lie", "lin", "ling", "liu", "lo", "long", "lou", "lu", "luan", "lue", "lun", "luo", "lv", "lve",
        // m
        "m", "ma", "mai", "man", "mang", "mao", "me", "mei", "men", "meng", "mi", "mian", "miao", "mie", "min", "ming", "miu", "mo", "mou", "mu",
        // n
        "n", "na", "nai", "nan", "nang", "nao", "ne", "nei", "nen", "neng", "ng", "ni", "nian", "niang", "niao", "nie", "nin", "ning", "niu", "nong", "nou", "nu", "nuan", "nue", "nuo", "nv", "nve",
        // o
        "o", "ou",
        // p
        "pa", "pai", "pan", "pang", "pao", "pei", "pen", "peng", "pi", "pian", "piao", "pie", "pin", "ping", "po", "pou", "pu",
        // q
        "qi", "qia", "qian", "qiang", "qiao", "qie", "qin", "qing", "qiong", "qiu", "qu", "quan", "que", "qun",
        // r
        "ran", "rang", "rao", "re", "ren", "reng", "ri", "rong", "rou", "ru", "rua", "ruan", "rui", "run", "ruo",
        // s
        "sa", "sai", "san", "sang", "sao", "se", "sei", "sen", "seng",
        "sha", "shai", "shan", "shang", "shao", "she", "shei", "shen", "sheng", "shi", "shou", "shu", "shua", "shuai", "shuan", "shuang", "shui", "shun", "shuo",
        "si", "song", "sou", "su", "suan", "sui", "sun", "suo",
        // t
        "ta", "tai", "tan", "tang", "tao", "te", "tei", "teng", "ti", "tian", "tiao", "tie", "ting", "tong", "tou", "tu", "tuan", "tui", "tun", "tuo",
        // w
        "wa", "wai", "wan", "wang", "wei", "wen", "weng", "wo", "wu",
        // x
        "xi", "xia", "xian", "xiang", "xiao", "xie", "xin", "xing", "xiong", "xiu", "xu", "xuan", "xue", "xun",
        // y
        "ya", "yan", "yang", "yao", "ye", "yi", "yin", "ying", "yo", "yong", "you", "yu", "yuan", "yue", "yun",
        // z
        "za", "zai", "zan", "zang", "zao", "ze", "zei", "zen", "zeng",
        "zha", "zhai", "zhan", "zhang", "zhao", "zhe", "zhei", "zhen", "zheng", "zhi", "zhong", "zhou", "zhu", "zhua", "zhuai", "zhuan", "zhuang", "zhui", "zhun", "zhuo",
        "zi", "zong", "zou", "zu", "zuan", "zui", "zun", "zuo"
    )

    // Precomputed prefixes of valid syllables for fast trailing incomplete syllable matching
    val VALID_PREFIXES: Set<String> = buildSet {
        for (syllable in VALID_SYLLABLES) {
            for (len in 1 until syllable.length) {
                add(syllable.substring(0, len))
            }
        }
    }

    val MAX_SYLLABLE_LENGTH: Int = VALID_SYLLABLES.maxOf { it.length }

    fun isFullSyllable(token: String): Boolean = token in VALID_SYLLABLES

    fun isInitial(token: String): Boolean = token in VALID_INITIALS

    fun isValidPrefix(token: String): Boolean = token in VALID_PREFIXES || token in VALID_SYLLABLES
}

object PinyinSplitter {

    private const val MAX_PATHS = 8
    private const val MAX_PATHS_PER_NODE = 6

    private data class SplitPath(
        val tokens: List<String>,
        val score: Int
    )

    /**
     * Dynamic-programming pinyin splitter supporting:
     * - Full syllable segmentation with ambiguity (e.g. "xian" -> ["xian"], ["xi", "an"])
     * - Multi-syllable continuous streams (e.g. "nihao" -> ["ni", "hao"])
     * - Initial abbreviations (e.g. "nh" -> ["n", "h"])
     * - Incomplete trailing syllables (e.g. "zhongg" -> ["zhong", "g"])
     */
    fun split(rawInput: String): List<List<String>> {
        val input = DictSanitizer.normalizeRawPinyinInput(rawInput)
        if (input.isEmpty()) return emptyList()

        val n = input.length
        val dp = Array<ArrayList<SplitPath>>(n + 1) { ArrayList() }
        dp[0].add(SplitPath(emptyList(), 0))

        for (i in 0 until n) {
            val currentPaths = dp[i]
            if (currentPaths.isEmpty()) continue

            val maxLen = minOf(PinyinSyllableTable.MAX_SYLLABLE_LENGTH, n - i)
            for (len in maxLen downTo 1) {
                val end = i + len
                val segment = input.substring(i, end)

                val tokenScore = scoreSegment(segment, isAtEnd = end == n)
                if (tokenScore == INVALID_SCORE) continue

                val targetBucket = dp[end]
                for (path in currentPaths) {
                    val nextTokens = ArrayList<String>(path.tokens.size + 1)
                    nextTokens.addAll(path.tokens)
                    nextTokens.add(segment)
                    // Lower score is better; prefer fewer segments and complete syllables
                    targetBucket.add(SplitPath(nextTokens, path.score + tokenScore))
                }

                if (targetBucket.size > MAX_PATHS_PER_NODE * 2) {
                    targetBucket.sortBy { it.score }
                    while (targetBucket.size > MAX_PATHS_PER_NODE) {
                        targetBucket.removeAt(targetBucket.lastIndex)
                    }
                }
            }
        }

        val finalBucket = dp[n]
        if (finalBucket.isNotEmpty()) {
            val deduped = LinkedHashMap<String, SplitPath>()
            finalBucket.sortBy { it.score }
            for (path in finalBucket) {
                val key = path.tokens.joinToString("'")
                val existing = deduped[key]
                if (existing == null || path.score < existing.score) {
                    deduped[key] = path
                }
                if (deduped.size >= MAX_PATHS) break
            }
            return deduped.values.map { it.tokens }
        }

        // Graceful fallback for unusual sequences: greedy longest prefix/syllable segmentation
        return listOf(greedyFallbackSplit(input))
    }

    private fun scoreSegment(segment: String, isAtEnd: Boolean): Int {
        val isSyllable = PinyinSyllableTable.isFullSyllable(segment)
        val isInitial = PinyinSyllableTable.isInitial(segment)
        val isPrefix = PinyinSyllableTable.isValidPrefix(segment)

        return when {
            isSyllable && segment.length >= 2 -> 10 - segment.length // Strongly prefer longer valid syllables
            isSyllable && segment.length == 1 -> {
                // Single-vowel syllables (a/o/e) are valid anywhere, single-letter n/m valid with slight penalty
                if (segment == "a" || segment == "o" || segment == "e") 14 else 22
            }
            isInitial -> {
                // Allow initial abbreviations ("nh", "zhongg") with higher cost than full syllables
                if (isAtEnd) 18 else 26
            }
            isAtEnd && isPrefix -> 20 // Trailing incomplete syllable (e.g. "zh", "sho")
            else -> INVALID_SCORE
        }
    }

    private fun greedyFallbackSplit(input: String): List<String> {
        val tokens = ArrayList<String>()
        var idx = 0
        while (idx < input.length) {
            var matched = 0
            val maxLen = minOf(PinyinSyllableTable.MAX_SYLLABLE_LENGTH, input.length - idx)
            for (len in maxLen downTo 1) {
                val seg = input.substring(idx, idx + len)
                if (PinyinSyllableTable.isFullSyllable(seg) ||
                    (idx + len == input.length && PinyinSyllableTable.isValidPrefix(seg))
                ) {
                    matched = len
                    break
                }
            }
            if (matched == 0) matched = 1
            tokens.add(input.substring(idx, idx + matched))
            idx += matched
        }
        return tokens
    }

    private const val INVALID_SCORE = Int.MIN_VALUE
}
