package com.livegurbanitv.gurbanidisplay.pdf

import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.search.GurbaniSearchEngine
import kotlin.math.ln
import kotlin.math.sqrt

class OfflinePdfAiEngine {

    private val indexedLines = mutableListOf<PdfIndexedLine>()
    private val idfWeights = mutableMapOf<String, Double>()

    fun clearIndex() {
        indexedLines.clear()
        idfWeights.clear()
    }

    fun getIndexedCount(): Int = indexedLines.size

    fun getAllIndexedLines(): List<PdfIndexedLine> = indexedLines.toList()

    fun indexDocumentPages(docTitle: String, pagesText: List<String>) {
        pagesText.forEachIndexed { pageIdx, rawPage ->
            val lines = rawPage.lines()
                .map { it.trim() }
                .filter { it.length >= 6 }

            for (line in lines) {
                val tokens = buildSemanticNGrams(line)
                if (tokens.isNotEmpty()) {
                    indexedLines.add(
                        PdfIndexedLine(
                            docTitle = docTitle,
                            pageNumber = pageIdx + 1,
                            text = line,
                            normalizedTokens = tokens
                        )
                    )
                }
            }
        }
        rebuildIdf()
    }

    fun semanticSearch(query: String, topK: Int = 20): List<Pair<PdfIndexedLine, Float>> {
        if (query.isBlank() || indexedLines.isEmpty()) return emptyList()
        val queryTokens = buildSemanticNGrams(query)
        val queryVec = toTfIdfVector(queryTokens)
        if (queryVec.isEmpty()) return emptyList()

        return indexedLines.mapNotNull { line ->
            val docVec = toTfIdfVector(line.normalizedTokens)
            val score = cosineSimilarity(queryVec, docVec)
            if (score > 0.08f) line to score else null
        }
            .sortedByDescending { it.second }
            .take(topK)
    }

    private fun buildSemanticNGrams(text: String): List<String> {
        val cleaned = GurbaniSearchEngine.normalizeGurmukhi(text.lowercase())
            .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
            .trim()
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotEmpty() }
        val grams = mutableListOf<String>()

        words.forEach { w ->
            grams.add("W:$w")
            if (w.length >= 3) {
                for (i in 0..w.length - 3) {
                    grams.add("G:${w.substring(i, i + 3)}")
                }
            }
        }
        val initials = words.mapNotNull { it.firstOrNull() }.joinToString("")
        if (initials.length >= 2) {
            grams.add("INIT:$initials")
        }
        return grams
    }

    private fun rebuildIdf() {
        idfWeights.clear()
        val totalDocs = indexedLines.size.toDouble().coerceAtLeast(1.0)
        val docFreq = mutableMapOf<String, Int>()
        indexedLines.forEach { line ->
            line.normalizedTokens.toSet().forEach { token ->
                docFreq[token] = (docFreq[token] ?: 0) + 1
            }
        }
        docFreq.forEach { (token, freq) ->
            idfWeights[token] = ln((totalDocs + 1.0) / (freq + 1.0)) + 1.0
        }
    }

    private fun toTfIdfVector(tokens: List<String>): Map<String, Double> {
        val tf = mutableMapOf<String, Int>()
        tokens.forEach { tf[it] = (tf[it] ?: 0) + 1 }
        return tf.mapValues { (token, count) ->
            (1.0 + ln(count.toDouble())) * (idfWeights[token] ?: 1.0)
        }
    }

    private fun cosineSimilarity(v1: Map<String, Double>, v2: Map<String, Double>): Float {
        var dot = 0.0
        var norm1 = 0.0
        var norm2 = 0.0
        v1.forEach { (k, w1) ->
            norm1 += w1 * w1
            v2[k]?.let { w2 -> dot += w1 * w2 }
        }
        v2.values.forEach { w2 -> norm2 += w2 * w2 }
        val denom = sqrt(norm1) * sqrt(norm2)
        return if (denom == 0.0) 0f else (dot / denom).toFloat()
    }
}