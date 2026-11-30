package com.livegurbanitv.gurbanidisplay.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class MeaningLanguage(
    val code: String,
    val label: String
)

val SUPPORTED_MEANING_LANGUAGES = listOf(
    MeaningLanguage("pa", "ਪੰਜਾਬੀ (Punjabi)"),
    MeaningLanguage("en", "English"),
    MeaningLanguage("hi", "हिन्दी (Hindi)"),
    MeaningLanguage("es", "Español (Spanish)"),
    MeaningLanguage("fr", "Français (French)")
)

/**
 * Exact schema matching verses.json
 */
@Serializable
data class VerseJsonRecord(
    val ang: Int,
    @SerialName("verse_index") val verseIndex: Int = 1,
    val author: String = "",
    val gurmukhi: String,
    val transliteration: String = "",
    val english: String = "",
    val punjabi: String = "",
    val hindi: String = ""
)

@Serializable
data class Pangti(
    val id: Long,
    val shabadId: Int,
    val ang: Int,
    val source: String,
    val raag: String,
    val gurmukhi: String,
    val transliteration: String = "",
    val englishTranslation: String = "",
    val punjabiTranslation: String = "",
    val meanings: Map<String, String> = emptyMap(),
    val gurmukhiInitials: String = "",
    val romanInitials: String = ""
) {
    fun getMeaningFor(langCode: String): String {
        val fromMap = meanings[langCode]
        if (!fromMap.isNullOrBlank()) return fromMap
        return when (langCode) {
            "pa" -> punjabiTranslation
            "en" -> englishTranslation
            else -> ""
        }
    }
}

@Serializable
data class Shabad(
    val shabadId: Int,
    val ang: Int,
    val source: String,
    val raag: String,
    val lines: List<Pangti>
)

@Serializable
data class BroadcastPayload(
    val isBlankScreen: Boolean = false,
    val gurmukhi: String = "",
    val transliteration: String = "",
    val translation: String = "",
    val orderedMeanings: List<String> = emptyList(),
    val sourceInfo: String = "",
    val fontScale: Float = 1.0f,
    val themeMode: String = "DARPAN_TRICOLOR"
)

@Serializable
data class PdfIndexedLine(
    val docTitle: String,
    val pageNumber: Int,
    val text: String,
    val pronunciation: String = "",
    val meaning: String = "",
    val normalizedTokens: List<String> = emptyList()
)

@Serializable
data class SyncManifest(
    val version: String = "1.0",
    val lastUpdated: String = "",
    val totalShabads: Int = 0,
    val pangtis: List<Pangti> = emptyList()
)
