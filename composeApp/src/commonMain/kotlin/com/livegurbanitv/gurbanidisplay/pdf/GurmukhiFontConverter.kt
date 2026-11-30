package com.livegurbanitv.gurbanidisplay.pdf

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
        'w' to "ਾ", 'W' to "ਾਂ", 'I' to "ੀ", 'u' to "ੁ", 'U' to "ੂ",
        'y' to "ੇ", 'Y' to "ੈ", 'o' to "ੋ", 'O' to "ੌ",
        'M' to "ੰ", 'N' to "ਂ", 'µ' to "ੰ", 'ˆ' to "ਂ",
        '~' to "ੱ", '`' to "ੱ",
        'R' to "੍ਰ", 'H' to "੍ਹ", 'Í' to "੍ਵ", 'ç' to "੍ਚ",
        '†' to "੍ਟ", 'œ' to "੍ਤ", '˜' to "੍ਨ", '@' to "੍"
    )

    private val digitAndSymbolMap = mapOf(
        '0' to '੦', '1' to '੧', '2' to '੨', '3' to '੩', '4' to '੪',
        '5' to '੫', '6' to '੬', '7' to '੭', '8' to '੮', '9' to '੯',
        '[' to '।', ']' to '॥', '<' to 'ੴ'
    )

    fun ensureUnicodeGurmukhi(rawText: String): String {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return trimmed

        val gurmukhiCount = trimmed.count { it in '\u0A00'..'\u0A7F' }
        val isAlreadyUnicode = gurmukhiCount >= trimmed.length / 4

        val unicodeRaw = if (isAlreadyUnicode) {
            trimmed
        } else if (looksLikeLegacyGurbaniFont(trimmed)) {
            convertLegacyAsciiToUnicode(trimmed)
        } else {
            return trimmed
        }

        // CRITICAL: Repair visual-order Unicode Gurmukhi extracted by PDFBox
        return repairUnicodeGurmukhiOrdering(unicodeRaw)
    }

    private fun convertLegacyAsciiToUnicode(trimmed: String): String {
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

        val out = StringBuilder(s.length + 16)
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            if (ch == 'i' && i + 1 < s.length) {
                val baseConsonant = consonantMap[s[i + 1]]
                if (baseConsonant != null) {
                    out.append(baseConsonant)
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
            when {
                consonantMap.containsKey(ch) -> out.append(consonantMap[ch])
                matraMap.containsKey(ch) -> out.append(matraMap[ch])
                digitAndSymbolMap.containsKey(ch) -> out.append(digitAndSymbolMap[ch])
                else -> out.append(ch)
            }
            i++
        }
        return out.toString()
    }

    /**
     * Fixes visual-order Unicode Gurmukhi extracted from PDFs:
     * 1. Moves Sihari (ਿ) placed BEFORE a consonant (or consonant+halant+conjunct) to AFTER it.
     * 2. Combines decomposed vowel carriers (ਅ+ਾ -> ਆ, ੲ+ਿ -> ਇ, ੲ+ੀ -> ਈ, ੳ+ੁ -> ਉ, etc.).
     * 3. Ensures nasalization (ਂ/ੰ) follows dependent vowel matras.
     */
    fun repairUnicodeGurmukhiOrdering(text: String): String {
        var s = text
            // Remove stray spaces between consonants and dependent matras caused by PDF kerning
            .replace(Regex("\\s+([ਾਿੀੁੂੇੈੋੌੰਂੱ੍])"), "$1")
            // Recombine decomposed independent vowels
            .replace("ਅਾ", "ਆ")
            .replace("ਅੈ", "ਐ")
            .replace("ਅੌ", "ਔ")
            .replace("ੲਿ", "ਇ")
            .replace("ੲੀ", "ਈ")
            .replace("ੲੇ", "ਏ")
            .replace("ੳੁ", "ਉ")
            .replace("ੳੂ", "ਊ")
            .replace("ੳੋ", "ਓ")
            .replace("ਿੲ", "ਇ")

        // Move misplaced visual-order Sihari (U+0A3F) that appears BEFORE a Gurmukhi consonant
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            if (s[i] == '\u0A3F' && i + 1 < s.length && isGurmukhiConsonant(s[i + 1])) {
                val c1 = s[i + 1]
                // Check for conjunct consonant (e.g., ਿ + ਪ + ੍ + ਰ -> ਪ੍ਰਿ)
                if (i + 3 < s.length && s[i + 2] == '\u0A4D' && isGurmukhiConsonant(s[i + 3])) {
                    sb.append(c1).append('\u0A4D').append(s[i + 3]).append('\u0A3F')
                    i += 4
                } else {
                    sb.append(c1).append('\u0A3F')
                    i += 2
                }
            } else {
                sb.append(s[i])
                i++
            }
        }

        return sb.toString()
            .replace("ੰਾ", "ਾਂ").replace("ਂਾ", "ਾਂ")
            .replace("ੰੀ", "ੀਂ").replace("ਂੀ", "ੀਂ")
            .replace("ੰੇ", "ੇਂ").replace("ਂੇ", "ੇਂ")
            .replace("ੰੈ", "ੈਂ").replace("ਂੈ", "ੈਂ")
            .replace("ੰੋ", "ੋਂ").replace("ਂੋ", "ੋਂ")
            .replace("ੰੌ", "ੌਂ").replace("ਂੌ", "ੌਂ")
    }

    private fun isGurmukhiConsonant(ch: Char): Boolean {
        return (ch in '\u0A15'..'\u0A39') || (ch in '\u0A59'..'\u0A5E')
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
