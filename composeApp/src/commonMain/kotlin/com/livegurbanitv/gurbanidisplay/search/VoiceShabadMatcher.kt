package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.Shabad
import kotlin.math.max
import kotlin.math.min

data class VoiceMatchResult(
    val pangti: Pangti,
    val confidence: Float,
    val matchedWords: Int = 0,
    val isLocalWindowMatch: Boolean = false
)

object VoiceShabadMatcher {

    private var cachedCorpusSize = -1
    private var gurmukhiSkeletonCache = emptyArray<String>()
    private var romanSkeletonCache = emptyArray<String>()
    private var gurmukhiMultiLineCache = emptyArray<String>()
    private var romanMultiLineCache = emptyArray<String>()
    private var gurmukhiWordSkelsCache = emptyArray<Array<String>>()
    private var romanWordSkelsCache = emptyArray<Array<String>>()

    private var bigramPostings: Array<IntArray> = emptyArray()
    private var reusableHitCounts = IntArray(0)

    // Pre-cached opening words for the locked Shabad (zero allocation during singing)
    private var cachedLockedShabadId: Int = -1
    private var cachedLockedLineCount: Int = -1
    private var lockedOpenGurmukhiWords: Array<Array<String>> = emptyArray()
    private var lockedOpenRomanWords: Array<Array<String>> = emptyArray()
    private var lockedOpenGurmukhi4: Array<String> = emptyArray()
    private var lockedOpenRoman4: Array<String> = emptyArray()

