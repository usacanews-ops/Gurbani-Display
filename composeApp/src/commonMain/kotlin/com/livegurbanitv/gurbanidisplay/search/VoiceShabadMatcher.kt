package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.Shabad
import kotlin.math.max
import kotlin.math.min

data class VoiceMatchResult(
    val pangti: Pangti,
    val confidence: Float,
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
     * Two-Stage Kirtan Matcher with 15–20 Word Unmatched Auto-Fallback:
     * 1. When Shabad is locked (mainAnchorShabad != null):
     *    - Checks initial 2–3 words against initial words of candidate pangtis in ±12 lines (>= 65%).
     *    - If 15–20 words accumulate without matching any local line, automatically falls back
     *      to global New Shabad discovery across all Banis.
     * 2. New Shabad Discovery:
     *    - Starts at 6–8 words (>= 65%), expands up to 20 words if needed.
     */
    fun matchSpokenText(
        spokenText: String,
        corpus: List<Pangti>,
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
        // STAGE 2: SAME SHABAD LOCKED -> Initial 2–3 words must match >= 65%
        // =========================================================================
        if (mainAnchorShabad != null && mainAnchorShabad.lines.isNotEmpty()) {
            if (allWords.size >= 2) {
                val spokenInitialWords = allWords.takeLast(3)
                val spokenSkeleton = toPhoneticSkeleton(spokenInitialWords.joinToString(" "))
                if (spokenSkeleton.length >= 3) {
                    val wordCountToCompare = spokenInitialWords.size
                    val anchorIdx = mainAnchorShabad.lines.indexOfFirst { it.id == mainAnchorLineId }.coerceAtLeast(0)
                    val windowStart = max(0, anchorIdx - 12)
                    val windowEnd = min(mainAnchorShabad.lines.lastIndex, anchorIdx + 12)

                    val localMatches = ArrayList<VoiceMatchResult>(8)
                    for (i in windowStart..windowEnd) {
                        val candidate = mainAnchorShabad.lines[i]
                        val candidateInitialGurmukhi = candidate.gurmukhi
                            .split(Regex("\\s+"))
                            .filter { it.isNotBlank() && !it.startsWith("॥") }
                            .take(wordCountToCompare + 1)
                            .joinToString(" ")

                        val candidateInitialRoman = candidate.transliteration
                            .split(Regex("\\s+"))
                            .filter { it.isNotBlank() && !it.startsWith("||") }
                            .take(wordCountToCompare + 1)
                            .joinToString(" ")

                        val initialScore = scorePangtiInitials(
                            spokenSkeleton = spokenSkeleton,
                            initialGurmukhi = candidateInitialGurmukhi,
                            initialTranslit = candidateInitialRoman
                        )

                        if (initialScore >= 0.65f) {
                            val tieBreaker = if (candidate.id != activeDisplayedLineId) 0.01f else 0.0f
                            localMatches.add(
                                VoiceMatchResult(
                                    pangti = candidate,
                                    confidence = (initialScore + tieBreaker).coerceAtMost(1.0f),
                                    isLocalWindowMatch = true
                                )
                            )
                        }
                    }

                    if (localMatches.isNotEmpty()) {
                        return localMatches.sortedByDescending { it.confidence }.take(topK)
                    }
                }
            }

            // If < 15 unmatched words so far, keep waiting for next line of locked Shabad;
            // once >= 15 words fail to match anything, fall through to global New Shabad search!
            if (allWords.size < 15) {
                return emptyList()
            }
        }

        // =========================================================================
        // STAGE 1: NEW SHABAD DISCOVERY -> 6 to 8 words first (>= 65%),
        //          expands up to 20 words if not found yet
        // =========================================================================
        if (allWords.size < 6) return emptyList()

        val fastDiscoveryWords = allWords.takeLast(8)
        val fastDiscoverySkeleton = toPhoneticSkeleton(fastDiscoveryWords.joinToString(" "))
        if (fastDiscoverySkeleton.length >= 9) {
            val fastMatches = searchGlobalCorpus(fastDiscoverySkeleton, corpus, minScore = 0.65f, topK = topK)
            if (fastMatches.isNotEmpty()) {
                return fastMatches
            }
        }

        if (allWords.size > 8) {
            val expandedWords = allWords.takeLast(20)
            val expandedSkeleton = toPhoneticSkeleton(expandedWords.joinToString(" "))
            if (expandedSkeleton.length >= 12) {
                return searchGlobalCorpus(expandedSkeleton, corpus, minScore = 0.65f, topK = topK)
            }
        }

        return emptyList()
    }

    private fun searchGlobalCorpus(
        querySkeleton: String,
        corpus: List<Pangti>,
        minScore: Float,
        topK: Int
    ): List<VoiceMatchResult> {
        val globalResults = ArrayList<VoiceMatchResult>(12)
        for (i in corpus.indices) {
            val score = max(
                slidingSimilarity(querySkeleton, gurmukhiSkeletonCache[i]),
                if (romanSkeletonCache[i].isNotEmpty()) slidingSimilarity(querySkeleton, romanSkeletonCache[i]) else 0f
            )
            if (score >= minScore) {
                globalResults.add(
                    VoiceMatchResult(
                        pangti = corpus[i],
                        confidence = score,
                        isLocalWindowMatch = false
                    )
                )
            }
        }
        return globalResults.sortedByDescending { it.confidence }.take(topK)
    }

    private fun scorePangtiInitials(
        spokenSkeleton: String,
        initialGurmukhi: String,
        initialTranslit: String
    ): Float {
        val targetG = toPhoneticSkeleton(initialGurmukhi)
        val targetR = toPhoneticSkeleton(initialTranslit)
        return max(
            prefixAlignedSimilarity(spokenSkeleton, targetG),
            if (targetR.isNotEmpty()) prefixAlignedSimilarity(spokenSkeleton, targetR) else 0f
        )
    }

    private fun prefixAlignedSimilarity(spoken: String, candidateStart: String): Float {
        if (spoken.isEmpty() || candidateStart.isEmpty()) return 0f
        if (candidateStart.startsWith(spoken)) return 0.98f
        if (spoken.startsWith(candidateStart) && candidateStart.length >= 3) return 0.92f

        val compareLen = min(candidateStart.length, spoken.length + 2)
        val prefixSlice = candidateStart.substring(0, compareLen)
        return normalizedLevenshtein(spoken, prefixSlice)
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
