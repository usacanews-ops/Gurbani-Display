package com.livegurbanitv.gurbanidisplay.pdf

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import kotlin.math.max
import kotlin.math.min

class OfflinePdfAiEngine {

    private val indexedLines = ArrayList<PdfIndexedLine>(16384)
    private val lineInitials = ArrayList<String>(16384)
    private val invertedIndex = HashMap<String, MutableList<Int>>(32768)

    fun clearIndex() {
        indexedLines.clear()
        lineInitials.clear()
        invertedIndex.clear()
    }

    fun getIndexedCount(): Int = indexedLines.size

    fun getLoadedDocTitle(): String = indexedLines.firstOrNull()?.docTitle ?: "No PDF loaded yet"

    fun getAllIndexedLines(): List<PdfIndexedLine> = indexedLines

    fun addSinglePage(docTitle: String, pageNumber: Int, rawPageText: String) {
        val convertedPage = GurmukhiFontConverter.ensureUnicodeGurmukhi(rawPageText)
        val formattedPangtis = GurmukhiLineFormatter.segmentIntoPangtis(convertedPage)

        for (pangtiText in formattedPangtis) {
            if (pangtiText.length < 3) continue
            addFormattedLineInternal(docTitle, pageNumber, pangtiText)
        }
    }

    private fun addFormattedLineInternal(docTitle: String, pageNumber: Int, pangtiText: String) {
        val lineIndex = indexedLines.size
        indexedLines.add(
            PdfIndexedLine(
                docTitle = docTitle,
                pageNumber = pageNumber,
                text = pangtiText,
                normalizedTokens = emptyList()
            )
        )

        val initSignature = computeNormalizedInitials(pangtiText)
        lineInitials.add(initSignature)

        val keys = extractSearchKeys(pangtiText, initSignature)
        for (key in keys) {
            val postings = invertedIndex.getOrPut(key) { ArrayList(4) }
            if (postings.isEmpty() || postings.last() != lineIndex) {
                postings.add(lineIndex)
            }
        }
    }

    fun indexDocumentPages(docTitle: String, pagesText: List<String>) {
        pagesText.forEachIndexed { idx, text ->
            addSinglePage(docTitle, idx + 1, text)
        }
    }

    fun serializeToStorage(): String {
        val sb = StringBuilder(indexedLines.size * 64)
        for (item in indexedLines) {
            val safeTitle = item.docTitle.replace("\t", " ").replace("\n", " ")
            val safeText = item.text.replace("\t", " ").replace("\n", " ")
            sb.append(safeTitle).append('\t')
                .append(item.pageNumber).append('\t')
                .append(safeText).append('\n')
        }
        return sb.toString()
    }

    fun restoreFromStorage(serializedData: String) {
        if (serializedData.isBlank()) return
        clearIndex()
        for (rawLine in serializedData.lineSequence()) {
            if (rawLine.isBlank()) continue
            val parts = rawLine.split('\t', limit = 3)
            if (parts.size == 3) {
                val title = parts[0]
                val page = parts[1].toIntOrNull() ?: 1
                val text = parts[2]
                addFormattedLineInternal(title, page, text)
            }
        }
    }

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
                    englishTranslation = "Page ${target.pageNumber}"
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
                    englishTranslation = "${item.docTitle} • Page ${item.pageNumber}"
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

    fun semanticSearch(query: String, topK: Int = 30): List<Pair<PdfIndexedLine, Float>> {
        if (query.isBlank() || indexedLines.isEmpty()) return emptyList()

        val convertedQuery = GurmukhiFontConverter.ensureUnicodeGurmukhi(query.trim())
        val compactQuery = GurbaniSearchEngine.normalizeGurmukhi(convertedQuery.replace(" ", "").lowercase())

        val results = LinkedHashMap<Int, Float>()

        if (compactQuery.length >= 2) {
            for (i in lineInitials.indices) {
                val init = lineInitials[i]
                if (init.startsWith(compactQuery)) {
                    results[i] = 0.99f
                } else if (compactQuery.length >= 3 && init.contains(compactQuery)) {
                    results[i] = 0.88f
                }
            }
        }

        val initSig = computeNormalizedInitials(convertedQuery)
        val queryKeys = extractSearchKeys(convertedQuery, initSig)
        if (queryKeys.isNotEmpty()) {
            val scores = HashMap<Int, Float>(256)
            for (key in queryKeys) {
                val postings = invertedIndex[key] ?: continue
                val weight = if (postings.size < 20) 2.5f else if (postings.size < 200) 1.5f else 1.0f
                for (lineId in postings) {
                    scores[lineId] = (scores[lineId] ?: 0f) + weight
                }
            }
            val maxPossible = queryKeys.size * 2.5f
            scores.entries
                .sortedByDescending { it.value }
                .take(topK)
                .forEach { (lineId, rawScore) ->
                    val normalized = (rawScore / maxPossible).coerceIn(0.15f, 0.96f)
                    if (!results.containsKey(lineId) || results[lineId]!! < normalized) {
                        results[lineId] = normalized
                    }
                }
        }

        return results.entries
            .sortedByDescending { it.value }
            .take(topK)
            .map { (lineId, score) -> indexedLines[lineId] to score }
    }

    private fun computeNormalizedInitials(text: String): String {
        val cleaned = text
            .replace(Regex("[॥।0-9੦-੯]"), " ")
            .replace(Regex("[^\\p{L}\\s]"), " ")
            .trim()
        if (cleaned.isEmpty()) return ""
        return cleaned.split(Regex("\\s+"))
            .filter { it.isNotEmpty() }
            .mapNotNull { word ->
                val norm = GurbaniSearchEngine.normalizeGurmukhi(word.lowercase())
                norm.firstOrNull()
            }
            .joinToString("")
    }

    private fun extractSearchKeys(text: String, initSignature: String): Set<String> {
        val cleaned = GurbaniSearchEngine.normalizeGurmukhi(text.lowercase())
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
        if (cleaned.isEmpty()) return emptySet()

        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val keys = HashSet<String>(words.size * 2)

        for (w in words) {
            keys.add("W:$w")
            if (w.length >= 3) {
                keys.add("P:${w.substring(0, 3)}")
            }
        }
        if (initSignature.length >= 2) {
            keys.add("I:$initSignature")
            for (len in 2..minOf(6, initSignature.length)) {
                keys.add("IP:${initSignature.substring(0, len)}")
            }
        }
        return keys
    }
}
