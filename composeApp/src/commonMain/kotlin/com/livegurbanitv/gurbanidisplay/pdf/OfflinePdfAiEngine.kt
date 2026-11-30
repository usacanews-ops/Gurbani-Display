package com.livegurbanitv.gurbanidisplay.pdf

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import kotlin.math.max
import kotlin.math.min

class OfflinePdfAiEngine {

    private val indexedLines = ArrayList<PdfIndexedLine>(16384)
    private val invertedIndex = HashMap<String, MutableList<Int>>(32768)

    fun clearIndex() {
        indexedLines.clear()
        invertedIndex.clear()
    }

    fun getIndexedCount(): Int = indexedLines.size

    fun getAllIndexedLines(): List<PdfIndexedLine> = indexedLines

    fun addSinglePage(docTitle: String, pageNumber: Int, rawPageText: String) {
        val lines = rawPageText.lines()
        for (raw in lines) {
            val trimmed = raw.trim()
            if (trimmed.length < 4) continue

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

    /**
     * Builds a navigable Shabad sequence around the selected PDF line so
     * Previous, Main Shabad, and Next buttons step cleanly through the PDF.
     */
    fun buildShabadAroundPdfLine(target: PdfIndexedLine): Pair<Shabad, Long> {
        val centerIdx = indexedLines.indexOfFirst {
            it.docTitle == target.docTitle &&
                it.pageNumber == target.pageNumber &&
                it.text == target.text
        }.let { if (it >= 0) it else 0 }

        val startIdx = max(0, centerIdx - 15)
        val endIdx = min(indexedLines.lastIndex, centerIdx + 40)

        val windowLines = if (indexedLines.isEmpty()) {
            listOf(
                Pangti(
                    id = 900000L,
                    shabadId = 900000,
                    ang = target.pageNumber,
                    source = target.docTitle,
                    raag = "PDF Gutka",
                    gurmukhi = target.text,
                    transliteration = "",
                    englishTranslation = "Page ${target.pageNumber}",
                    punjabiTranslation = "",
                    gurmukhiInitials = "",
                    romanInitials = ""
                )
            )
        } else {
            (startIdx..endIdx).map { idx ->
                val item = indexedLines[idx]
                Pangti(
                    id = 900000L + idx,
                    shabadId = 900000 + centerIdx,
                    ang = item.pageNumber,
                    source = item.docTitle,
                    raag = "PDF Page ${item.pageNumber}",
                    gurmukhi = item.text,
                    transliteration = "",
                    englishTranslation = "${item.docTitle} • Page ${item.pageNumber}",
                    punjabiTranslation = "",
                    gurmukhiInitials = "",
                    romanInitials = ""
                )
            }
        }

        val mainLineId = 900000L + centerIdx
        val shabad = Shabad(
            shabadId = 900000 + centerIdx,
            ang = target.pageNumber,
            source = target.docTitle,
            raag = "PDF Page ${target.pageNumber}",
            lines = windowLines
        )
        return shabad to mainLineId
    }

    fun semanticSearch(query: String, topK: Int = 25): List<Pair<PdfIndexedLine, Float>> {
        if (query.isBlank() || indexedLines.isEmpty()) return emptyList()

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
