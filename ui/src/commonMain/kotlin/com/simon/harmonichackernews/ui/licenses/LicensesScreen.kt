package com.simon.harmonichackernews.ui.licenses

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick as semanticsOnClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.app.LicenseEntry
import com.simon.harmonichackernews.resources.HarmonicDimens
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_chevron_right
import com.simon.harmonichackernews.resources.ic_library_books
import com.simon.harmonichackernews.resources.ic_open_in_new
import com.simon.harmonichackernews.resources.ic_translate
import com.simon.harmonichackernews.resources.library_logo_androidx
import com.simon.harmonichackernews.resources.library_logo_coil
import com.simon.harmonichackernews.resources.library_logo_compose_latex
import com.simon.harmonichackernews.resources.library_logo_compose_multiplatform
import com.simon.harmonichackernews.resources.library_logo_coroutines
import com.simon.harmonichackernews.resources.library_logo_flatbuffers
import com.simon.harmonichackernews.resources.library_logo_haze
import com.simon.harmonichackernews.resources.library_logo_katex
import com.simon.harmonichackernews.resources.library_logo_kmpalette
import com.simon.harmonichackernews.resources.library_logo_kotlin
import com.simon.harmonichackernews.resources.library_logo_ksoup
import com.simon.harmonichackernews.resources.library_logo_ktor
import com.simon.harmonichackernews.resources.library_logo_kuri
import com.simon.harmonichackernews.resources.library_logo_litert_lm
import com.simon.harmonichackernews.resources.library_logo_material_components
import com.simon.harmonichackernews.resources.library_logo_materialistic
import com.simon.harmonichackernews.resources.library_logo_mlkit
import com.simon.harmonichackernews.resources.library_logo_pdfjs
import com.simon.harmonichackernews.resources.library_logo_readability
import com.simon.harmonichackernews.resources.settings_section_licenses
import com.simon.harmonichackernews.ui.common.Button
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.common.HarmonicTopAppBar
import com.simon.harmonichackernews.ui.common.OutlinedButton
import com.simon.harmonichackernews.ui.settings.LocalSettingsLicenseUrl
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

typealias LicenseEntryUi = LicenseEntry

private val LicenseCardShape = RoundedCornerShape(24.dp)
private val LicenseIconShape = RoundedCornerShape(9.dp)
private val InsetLicenseIcons = setOf(
    "FlatBuffers",
    "kuri",
    "Kotlin standard library",
    "kotlinx.coroutines",
    "kotlinx.serialization",
    "kotlinx.io",
    "kotlinx.collections.immutable",
    "ML Kit GenAI APIs",
    "KaTeX math fonts",
    "Unicode character data",
)

