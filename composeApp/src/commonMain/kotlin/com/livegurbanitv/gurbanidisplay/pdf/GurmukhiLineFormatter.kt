package com.livegurbanitv.gurbanidisplay.pdf

object GurmukhiLineFormatter {

    /**
     * Formats Gurbani text into clean display pangtis:
     * 1. Breaks line immediately after ॥ (or ।।).
     * 2. If ॥ is followed by Gurmukhi/ASCII digits and another ॥ (e.g. ॥੧॥ or ॥੧॥੨॥),
     *    keeps the number and closing ॥ attached to that line before breaking.
     * 3. If any segment exceeds 15 words without encountering ॥, breaks at 15 words.
     */
    fun segmentIntoPangtis(rawParagraph: String): List<String> {
        val normalized = rawParagraph
            .replace("।।", "॥")
            .replace(Regex("\\s+"), " ")
            .trim()
        if (normalized.isEmpty()) return emptyList()

        val dandaBlockRegex = Regex("(.+?॥(?:\\s*[੦-੯0-9]+\\s*॥)*)")
        val rawSegments = mutableListOf<String>()
        var lastIndex = 0

        for (match in dandaBlockRegex.findAll(normalized)) {
            val seg = match.value.trim()
            if (seg.isNotEmpty()) {
                rawSegments.add(seg)
            }
            lastIndex = match.range.last + 1
        }

        if (lastIndex < normalized.length) {
            val remainder = normalized.substring(lastIndex).trim()
            if (remainder.isNotEmpty()) {
                rawSegments.add(remainder)
            }
        }

        val finalLines = mutableListOf<String>()
        for (segment in rawSegments) {
            val words = segment.split(" ").filter { it.isNotEmpty() }
            if (words.size <= 15) {
                finalLines.add(words.joinToString(" "))
            } else {
                var idx = 0
                while (idx < words.size) {
                    val end = minOf(idx + 15, words.size)
                    finalLines.add(words.subList(idx, end).joinToString(" "))
                    idx = end
                }
            }
        }
        return finalLines
    }
}
