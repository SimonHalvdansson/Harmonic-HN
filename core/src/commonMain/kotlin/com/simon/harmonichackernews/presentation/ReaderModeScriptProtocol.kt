package com.simon.harmonichackernews.presentation

import com.simon.harmonichackernews.settings.TextPreferences

data class ReaderModeTheme(
    val light: Boolean,
    val backgroundColor: String,
    val textColor: String,
    val headingColor: String,
    val secondaryTextColor: String,
    val linkColor: String,
    val dividerColor: String,
    val codeBackgroundColor: String,
    val fontFaceCss: String = "",
    val font: String? = null,
    val fontSizePx: Int,
    val lineHeight: Double = 1.68,
)

/** Shared reader-mode JavaScript protocol and theme serialization. */
object ReaderModeScriptProtocol {
    fun readAloudCommand(script: String, theme: ReaderModeTheme): String =
        script + "\nHarmonicReaderMode.setReadAloudTheme(${themeJson(theme, includeFont = false)});"

    fun applyCommand(
        script: String,
        theme: ReaderModeTheme,
        enabled: Boolean,
        fontToken: String? = null,
        readAloudEnabled: Boolean = false,
    ): String =
        script + "\nHarmonicReaderMode.setTheme(${themeJson(theme)},${fontToken?.let(::json) ?: "null"});" +
            "\n${readerCommand(enabled, readAloudEnabled)}"

    /** The page confirms its installation; a document replacement requests a full retry. */
    internal fun updateCommand(
        theme: ReaderModeTheme,
        enabled: Boolean,
        fontToken: String,
        readAloudEnabled: Boolean = false,
    ): String =
        "(function(){if(!window.HarmonicReaderMode||!HarmonicReaderMode.updateTheme||" +
            "!HarmonicReaderMode.updateTheme(${themeJson(theme, includeFont = false)},${json(fontToken)}))" +
            "return 'needs_install';return ${readerCommand(enabled, readAloudEnabled)}})()"

    private fun readerCommand(enabled: Boolean, readAloudEnabled: Boolean): String = when {
        !enabled -> "HarmonicReaderMode.disable();"
        readAloudEnabled -> "HarmonicReaderMode.enable(true);"
        else -> "HarmonicReaderMode.enable();"
    }

    internal fun needsInstallation(result: String?): Boolean = normalize(result) == "needs_install"

    fun availabilityCommand(script: String): String =
        script + "\nHarmonicReaderMode.isAvailable();"

    fun parseStatus(result: String?): ReaderModeScriptStatus = when (normalize(result)) {
        "enabled" -> ReaderModeScriptStatus.ENABLED
        "disabled" -> ReaderModeScriptStatus.DISABLED
        "no_article" -> ReaderModeScriptStatus.NO_ARTICLE
        "unavailable" -> ReaderModeScriptStatus.UNAVAILABLE
        else -> ReaderModeScriptStatus.FAILED
    }

    fun isAvailable(result: String?): Boolean = normalize(result) == "available"

    fun fontFamily(font: String?): String = when (TextPreferences.sanitizeFont(font)) {
        "robotoslab", "georgia" -> "Georgia, 'Times New Roman', serif"
        "jetbrainsmono", "googlesanscode" ->
            "ui-monospace, SFMono-Regular, Consolas, 'Liberation Mono', monospace"
        else -> "system-ui, -apple-system, BlinkMacSystemFont, 'Segoe UI', sans-serif"
    }

    private fun themeJson(theme: ReaderModeTheme, includeFont: Boolean = true): String = buildString(
        // The font CSS can contain hundreds of kilobytes of base64.
        512 + if (includeFont) theme.fontFaceCss.length else 0,
    ) {
        val fallback = fontFamily(theme.font)
        val family = if (theme.fontFaceCss.isBlank()) fallback else "'HarmonicReaderFont', $fallback"
        append("{\"isLight\":").append(theme.light)
        append(",\"backgroundColor\":").appendQuoted(theme.backgroundColor)
        append(",\"textColor\":").appendQuoted(theme.textColor)
        append(",\"headingColor\":").appendQuoted(theme.headingColor)
        append(",\"secondaryTextColor\":").appendQuoted(theme.secondaryTextColor)
        append(",\"linkColor\":").appendQuoted(theme.linkColor)
        append(",\"dividerColor\":").appendQuoted(theme.dividerColor)
        append(",\"codeBackgroundColor\":").appendQuoted(theme.codeBackgroundColor)
        if (includeFont) {
            append(",\"fontFaceCss\":").appendQuoted(theme.fontFaceCss, firstEscape(theme.fontFaceCss))
        }
        append(",\"fontFamily\":").appendQuoted(family)
        append(",\"headingFontFamily\":").appendQuoted(family)
        append(",\"lineHeight\":").append(theme.lineHeight)
        append(",\"fontSizePx\":").append(theme.fontSizePx).append('}')
    }

    private fun normalize(result: String?): String = result.orEmpty().trim()
        .let { if (it.length >= 2 && it.startsWith('"') && it.endsWith('"')) it.substring(1, it.lastIndex) else it }

    private fun json(value: String): String = buildString(value.length + 2) { appendQuoted(value) }

    private val escapedCharacters = charArrayOf('\\', '"', '\r', '\t', '\n')

    private fun firstEscape(value: String): Int {
        // Bundled font CSS is typically a pair of unescaped data URLs.
        var first = value.length
        for (character in escapedCharacters) {
            val index = value.indexOf(character)
            if (index >= 0 && index < first) first = index
        }
        return first
    }

    private fun StringBuilder.appendQuoted(value: String, firstEscape: Int = 0) {
        append('"')
        var start = 0
        for (index in firstEscape until value.length) {
            val escaped = when (val character = value[index]) {
                '\\', '"' -> character
                '\n' -> 'n'
                '\r' -> 'r'
                '\t' -> 't'
                else -> continue
            }
            appendRange(value, start, index)
            append('\\').append(escaped)
            start = index + 1
        }
        appendRange(value, start, value.length)
        append('"')
    }
}
