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
    val isLocalWindowMatch: Boolean = false
)

object VoiceShabadMatcher {

    /**
     * Two-phase Kirtan matcher:
     * Phase 1 (No Shabad locked yet): Uses long buffer (up to 15 words) across full corpus to find the Shabad.
     * Phase 2 (Shabad locked): Checks the latest 3-4 words against previous 10 and next 10 pangtis (±10).
     *          If not found in ±10 pangtis, automatically uses more words (up to 15 words) to search globally.
     */
    fun matchSpokenText(
        spokenText: String,
        corpus: List<Pangti>,
        pdfLines: List<PdfIndexedLine> = emptyList(),
        activeShabad: Shabad? = null,
        currentLineId: Long? = null,
        topK: Int = 5
    ): List<VoiceMatchResult> {
        val allWords = spokenText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        if (allWords.isEmpty()) return emptyList()

        // PHASE 2: Shabad is already found & locked -> check 3-4 words in ±10 pangtis first
        if (activeShabad != null && activeShabad.lines.isNotEmpty()) {
            val shortWords = allWords.takeLast(4) // 3-4 words
            val shortSkeleton = toPhoneticSkeleton(shortWords.joinToString(" "))

            if (shortSkeleton.length >= 2) {
                val curIdx = activeShabad.lines.indexOfFirst { it.id == currentLineId }.coerceAtLeast(0)
                val windowStart = max(0, curIdx - 10)
                val windowEnd = min(activeShabad.lines.lastIndex, curIdx + 10)

                val localMatches = ArrayList<VoiceMatchResult>()
                for (i in windowStart..windowEnd) {
                    val candidate = activeShabad.lines[i]
                    val rawScore = scorePangti(shortSkeleton, candidate.gurmukhi, candidate.transliteration)
                    if (rawScore >= 0.45f) {
                        val isAdjacent = i != curIdx
                        val boost = if (isAdjacent) 0.28f else 0.05f
                        val finalScore = (rawScore + boost).coerceAtMost(0.99f)
                        localMatches.add(
                            VoiceMatchResult(
                                pangti = candidate,
                                confidence = finalScore,
                                matchedFromPdf = candidate.id >= 800000L,
                                isLocalWindowMatch = true
                            )
                        )
                    }
                }

                val bestLocal = localMatches.maxByOrNull { it.confidence }
                if (bestLocal != null && bestLocal.confidence >= 0.65f) {
                    return localMatches.sortedByDescending { it.confidence }.take(topK)
                }
            }
            // Not found in ±10 pangtis -> fall through to Phase 1 using MORE words (up to 15 words)
        }

        // PHASE 1 (or Escalated Fallback): Listen to long phrase (up to 15 words) across full corpus
        val longPhrase = allWords.takeLast(15).joinToString(" ")
        val longSkeleton = toPhoneticSkeleton(longPhrase)
        if (longSkeleton.length < 4) return emptyList()

        val globalResults = ArrayList<VoiceMatchResult>()

        for (pangti in corpus) {
            val score = scorePangti(longSkeleton, pangti.gurmukhi, pangti.transliteration)
            if (score >= 0.50f) {
                globalResults.add(VoiceMatchResult(pangti = pangti, confidence = score, matchedFromPdf = false))
            }
        }

        pdfLines.forEachIndexed { idx, pdfLine ->
            val score = scorePangti(longSkeleton, pdfLine.text, pdfLine.pronunciation)
            if (score >= 0.50f) {
                val syntheticPangti = Pangti(
                    id = 800000L + idx,
                    shabadId = 800000 + idx,
                    ang = pdfLine.pageNumber,
                    source = pdfLine.docTitle,
                    raag = "Page ${pdfLine.pageNumber}",
                    gurmukhi = pdfLine.text,
                    transliteration = pdfLine.pronunciation,
                    englishTranslation = pdfLine.meaning,
                    meanings = mapOf("en" to pdfLine.meaning)
                )
                globalResults.add(VoiceMatchResult(pangti = syntheticPangti, confidence = score, matchedFromPdf = true))
            }
        }

        return globalResults.sortedByDescending { it.confidence }.take(topK)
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
