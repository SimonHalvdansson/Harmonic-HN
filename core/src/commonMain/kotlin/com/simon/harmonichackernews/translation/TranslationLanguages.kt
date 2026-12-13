package com.simon.harmonichackernews.translation

/**
 * Canonical target-language codes shared by the network translation providers, modelled on
 * Kiss Translator's language matrix. Each provider maps these to its own codes
 * (Microsoft `zh-Hans`, DeepL `ZH`/`EN-US`, Google `zh-CN`, …) so a language chosen for one
 * provider stays meaningful after switching providers.
 */
internal object TranslationLanguageCatalog {
    val names: Map<String, String> = linkedMapOf(
        "en" to "English",
        "zh-CN" to "Chinese (Simplified)",
        "zh-TW" to "Chinese (Traditional)",
        "ja" to "Japanese",
        "ko" to "Korean",
        "de" to "German",
        "fr" to "French",
        "es" to "Spanish",
        "pt" to "Portuguese",
        "it" to "Italian",
        "nl" to "Dutch",
        "ru" to "Russian",
        "uk" to "Ukrainian",
        "pl" to "Polish",
        "cs" to "Czech",
        "sk" to "Slovak",
        "hu" to "Hungarian",
        "ro" to "Romanian",
        "bg" to "Bulgarian",
        "el" to "Greek",
        "tr" to "Turkish",
        "ar" to "Arabic",
        "he" to "Hebrew",
        "fa" to "Persian",
        "hi" to "Hindi",
        "bn" to "Bengali",
        "ta" to "Tamil",
        "te" to "Telugu",
        "th" to "Thai",
        "vi" to "Vietnamese",
        "id" to "Indonesian",
        "ms" to "Malay",
        "tl" to "Filipino",
        "sv" to "Swedish",
        "da" to "Danish",
        "fi" to "Finnish",
        "nb" to "Norwegian",
        "et" to "Estonian",
        "lv" to "Latvian",
        "lt" to "Lithuanian",
        "sl" to "Slovenian",
        "hr" to "Croatian",
        "sr" to "Serbian",
        "ca" to "Catalan",
        "ga" to "Irish",
        "cy" to "Welsh",
        "mt" to "Maltese",
        "is" to "Icelandic",
        "sq" to "Albanian",
        "mk" to "Macedonian",
        "ka" to "Georgian",
        "hy" to "Armenian",
        "az" to "Azerbaijani",
        "kk" to "Kazakh",
        "uz" to "Uzbek",
        "ur" to "Urdu",
        "sw" to "Swahili",
        "af" to "Afrikaans",
        "eu" to "Basque",
        "gl" to "Galician",
        "la" to "Latin",
        "eo" to "Esperanto",
        "mn" to "Mongolian",
        "ne" to "Nepali",
        "si" to "Sinhala",
        "km" to "Khmer",
        "lo" to "Lao",
        "my" to "Burmese",
        "am" to "Amharic",
        "ha" to "Hausa",
        "yo" to "Yoruba",
        "zu" to "Zulu",
    )

    /** DeepL supports a smaller set; offering an unsupported target would only fail at request time. */
    val deepLNames: Map<String, String> = names.filterKeys {
        it in setOf(
            "en", "zh-CN", "zh-TW", "ja", "ko", "de", "fr", "es", "pt", "it", "nl", "ru", "uk",
            "pl", "cs", "sk", "hu", "ro", "bg", "el", "tr", "ar", "he", "id", "sv", "da", "fi",
            "nb", "et", "lv", "lt", "sl", "ca", "ga", "mt",
        )
    }

    fun microsoftCode(canonical: String): String = when (canonical) {
        "zh-CN" -> "zh-Hans"
        "zh-TW" -> "zh-Hant"
        "tl" -> "fil"
        "nb" -> "nb"
        "sr" -> "sr-Latn"
        "mn" -> "mn-Cyrl"
        "km" -> "km"
        else -> canonical
    }

    fun googleCode(canonical: String): String = when (canonical) {
        "tl" -> "tl"
        "nb" -> "no"
        "he" -> "iw"
        else -> canonical
    }

    fun deepLCode(canonical: String): String = when (canonical) {
        "en" -> "EN-US"
        "zh-CN" -> "ZH-HANS"
        "zh-TW" -> "ZH-HANT"
        "pt" -> "PT-BR"
        "nb" -> "NB"
        else -> canonical.uppercase()
    }

    /**
     * Normalises a provider-reported detected language to a comparable group so that e.g.
     * Microsoft `zh-Hans`, Google `zh-CN` and DeepL `ZH` all match a `zh-CN` target.
     * DeepL only reports `ZH`, which is treated as Simplified.
     */
    fun languageGroup(code: String): String {
        val normalized = code.trim().replace('_', '-').lowercase()
        return when (normalized) {
            "zh", "zh-cn", "zh-hans", "zh-sg" -> "zh-hans"
            "zh-tw", "zh-hant", "zh-hk", "zh-mo" -> "zh-hant"
            "fil" -> "tl"
            "no", "nn" -> "nb"
            "iw" -> "he"
            else -> normalized.substringBefore('-')
        }
    }

    fun isSameLanguage(detected: String?, targetCanonical: String): Boolean =
        detected != null && languageGroup(detected) == languageGroup(targetCanonical)
}
