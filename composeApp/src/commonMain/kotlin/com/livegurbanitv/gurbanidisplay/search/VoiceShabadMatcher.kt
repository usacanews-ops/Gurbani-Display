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

    private var cachedCorpusSize = -1
    private var gurmukhiSkeletonCache = emptyArray<String>()
    private var romanSkeletonCache = emptyArray<String>()

    private fun ensureCache(corpus: List<Pangti>) {
        if (cachedCorpusSize == corpus.size) return
        cachedCorpusSize = corpus.size
        gurmukhiSkeletonCache = Array(corpus.size) { i -> toPhoneticSkeleton(corpus[i].gurmukhi) }
        romanSkeletonCache = Array(corpus.size) { i -> toPhoneticSkeleton(corpus[i].transliteration) }
    }

    /**
     * Strict Two-Stage Kirtan Matcher:
     * 1. New Shabad Discovery (mainAnchorShabad == null):
     *    - Strictly requires 10–12+ words (minimum 10 words, skeleton >= 16 chars)
     *    - Searches all Banis in verses.json with a strict >= 0.68 confidence threshold.
     *    - Never fires on 3–4 words.
     * 2. Locked Shabad Tracking (mainAnchorShabad != null):
     *    - Uses 4–6 words (minimum 4 words, takes last 6 words)
     *    - Searches ONLY within ±12 pangtis around mainAnchorLineId (never jumps to random global Shabads).
     */
    fun matchSpokenText(
        spokenText: String,
        corpus: List<Pangti>,
        pdfLines: List<PdfIndexedLine> = emptyList(),
        mainAnchorShabad: Shabad? = null,
        mainAnchorLineId: Long? = null,
        activeDisplayedLineId: Long? = null,
        topK: Int = 5
    ): List<VoiceMatchResult> {
        ensureCache(corpus)

        val allWords = spokenText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        if (allWords.isEmpty()) return emptyList()

        // =========================================================================
        // STAGE 2: SHABAD LOCKED -> 4–6 words strictly inside ±12 pangtis
        // =========================================================================
        if (mainAnchorShabad != null && mainAnchorShabad.lines.isNotEmpty()) {
            if (allWords.size < 4) return emptyList()

            val windowWords = allWords.takeLast(6) // 4 to 6 words
            val windowSkeleton = toPhoneticSkeleton(windowWords.joinToString(" "))
            if (windowSkeleton.length < 6) return emptyList()

            val anchorIdx = mainAnchorShabad.lines.indexOfFirst { it.id == mainAnchorLineId }.coerceAtLeast(0)
            val windowStart = max(0, anchorIdx - 12)
            val windowEnd = min(mainAnchorShabad.lines.lastIndex, anchorIdx + 12)

            val localMatches = ArrayList<VoiceMatchResult>(8)
            for (i in windowStart..windowEnd) {
                val candidate = mainAnchorShabad.lines[i]
                val rawScore = scorePangtiDirect(windowSkeleton, candidate.gurmukhi, candidate.transliteration)
                if (rawScore >= 0.48f) {
                    val isNewLine = candidate.id != activeDisplayedLineId
                    val isRahao = candidate.gurmukhi.contains("ਰਹਾਉ")
                    val boost = when {
                        isNewLine && isRahao -> 0.26f
                        isNewLine -> 0.24f
                        else -> 0.06f
                    }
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

            // Strictly stay within ±12 pangtis while locked (never leak into global wrong Shabads)
            return localMatches.sortedByDescending { it.confidence }.take(topK)
        }

        // =========================================================================
        // STAGE 1: NEW SHABAD DISCOVERY -> Strictly requires 10–12+ words
        // =========================================================================
        if (allWords.size < 10) return emptyList()

        val discoveryWords = allWords.takeLast(14)
        val discoverySkeleton = toPhoneticSkeleton(discoveryWords.joinToString(" "))
        if (discoverySkeleton.length < 16) return emptyList()

        val globalResults = ArrayList<VoiceMatchResult>(12)

        for (i in corpus.indices) {
            val score = max(
                slidingSimilarity(discoverySkeleton, gurmukhiSkeletonCache[i]),
                if (romanSkeletonCache[i].isNotEmpty()) slidingSimilarity(discoverySkeleton, romanSkeletonCache[i]) else 0f
            )
            if (score >= 0.65f) {
                globalResults.add(
                    VoiceMatchResult(
                        pangti = corpus[i],
                        confidence = score,
                        matchedFromPdf = false,
                        isLocalWindowMatch = false
                    )
                )
            }
        }

        pdfLines.forEachIndexed { idx, pdfLine ->
            val score = scorePangtiDirect(discoverySkeleton, pdfLine.text, pdfLine.pronunciation)
            if (score >= 0.65f) {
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
                globalResults.add(
                    VoiceMatchResult(
                        pangti = syntheticPangti,
                        confidence = score,
                        matchedFromPdf = true,
                        isLocalWindowMatch = false
                    )
                )
            }
        }

        return globalResults.sortedByDescending { it.confidence }.take(topK)
    }

    private fun scorePangtiDirect(spokenSkeleton: String, gurmukhi: String, transliteration: String): Float {
        val targetG = toPhoneticSkeleton(gurmukhi)
        val targetR = toPhoneticSkeleton(transliteration)
        return max(
            slidingSimilarity(spokenSkeleton, targetG),
            if (targetR.isNotEmpty()) slidingSimilarity(spokenSkeleton, targetR) else 0f
        )
    }

    fun toPhoneticSkeleton(input: String): String {
        val sb = StringBuilder(input.length / 2)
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
        if (query.contains(target) && target.length >= 6) return 0.90f

        val qLen = query.length
        if (target.length <= qLen + 3) {
            return normalizedLevenshtein(query, target)
        }

        var best = 0f
        val step = max(1, qLen / 3)
        var i = 0
        while (i <= target.length - qLen) {
            val window = target.substring(i, min(target.length, i + qLen + 3))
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
