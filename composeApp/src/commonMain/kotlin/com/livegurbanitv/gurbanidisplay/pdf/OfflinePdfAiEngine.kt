package com.livegurbanitv.gurbanidisplay.pdf

import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine

class OfflinePdfAiEngine {

    private val indexedLines = ArrayList<PdfIndexedLine>(16384)
    private val invertedIndex = HashMap<String, MutableList<Int>>(32768)

    fun clearIndex() {
        indexedLines.clear()
        invertedIndex.clear()
    }

    fun getIndexedCount(): Int = indexedLines.size

    fun getAllIndexedLines(): List<PdfIndexedLine> = indexedLines

    /**
     * Streams a single extracted PDF page, converts legacy Gurmukhi fonts to Unicode Punjabi,
     * and indexes it into a low-memory inverted index.
     */
    fun addSinglePage(docTitle: String, pageNumber: Int, rawPageText: String) {
        val lines = rawPageText.lines()
        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.length < 4) continue

            // Convert legacy AnmolLipi / GurbaniAkhar / Satluj text to true Gurmukhi Unicode
            val punjabiLine = GurmukhiFontConverter.ensureUnicodeGurmukhi(trimmed)

            val lineIndex = indexedLines.size
            indexedLines.add(
                PdfIndexedLine(
                    docTitle = docTitle,
                    pageNumber = pageNumber,
                    text = punjabiLine,
                    normalizedTokens = emptyList()
                )
            )

            val keys = extractSearchKeys(punjabiLine)
            for (key in keys) {
                val postings = invertedIndex.getOrPut(key) { ArrayList(4) }
                if (postings.isEmpty() || postings.last() != lineIndex) {
                    postings.add(lineIndex)
                }
            }
        }
    }

    fun indexDocumentPages(docTitle: String, pagesText: List<String>) {
        pagesText.forEachIndexed { idx, text ->
            addSinglePage(docTitle, idx + 1, text)
        }
    }

    fun semanticSearch(query: String, topK: Int = 25): List<Pair<PdfIndexedLine, Float>> {
        if (query.isBlank() || indexedLines.isEmpty()) return emptyList()

        // Allow searching in either Unicode Gurmukhi or legacy ASCII keys
        val normalizedQuery = GurmukhiFontConverter.ensureUnicodeGurmukhi(query)
        val queryKeys = extractSearchKeys(normalizedQuery)
        if (queryKeys.isEmpty()) return emptyList()

        val scores = HashMap<Int, Float>(256)
        for (key in queryKeys) {
            val postings = invertedIndex[key] ?: continue
            val weight = if (postings.size < 20) 2.5f else if (postings.size < 200) 1.5f else 1.0f
            for (lineId in postings) {
                scores[lineId] = (scores[lineId] ?: 0f) + weight
            }
        }

        val maxPossible = queryKeys.size * 2.5f
        return scores.entries
            .sortedByDescending { it.value }
            .take(topK)
            .map { (lineId, rawScore) ->
                val normalized = (rawScore / maxPossible).coerceIn(0.15f, 0.99f)
                indexedLines[lineId] to normalized
            }
    }

    private fun extractSearchKeys(text: String): Set<String> {
        val cleaned = GurbaniSearchEngine.normalizeGurmukhi(text.lowercase())
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
        if (cleaned.isEmpty()) return emptySet()

        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val keys = HashSet<String>(words.size * 2)
        val initials = StringBuilder()

        for (w in words) {
            keys.add("W:$w")
            if (w.length >= 3) {
                keys.add("P:${w.substring(0, 3)}")
            }
            initials.append(w[0])
        }
        if (initials.length >= 2) {
            keys.add("I:$initials")
        }
        return keys
    }
}
