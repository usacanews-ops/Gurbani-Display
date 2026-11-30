package com.livegurbanitv.gurbanidisplay.pdf

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import kotlin.math.max
import kotlin.math.min

class OfflinePdfAiEngine {

    private val indexedLines = ArrayList<PdfIndexedLine>(32768)
    private val lineInitials = ArrayList<String>(32768)
    private val invertedIndex = HashMap<String, MutableList<Int>>(65536)

    fun clearIndex() {
        indexedLines.clear()
        lineInitials.clear()
        invertedIndex.clear()
    }

    fun getIndexedCount(): Int = indexedLines.size

    fun getLoadedDocTitle(): String = indexedLines.firstOrNull()?.docTitle ?: "Sri Guru Granth Sahib Ji Darpan"

    fun getAllIndexedLines(): List<PdfIndexedLine> = indexedLines

    /**
     * Adds structured Darpan entries (Red Gurmukhi + Black Pronunciation + Blue Meaning)
     * in pure Unicode without altering any Gurmukhi code points.
     */
    fun addStructuredEntry(
        docTitle: String,
        pageNumber: Int,
        gurmukhi: String,
        pronunciation: String,
        meaning: String
    ) {
        val cleanGurmukhi = gurmukhi.trim()
        if (cleanGurmukhi.length < 2) return

        val lineIndex = indexedLines.size
        indexedLines.add(
            PdfIndexedLine(
                docTitle = docTitle,
                pageNumber = pageNumber,
                text = cleanGurmukhi,
                pronunciation = pronunciation.trim(),
                meaning = meaning.trim(),
                normalizedTokens = emptyList()
            )
        )

        val initSignature = computeNormalizedInitials(cleanGurmukhi)
        lineInitials.add(initSignature)

        val keys = extractSearchKeys(cleanGurmukhi, pronunciation, initSignature)
        for (key in keys) {
            val postings = invertedIndex.getOrPut(key) { ArrayList(4) }
            if (postings.isEmpty() || postings.last() != lineIndex) {
                postings.add(lineIndex)
            }
        }
    }

    fun addSinglePage(docTitle: String, pageNumber: Int, rawPageText: String) {
        val formattedPangtis = GurmukhiLineFormatter.segmentIntoPangtis(rawPageText)
        for (pangtiText in formattedPangtis) {
            addStructuredEntry(
                docTitle = docTitle,
                pageNumber = pageNumber,
                gurmukhi = pangtiText,
                pronunciation = "",
                meaning = ""
            )
        }
    }

    fun serializeToStorage(): String {
        val sb = StringBuilder(indexedLines.size * 128)
        for (item in indexedLines) {
            val t = item.docTitle.replace("\t", " ").replace("\n", " ")
            val g = item.text.replace("\t", " ").replace("\n", " ")
            val p = item.pronunciation.replace("\t", " ").replace("\n", " ")
            val m = item.meaning.replace("\t", " ").replace("\n", " ")
            sb.append(t).append('\t')
                .append(item.pageNumber).append('\t')
                .append(g).append('\t')
                .append(p).append('\t')
                .append(m).append('\n')
        }
        return sb.toString()
    }

    fun restoreFromStorage(serializedData: String) {
        if (serializedData.isBlank()) return
        clearIndex()
        for (rawLine in serializedData.lineSequence()) {
            if (rawLine.isBlank()) continue
            val parts = rawLine.split('\t', limit = 5)
            if (parts.size >= 3) {
                val title = parts[0]
                val page = parts[1].toIntOrNull() ?: 1
                val gurmukhi = parts[2]
                val pron = if (parts.size >= 4) parts[3] else ""
                val mean = if (parts.size >= 5) parts[4] else ""
                addStructuredEntry(title, page, gurmukhi, pron, mean)
            }
        }
    }

    fun buildShabadAroundPdfLine(target: PdfIndexedLine): Pair<Shabad, Long> {
        val centerIdx = indexedLines.indexOfFirst {
            it.pageNumber == target.pageNumber && it.text == target.text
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
                    raag = "Ang / Page ${target.pageNumber}",
                    gurmukhi = target.text,
                    transliteration = target.pronunciation,
                    englishTranslation = target.meaning,
                    meanings = mapOf("en" to target.meaning)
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
                    raag = "Ang / Page ${item.pageNumber}",
                    gurmukhi = item.text,
                    transliteration = item.pronunciation,
                    englishTranslation = item.meaning,
                    meanings = mapOf("en" to item.meaning)
                )
            }
        }

        val mainLineId = 900000L + centerIdx
        val shabad = Shabad(
            shabadId = 900000 + centerIdx,
            ang = target.pageNumber,
            source = target.docTitle,
            raag = "Ang / Page ${target.pageNumber}",
            lines = windowLines
        )
        return shabad to mainLineId
    }

    fun semanticSearch(query: String, topK: Int = 35): List<Pair<PdfIndexedLine, Float>> {
        if (query.isBlank() || indexedLines.isEmpty()) return emptyList()

        val cleanQuery = query.trim()
        val compactQuery = GurbaniSearchEngine.normalizeGurmukhi(cleanQuery.replace(" ", "").lowercase())
        val results = LinkedHashMap<Int, Float>()

        // 1. 1-Char-Per-Word Initial Search (e.g., ਮਜਪਭ)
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

        // 2. Gurmukhi, English Pronunciation & Meaning Word Search
        val initSig = computeNormalizedInitials(cleanQuery)
        val queryKeys = extractSearchKeys(cleanQuery, cleanQuery, initSig)
        if (queryKeys.isNotEmpty()) {
            val scores = HashMap<Int, Float>(256)
            for (key in queryKeys) {
                val postings = invertedIndex[key] ?: continue
                val weight = if (postings.size < 25) 2.5f else if (postings.size < 250) 1.5f else 1.0f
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

    private fun extractSearchKeys(gurmukhi: String, pronunciation: String, initSignature: String): Set<String> {
        val combined = "$gurmukhi$pronunciation"
        val cleaned = GurbaniSearchEngine.normalizeGurmukhi(combined.lowercase())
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
