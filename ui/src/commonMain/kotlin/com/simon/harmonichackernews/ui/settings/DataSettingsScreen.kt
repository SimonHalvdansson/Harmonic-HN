package com.simon.harmonichackernews.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.DataSettingsDialogState
import com.simon.harmonichackernews.settings.DataSettingsRuntime
import com.simon.harmonichackernews.settings.DataSettingsSnapshot
import com.simon.harmonichackernews.summary.formatDecimalBytes
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily

enum class DataSettingsAction {
    AddBookmarksToFavorites,
    ExportBookmarks,
    ImportBookmarks,
    ExportReadingHistory,
    ClearHistory,
    ClearHiddenPosts,
    ClearPostCache,
    ClearTintCache,
    ClearAiModels,
    OpenLinksSettings,
    ResetSettings,
    ExportSettings,
    ImportSettings,
}

fun DataSettingsRuntime.handleDataSettingsAction(action: DataSettingsAction) {
    when (action) {
        DataSettingsAction.AddBookmarksToFavorites -> addBookmarksToFavorites()
        DataSettingsAction.ExportBookmarks -> exportBookmarks()
        DataSettingsAction.ImportBookmarks -> showDialog(DataSettingsDialogState.IMPORT)
        DataSettingsAction.ExportReadingHistory -> exportReadingHistory()
        DataSettingsAction.ClearHistory -> clearHistory()
        DataSettingsAction.ClearHiddenPosts -> clearHiddenPosts()
        DataSettingsAction.ClearPostCache -> clearPostCache()
        DataSettingsAction.ClearTintCache -> clearTintCache()
        DataSettingsAction.ClearAiModels -> showDialog(DataSettingsDialogState.AI_MODELS)
        DataSettingsAction.OpenLinksSettings -> showDialog(DataSettingsDialogState.LINKS)
        DataSettingsAction.ExportSettings -> exportSettings()
        DataSettingsAction.ImportSettings -> requestSettingsImport()
        DataSettingsAction.ResetSettings -> showDialog(DataSettingsDialogState.RESET)
    }
}

