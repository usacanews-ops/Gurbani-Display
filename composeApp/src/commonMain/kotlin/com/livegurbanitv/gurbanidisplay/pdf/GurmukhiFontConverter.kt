package com.livegurbanitv.gurbanidisplay.pdf

/**
 * Accurate Legacy Gurmukhi Font (AnmolLipi, GurbaniAkhar, DrChatrikWeb, Satluj)
 * to Unicode Gurmukhi converter with proper matra, vowel-carrier, conjunct, and Sihari reordering.
 */
object GurmukhiFontConverter {

    private val consonantMap = mapOf(
        's' to 'ਸ', 'h' to 'ਹ',
        'k' to 'ਕ', 'K' to 'ਖ', 'g' to 'ਗ', 'G' to 'ਘ', '|' to 'ਙ',
        'c' to 'ਚ', 'C' to 'ਛ', 'j' to 'ਜ', 'J' to 'ਝ', '\\' to 'ਞ',
        't' to 'ਟ', 'T' to 'ਠ', 'f' to 'ਡ', 'F' to 'ਢ', 'x' to 'ਣ',
        'q' to 'ਤ', 'Q' to 'ਥ', 'd' to 'ਦ', 'D' to 'ਧ', 'n' to 'ਨ',
        'p' to 'ਪ', 'P' to 'ਫ', 'b' to 'ਬ', 'B' to 'ਭ', 'm' to 'ਮ',
        'X' to 'ਯ', 'r' to 'ਰ', 'l' to 'ਲ', 'v' to 'ਵ', 'V' to 'ੜ',
        'S' to 'ਸ਼', 'z' to 'ਜ਼', 'Z' to 'ਗ਼', '^' to 'ਖ਼', '&' to 'ਫ਼', 'L' to 'ਲ਼'
    )

    private val matraMap = mapOf(
        'w' to "ਾ",
        'W' to "ਾਂ",
        'I' to "ੀ",
        'u' to "ੁ",
        'U' to "ੂ",
        'y' to "ੇ",
        'Y' to "ੈ",
        'o' to "ੋ",
        'O' to "ੌ",
        'M' to "ੰ",
        'N' to "ਂ",
        'µ' to "ੰ",
        'ˆ' to "ਂ",
        '~' to "ੱ",
        '`' to "ੱ",
        'R' to "੍ਰ",
        'H' to "੍ਹ",
        'Í' to "੍ਵ",
        'ç' to "੍ਚ",
        '†' to "੍ਟ",
        'œ' to "੍ਤ",
        '˜' to "੍ਨ",
        '@' to "੍"
    )

    private val digitAndSymbolMap = mapOf(
        '0' to '੦', '1' to '੧', '2' to '੨', '3' to '੩', '4' to '੪',
        '5' to '੫', '6' to '੬', '7' to '੭', '8' to '੮', '9' to '੯',
        '[' to '।', ']' to '॥', '<' to 'ੴ'
    )

    fun ensureUnicodeGurmukhi(rawText: String): String {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return trimmed

        // Already Unicode Gurmukhi
        val gurmukhiCount = trimmed.count { it in '\u0A00'..'\u0A7F' }
        if (gurmukhiCount >= trimmed.length / 4) {
            return trimmed
        }

        if (!looksLikeLegacyGurbaniFont(trimmed)) {
            return trimmed
        }

        // Step 1: Normalize multi-character vowel carriers & sacred symbols first
        var s = trimmed
            .replace("<>", "ੴ")
            .replace(">", "")
            .replace("]]", "॥")
            .replace("Aw", "ਆ")
            .replace("AW", "ਆਂ")
            .replace("AY", "ਐ")
            .replace("AO", "ਔ")
            .replace("ie", "ਇ")
            .replace("eI", "ਈ")
            .replace("ey", "ਏ")
            .replace("au", "ਉ")
            .replace("aU", "ਊ")
            .replace("E", "ਓ")
            .replace("a", "ੳ")
            .replace("A", "ਅ")
            .replace("e", "ੲ")

        // Step 2: Handle Sihari ('i') placed BEFORE consonant (and optional pairi R/H conjunct)
        val out = StringBuilder(s.length + 16)
        var i = 0
        while (i < s.length) {
            val ch = s[i]

            if (ch == 'i' && i + 1 < s.length) {
                val next1 = s[i + 1]
                val baseConsonant = consonantMap[next1]
                if (baseConsonant != null) {
                    out.append(baseConsonant)
                    // Check if followed by pairi conjunct (e.g., ipR -> ਪ੍ਰਿ, ikR -> ਕ੍ਰਿ)
                    if (i + 2 < s.length && (s[i + 2] == 'R' || s[i + 2] == 'H' || s[i + 2] == 'Í')) {
                        out.append(matraMap[s[i + 2]])
                        out.append('ਿ')
                        i += 3
                        continue
                    }
                    out.append('ਿ')
                    i += 2
                    continue
                }
            }

            // Step 3: Map consonants, matras, and digits
            when {
                consonantMap.containsKey(ch) -> out.append(consonantMap[ch])
                matraMap.containsKey(ch) -> out.append(matraMap[ch])
                digitAndSymbolMap.containsKey(ch) -> out.append(digitAndSymbolMap[ch])
                else -> out.append(ch)
            }
            i++
        }

        // Step 4: Fix visual matra ordering edge cases (e.g. nasalization before vowel matra)
        return out.toString()
            .replace("ੰਾ", "ਾਂ")
            .replace("ਂਾ", "ਾਂ")
            .replace("ੰੀ", "ੀਂ")
            .replace("ਂੀ", "ੀਂ")
            .replace("ੰੇ", "ੇਂ")
            .replace("ਂੇ", "ੇਂ")
            .replace("ੰੈ", "ੈਂ")
            .replace("ਂੈ", "ੈਂ")
            .replace("ੰੋ", "ੋਂ")
            .replace("ਂੋ", "ੋਂ")
            .replace("ੰੌ", "ੌਂ")
            .replace("ਂੌ", "ੌਂ")
    }

    private fun looksLikeLegacyGurbaniFont(text: String): Boolean {
        val markers = listOf(
            "siq", "nwmu", "krqw", "purKu", "gur", "pRswid", "mhlw",
            "rwgu", "sloku", "pauVI", "rhwau", "<>", "]]", "Awsw", "isRI",
            "hir", "pRB", "nwnk", "AMg", "sbdu", "kIrqnu"
        )
        return markers.any { text.contains(it) } ||
            text.any { it in listOf('<', ']', '^', '~', '|', 'µ', 'Í') }
    }
}