    private fun ensureCache(corpus: List<Pangti>) {
        if (cachedCorpusSize == corpus.size) return
        cachedCorpusSize = corpus.size
        val n = corpus.size

        gurmukhiSkeletonCache = Array(n) { i -> toPhoneticSkeleton(corpus[i].gurmukhi) }
        romanSkeletonCache = Array(n) { i -> toPhoneticSkeleton(corpus[i].transliteration) }

        gurmukhiWordSkelsCache = Array(n) { i ->
            cleanGurbaniWords(corpus[i].gurmukhi)
                .map { toPhoneticSkeleton(it) }
                .filter { it.isNotEmpty() }
                .toTypedArray()
        }
        romanWordSkelsCache = Array(n) { i ->
            cleanGurbaniWords(corpus[i].transliteration)
                .map { toPhoneticSkeleton(it) }
                .filter { it.isNotEmpty() }
                .toTypedArray()
        }

        // 2-to-3 pangti rolling block so 5–6 words spanning a line break still lock cleanly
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
                if (seenInBlock[bg]) buckets[bg].add(i)
            }
        }
        bigramPostings = Array(676) { bg -> buckets[bg].toIntArray() }
        reusableHitCounts = IntArray(n)
    }

    private fun ensureLockedShabadCache(shabad: Shabad) {
        if (cachedLockedShabadId == shabad.shabadId && cachedLockedLineCount == shabad.lines.size) return
        cachedLockedShabadId = shabad.shabadId
        cachedLockedLineCount = shabad.lines.size
        val m = shabad.lines.size

        lockedOpenGurmukhiWords = Array(m) { i ->
            cleanGurbaniWords(shabad.lines[i].gurmukhi)
                .take(5)
                .map { toPhoneticSkeleton(it) }
                .filter { it.isNotEmpty() }
                .toTypedArray()
        }
        lockedOpenRomanWords = Array(m) { i ->
            cleanGurbaniWords(shabad.lines[i].transliteration)
                .take(5)
                .map { toPhoneticSkeleton(it) }
                .filter { it.isNotEmpty() }
                .toTypedArray()
        }
        lockedOpenGurmukhi4 = Array(m) { i -> lockedOpenGurmukhiWords[i].take(4).joinToString("") }
        lockedOpenRoman4 = Array(m) { i -> lockedOpenRomanWords[i].take(4).joinToString("") }
    }

    private fun cleanGurbaniWords(text: String): List<String> {
        return text.split(Regex("\\s+"))
            .filter { w ->
                w.isNotBlank() &&
                    !w.startsWith("॥") &&
                    !w.startsWith("||") &&
                    !w.all { ch -> ch.isDigit() || ch == '।' || ch == '|' }
            }
    }

    private fun markBigrams(skeleton: String, seen: BooleanArray) {
        if (skeleton.length < 2) return
        for (i in 0 until skeleton.length - 1) {
            val c1 = skeleton[i] - 'a'
            val c2 = skeleton[i + 1] - 'a'
            if (c1 in 0..25 && c2 in 0..25) seen[c1 * 26 + c2] = true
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
     * Ordered opening-word match with 1-word skip tolerance.
     * Only words that ACTUALLY score >= 0.65f count toward `matched`.
     */
    private fun scoreOpeningWithSkipTolerance(
        spokenWordSkels: List<String>,
        candidateWordSkels: Array<String>
    ): Pair<Int, Float> {
        if (spokenWordSkels.isEmpty() || candidateWordSkels.isEmpty()) return 0 to 0f

        var matched = 0
        var totalScore = 0f
        var candIdx = 0
        var skippedOne = false

        for (sIdx in spokenWordSkels.indices) {
            val sw = spokenWordSkels[sIdx]
            if (sw.isEmpty() || candIdx > candidateWordSkels.lastIndex) break

            val directSim = wordSimilarity(sw, candidateWordSkels[candIdx])
            if (directSim >= 0.65f) {
                matched++
                totalScore += directSim
                candIdx++
                continue
            }

            if (!skippedOne && candIdx + 1 <= candidateWordSkels.lastIndex) {
                val nextSim = wordSimilarity(sw, candidateWordSkels[candIdx + 1])
                if (nextSim >= 0.65f) {
                    skippedOne = true
                    matched++
                    totalScore += nextSim
                    candIdx += 2
                    continue
                }
            }

            break
        }

        val avgScore = if (matched > 0) totalScore / matched else 0f
        return matched to avgScore
    }

    /**
     * Counts DISTINCT spoken words matched in a 3-pangti block.
     * Returns (totalDistinctMatches, distinctiveLongWordMatches) where long >= 3 consonants.
     */
    private fun countDistinctBlockWordMatches(
        uniqueSpokenWordSkels: List<String>,
        startIdx: Int,
        endIdx: Int,
        wordSkelsCache: Array<Array<String>>,
        minWordScore: Float = 0.65f
    ): Pair<Int, Int> {
        var matched = 0
        var longMatched = 0
        for (sw in uniqueSpokenWordSkels) {
            if (sw.isEmpty()) continue
            var found = false
            for (i in startIdx..endIdx) {
                val lineWords = wordSkelsCache[i]
                for (cw in lineWords) {
                    if (wordSimilarity(sw, cw) >= minWordScore) {
                        found = true
                        break
                    }
                }
                if (found) break
            }
            if (found) {
                matched++
                if (sw.length >= 3) longMatched++
            }
        }
        return matched to longMatched
    }

    private fun wordSimilarity(spoken: String, candidate: String): Float {
        if (spoken.isEmpty() || candidate.isEmpty()) return 0f
        if (spoken == candidate) return 1f
        if (spoken.length <= 2 || candidate.length <= 2) {
            return if (spoken == candidate) 1f else 0f
        }
        return normalizedLevenshtein(spoken, candidate)
    }

    /**
     * FAST LOCKED-SHABAD MATCH (< 0.05 ms):
     * Checks 2–3 spoken words against the FIRST words of ±12 pangtis.
     * Requires >= 2 real matched words AND >= 0.65f score.
     */
    fun matchLocalWindowFast(
        spokenText: String,
        mainAnchorShabad: Shabad,
        mainAnchorLineId: Long?,
        activeDisplayedLineId: Long?,
        topK: Int = 5
    ): List<VoiceMatchResult> {
        if (mainAnchorShabad.lines.isEmpty()) return emptyList()
        ensureLockedShabadCache(mainAnchorShabad)

        val allWords = spokenText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        if (allWords.size < 2) return emptyList()

        val anchorIdx = mainAnchorShabad.lines.indexOfFirst { it.id == mainAnchorLineId }.coerceAtLeast(0)
        val windowStart = max(0, anchorIdx - 12)
        val windowEnd = min(mainAnchorShabad.lines.lastIndex, anchorIdx + 12)

        val tail3Skels = allWords.takeLast(3).map { toPhoneticSkeleton(it) }.filter { it.isNotEmpty() }
        val tail2Skels = allWords.takeLast(2).map { toPhoneticSkeleton(it) }.filter { it.isNotEmpty() }
        if (tail2Skels.size < 2) return emptyList()

        val results = ArrayList<VoiceMatchResult>(6)

        for (i in windowStart..windowEnd) {
            val candidate = mainAnchorShabad.lines[i]
            if (candidate.id == activeDisplayedLineId) continue

            val (gCount3, gScore3) = scoreOpeningWithSkipTolerance(tail3Skels, lockedOpenGurmukhiWords[i])
            val (rCount3, rScore3) = if (lockedOpenRomanWords[i].isNotEmpty()) {
                scoreOpeningWithSkipTolerance(tail3Skels, lockedOpenRomanWords[i])
            } else 0 to 0f

            val (gCount2, gScore2) = scoreOpeningWithSkipTolerance(tail2Skels, lockedOpenGurmukhiWords[i])
            val (rCount2, rScore2) = if (lockedOpenRomanWords[i].isNotEmpty()) {
                scoreOpeningWithSkipTolerance(tail2Skels, lockedOpenRomanWords[i])
            } else 0 to 0f

            val bestMatchedWords = max(max(gCount3, rCount3), max(gCount2, rCount2))
            if (bestMatchedWords < 2) continue

            val bestWordScore = max(max(gScore3, rScore3), max(gScore2, rScore2))

            val tailSkel = if (tail3Skels.size >= 3) tail3Skels.joinToString("") else tail2Skels.joinToString("")
            val prefixScore = max(
                prefixAlignedSimilarity(tailSkel, lockedOpenGurmukhi4[i]),
                if (lockedOpenRoman4[i].isNotEmpty()) prefixAlignedSimilarity(tailSkel, lockedOpenRoman4[i]) else 0f
            )

            val finalScore = max(bestWordScore, prefixScore)
            if (finalScore >= 0.65f) {
                val forwardBoost = if (i == anchorIdx + 1) 0.03f else if (i == anchorIdx + 2) 0.015f else 0f
                results.add(
                    VoiceMatchResult(
                        pangti = candidate,
                        confidence = (finalScore + forwardBoost).coerceAtMost(1.0f),
                        matchedWords = bestMatchedWords,
                        isLocalWindowMatch = true
                    )
                )
            }
        }

        return results.sortedWith(
            compareByDescending<VoiceMatchResult> { it.matchedWords }.thenByDescending { it.confidence }
        ).take(topK)
    }

    /**
     * STRICT GLOBAL SHABAD LOCK (< 2 ms via bigram index):
     * Prevents random locks caused by common 1–2 letter words (ਮੈ, ਨਾ, ਰਹੇ, ਬਿਨ, ਹਰਿ).
     * Requires:
     * - >= 4 distinct matched words (OR >= 3 if >= 2 are distinctive >= 3 consonant words)
     * - >= 55% of unique spoken words present in the 3-pangti block
     * - >= minScore (default 0.70f) phonetic sequence similarity
     */
    @Synchronized
    fun matchGlobalShabad(
        spokenText: String,
        corpus: List<Pangti>,
        minScore: Float = 0.70f,
        topK: Int = 5
    ): List<VoiceMatchResult> {
        ensureCache(corpus)
        if (corpus.isEmpty()) return emptyList()

        val allWords = spokenText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        if (allWords.size < 5) return emptyList()

        val discoveryWords = allWords.takeLast(8)
        val discoveryWordSkels = discoveryWords.map { toPhoneticSkeleton(it) }.filter { it.isNotEmpty() }
        val uniqueDiscoverySkels = discoveryWordSkels.distinct()
        val querySkeleton = discoveryWordSkels.joinToString("")
        if (uniqueDiscoverySkels.size < 4 || querySkeleton.length < 8) return emptyList()

        val latestTailSkeleton = toPhoneticSkeleton(discoveryWords.takeLast(3).joinToString(" "))
        val queryBigrams = extractUniqueQueryBigrams(querySkeleton)
        if (queryBigrams.isEmpty()) return emptyList()

        val counts = reusableHitCounts
        counts.fill(0)
        for (bg in queryBigrams) {
            val posting = bigramPostings[bg]
            for (idx in posting) counts[idx]++
        }

        val minSharedBigrams = max(3, (queryBigrams.size * 0.40f).toInt())
        val topIndices = IntArray(40) { -1 }
        val topHits = IntArray(40) { 0 }
        var minTopHit = 0

        for (i in counts.indices) {
            val h = counts[i]
            if (h >= minSharedBigrams && h > minTopHit) {
                var pos = 39
                while (pos > 0 && topHits[pos - 1] < h) {
                    topHits[pos] = topHits[pos - 1]
                    topIndices[pos] = topIndices[pos - 1]
                    pos--
                }
                topHits[pos] = h
                topIndices[pos] = i
                minTopHit = topHits[39]
            }
        }

        val blockMatches = ArrayList<VoiceMatchResult>(8)
        for (k in 0 until 40) {
            val i = topIndices[k]
            if (i < 0) break

            val end = min(corpus.lastIndex, i + 2)
            val (gMatched, gLong) = countDistinctBlockWordMatches(uniqueDiscoverySkels, i, end, gurmukhiWordSkelsCache)
            val (rMatched, rLong) = countDistinctBlockWordMatches(uniqueDiscoverySkels, i, end, romanWordSkelsCache)

            val bestMatched = max(gMatched, rMatched)
            val bestLong = if (gMatched >= rMatched) gLong else rLong

            // Word quality gate: block random matches made purely of short common words
            val passesWordQuality = bestMatched >= 4 || (bestMatched >= 3 && bestLong >= 2)
            if (!passesWordQuality) continue

            val wordOverlapRatio = bestMatched.toFloat() / uniqueDiscoverySkels.size.toFloat()
            if (wordOverlapRatio < 0.55f) continue

            val blockScore = max(
                slidingSimilarity(querySkeleton, gurmukhiMultiLineCache[i]),
                if (romanMultiLineCache[i].isNotEmpty()) slidingSimilarity(querySkeleton, romanMultiLineCache[i]) else 0f
            )

            if (blockScore >= minScore) {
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
                // Blend sequence similarity with word overlap ratio for cleaner ranking
                val blendedScore = (blockScore * 0.7f + wordOverlapRatio * 0.3f).coerceAtMost(1.0f)
                blockMatches.add(
                    VoiceMatchResult(
                        pangti = corpus[bestLineIdx],
                        confidence = blendedScore,
                        matchedWords = bestMatched,
                        isLocalWindowMatch = false
                    )
                )
            }
        }

        return blockMatches
            .distinctBy { it.pangti.id }
            .sortedWith(compareByDescending<VoiceMatchResult> { it.matchedWords }.thenByDescending { it.confidence })
            .take(topK)
    }

    private fun prefixAlignedSimilarity(spoken: String, candidateStart: String): Float {
        if (spoken.isEmpty() || candidateStart.isEmpty()) return 0f
        if (candidateStart.startsWith(spoken) && spoken.length >= 3) return 0.98f
        if (spoken.startsWith(candidateStart) && candidateStart.length >= 3) return 0.92f
        val compareLen = min(candidateStart.length, spoken.length + 2)
        return normalizedLevenshtein(spoken, candidateStart.substring(0, compareLen))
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
        if (target.length <= qLen + 3) return normalizedLevenshtein(query, target)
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
