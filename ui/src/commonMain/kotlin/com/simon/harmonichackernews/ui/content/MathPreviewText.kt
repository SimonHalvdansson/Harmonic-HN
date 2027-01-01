package com.simon.harmonichackernews.ui.content

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.TextUnit
import com.hrm.latex.renderer.measure.LatexDimensions
import com.hrm.latex.renderer.measure.rememberLatexMeasurer
import com.hrm.latex.renderer.model.LatexConfig
import com.hrm.latex.renderer.model.LatexTheme
import com.hrm.latex.renderer.model.LineBreakingConfig

internal data class PreviewMathSegment(
    val source: String,
    val latex: String? = null,
    val display: Boolean = false,
)

// Leave ample room for ordinary formulas while keeping inline content within Compose's packed
// constraints and bounding the size of the formula's canvas, independently of font scale.
private const val MAX_PREVIEW_MATH_DIMENSION_PX = 4096f

// The renderer can measure its own error label instead of an oversized formula. Reject
// extreme layout lengths before measurement so the preview keeps the original delimiters.
private val previewMathLength = Regex(
    """[{\[]\s*[+-]?(\d+(?:\.\d*)?)\s*(pt|px|mm|cm|in|em|ex|mu|bp|pc|dd|cc|sp)\s*[}\]]""",
    RegexOption.IGNORE_CASE,
)

private fun hasOversizedMathLength(latex: String, density: Float, emPx: Float): Boolean =
    previewMathLength.findAll(latex).any { match ->
        val (number, unit) = match.destructured
        val value = number.toFloatOrNull() ?: return@any true
        // Match latex-renderer's dimension units, including TeX scaled points.
        val pixelsPerUnit = when (unit.lowercase()) {
            "px" -> 1f
            "em" -> emPx
            "ex" -> emPx / 2f
            "mu" -> emPx / 18f
            "mm" -> 3.78f * density
            "cm" -> 37.8f * density
            "in" -> 96f * density
            "bp" -> 1.00375f * density
            "pc" -> 12f * density
            "dd" -> 1.07f * density
            "cc" -> 12.84f * density
            "sp" -> density / 65536f
            else -> density
        }
        value * pixelsPerUnit > MAX_PREVIEW_MATH_DIMENSION_PX
    }

private fun LatexDimensions.isSafeForPreview(): Boolean =
    widthPx.isFinite() && widthPx > 0f && widthPx <= MAX_PREVIEW_MATH_DIMENSION_PX &&
        heightPx.isFinite() && heightPx > 0f && heightPx <= MAX_PREVIEW_MATH_DIMENSION_PX &&
        contentWidthPx in 0f..MAX_PREVIEW_MATH_DIMENSION_PX &&
        contentHeightPx in 0f..MAX_PREVIEW_MATH_DIMENSION_PX

/** Preserve prose and malformed input; only complete, unescaped math delimiters become formulas. */
internal fun previewMathSegments(text: String): List<PreviewMathSegment> {
    val segments = mutableListOf<PreviewMathSegment>()
    var plainStart = 0
    var index = 0
    fun escaped(at: Int): Boolean {
        var slashes = 0
        var previous = at - 1
        while (previous >= 0 && text[previous--] == '\\') slashes++
        return slashes % 2 != 0
    }
    while (index < text.length) {
        // Only delimiters need an escape check; scanning backwards at every character makes
        // a run of ordinary backslashes quadratic.
        val opening = when {
            text[index] == '$' && !escaped(index) -> if (text.startsWith("$$", index)) "$$" else "$"
            text.startsWith("\\(", index) && !escaped(index) -> "\\("
            text.startsWith("\\[", index) && !escaped(index) -> "\\["
            else -> null
        }
        if (opening == null) {
            index++
            continue
        }
        val closing = when (opening) {
            "\\(" -> "\\)"
            "\\[" -> "\\]"
            else -> opening
        }
        val start = index + opening.length
        var end = text.indexOf(closing, start)
        while (end >= 0 && escaped(end)) end = text.indexOf(closing, end + closing.length)
        val latex = if (end >= 0) text.substring(start, end) else null
        if (latex.isNullOrBlank()) {
            index += opening.length
            continue
        }
        if (plainStart < index) segments += PreviewMathSegment(text.substring(plainStart, index))
        segments += PreviewMathSegment(
            source = text.substring(index, end + closing.length),
            latex = latex,
            display = opening == "$$" || opening == "\\[",
        )
        index = end + closing.length
        plainStart = index
    }
    if (plainStart < text.length) segments += PreviewMathSegment(text.substring(plainStart))
    return segments
}

/** Native inline formulas keep the surrounding abstract's font, wrapping, and theme. */
@Composable
internal fun MathPreviewText(
    text: String,
    color: Color,
    fontFamily: FontFamily,
    fontSize: TextUnit,
    lineHeight: TextUnit,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    val segments = remember(text) { previewMathSegments(text) }
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val widthPx = with(density) { maxWidth.toPx() }
        val config = remember(fontSize, color, widthPx) {
            LatexConfig(
                fontSize = fontSize,
                theme = LatexTheme.light(color = color),
                lineBreaking = LineBreakingConfig(enabled = true, maxWidth = widthPx),
            )
        }
        val measurer = rememberLatexMeasurer(config)
        val formulas = remember(segments, config, measurer, density) {
            val emPx = with(density) { fontSize.toPx() }
            segments.mapIndexedNotNull { index, segment ->
                segment.latex?.let { latex ->
                    if (hasOversizedMathLength(latex, density.density, emPx)) return@mapIndexedNotNull null
                    val mathStyle = if (segment.display) "\\displaystyle " else "\\textstyle "
                    val source = mathStyle + latex
                    val dimensions = measurer.measure(source, config)
                    // Missing inline content displays appendInlineContent's original-source
                    // alternative. Checking before composing also protects the later layout pass.
                    if (dimensions?.isSafeForPreview() == true) {
                        measurer.inlineContent(source, config)?.let { index.toString() to it }
                    } else null
                }
            }.toMap()
        }
        val annotated = remember(segments) {
            buildAnnotatedString {
                segments.forEachIndexed { index, segment ->
                    if (segment.latex == null) {
                        append(segment.source.replace("\\$", "$"))
                    } else {
                        if (segment.display && length > 0) append('\n')
                        appendInlineContent(index.toString(), segment.source)
                        if (segment.display) append('\n')
                    }
                }
            }
        }
        Text(
            text = annotated,
            inlineContent = formulas,
            color = color,
            fontFamily = fontFamily,
            fontSize = fontSize,
            lineHeight = lineHeight,
            style = style,
        )
    }
}
