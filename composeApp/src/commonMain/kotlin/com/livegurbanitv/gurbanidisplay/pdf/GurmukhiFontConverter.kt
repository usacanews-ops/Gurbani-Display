package com.livegurbanitv.gurbanidisplay.pdf

/**
 * Automatically detects legacy 8-bit Gurmukhi PDF encodings (AnmolLipi, GurbaniAkhar,
 * DrChatrikWeb, Satluj) and converts them into standard Unicode Gurmukhi.
 */
object GurmukhiFontConverter {

    private val legacyMap = mapOf(
        // Consonants
        'a' to "ੳ", 'A' to "ਅ", 'e' to "ੲ", 's' to "ਸ", 'h' to "ਹ",
        'k' to "ਕ", 'K' to "ਖ", 'g' to "ਗ", 'G' to "ਘ", '|' to "ਙ",
        'c' to "ਚ", 'C' to "ਛ", 'j' to "ਜ", 'J' to "ਝ", '\\' to "ਞ",
        't' to "ਟ", 'T' to "ਠ", 'f' to "ਡ", 'F' to "ਢ", 'x' to "ਣ",
        'q' to "ਤ", 'Q' to "ਥ", 'd' to "ਦ", 'D' to "ਧ", 'n' to "ਨ",
        'p' to "ਪ", 'P' to "ਫ", 'b' to "ਬ", 'B' to "ਭ", 'm' to "ਮ",
        'X' to "ਯ", 'r' to "ਰ", 'l' to "ਲ", 'v' to "ਵ", 'V' to "ੜ",
        'S' to "ਸ਼", 'z' to "ਜ਼", 'Z' to "ਗ਼", '^' to "ਖ਼", '&' to "ਫ਼", 'L' to "ਲ਼",

        // Matras & Signs
        'w' to "ਾ", 'i' to "ਿ", 'I' to "ੀ", 'u' to "ੁ", 'U' to "ੂ",
        'y' to "ੇ", 'Y' to "ੈ", 'o' to "ੋ", 'O' to "ੌ",
        'M' to "ੰ", 'N' to "ਂ", '~' to "ੱ", '`' to "ੱ", '@' to "੍",
        'R' to "੍ਰ", 'H' to "੍ਹ", 'W' to "ਾਂ", 'E' to "ੋ",

        // Sacred Symbols & Punctuation
        '<' to "ੴ", '>' to "", '[' to "।", ']' to "॥",
        '0' to "੦", '1' to "੧", '2' to "੨", '3' to "੩", '4' to "੪",
        '5' to "੫", '6' to "੬", '7' to "੭", '8' to "੮", '9' to "੯"
    )

    private val compoundReplacements = listOf(
        "<> " to "ੴ ",
        "<>" to "ੴ",
        "Aw" to "ਆ",
        "AY" to "ਐ",
        "AO" to "ਔ",
        "ie" to "ਇ",
        "eI" to "ਈ",
        "ey" to "ਏ",
        "au" to "ਉ",
        "aU" to "ਊ",
        "E" to "ਓ",
        "]]" to "॥",
        "[" to "।"
    )

    /**
     * Converts extracted PDF text to Gurmukhi Unicode if it uses legacy Gurbani ASCII fonts.
     */
    fun ensureUnicodeGurmukhi(rawText: String): String {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return trimmed

        // Already contains Gurmukhi Unicode block (U+0A00..U+0A7F)
        val gurmukhiCount = trimmed.count { it in '\u0A00'..'\u0A7F' }
        if (gurmukhiCount >= trimmed.length / 4) {
            return trimmed
        }

        // Heuristic: Detect legacy Gurbani font signatures (e.g., "siq", "nwmu", "gur", "mhlw", "<>", "]]")
        if (!looksLikeLegacyGurbaniFont(trimmed)) {
            return trimmed
        }

        var working = trimmed
        for ((src, dst) in compoundReplacements) {
            working = working.replace(src, dst)
        }

        val out = StringBuilder(working.length)
        var i = 0
        while (i < working.length) {
            val ch = working[i]
            // In legacy fonts, Sihari ('i') is typed BEFORE the consonant, but in Unicode it goes AFTER
            if (ch == 'i' && i + 1 < working.length) {
                val nextConsonant = legacyMap[working[i + 1]]
                if (nextConsonant != null) {
                    out.append(nextConsonant).append('ਿ')
                    i += 2
                    continue
                }
            }
            out.append(legacyMap[ch] ?: ch)
            i++
        }
        return out.toString()
    }

    private fun looksLikeLegacyGurbaniFont(text: String): Boolean {
        val markers = listOf(
            "siq", "nwmu", "krqw", "purKu", "gur", "pRswid", "mhlw",
            "rwgu", "sloku", "pauVI", "rhwau", "<>", "]]", "Awsw", "isRI"
        )
        return markers.any { text.contains(it) } ||
            text.any { it in listOf('<', ']', '^', '~', '|') }
    }
}