@Composable
fun LicensesScreen(
    licenses: List<LicenseEntryUi>,
    showNotice: Boolean,
    onShowNotice: () -> Unit,
    onBack: () -> Unit,
    onOpenLicense: (String) -> Unit,
    modifier: Modifier = Modifier,
    sidePadding: Dp = 0.dp,
    topBarHeight: Dp = 64.dp,
    topBarNavigationHeight: Dp = 56.dp,
    topBarNavigationInset: Dp = 0.dp,
    platformTextStyle: TextStyle = TextStyle.Default,
) {
    val selection = LocalSettingsLicenseUrl.current
    val selected = if (showNotice) licenses.find { it.url == selection.value } else null
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.pageBackground)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                ),
            ),
    ) {
        HarmonicTopAppBar(
            title = if (selected != null) "License details" else stringResource(Res.string.settings_section_licenses),
            onBack = onBack,
            navigationContentDescription = if (selected == null) "Back" else "Back to licenses",
            toolbarHeight = maxOf(topBarHeight, with(LocalDensity.current) { 60.sp.toDp() }),
            navigationHeight = topBarNavigationHeight,
            navigationInset = topBarNavigationInset,
            platformTextStyle = platformTextStyle,
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                .padding(
                    start = sidePadding,
                    top = 8.dp,
                    end = sidePadding,
                    bottom = 24.dp,
                ),
        ) {
            Column(
                Modifier.widthIn(max = HarmonicDimens.fullscreen_content_max_width)
                    .fillMaxWidth().padding(horizontal = 16.dp),
            ) {
                if (selected != null) {
                    key(selected.url) { LicenseNotice(selected, onOpenLicense, platformTextStyle) }
                } else {
                    val groups = remember(licenses) {
                        licenses.sortedBy { it.name.lowercase() }
                            .groupBy { it.licenseType }.entries.sortedBy { it.value.size }
                    }
                    groups.forEach { (type, entries) ->
                        key(type) {
                            LicenseGroup(type, entries, platformTextStyle) { license ->
                                selection.value = license.url
                                onShowNotice()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LicenseGroup(
    type: String,
    entries: List<LicenseEntryUi>,
    platformTextStyle: TextStyle,
    onSelectLicense: (LicenseEntryUi) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by rememberSaveable { mutableStateOf(true) }
    Column(
        Modifier.padding(bottom = 12.dp)
            .clip(LicenseCardShape)
            .background(colors.cardBackground),
    ) {
        Row(
            Modifier.fillMaxWidth()
                .background(colors.secondaryContainer)
                .clickable(role = Role.Button, onClickLabel = if (expanded) "Collapse" else "Expand") {
                    expanded = !expanded
                }
                .semantics {
                    heading()
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
                .padding(horizontal = 18.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(Res.drawable.ic_library_books), null, tint = colors.onSecondaryContainer)
            Text(
                type, Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = AppUiFontFamily,
                color = colors.onSecondaryContainer, style = platformTextStyle,
            )
            Text(
                entries.size.toString(),
                Modifier.background(colors.cardBackground, CircleShape).widthIn(min = 28.dp)
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                textAlign = TextAlign.Center, lineHeight = 18.sp, fontFamily = AppUiFontFamily,
                color = colors.onSurface, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
            Icon(
                painterResource(Res.drawable.ic_chevron_right), null,
                Modifier.rotate(if (expanded) -90f else 90f).size(20.dp), tint = colors.onSecondaryContainer,
            )
        }
        if (expanded) {
            entries.forEachIndexed { index, license ->
                if (index > 0) {
                    HorizontalDivider(Modifier.padding(start = 64.dp), color = colors.outlineVariant.copy(alpha = 0.55f))
                }
                LicenseRow(license, { onSelectLicense(license) }, platformTextStyle)
            }
        }
    }
}

// Allow long package names to wrap between components without changing the spoken name.
private val LicenseEntryUi.displayName: String
    get() = name.replace(".", ".\u200B")

@Composable
private fun LicenseRow(
    license: LicenseEntryUi,
    onClick: () -> Unit,
    platformTextStyle: TextStyle,
) {
    val colors = MaterialTheme.colorScheme
    val description = buildString {
        append(license.name)
        append(", ")
        append(license.licenseType)
        if (license.creator.isNotEmpty()) {
            append(", by ")
            append(license.creator)
        }
        append(". View license details.")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .clearAndSetSemantics {
                contentDescription = description
                role = Role.Button
                semanticsOnClick {
                    onClick()
                    true
                }
            }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LicenseIcon(license, 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                license.displayName,
                color = colors.onSurface, fontFamily = AppUiFontFamily,
                fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 20.sp,
                style = platformTextStyle,
            )
            if (license.creator.isNotBlank()) {
                Text(
                    license.creator, color = colors.onSurfaceVariant,
                    fontFamily = AppUiFontFamily, fontSize = 13.sp, lineHeight = 17.sp,
                    style = platformTextStyle,
                )
            }
        }
    }
}

@Composable
private fun LicenseNotice(license: LicenseEntry, openUrl: (String) -> Unit, platformTextStyle: TextStyle) {
    val notice by produceState<String?>(null, license.noticeFile) {
        value = try {
            withContext(Dispatchers.IO) {
                val source = Res.readBytes("files/licenses/${license.noticeFile}").decodeToString()
                // Let text wrap to the viewport while retaining upstream paragraph breaks.
                source.trim().lines().joinToString("\n") { it.trim() }.split("\n\n")
                    .joinToString("\n\n") { it.replace('\n', ' ') }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            "Visit the project website to read its license."
        }
    }
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        LicenseIcon(license, 76.dp)
        Text(
            text = license.displayName,
            modifier = Modifier.padding(top = 14.dp),
            color = colors.onSurface,
            fontFamily = AppUiFontFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = 25.sp,
            lineHeight = 31.sp,
            textAlign = TextAlign.Center,
            style = platformTextStyle,
        )
        if (license.creator.isNotBlank()) {
            Text(
                text = license.creator,
                modifier = Modifier.padding(top = 4.dp),
                color = colors.onSurfaceVariant,
                fontFamily = AppUiFontFamily,
                fontSize = 15.sp,
                textAlign = TextAlign.Center,
                style = platformTextStyle,
            )
        }
        Button(onClick = { openUrl(license.url) }, modifier = Modifier.padding(top = 12.dp)) {
            Text("Open project", fontFamily = AppUiFontFamily)
            Spacer(Modifier.width(8.dp))
            Icon(painterResource(Res.drawable.ic_open_in_new), null, Modifier.size(18.dp))
        }
    }
    Column(Modifier.fillMaxWidth().background(colors.cardBackground, LicenseCardShape)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 17.dp)
                .semantics { heading() },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(painterResource(Res.drawable.ic_library_books), null, tint = colors.primary)
            Text(
                text = license.licenseType,
                fontFamily = AppUiFontFamily,
                fontWeight = FontWeight.SemiBold,
                fontSize = 19.sp,
                color = colors.onSurface,
                style = platformTextStyle,
            )
        }
        HorizontalDivider(color = colors.outlineVariant)
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            val body = notice
            if (body == null) {
                HarmonicLoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
            } else {
                SelectionContainer {
                    Text(
                        text = remember(license, body) { noticeText(license, body) },
                        fontFamily = AppUiFontFamily,
                        fontSize = 15.sp,
                        lineHeight = 23.sp,
                        color = colors.onSurface,
                        style = platformTextStyle,
                    )
                }
            }
            license.termsUrl?.let { url ->
                OutlinedButton(onClick = { openUrl(url) }, modifier = Modifier.padding(top = 12.dp)) {
                    Text("Read full terms", fontFamily = AppUiFontFamily)
                    Spacer(Modifier.width(8.dp))
                    Icon(painterResource(Res.drawable.ic_open_in_new), null, Modifier.size(18.dp))
                }
            }
        }
    }
}

private val ApacheHeading = Regex("""(?m)^(?:[1-9]\. [^.\n]+\.|APPENDIX: [^\n]+)""")

/** Emphasize section titles without removing any text from the selectable upstream notice. */
private fun noticeText(license: LicenseEntry, body: String) = buildAnnotatedString {
    license.attribution?.let {
        append(it)
        append("\n\n")
    }
    val start = length
    append(body)
    if (license.noticeFile == "apache_2.txt") {
        val style = SpanStyle(fontWeight = FontWeight.SemiBold, fontSize = 17.sp)
        ApacheHeading.findAll(body).forEach { match ->
            addStyle(style, start + match.range.first, start + match.range.last + 1)
        }
    }
}

@Composable
internal fun LicenseIcon(license: LicenseEntryUi, size: Dp) {
    val icon = licenseIconResource(license.name)
    val inset = license.name in InsetLicenseIcons
    // A white layer beneath an opaque logo can bleed through the antialiased corners.
    val needsBacking = icon == null || inset || icon == Res.drawable.library_logo_compose_latex ||
        icon == Res.drawable.library_logo_compose_multiplatform
    Box(
        modifier = Modifier
            .size(size)
            .clip(LicenseIconShape)
            .then(if (needsBacking) Modifier.background(Color.White) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (icon == null) {
            // License attribution must remain accessible even before a project logo is added.
            Text(
                text = license.name.take(1).uppercase(),
                color = Color(0xff303030),
                fontFamily = AppUiFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp,
            )
        } else Image(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .padding(if (inset) 4.dp else 0.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

internal fun licenseIconResource(name: String): DrawableResource? = when (name) {
    "AndroidX" -> Res.drawable.library_logo_androidx
    "Material Components for Android" -> Res.drawable.library_logo_material_components
    "Kotlin standard library" -> Res.drawable.library_logo_kotlin
    "kotlinx.coroutines" -> Res.drawable.library_logo_coroutines
    "kotlinx.serialization" -> Res.drawable.library_logo_kotlin
    "FlatBuffers" -> Res.drawable.library_logo_flatbuffers
    "kotlinx.io" -> Res.drawable.library_logo_kotlin
    "kotlinx.collections.immutable" -> Res.drawable.library_logo_kotlin
    "Ktor" -> Res.drawable.library_logo_ktor
    "kuri" -> Res.drawable.library_logo_kuri
    "Unicode character data" -> Res.drawable.ic_translate
    "Compose Multiplatform" -> Res.drawable.library_logo_compose_multiplatform
    "Haze" -> Res.drawable.library_logo_haze
    "Coil" -> Res.drawable.library_logo_coil
    "Ksoup" -> Res.drawable.library_logo_ksoup
    "Compose LaTeX" -> Res.drawable.library_logo_compose_latex
    "KaTeX math fonts" -> Res.drawable.library_logo_katex
    "Palette algorithms" -> Res.drawable.library_logo_kmpalette
    "pdf.js" -> Res.drawable.library_logo_pdfjs
    "Readability" -> Res.drawable.library_logo_readability
    "Materialistic" -> Res.drawable.library_logo_materialistic
    "ML Kit GenAI APIs" -> Res.drawable.library_logo_mlkit
    "LiteRT-LM" -> Res.drawable.library_logo_litert_lm
    else -> null
}
