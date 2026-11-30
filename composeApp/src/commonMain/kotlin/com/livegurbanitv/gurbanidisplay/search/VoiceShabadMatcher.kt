package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import kotlin.math.max
import kotlin.math.min

data class VoiceMatchResult(
    val pangti: Pangti,
    val confidence: Float,
    val matchedFromPdf: Boolean = false
)

object VoiceShabadMatcher {

    fun matchSpokenText(
        spokenText: String,
        corpus: List<Pangti>,
        pdfLines: List<PdfIndexedLine> = emptyList(),
        topK: Int = 5
    ): List<VoiceMatchResult> {
        // Use the most recent ~12 words from the rolling Kirtan stream so slow singing aligns cleanly
        val recentWords = spokenText.trim().split(Regex("\\s+")).takeLast(12).joinToString(" ")
        val spokenSkeleton = toPhoneticSkeleton(recentWords)
        if (spokenSkeleton.length < 3) return emptyList()

        val results = mutableListOf<VoiceMatchResult>()

        // 1. Match against built-in/synced corpus
        for (pangti in corpus) {
            val targetGurmukhi = toPhoneticSkeleton(pangti.gurmukhi)
            val targetRoman = toPhoneticSkeleton(pangti.transliteration)
            val score = max(
                slidingSimilarity(spokenSkeleton, targetGurmukhi),
                slidingSimilarity(spokenSkeleton, targetRoman)
            )
            if (score >= 0.42f) {
                results.add(VoiceMatchResult(pangti = pangti, confidence = score, matchedFromPdf = false))
            }
        }

        // 2. Match against embedded Sri Guru Granth Sahib Ji Darpan PDF (both Gurmukhi & English Pronunciation)
        pdfLines.forEachIndexed { idx, pdfLine ->
            val targetGurmukhi = toPhoneticSkeleton(pdfLine.text)
            val targetPron = toPhoneticSkeleton(pdfLine.pronunciation)
            val score = max(
                slidingSimilarity(spokenSkeleton, targetGurmukhi),
                if (targetPron.isNotEmpty()) slidingSimilarity(spokenSkeleton, targetPron) else 0f
            )
            if (score >= 0.44f) {
                val syntheticPangti = Pangti(
                    id = 800000L + idx,
                    shabadId = 800000 + idx,
                    ang = pdfLine.pageNumber,
                    source = pdfLine.docTitle,
                    raag = "Darpan Page ${pdfLine.pageNumber}",
                    gurmukhi = pdfLine.text,
                    transliteration = pdfLine.pronunciation,
                    englishTranslation = pdfLine.meaning,
                    meanings = mapOf("en" to pdfLine.meaning)
                )
                results.add(VoiceMatchResult(pangti = syntheticPangti, confidence = score, matchedFromPdf = true))
            }
        }

        return results.sortedByDescending { it.confidence }.take(topK)
    }

    /**
     * Collapses slow Kirtan alaaps, stretched vowels, and repeated syllables
     * into a clean consonant skeleton.
     */
    fun toPhoneticSkeleton(input: String): String {
        val sb = StringBuilder()
        var prevChar = '\u0000'
        var prevTwo = ""

        for (rawCh in input.lowercase()) {
            val mapped = when (rawCh) {
                'ਸ', 'ਸ਼' -> 's'
                'ਹ' -> 'h'
                'ਕ', 'ਖ', 'ਖ਼' -> 'k'
                'ਗ', 'ਘ', 'ਗ਼' -> 'g'
                'ਚ', 'ਛ' -> 'c'
                'ਜ', 'ਝ', 'ਜ਼' -> 'j'
                'ਟ', 'ਠ', 'ਤ', 'ਥ' -> 't'
                'ਡ', 'ਢ', 'ਦ', 'ਧ' -> 'd'
                'ਣ', 'ਨ', 'ਞ', 'ਙ' -> 'n'
                'ਪ', 'ਫ', 'ਫ਼' -> 'p'
                'ਬ', 'ਭ', 'ਵ' -> 'b'
                'ਮ' -> 'm'
                'ਯ' -> 'y'
                'ਰ', 'ੜ' -> 'r'
                'ਲ', 'ਲ਼' -> 'l'
                'v', 'w' -> 'b'
                'q' -> 'k'
                'z' -> 'j'
                in 'b'..'z' -> if (rawCh in listOf('e', 'i', 'o', 'u')) '\u0000' else rawCh
                else -> '\u0000'
            }
            if (mapped != '\u0000' && mapped != prevChar) {
                // Also collapse repeated 2-consonant alaap oscillations (e.g., "rgrg" -> "rg")
                val candidateTwo = "$prevChar$mapped"
                if (candidateTwo != prevTwo) {
                    sb.append(mapped)
                    prevTwo = candidateTwo
                    prevChar = mapped
                }
            }
        }
        return sb.toString()
    }

    private fun slidingSimilarity(query: String, target: String): Float {
        if (query.isEmpty() || target.isEmpty()) return 0f
        if (target.contains(query)) return 0.96f
        if (query.contains(target) && target.length >= 4) return 0.90f

        val qLen = query.length
        if (target.length <= qLen + 3) {
            return normalizedLevenshtein(query, target)
        }

        var best = 0f
        val step = max(1, qLen / 4)
        var i = 0
        while (i <= target.length - qLen) {
            val window = target.substring(i, min(target.length, i + qLen + 2))
            val sim = normalizedLevenshtein(query, window)
            if (sim > best) best = sim
            i += step
        }
        return best
    }

    private fun normalizedLevenshtein(a: String, b: String): Float {
        val maxLen = max(a.length, b.length)
        if (maxLen == 0) return 1f
        val dp = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            var prev = dp[0]
            dp[0] = i
            for (j in 1..b.length) {
                val temp = dp[j]
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                dp[j] = min(min(dp[j] + 1, dp[j - 1] + 1), prev + cost)
                prev = temp
            }
        }
        return 1f - (dp[b.length].toFloat() / maxLen.toFloat())
    }
}
