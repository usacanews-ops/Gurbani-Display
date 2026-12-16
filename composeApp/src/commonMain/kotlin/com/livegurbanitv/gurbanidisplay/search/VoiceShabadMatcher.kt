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
    private var gurmukhiMultiLineCache = emptyArray<String>()
    private var romanMultiLineCache = emptyArray<String>()

    // 26 x 26 = 676 phonetic bigram posting lists for < 1ms candidate filtering across 60,000+ verses
    private var bigramPostings: Array<IntArray> = emptyArray()
    private var reusableHitCounts = IntArray(0)

    private fun ensureCache(corpus: List<Pangti>) {
        if (cachedCorpusSize == corpus.size) return
        cachedCorpusSize = corpus.size
        val n = corpus.size

        gurmukhiSkeletonCache = Array(n) { i -> toPhoneticSkeleton(corpus[i].gurmukhi) }
        romanSkeletonCache = Array(n) { i -> toPhoneticSkeleton(corpus[i].transliteration) }

        gurmukhiMultiLineCache = Array(n) { i ->
            val end = min(n - 1, i + 2)
            (i..end).joinToString("") { gurmukhiSkeletonCache[it] }
        }
        romanMultiLineCache = Array(n) { i ->
            val end = min(n - 1, i + 2)
            (i..end).joinToString("") { romanSkeletonCache[it] }
        }

        val buckets = Array(676) { ArrayList<Int>(64) }
        val seenInBlock = BooleanArray(676)

        for (i in 0 until n) {
            seenInBlock.fill(false)
            markBigrams(gurmukhiMultiLineCache[i], seenInBlock)
            markBigrams(romanMultiLineCache[i], seenInBlock)
            for (bg in 0 until 676) {
                if (seenInBlock[bg]) {
                    buckets[bg].add(i)
                }
            }
        }

        bigramPostings = Array(676) { bg -> buckets[bg].toIntArray() }
        reusableHitCounts = IntArray(n)
    }

    private fun markBigrams(skeleton: String, seen: BooleanArray) {
        if (skeleton.length < 2) return
        for (i in 0 until skeleton.length - 1) {
            val c1 = skeleton[i] - 'a'
            val c2 = skeleton[i + 1] - 'a'
            if (c1 in 0..25 && c2 in 0..25) {
                seen[c1 * 26 + c2] = true
            }
        }
    }

    private fun extractUniqueQueryBigrams(skeleton: String): IntArray {
        if (skeleton.length < 2) return IntArray(0)
        val seen = BooleanArray(676)
        val list = ArrayList<Int>(skeleton.length)
        for (i in 0 until skeleton.length - 1) {
            val c1 = skeleton[i] - 'a'
            val c2 = skeleton[i + 1] - 'a'
            if (c1 in 0..25 && c2 in 0..25) {
                val id = c1 * 26 + c2
                if (!seen[id]) {
                    seen[id] = true
                    list.add(id)
                }
            }
        }
        return list.toIntArray()
    }

    /**
     * Fast Two-Stage Kirtan Matcher (>= 65% phonetic probability):
     * 1. Locked Shabad (mainAnchorShabad != null):
     *    - Compares initial 2–3 spoken words against initial words of candidate pangtis
     *      within ±12 lines (>= 65%).
     *    - If >= 10 words accumulate without matching ±12, falls back to fast indexed
     *      global discovery using the latest 6–10 fresh words.
     * 2. Global Shabad Discovery (mainAnchorShabad == null):
     *    - Uses phonetic bigram index to shortlist top 45 3-pangti blocks in < 1ms,
     *      then scores 6–10 spoken words (>= 65% probability) and pins the exact pangti.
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
        if (corpus.isEmpty()) return emptyList()

        val allWords = spokenText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        if (allWords.isEmpty()) return emptyList()

        // =========================================================================
        // STAGE 2: SAME SHABAD LOCKED -> Initial 2–3 words against initial words
        //          of ±12 pangtis around locked Shabad (>= 65% phonetic probability)
        // =========================================================================
        if (mainAnchorShabad != null && mainAnchorShabad.lines.isNotEmpty()) {
            if (allWords.size >= 2) {
                val spokenInitialWords = allWords.takeLast(3) // 2 to 3 words
                val spokenSkeleton = toPhoneticSkeleton(spokenInitialWords.joinToString(" "))
                if (spokenSkeleton.length >= 2) {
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

            // Wait until 10+ unmatched words accumulate before running global fallback
            if (allWords.size < 10) {
                return emptyList()
            }
        }

        // =========================================================================
        // STAGE 1: FAST INDEXED GLOBAL DISCOVERY -> Latest 6–10 words across 2–3 pangtis
        // =========================================================================
        if (allWords.size < 6) return emptyList()

        val discoveryWords = allWords.takeLast(10)
        val discoverySkeleton = toPhoneticSkeleton(discoveryWords.joinToString(" "))
        if (discoverySkeleton.length < 8) return emptyList()

        val latestTailSkeleton = toPhoneticSkeleton(discoveryWords.takeLast(4).joinToString(" "))

        return searchIndexedMultiPangtiBlocks(
            querySkeleton = discoverySkeleton,
            latestTailSkeleton = latestTailSkeleton,
            corpus = corpus,
            minScore = 0.65f,
            topK = topK
        )
    }

    @Synchronized
    private fun searchIndexedMultiPangtiBlocks(
        querySkeleton: String,
        latestTailSkeleton: String,
        corpus: List<Pangti>,
        minScore: Float,
        topK: Int
    ): List<VoiceMatchResult> {
        val queryBigrams = extractUniqueQueryBigrams(querySkeleton)
        if (queryBigrams.isEmpty()) return emptyList()

        val counts = reusableHitCounts
        counts.fill(0)

        for (bg in queryBigrams) {
            val posting = bigramPostings[bg]
            for (idx in posting) {
                counts[idx]++
            }
        }

        val minSharedBigrams = max(2, (queryBigrams.size * 0.35f).toInt())

        // Collect top 45 candidate block indices with highest bigram overlap
        val topIndices = IntArray(45) { -1 }
        val topHits = IntArray(45) { 0 }
        var minTopHit = 0

        for (i in counts.indices) {
            val h = counts[i]
            if (h >= minSharedBigrams && h > minTopHit) {
                var insertPos = 44
                while (insertPos > 0 && topHits[insertPos - 1] < h) {
                    topHits[insertPos] = topHits[insertPos - 1]
                    topIndices[insertPos] = topIndices[insertPos - 1]
                    insertPos--
                }
                topHits[insertPos] = h
                topIndices[insertPos] = i
                minTopHit = topHits[44]
            }
        }

        val blockMatches = ArrayList<VoiceMatchResult>(10)
        for (k in 0 until 45) {
            val i = topIndices[k]
            if (i < 0) break

            val blockScore = max(
                slidingSimilarity(querySkeleton, gurmukhiMultiLineCache[i]),
                if (romanMultiLineCache[i].isNotEmpty()) slidingSimilarity(querySkeleton, romanMultiLineCache[i]) else 0f
            )

            if (blockScore >= minScore) {
                val end = min(corpus.lastIndex, i + 2)
                var bestLineIdx = i
                var bestTailScore = -1f
                for (j in i..end) {
                    val tailScore = max(
                        slidingSimilarity(latestTailSkeleton, gurmukhiSkeletonCache[j]),
                        if (romanSkeletonCache[j].isNotEmpty()) slidingSimilarity(latestTailSkeleton, romanSkeletonCache[j]) else 0f
                    )
                    if (tailScore > bestTailScore) {
                        bestTailScore = tailScore
                        bestLineIdx = j
                    }
                }
                blockMatches.add(
                    VoiceMatchResult(
                        pangti = corpus[bestLineIdx],
                        confidence = blockScore,
                        isLocalWindowMatch = false
                    )
                )
            }
        }

        return blockMatches
            .distinctBy { it.pangti.id }
            .sortedByDescending { it.confidence }
            .take(topK)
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
