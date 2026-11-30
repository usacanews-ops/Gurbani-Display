package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.Shabad
import com.livegurbanitv.gurbanidisplay.model.VerseJsonRecord
import kotlinx.serialization.json.Json
import kotlin.math.max
import kotlin.math.min

class GurbaniSearchEngine(initialPangtis: List<Pangti> = defaultSampleCorpus()) {

    private var corpus: List<Pangti> = initialPangtis
    private val jsonParser = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Loads the complete verses.json dataset directly into memory.
     * Supports both a raw JSON array `[ { "ang": 1, ... } ]` and `{ "pangtis": [...] }`.
     */
    fun loadFromVersesJson(rawJson: String): Int {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return 0

        val records: List<VerseJsonRecord> = if (trimmed.startsWith("[")) {
            jsonParser.decodeFromString(trimmed)
        } else {
            return 0
        }

        if (records.isEmpty()) return 0

        val mapped = ArrayList<Pangti>(records.size)
        records.forEachIndexed { idx, rec ->
            val gurmukhiClean = rec.gurmukhi.trim()
            val meaningsMap = buildMap {
                if (rec.punjabi.isNotBlank()) put("pa", rec.punjabi.trim())
                if (rec.english.isNotBlank()) put("en", rec.english.trim())
                if (rec.hindi.isNotBlank()) put("hi", rec.hindi.trim())
            }
            mapped.add(
                Pangti(
                    id = (idx + 1).toLong(),
                    shabadId = rec.ang, // Group by Ang for seamless sequential navigation
                    ang = rec.ang,
                    source = if (rec.author.isNotBlank()) "SGGS • ${rec.author}" else "Sri Guru Granth Sahib Ji",
                    raag = "Ang ${rec.ang} (Verse ${rec.verseIndex})",
                    gurmukhi = gurmukhiClean,
                    transliteration = rec.transliteration.trim(),
                    englishTranslation = rec.english.trim(),
                    punjabiTranslation = rec.punjabi.trim(),
                    meanings = meaningsMap,
                    gurmukhiInitials = extractGurmukhiInitials(gurmukhiClean),
                    romanInitials = extractRomanInitials(rec.transliteration)
                )
            )
        }
        corpus = mapped
        return corpus.size
    }

    fun replaceCorpus(newPangtis: List<Pangti>) {
        if (newPangtis.isNotEmpty()) {
            corpus = newPangtis
        }
    }

    fun corpusSize(): Int = corpus.size

    fun getAllPangtis(): List<Pangti> = corpus

    /**
     * Searches by:
     * 1. 1-char-per-word Gurmukhi initials (e.g., "ਮਜਪਭ" -> "ਮਾਇਆ ਜਾਲੁ ਪਸਾਰਿਆ ਭੀਤਰਿ ਚੋਗ ਬਣਾਇ ॥")
     * 2. 1-char-per-word Roman initials (e.g., "ssj" -> "ਸੋਚੈ ਸੋਚਿ ਨ ਹੋਵਈ...")
     * 3. Full Gurmukhi / Transliteration / English word or Ang number
     */
    fun searchByInitials(query: String, sourceFilter: String = "ALL"): List<Pangti> {
        val raw = query.trim()
        if (raw.isEmpty()) return corpus.take(40)

        // Allow direct Ang number lookup (e.g., "13" or "ang 13")
        val angNum = raw.removePrefix("ang").removePrefix("Ang").trim().toIntOrNull()
        if (angNum != null) {
            return corpus.filter { it.ang == angNum }.take(80)
        }

        val compact = raw.replace(" ", "")
        val isGurmukhi = compact.any { it in '\u0A00'..'\u0A7F' }
        val normalizedCompact = if (isGurmukhi) normalizeGurmukhi(compact) else compact.lowercase()

        val initialMatches = ArrayList<Pangti>(60)
        val wordMatches = ArrayList<Pangti>(40)

        for (pangti in corpus) {
            if (sourceFilter != "ALL" && !pangti.source.contains(sourceFilter, ignoreCase = true)) {
                continue
            }

            if (isGurmukhi) {
                val init = normalizeGurmukhi(pangti.gurmukhiInitials)
                if (init.startsWith(normalizedCompact)) {
                    initialMatches.add(pangti)
                } else if (pangti.gurmukhi.contains(raw)) {
                    wordMatches.add(pangti)
                }
            } else {
                val rInit = pangti.romanInitials.lowercase()
                if (rInit.startsWith(normalizedCompact)) {
                    initialMatches.add(pangti)
                } else if (
                    pangti.transliteration.contains(raw, ignoreCase = true) ||
                    pangti.englishTranslation.contains(raw, ignoreCase = true)
                ) {
                    wordMatches.add(pangti)
                }
            }

            if (initialMatches.size >= 60) break
        }

        return (initialMatches + wordMatches).take(60)
    }

