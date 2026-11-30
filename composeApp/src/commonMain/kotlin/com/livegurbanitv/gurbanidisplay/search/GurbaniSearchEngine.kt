package com.livegurbanitv.gurbanidisplay.search

import com.livegurbanitv.gurbanidisplay.model.Pangti
import com.livegurbanitv.gurbanidisplay.model.Shabad

class GurbaniSearchEngine(initialPangtis: List<Pangti> = defaultSampleCorpus()) {

    private var corpus: List<Pangti> = initialPangtis

    fun replaceCorpus(newPangtis: List<Pangti>) {
        if (newPangtis.isNotEmpty()) {
            corpus = newPangtis
        }
    }

    fun corpusSize(): Int = corpus.size

    fun getAllPangtis(): List<Pangti> = corpus

    fun searchByInitials(query: String, sourceFilter: String = "ALL"): List<Pangti> {
        val clean = query.trim().replace(" ", "")
        if (clean.isEmpty()) return emptyList()

        val isGurmukhi = clean.any { it in '\u0A00'..'\u0A7F' }
        val normalizedQuery = if (isGurmukhi) normalizeGurmukhi(clean) else clean.lowercase()

        return corpus.asSequence()
            .filter { sourceFilter == "ALL" || it.source.equals(sourceFilter, ignoreCase = true) }
            .filter { pangti ->
                if (isGurmukhi) {
                    normalizeGurmukhi(pangti.gurmukhiInitials).startsWith(normalizedQuery)
                } else {
                    pangti.romanInitials.lowercase().startsWith(normalizedQuery)
                }
            }
            .take(60)
            .toList()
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
            return line.split(" ", "॥", "।")
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.all { ch -> ch.isDigit() || ch in '\u0A66'..'\u0A6F' } }
                .mapNotNull { word -> word.firstOrNull { it in '\u0A05'..'\u0A39' || it in '\u0A59'..'\u0A5E' } }
                .joinToString("")
        }

        fun extractRomanInitials(transliteration: String): String {
            return transliteration.split(" ", "-", "||")
                .map { it.trim().filter { c -> c.isLetter() } }
                .filter { it.isNotEmpty() }
                .map { it.first().lowercaseChar() }
                .joinToString("")
        }

        fun defaultSampleCorpus(): List<Pangti> {
            val raw = listOf(
                Triple(1, 1, "ੴ ਸਤਿ ਨਾਮੁ ਕਰਤਾ ਪੁਰਖੁ ਨਿਰਭਉ ਨਿਰਵੈਰੁ ਅਕਾਲ ਮੂਰਤਿ ਅਜੂਨੀ ਸੈਭੰ ਗੁਰ ਪ੍ਰਸਾਦਿ ॥") to
                    Triple("ik-oankaar sat naam kartaa purakh nirbha-o nirvair akaal moorat ajoonee saibhan gur parsaad.",
                        "One Universal Creator God. The Name Is Truth. Creative Being Personified.",
                        "ਇੱਕ ਅਕਾਲ ਪੁਰਖ ਹੈ, ਜਿਸ ਦਾ ਨਾਮ ਸਦਾ-ਥਿਰ ਰਹਿਣ ਵਾਲਾ ਹੈ।"),
                Triple(1, 1, "ਆਦਿ ਸਚੁ ਜੁਗਾਦਿ ਸਚੁ ॥ ਹੈ ਭੀ ਸਚੁ ਨਾਨਕ ਹੋਸੀ ਭੀ ਸਚੁ ॥੧॥") to
                    Triple("aad sach jugaad sach. hai bhee sach naanak hosee bhee sach.",
                        "True In The Primal Beginning. True Throughout The Ages. True Here And Now. O Nanak, Forever And Ever True.",
                        "ਅਕਾਲ ਪੁਰਖ ਮੁੱਢ ਤੋਂ ਹੋਂਦ ਵਾਲਾ ਹੈ, ਜੁਗਾਂ ਦੇ ਮੁੱਢ ਤੋਂ ਮੌਜੂਦ ਹੈ।"),
                Triple(2, 13, "ਸੋ ਦਰੁ ਕੇਹਾ ਸੋ ਘਰੁ ਕੇਹਾ ਜਿਤੁ ਬਹਿ ਸਰਬ ਸਮਾਲੇ ॥") to
                    Triple("so dar kehaa so ghar kehaa jit bahi sarab samaale.",
                        "What is that gate, and what is that mansion, where You sit and take care of all?",
                        "ਉਹ ਦਰਵਾਜ਼ਾ ਕਿਹੋ ਜਿਹਾ ਹੈ ਅਤੇ ਉਹ ਘਰ ਕਿਹੋ ਜਿਹਾ ਹੈ, ਜਿੱਥੇ ਬੈਠ ਕੇ ਤੂੰ ਸਭ ਦੀ ਸੰਭਾਲ ਕਰਦਾ ਹੈਂ?"),
                Triple(3, 611, "ਸਤਿਗੁਰ ਕੀ ਬਾਣੀ ਸਤਿ ਸਤਿ ਕਰਿ ਜਾਣਹੁ ਗੁਰਸਿਖਹੁ ਹਰਿ ਕਰਤਾ ਆਪਿ ਮੁਹਹੁ ਕਢਾਏ ॥") to
                    Triple("satgur kee banee sat sat kar jaanhu gursikhahu har kartaa aap muhahu kadhaa-ay.",
                        "O GurSikhs, know that the Bani, the Word of the True Guru, is true, absolutely true.",
                        "ਹੇ ਗੁਰਸਿੱਖੋ! ਸਤਿਗੁਰੂ ਦੀ ਬਾਣੀ ਨੂੰ ਸਦਾ ਸੱਚ ਕਰਕੇ ਜਾਣੋ, ਪਰਮਾਤਮਾ ਆਪ ਗੁਰੂ ਦੇ ਮੂੰਹੋਂ ਉਚਾਰਦਾ ਹੈ।"),
                Triple(4, 722, "ਤਿਲੰਗ ਮਹਲਾ ੧ ॥ ਯਕ ਅਰਜ ਗੁਫਤਮ ਪੇਸਿ ਤੋ ਦਰ ਗੋਸ ਕੁਨ ਕਰਤਾਰ ॥") to
                    Triple("tilang mehlaa 1. yak araj guftam pes to dar gos kun kartaar.",
                        "Tilang, First Mehl: I offer this one prayer to You; please listen to it, O Creator Lord.",
                        "ਹੇ ਕਰਤਾਰ! ਮੈਂ ਤੇਰੇ ਅੱਗੇ ਇੱਕ ਬੇਨਤੀ ਕਰਦਾ ਹਾਂ, ਤੂੰ ਧਿਆਨ ਨਾਲ ਸੁਣ।"),
                Triple(5, 917, "ਅਨੰਦੁ ਭਇਆ ਮੇਰੀ ਮਾਏ ਸਤਿਗੁਰੂ ਮੈ ਪਾਇਆ ॥") to
                    Triple("anand bha-i-aa meree maa-ay satguroo mai paa-i-aa.",
                        "I am in ecstasy, O my mother, for I have found my True Guru.",
                        "ਹੇ ਮੇਰੀ ਮਾਂ! ਮੇਰੇ ਅੰਦਰ ਪੂਰਨ ਖਿੜਾਉ ਪੈਦਾ ਹੋ ਗਿਆ ਹੈ, ਕਿਉਂਕਿ ਮੈਨੂੰ ਗੁਰੂ ਮਿਲ ਪਿਆ ਹੈ।"),
                Triple(6, 1426, "ਸਲੋਕ ਮਹਲਾ ੯ ॥ ਗੁਨ ਗੋਬਿੰਦ ਗਾਇਓ ਨਹੀ ਜਨਮੁ ਅਕਾਰਥ ਕੀਨੁ ॥") to
                    Triple("salok mehlaa 9. gun gobind gaa-i-o nahee janam akaarath keen.",
                        "Shalok, Ninth Mehl: If you do not sing the Praises of the Lord, your life is rendered useless.",
                        "ਜਿਸ ਮਨੁੱਖ ਨੇ ਪਰਮਾਤਮਾ ਦੇ ਗੁਣ ਨਹੀਂ ਗਾਏ, ਉਸ ਨੇ ਆਪਣਾ ਮਨੁੱਖਾ ਜਨਮ ਵਿਅਰਥ ਗਵਾ ਲਿਆ ਹੈ।"),
                Triple(7, 10, "ਦੇਹ ਸਿਵਾ ਬਰੁ ਮੋਹਿ ਇਹੈ ਸੁਭ ਕਰਮਨ ਤੇ ਕਬਹੂੰ ਨ ਟਰੋਂ ॥") to
                    Triple("deh sivaa bar mohi ihai subh karman te kabhoon na taron.",
                        "O Lord, grant me this boon: may I never deter from righteous deeds.",
                        "ਹੇ ਅਕਾਲ ਪੁਰਖ! ਮੈਨੂੰ ਇਹ ਵਰ ਦਿਓ ਕਿ ਮੈਂ ਚੰਗੇ ਕੰਮ ਕਰਨ ਤੋਂ ਕਦੇ ਪਿੱਛੇ ਨਾ ਹਟਾਂ।")
            )

            return raw.mapIndexed { idx, (meta, text) ->
                val (shabadId, ang, gurmukhi) = meta
                val (translit, eng, punj) = text
                val src = if (shabadId == 7) "Dasam" else "SGGS"
                Pangti(
                    id = (idx + 1).toLong(),
                    shabadId = shabadId,
                    ang = ang,
                    source = src,
                    raag = when (shabadId) {
                        1 -> "Japji Sahib"
                        3 -> "Sorath"
                        5 -> "Anand Sahib"
                        7 -> "Chandi Charitar"
                        else -> "Gurbani"
                    },
                    gurmukhi = gurmukhi,
                    transliteration = translit,
                    englishTranslation = eng,
                    punjabiTranslation = punj,
                    gurmukhiInitials = extractGurmukhiInitials(gurmukhi),
                    romanInitials = extractRomanInitials(translit)
                )
            }
        }
    }
}