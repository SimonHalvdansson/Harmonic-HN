package com.simon.harmonichackernews.settings

enum class CommentTranslationMode(val label: String, val description: String) {
    Automatic("Automatic", "Translate visible comments and prepare the next reply or sibling thread."),
    Button("Button", "Tap the translation icon in the comment header."),
    Details("In dialog", "Long press the preview to translate it in the comment dialog."),
}

/**
 * Where comment translation runs. [OnDevice] keeps the original behaviour (ML Kit on Android,
 * Apple Translation on iOS, unavailable where the host provides no engine); the network
 * providers work on every platform but send comment text to a third-party server.
 */
enum class CommentTranslationProvider(val label: String, val description: String) {
    OnDevice("On device", "Runs locally. Nothing leaves this device."),
    Microsoft("Microsoft", "Free Microsoft Translator endpoint. No API key needed."),
    Google("Google", "Free Google Translate endpoint. No API key needed."),
    DeepL("DeepL", "Uses your DeepL API key (free or pro plan)."),
    OpenAICompatible(
        "AI model",
        "Any OpenAI-compatible chat API: OpenAI, DeepSeek, OpenRouter, SiliconFlow, Ollama…",
    ),
}

data class CommentTranslationPreferences(
    val enabled: Boolean = false,
    val mode: CommentTranslationMode = CommentTranslationMode.Button,
    val language: String = "",
    val showOriginalWhileTranslating: Boolean = true,
    val provider: CommentTranslationProvider = CommentTranslationProvider.OnDevice,
    /** API key for DeepL / OpenAI-compatible providers. Never exported with settings backups. */
    val apiKey: String = "",
    /** Base URL for the OpenAI-compatible provider, e.g. https://api.deepseek.com/v1 */
    val baseUrl: String = "",
    /** Model name for the OpenAI-compatible provider. */
    val model: String = "",
)