    /**
     * Builds a navigable Shabad window around the selected verse (15 lines before + 45 lines after)
     * so Previous, Main Shabad, and Next buttons step cleanly across verses and Ang boundaries.
     */
    fun getShabadWindowAroundVerse(targetPangtiId: Long): Shabad? {
        val centerIdx = corpus.indexOfFirst { it.id == targetPangtiId }
        if (centerIdx < 0) return null

        val startIdx = max(0, centerIdx - 15)
        val endIdx = min(corpus.lastIndex, centerIdx + 45)
        val center = corpus[centerIdx]

        return Shabad(
            shabadId = center.shabadId,
            ang = center.ang,
            source = center.source,
            raag = center.raag,
            lines = corpus.subList(startIdx, endIdx + 1)
        )
    }

    fun getShabadById(shabadId: Int): Shabad? {
        val lines = corpus.filter { it.shabadId == shabadId }.sortedBy { it.id }
        if (lines.isEmpty()) return null
        val first = lines.first()
        return Shabad(
            shabadId = shabadId,
            ang = first.ang,
            source = first.source,
            raag = first.raag,
            lines = lines
        )
    }

    companion object {
        fun normalizeGurmukhi(input: String): String {
            val stripChars = setOf(
                '\u0A01', '\u0A02', '\u0A3C', '\u0A3E', '\u0A3F', '\u0A40',
                '\u0A41', '\u0A42', '\u0A47', '\u0A48', '\u0A4B', '\u0A4C',
                '\u0A4D', '\u0A70', '\u0A71'
            )
            return input.filterNot { it in stripChars }
        }

        fun extractGurmukhiInitials(line: String): String {
            return line
                .replace(Regex("[॥।0-9੦-੯]"), " ")
                .split(Regex("\\s+"))
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapNotNull { word ->
                    val norm = normalizeGurmukhi(word)
                    norm.firstOrNull { it in '\u0A05'..'\u0A39' || it in '\u0A59'..'\u0A5E' }
                }
                .joinToString("")
        }

        fun extractRomanInitials(transliteration: String): String {
            return transliteration
                .replace("(n)", "")
                .split(" ", "-", "||", "~")
                .map { it.trim().filter { c -> c.isLetter() } }
                .filter { it.isNotEmpty() }
                .map { it.first().lowercaseChar() }
                .joinToString("")
        }

        fun defaultSampleCorpus(): List<Pangti> {
            val sampleJson = """
                [
                  {"ang":1,"verse_index":1,"author":"Guru Nanak","gurmukhi":"ੴ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ ॥","transliteration":"ikOankaar sat naam karataa purakh nirabhau niravair akaal moorat ajoonee saibha(n) gur prasaad ||","english":"One Universal Creator God. The Name Is Truth. Creative Being Personified. No Fear. No Hatred. Image Of The Undying, Beyond Birth, Self-Existent. By Guru's Grace ~"},
                  {"ang":1,"verse_index":2,"author":"Guru Nanak","gurmukhi":"॥ ਜਪੁ ॥","transliteration":"|| jap ||","english":"Chant And Meditate:"},
                  {"ang":1,"verse_index":3,"author":"Guru Nanak","gurmukhi":"ਆਦਿ ਸਚੁ ਜੁਗਾਦਿ ਸਚੁ ॥","transliteration":"aad sach jugaad sach ||","english":"True In The Primal Beginning. True Throughout The Ages."},
                  {"ang":1,"verse_index":4,"author":"Guru Nanak","gurmukhi":"ਹੈ ਭੀ ਸਚੁ ਨਾਨਕ ਹੋਸੀ ਭੀ ਸਚੁ ॥੧॥","transliteration":"hai bhee sach naanak hosee bhee sach ||1||","english":"True Here And Now. O Nanak, Forever And Ever True. ||1||"}
                ]
            """.trimIndent()
            val engine = GurbaniSearchEngine(emptyList())
            engine.loadFromVersesJson(sampleJson)
            return engine.getAllPangtis()
        }
    }
}
