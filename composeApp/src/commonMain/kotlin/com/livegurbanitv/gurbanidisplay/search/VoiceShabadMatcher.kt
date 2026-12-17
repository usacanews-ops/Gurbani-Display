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
    private var gurmukhiWordSkelsCache = emptyArray<Array<String>>()
    private var romanWordSkelsCache = emptyArray<Array<String>>()

    private var bigramPostings: Array<IntArray> = emptyArray()
    private var reusableHitCounts = IntArray(0)

    // Pre-cached opening & ending phonetic skeletons for the locked Shabad
    private var cachedLockedShabadId: Int = -1
    private var cachedLockedLineCount: Int = -1
    private var lockedOpenGurmukhiWords: Array<Array<String>> = emptyArray()
    private var lockedOpenRomanWords: Array<Array<String>> = emptyArray()
    private var lockedOpenGurmukhi2: Array<String> = emptyArray()
    private var lockedOpenRoman2: Array<String> = emptyArray()
    private var lockedOpenGurmukhi3: Array<String> = emptyArray()
    private var lockedOpenRoman3: Array<String> = emptyArray()
    private var lockedEndGurmukhi2: Array<String> = emptyArray()
    private var lockedEndRoman2: Array<String> = emptyArray()
    private var lockedIsRahao: BooleanArray = BooleanArray(0)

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
                .take(4)
                .map { toPhoneticSkeleton(it) }
                .filter { it.isNotEmpty() }
                .toTypedArray()
        }
        lockedOpenRomanWords = Array(m) { i ->
            cleanGurbaniWords(shabad.lines[i].transliteration)
                .take(4)
                .map { toPhoneticSkeleton(it) }
                .filter { it.isNotEmpty() }
                .toTypedArray()
        }
        lockedOpenGurmukhi2 = Array(m) { i ->
            lockedOpenGurmukhiWords[i].take(2).joinToString("")
        }
        lockedOpenRoman2 = Array(m) { i ->
            lockedOpenRomanWords[i].take(2).joinToString("")
        }
        lockedOpenGurmukhi3 = Array(m) { i ->
            lockedOpenGurmukhiWords[i].take(4).joinToString("")
        }
        lockedOpenRoman3 = Array(m) { i ->
            lockedOpenRomanWords[i].take(4).joinToString("")
        }
        lockedEndGurmukhi2 = Array(m) { i ->
            val words = cleanGurbaniWords(shabad.lines[i].gurmukhi)
            toPhoneticSkeleton(words.takeLast(2).joinToString(" "))
        }
        lockedEndRoman2 = Array(m) { i ->
            val words = cleanGurbaniWords(shabad.lines[i].transliteration)
            toPhoneticSkeleton(words.takeLast(2).joinToString(" "))
        }
        lockedIsRahao = BooleanArray(m) { i ->
            shabad.lines[i].gurmukhi.contains("ਰਹਾਉ") ||
                shabad.lines[i].transliteration.contains("rahao", ignoreCase = true)
        }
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
     * Checks how many spoken word skeletons match candidate opening words in order.
     * Returns (matchedCount, thirdWordMatched).
     */
    private fun countOrderedOpeningWordMatches(
        spokenWordSkels: List<String>,
        candidateWordSkels: Array<String>,
        minWordScore: Float = 0.65f
    ): Pair<Int, Boolean> {
        if (spokenWordSkels.isEmpty() || candidateWordSkels.isEmpty()) return 0 to false
        var matched = 0
        var candIdx = 0
        var thirdMatched = false

        for (sIdx in spokenWordSkels.indices) {
            val sw = spokenWordSkels[sIdx]
            if (sw.isEmpty()) continue
            var foundAt = -1
            val searchEnd = min(candidateWordSkels.lastIndex, candIdx + 1)
            for (j in candIdx..searchEnd) {
                val cw = candidateWordSkels[j]
                val sim = wordSimilarity(sw, cw)
                if (sim >= minWordScore) {
                    foundAt = j
                    break
                }
            }
            if (foundAt != -1) {
                matched++
                if (sIdx == 2) thirdMatched = true
                candIdx = foundAt + 1
            }
        }
        return matched to thirdMatched
    }

    /**
     * Counts how many distinct spoken words match words inside a candidate 3-pangti block
     * (each word must score >= minWordScore).
     */
    private fun countBlockWordMatches(
        spokenWordSkels: List<String>,
        startIdx: Int,
        endIdx: Int,
        wordSkelsCache: Array<Array<String>>,
        minWordScore: Float = 0.65f
    ): Int {
        if (spokenWordSkels.isEmpty()) return 0
        var matched = 0
        for (sw in spokenWordSkels) {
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
            if (found) matched++
        }
        return matched
    }

    private fun wordSimilarity(spoken: String, candidate: String): Float {
        if (spoken.isEmpty() || candidate.isEmpty()) return 0f
        if (spoken == candidate) return 1f
        // For very short 1–2 consonant words, require exact equality to avoid false hits
        if (spoken.length <= 2 || candidate.length <= 2) {
            return if (spoken == candidate) 1f else 0f
        }
        return normalizedLevenshtein(spoken, candidate)
    }

    /**
     * Adaptive Locked-Shabad Pangti Matcher (< 0.05 ms):
     * 1. Never triggers on 1 word.
     * 2. Requires at least 2 individually matched opening words (>= 0.65 each).
     * 3. If 2+ pangtis in ±12 share similar opening 2 words (anaphora), requires 3 matched words
     *    including the 3rd distinguishing word.
     * 4. Rolling latest 2–3 spoken words + previous-line ending check for mid-stream transitions.
     * 5. Directional (N+1, N+2) & Rahao priority.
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

        // Require at least 2 spoken words
        if (allWords.size < 2) return emptyList()

        val anchorIdx = mainAnchorShabad.lines.indexOfFirst { it.id == mainAnchorLineId }.coerceAtLeast(0)
        val activeIdx = mainAnchorShabad.lines.indexOfFirst { it.id == activeDisplayedLineId }
        val windowStart = max(0, anchorIdx - 12)
        val windowEnd = min(mainAnchorShabad.lines.lastIndex, anchorIdx + 12)

        val tail2Words = allWords.takeLast(2)
        val tail3Words = allWords.takeLast(3)
        val tail2WordSkels = tail2Words.map { toPhoneticSkeleton(it) }.filter { it.isNotEmpty() }
        val tail3WordSkels = tail3Words.map { toPhoneticSkeleton(it) }.filter { it.isNotEmpty() }
        val tail2Skel = tail2WordSkels.joinToString("")
        val tail3Skel = tail3WordSkels.joinToString("")

        if (tail2WordSkels.size < 2 || tail2Skel.length < 3) return emptyList()

        // Check if words right before tail2/tail3 match the ending of the currently displayed pangti
        var finishedPreviousLine = false
        if (activeIdx in mainAnchorShabad.lines.indices && allWords.size >= 4) {
            val preTailWords = allWords.dropLast(2).takeLast(3)
            val preTailSkel = toPhoneticSkeleton(preTailWords.joinToString(" "))
            if (preTailSkel.length >= 3) {
                val endScore = max(
                    slidingSimilarity(preTailSkel, lockedEndGurmukhi2[activeIdx]),
                    if (lockedEndRoman2[activeIdx].isNotEmpty()) slidingSimilarity(preTailSkel, lockedEndRoman2[activeIdx]) else 0f
                )
                if (endScore >= 0.65f) {
                    finishedPreviousLine = true
                }
            }
        }

        val localMatches = ArrayList<VoiceMatchResult>(6)

        for (i in windowStart..windowEnd) {
            val candidate = mainAnchorShabad.lines[i]
            if (candidate.id == activeDisplayedLineId) continue

            val hasDuplicateOpening2 = hasTwinOpening2InWindow(i, windowStart, windowEnd)

            val rawScore: Float = if (hasDuplicateOpening2) {
                // Twin opening 2 words exist in this Shabad -> require 3 spoken words & 3 matched words
                if (tail3WordSkels.size < 3 || tail3Skel.length < 5) {
                    0f
                } else {
                    val (gMatched, gThird) = countOrderedOpeningWordMatches(tail3WordSkels, lockedOpenGurmukhiWords[i])
                    val (rMatched, rThird) = if (lockedOpenRomanWords[i].isNotEmpty()) {
                        countOrderedOpeningWordMatches(tail3WordSkels, lockedOpenRomanWords[i])
                    } else {
                        0 to false
                    }
                    val passesWordGate = (gMatched >= 3 && gThird) || (rMatched >= 3 && rThird)
                    if (!passesWordGate) {
                        0f
                    } else {
                        max(
                            prefixAlignedSimilarity(tail3Skel, lockedOpenGurmukhi3[i]),
                            if (lockedOpenRoman3[i].isNotEmpty()) prefixAlignedSimilarity(tail3Skel, lockedOpenRoman3[i]) else 0f
                        )
                    }
                }
            } else {
                // Opening 2 words are unique in ±12 -> require at least 2 individually matched words
                val (gMatched2, _) = countOrderedOpeningWordMatches(tail2WordSkels, lockedOpenGurmukhiWords[i])
                val (rMatched2, _) = if (lockedOpenRomanWords[i].isNotEmpty()) {
                    countOrderedOpeningWordMatches(tail2WordSkels, lockedOpenRomanWords[i])
                } else {
                    0 to false
                }
                val (gMatched3, _) = if (tail3WordSkels.size >= 3) {
                    countOrderedOpeningWordMatches(tail3WordSkels, lockedOpenGurmukhiWords[i])
                } else {
                    0 to false
                }
                val (rMatched3, _) = if (tail3WordSkels.size >= 3 && lockedOpenRomanWords[i].isNotEmpty()) {
                    countOrderedOpeningWordMatches(tail3WordSkels, lockedOpenRomanWords[i])
                } else {
                    0 to false
                }

                val passesWordGate = gMatched2 >= 2 || rMatched2 >= 2 || gMatched3 >= 2 || rMatched3 >= 2
                if (!passesWordGate) {
                    0f
                } else {
                    val score2 = max(
                        prefixAlignedSimilarity(tail2Skel, lockedOpenGurmukhi2[i]),
                        if (lockedOpenRoman2[i].isNotEmpty()) prefixAlignedSimilarity(tail2Skel, lockedOpenRoman2[i]) else 0f
                    )
                    val score3 = if (tail3WordSkels.size >= 3) {
                        max(
                            prefixAlignedSimilarity(tail3Skel, lockedOpenGurmukhi3[i]),
                            if (lockedOpenRoman3[i].isNotEmpty()) prefixAlignedSimilarity(tail3Skel, lockedOpenRoman3[i]) else 0f
                        )
                    } else {
                        0f
                    }
                    max(score2, score3)
                }
            }

            if (rawScore >= 0.65f) {
                var priorityBoost = 0f
                if (i == anchorIdx + 1) priorityBoost += 0.045f
                else if (i == anchorIdx + 2) priorityBoost += 0.025f
                if (lockedIsRahao[i]) priorityBoost += 0.025f
                if (finishedPreviousLine && (i == activeIdx + 1 || lockedIsRahao[i])) {
                    priorityBoost += 0.03f
                }

                localMatches.add(
                    VoiceMatchResult(
                        pangti = candidate,
                        confidence = (rawScore + priorityBoost).coerceAtMost(1.0f),
                        isLocalWindowMatch = true
                    )
                )
            }
        }

        return localMatches.sortedByDescending { it.confidence }.take(topK)
    }

    /**
     * Checks if another pangti in [windowStart..windowEnd] shares >= 75% similarity
     * on the first 2 words (common in Shabads with repeated opening words).
     */
    private fun hasTwinOpening2InWindow(targetIdx: Int, windowStart: Int, windowEnd: Int): Boolean {
        val targetG2 = lockedOpenGurmukhi2[targetIdx]
        if (targetG2.length < 2) return false
        for (j in windowStart..windowEnd) {
            if (j == targetIdx) continue
            val otherG2 = lockedOpenGurmukhi2[j]
            if (otherG2.isNotEmpty() && normalizedLevenshtein(targetG2, otherG2) >= 0.75f) {
                return true
            }
        }
        return false
    }

    /**
     * Indexed Global Shabad Discovery (< 2ms on background thread):
     * Matches 6–12 spoken words across 2–3 consecutive pangtis across all Banis.
     * Requires at least 3 individually matched words (or 2 long distinctive words with skeleton >= 4)
     * AND >= minScore overall sequence similarity.
     */
    @Synchronized
    fun matchGlobalShabad(
        spokenText: String,
        corpus: List<Pangti>,
        minScore: Float = 0.68f,
        topK: Int = 5
    ): List<VoiceMatchResult> {
        ensureCache(corpus)
        if (corpus.isEmpty()) return emptyList()

        val allWords = spokenText.trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }

        if (allWords.size < 6) return emptyList()

        val discoveryWords = allWords.takeLast(12)
        val discoveryWordSkels = discoveryWords.map { toPhoneticSkeleton(it) }.filter { it.isNotEmpty() }
        val querySkeleton = discoveryWordSkels.joinToString("")
        if (discoveryWordSkels.size < 3 || querySkeleton.length < 8) return emptyList()

        val latestTailSkeleton = toPhoneticSkeleton(discoveryWords.takeLast(4).joinToString(" "))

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

        val minSharedBigrams = max(2, (queryBigrams.size * 0.40f).toInt())

        val topIndices = IntArray(40) { -1 }
        val topHits = IntArray(40) { 0 }
        var minTopHit = 0

        for (i in counts.indices) {
            val h = counts[i]
            if (h >= minSharedBigrams && h > minTopHit) {
                var insertPos = 39
                while (insertPos > 0 && topHits[insertPos - 1] < h) {
                    topHits[insertPos] = topHits[insertPos - 1]
                    topIndices[insertPos] = topIndices[insertPos - 1]
                    insertPos--
                }
                topHits[insertPos] = h
                topIndices[insertPos] = i
                minTopHit = topHits[39]
            }
        }

        val blockMatches = ArrayList<VoiceMatchResult>(8)
        for (k in 0 until 40) {
            val i = topIndices[k]
            if (i < 0) break

            val end = min(corpus.lastIndex, i + 2)

            // Word-level gate: require >= 3 matched words in the 3-pangti block
            // (or >= 2 matched long distinctive words with skeleton length >= 4)
            val gWordMatches = countBlockWordMatches(discoveryWordSkels, i, end, gurmukhiWordSkelsCache)
            val rWordMatches = countBlockWordMatches(discoveryWordSkels, i, end, romanWordSkelsCache)
            val maxWordMatches = max(gWordMatches, rWordMatches)
            if (maxWordMatches < 2) continue
            if (maxWordMatches == 2) {
                val longSpokenSkels = discoveryWordSkels.filter { it.length >= 4 }
                val gLongMatches = countBlockWordMatches(longSpokenSkels, i, end, gurmukhiWordSkelsCache)
                val rLongMatches = countBlockWordMatches(longSpokenSkels, i, end, romanWordSkelsCache)
                if (max(gLongMatches, rLongMatches) < 2) continue
            }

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

    private fun prefixAlignedSimilarity(spoken: String, candidateStart: String): Float {
        if (spoken.isEmpty() || candidateStart.isEmpty()) return 0f
        if (candidateStart.startsWith(spoken) && spoken.length >= 3) return 0.98f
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