@Composable
fun DataSettingsScreen(
    state: DataSettingsSnapshot,
    showNavigation: Boolean,
    showAppLinkSettings: Boolean = true,
    onBack: () -> Unit,
    onBookmarksEnabledChanged: (Boolean) -> Unit,
    onShowChangelogChanged: (Boolean) -> Unit,
    onAction: (DataSettingsAction) -> Unit,
    contentVersion: Int = 0,
) {
    val hasBookmarks = state.bookmarkCount > 0
    var clearRequest by remember { mutableStateOf<DataSettingsAction?>(null) }
    clearRequest?.let { request ->
        val history = request == DataSettingsAction.ClearHistory
        val count = if (history) state.historyCount else state.hiddenPostCount
        val noun = if (history) {
            if (count == 1) "entry" else "entries"
        } else if (count == 1) "story" else "stories"
        SettingsAlertDialog(
            onDismissRequest = { clearRequest = null },
            title = { SettingsDialogTitle(if (history) "Clear reading history?" else "Unhide all posts?") },
            text = {
                Text(
                    if (history) "Remove $count $noun from this device? Bookmarks will stay. You can’t undo this."
                    else if (count == 1) "The hidden story will be visible in your feeds again."
                    else "All $count hidden $noun will be visible in your feeds again.",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 20.sp,
                )
            },
            dismissButton = { SettingsDialogTextButton(onClick = { clearRequest = null }) { Text("Cancel") } },
            confirmButton = {
                SettingsDialogTextButton(onClick = {
                    if (clearRequest == request && count > 0) {
                        clearRequest = null
                        onAction(request)
                    }
                }) {
                    Text(if (history) "Clear history" else "Unhide all",
                        color = if (history) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
                }
            }
        )
    }
    CompositionLocalProvider(LocalAnimateSummary provides true) {
        SettingsPage(
            title = stringResource(Res.string.settings_section_data),
            showNavigation = showNavigation,
            onBack = onBack,
            contentVersion = contentVersion,
        ) {
            item {
                SettingsCategory("Bookmarks") {
                    SwitchSettingRow(
                        title = "Enable bookmarks",
                        icon = Res.drawable.ic_bookmark,
                        checked = state.bookmarksEnabled,
                        onCheckedChange = onBookmarksEnabledChanged,
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Add all bookmarks to HN favorites",
                        summary = when {
                            !hasBookmarks -> "No bookmarks"
                            !state.loggedIn -> "Login needed"
                            else -> formatBookmarkCount(state.bookmarkCount)
                        },
                        icon = Res.drawable.ic_star,
                        enabled = state.bookmarksEnabled && hasBookmarks && state.loggedIn,
                        onClick = { onAction(DataSettingsAction.AddBookmarksToFavorites) },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Export bookmarks",
                        summary = if (hasBookmarks) {
                            "Save IDs and dates for ${formatBookmarkCount(state.bookmarkCount)} in a Harmonic .txt file"
                        } else {
                            "No bookmarks"
                        },
                        icon = Res.drawable.ic_bookmark,
                        enabled = state.bookmarksEnabled && hasBookmarks,
                        onClick = { onAction(DataSettingsAction.ExportBookmarks) },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Import bookmarks",
                        summary = "From a Harmonic bookmark file",
                        icon = Res.drawable.ic_bookmark_filled,
                        enabled = state.bookmarksEnabled,
                        onClick = { onAction(DataSettingsAction.ImportBookmarks) },
                    )
                }
            }
            item {
                SettingsCategory("Storage") {
                    SettingRow(
                        title = "Export reading history",
                        summary = if (state.historyCount > 0) "Save IDs, recorded times and HN links as CSV" else "No reading history",
                        icon = Res.drawable.ic_system_update_alt,
                        enabled = state.historyCount > 0,
                        onClick = { onAction(DataSettingsAction.ExportReadingHistory) },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Clear reading history (${state.historyCount})",
                        icon = Res.drawable.ic_close,
                        enabled = state.historyCount > 0,
                        onClick = { clearRequest = DataSettingsAction.ClearHistory },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Clear hidden posts (${state.hiddenPostCount})",
                        summary = "Make all hidden posts visible again",
                        icon = Res.drawable.ic_visibility_off,
                        enabled = state.hiddenPostCount > 0,
                        onClick = { clearRequest = DataSettingsAction.ClearHiddenPosts },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Clear post cache (${state.postCacheCount})",
                        summary = "Includes saved link previews",
                        icon = Res.drawable.ic_cached,
                        onClick = { onAction(DataSettingsAction.ClearPostCache) },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Clear tint cache (${state.tintCacheCount})",
                        icon = Res.drawable.ic_palette,
                        enabled = state.tintCacheCount > 0,
                        onClick = { onAction(DataSettingsAction.ClearTintCache) },
                    )
                    state.aiModelBytes?.let { bytes ->
                        SettingsDivider()
                        SettingRow(
                            title = "Delete AI models (${formatDecimalBytes(bytes)})",
                            icon = Res.drawable.ic_auto_awesome,
                            enabled = bytes > 0L,
                            onClick = { onAction(DataSettingsAction.ClearAiModels) },
                        )
                    }
                }
            }
            item {
                SettingsCategory("Settings") {
                    SettingRow(
                        title = "Export settings",
                        summary = "Save as JSON",
                        icon = Res.drawable.ic_system_update_alt,
                        onClick = { onAction(DataSettingsAction.ExportSettings) },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Import settings",
                        summary = "Restore from JSON",
                        icon = Res.drawable.ic_settings,
                        onClick = { onAction(DataSettingsAction.ImportSettings) },
                    )
                    SettingsDivider()
                    SettingRow(
                        title = "Reset all settings",
                        icon = Res.drawable.ic_refresh,
                        onClick = { onAction(DataSettingsAction.ResetSettings) },
                    )
                }
            }
            item {
                SettingsCategory("Other") {
                    if (showAppLinkSettings) {
                        SettingRow(
                            title = "Open Hacker News links in Harmonic",
                            icon = Res.drawable.ic_web_asset,
                            onClick = { onAction(DataSettingsAction.OpenLinksSettings) },
                        )
                        SettingsDivider()
                    }
                    SwitchSettingRow(
                        title = "Show update changelogs",
                        icon = Res.drawable.ic_system_update_alt,
                        checked = state.showChangelog,
                        onCheckedChange = onShowChangelogChanged,
                    )
                }
            }
        }
    }
}

fun formatBookmarkCount(count: Int): String =
    if (count == 1) "1 bookmark" else "$count bookmarks"

@Composable
fun ClearAiModelsConfirmationDialog(
    modelNames: List<String> = emptyList(),
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        title = { SettingsDialogTitle("Delete downloaded AI models?") },
        text = {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(
                    text = "Downloaded and partially downloaded local AI models will be " +
                        "removed. You can download them again later.",
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = AppUiFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                )
                if (modelNames.isNotEmpty()) {
                    Text(
                        text = "Models to delete",
                        modifier = Modifier.padding(top = 14.dp, bottom = 4.dp),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                    )
                    modelNames.forEach { modelName ->
                        Text(
                            text = "•  $modelName",
                            color = MaterialTheme.colorScheme.onSurface,
                            fontFamily = AppUiFontFamily,
                            fontSize = 14.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        },
        dismissButton = {
            SettingsDialogTextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            SettingsDialogTextButton(onClick = onClear) {
                Text("Delete")
            }
        },
    )
}

@Composable
fun ImportBookmarksDialog(
    bookmarkCount: Int,
    onImport: (overwrite: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    SettingsAlertDialog(
        onDismissRequest = onDismiss,
        title = { SettingsDialogTitle("Import bookmarks") },
        edgeToEdgeContent = true,
        text = {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp)) {
                Text(
                    text = if (bookmarkCount == 0) "Select a Harmonic bookmark file to start your list."
                        else "You have ${formatBookmarkCount(bookmarkCount)} on this device.",
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 18.sp,
                )
                ImportBookmarksOption(
                    title = if (bookmarkCount == 0) "Choose file" else "Add to bookmarks",
                    summary = if (bookmarkCount == 0) "Import from a .txt backup" else "Keep what you have and add new items",
                    icon = Res.drawable.ic_add,
                    onClick = { onImport(false) },
                )
                if (bookmarkCount > 0) {
                    ImportBookmarksOption(
                        title = "Replace bookmarks",
                        summary = "Only keep bookmarks from the file",
                        icon = Res.drawable.ic_refresh,
                        onClick = { onImport(true) },
                    )
                }
            }
        },
        confirmButton = {},
        showButtons = false,
    )
}

@Composable
private fun ImportBookmarksOption(
    title: String,
    summary: String,
    icon: org.jetbrains.compose.resources.DrawableResource,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 76.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(
                    MaterialTheme.colorScheme.secondaryContainer,
                    RoundedCornerShape(12.dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.size(22.dp),
            )
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(
                text = title,
                color = MaterialTheme.colorScheme.onSurface,
                fontFamily = AppUiFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                lineHeight = 20.sp,
            )
            Text(
                text = summary,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = AppUiFontFamily,
                fontSize = 13.sp,
                lineHeight = 17.sp,
            )
        }
    }
}
