package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.PdfIndexedLine
import com.livegurbanitv.gurbanidisplay.model.Shabad
import kotlin.math.max
import kotlin.math.min

data class VoiceMatchResult(
    val pangti: Pangti,
    val confidence: Float,
    val matchedFromPdf: Boolean = false,
    val isNextLinePrediction: Boolean = false
)

object VoiceShabadMatcher {

    /**
     * Predicts the matching pangti from just 2-3 spoken/sung words:
     * 1. First checks the active Shabad's upcoming lines (next 5 lines + Rahao + previous 2 lines)
     *    with a strong contextual boost so switching to the next pangti takes milliseconds.
     * 2. Also scans the full Gurbani corpus & loaded PDFs in case the Raagi starts a new Shabad.
     */
    fun matchSpokenText(
        spokenText: String,
        corpus: List<Pangti>,
        pdfLines: List<PdfIndexedLine> = emptyList(),
        activeShabad: Shabad? = null,
        currentLineId: Long? = null,
        topK: Int = 5
    ): List<VoiceMatchResult> {
        // Focus on the latest 2 to 5 spoken words for fast next-pangti prediction
        val recentPhrase = spokenText.trim().split(Regex("\\s+")).takeLast(5).joinToString(" ")
        val spokenSkeleton = toPhoneticSkeleton(recentPhrase)
        if (spokenSkeleton.length < 2) return emptyList()

        val results = LinkedHashMap<Long, VoiceMatchResult>()

        // 1. FAST CONTEXTUAL WINDOW: Check active Shabad's next 5 lines (and Rahao) first
        if (activeShabad != null && activeShabad.lines.isNotEmpty()) {
            val curIdx = activeShabad.lines.indexOfFirst { it.id == currentLineId }.coerceAtLeast(0)
            val windowStart = max(0, curIdx - 2)
            val windowEnd = min(activeShabad.lines.lastIndex, curIdx + 6)

            for (i in windowStart..windowEnd) {
                val candidate = activeShabad.lines[i]
                // Skip the exact line already displayed unless user repeats it
                val isUpcoming = i in (curIdx + 1)..(curIdx + 5)
                val isRahao = candidate.gurmukhi.contains("ਰਹਾਉ")

                val rawScore = scorePangti(spokenSkeleton, candidate.gurmukhi, candidate.transliteration)
                if (rawScore >= 0.42f) {
                    val contextBoost = when {
                        isUpcoming -> 0.34f
                        isRahao -> 0.25f
                        i == curIdx -> 0.05f
                        else -> 0.18f
                    }
                    val boosted = (rawScore + contextBoost).coerceAtMost(0.99f)
                    results[candidate.id] = VoiceMatchResult(
                        pangti = candidate,
                        confidence = boosted,
                        matchedFromPdf = candidate.id >= 800000L,
                        isNextLinePrediction = isUpcoming || isRahao
                    )
                }
            }

            // If we already have a strong 2-3 word match in the current Shabad, return immediately!
            val bestContext = results.values.maxByOrNull { it.confidence }
            if (bestContext != null && bestContext.confidence >= 0.72f) {
                return results.values.sortedByDescending { it.confidence }.take(topK)
            }
        }

        // 2. GLOBAL CORPUS SEARCH (for starting a new Shabad)
        for (pangti in corpus) {
            if (results.containsKey(pangti.id)) continue
            val score = scorePangti(spokenSkeleton, pangti.gurmukhi, pangti.transliteration)
            if (score >= 0.52f) {
                results[pangti.id] = VoiceMatchResult(pangti = pangti, confidence = score, matchedFromPdf = false)
            }
        }

        // 3. LOADED PDF SEARCH
        pdfLines.forEachIndexed { idx, pdfLine ->
            val id = 800000L + idx
            if (results.containsKey(id)) return@forEachIndexed
            val score = scorePangti(spokenSkeleton, pdfLine.text, pdfLine.pronunciation)
            if (score >= 0.52f) {
                val syntheticPangti = Pangti(
                    id = id,
                    shabadId = 800000 + idx,
                    ang = pdfLine.pageNumber,
                    source = pdfLine.docTitle,
                    raag = "Page ${pdfLine.pageNumber}",
                    gurmukhi = pdfLine.text,
                    transliteration = pdfLine.pronunciation,
                    englishTranslation = pdfLine.meaning,
                    meanings = mapOf("en" to pdfLine.meaning)
                )
                results[id] = VoiceMatchResult(pangti = syntheticPangti, confidence = score, matchedFromPdf = true)
            }
        }

        return results.values.sortedByDescending { it.confidence }.take(topK)
    }

    private fun scorePangti(spokenSkeleton: String, gurmukhi: String, transliteration: String): Float {
        val targetG = toPhoneticSkeleton(gurmukhi)
        val targetR = toPhoneticSkeleton(transliteration)
        return max(
            slidingSimilarity(spokenSkeleton, targetG),
            if (targetR.isNotEmpty()) slidingSimilarity(spokenSkeleton, targetR) else 0f
        )
    }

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
        if (query.contains(target) && target.length >= 3) return 0.90f

        val qLen = query.length
        if (target.length <= qLen + 2) {
            return normalizedLevenshtein(query, target)
        }

        var best = 0f
        val step = max(1, qLen / 3)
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
