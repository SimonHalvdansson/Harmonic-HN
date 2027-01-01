package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.animateContentSize
import androidx.compose.runtime.key
import com.simon.harmonichackernews.resources.ic_chevron_right
import com.simon.harmonichackernews.settings.UserTagColor
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.ui.theme.themeBackground
import com.simon.harmonichackernews.ui.content.userTagColor

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.resources.Res
import com.simon.harmonichackernews.resources.ic_action_work_off
import com.simon.harmonichackernews.resources.ic_delete
import com.simon.harmonichackernews.resources.ic_edit
import com.simon.harmonichackernews.resources.ic_feed_unslop
import com.simon.harmonichackernews.resources.ic_person
import com.simon.harmonichackernews.resources.ic_public
import com.simon.harmonichackernews.resources.ic_title
import com.simon.harmonichackernews.resources.ic_visibility_off
import com.simon.harmonichackernews.resources.settings_section_filters_tags
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

enum class ContentFilterDialog { StoryTitle, Domain, User }

data class TaggedUserUi(
    val username: String,
    val tag: String,
    val color: UserTagColor = UserTagColor.Theme,
)

data class FiltersTagsSettingsUiState(
    val tags: List<TaggedUserUi>,
    val hideJobs: Boolean,
    val hideDeadPosts: Boolean,
    val legacyTags: List<TaggedUserUi> = emptyList(),
    val blockedUserCount: Int = 0,
    val legacyBlockedUserCount: Int = 0,
    val titleFilterCount: Int = 0,
    val domainFilterCount: Int = 0,
    val unslopAdded: Boolean = false,
)

@Composable
fun FiltersTagsSettingsScreen(
    state: FiltersTagsSettingsUiState,
    showNavigation: Boolean,
    onBack: () -> Unit,
    onHideJobsChanged: (Boolean) -> Unit,
    onHideDeadPostsChanged: (Boolean) -> Unit,
    onAdditionalFrontpagesRequested: () -> Unit,
    onFilterRequested: (ContentFilterDialog) -> Unit,
    onProfileRequested: (String) -> Unit,
    onTagEditRequested: (String) -> Unit,
    onTagDeleteRequested: (String) -> Unit,
    onLegacyTagReviewRequested: (String) -> Unit = {},
    onLegacyTagDeleteRequested: (String) -> Unit = {},
    contentVersion: Int = 0,
) {
    SettingsPage(
        title = stringResource(Res.string.settings_section_filters_tags),
        showNavigation = showNavigation,
        onBack = onBack,
        contentVersion = contentVersion,
    ) {
        item {
            SettingsCategory("Filters") {
                SettingRow(
                    title = "Filter by story title",
                    summary = "${state.titleFilterCount} active ${if (state.titleFilterCount == 1) "filter" else "filters"}",
                    icon = Res.drawable.ic_title,
                    onClick = { onFilterRequested(ContentFilterDialog.StoryTitle) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Filter by domain",
                    summary = "${state.domainFilterCount} active ${if (state.domainFilterCount == 1) "filter" else "filters"}",
                    icon = Res.drawable.ic_public,
                    onClick = { onFilterRequested(ContentFilterDialog.Domain) },
                )
                SettingsDivider()
                SettingRow(
                    title = "Blocked users",
                    summary = "${state.blockedUserCount} active" + if (state.legacyBlockedUserCount > 0)
                        " · ${state.legacyBlockedUserCount} ${if (state.legacyBlockedUserCount == 1) "needs" else "need"} review (inactive)" else "",
                    icon = Res.drawable.ic_person,
                    onClick = { onFilterRequested(ContentFilterDialog.User) },
                )
                SettingsDivider()
                SwitchSettingRow(
                    title = "Hide job posts",
                    summary = "Includes \"Who is hiring\" posts",
                    icon = Res.drawable.ic_action_work_off,
                    checked = state.hideJobs,
                    onCheckedChange = onHideJobsChanged,
                )
                SettingsDivider()
                SwitchSettingRow(
                    title = "Hide dead posts",
                    summary = "Hide stories marked as dead by Hacker News",
                    icon = Res.drawable.ic_visibility_off,
                    checked = state.hideDeadPosts,
                    onCheckedChange = onHideDeadPostsChanged,
                )
                SettingsDivider()
                SettingRow(
                    title = "Feed without AI posts",
                    summary = if (state.unslopAdded) "unslop.news is in your feed menu"
                        else "Add unslop.news as a separate feed",
                    trailing = { Icon(painterResource(Res.drawable.ic_chevron_right), null) },
                    icon = Res.drawable.ic_feed_unslop,
                    onClick = onAdditionalFrontpagesRequested,
                )
            }
        }
        if (state.tags.isNotEmpty() || state.legacyTags.isEmpty()) item {
            SettingsCategory("Tagged users") {
                AnimatedContent(
                    targetState = state.tags,
                    modifier = Modifier.fillMaxWidth(),
                    transitionSpec = {
                        (
                            fadeIn(tween(135, delayMillis = 96)) togetherWith
                            fadeOut(tween(75))
                        ).using(
                            SizeTransform(
                                clip = true,
                                sizeAnimationSpec = { _, _ ->
                                    tween(214, easing = FastOutSlowInEasing)
                                },
                            ),
                        )
                    },
                    contentKey = { tags -> tags.isEmpty() },
                    label = "tagged users",
                ) { tags ->
                    Column(Modifier.fillMaxWidth()) {
                        if (tags.isEmpty()) {
                            SettingRow(
                                title = "No active user tags",
                                summary = "Open someone’s profile and choose Set tag.",
                                icon = null,
                                enabled = true,
                                onClick = null,
                            )
                        } else {
                            val rows = rememberSettingsRows(tags, 180) { it.username }
                            rows.forEachIndexed { index, row ->
                                val entry = row.item
                                key(entry.username) {
                                    Column(row.modifier().fillMaxWidth().animateContentSize(tween(190))) {
                                        SettingRow(
                                            title = entry.username,
                                            enabled = row.present,
                                            summary = entry.tag,
                                            summaryColor = userTagColor(entry.color),
                                            icon = Res.drawable.ic_person,
                                            onClick = { onProfileRequested(entry.username) },
                                            trailing = {
                                                Row {
                                                    IconButton(
                                                        onClick = { onTagEditRequested(entry.username) },
                                                        enabled = row.present,
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(Res.drawable.ic_edit),
                                                            contentDescription = "Edit tag",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                    IconButton(
                                                        onClick = { onTagDeleteRequested(entry.username) },
                                                        enabled = row.present,
                                                    ) {
                                                        Icon(
                                                            painter = painterResource(Res.drawable.ic_delete),
                                                            contentDescription = "Delete tag",
                                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        )
                                                    }
                                                }
                                            },
                                        )
                                        if (index < rows.lastIndex) SettingsDivider()
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (state.legacyTags.isNotEmpty()) item {
            SettingsCategory("Confirm older usernames (${state.legacyTags.size})") {
                Text(
                    "These usernames were saved in lowercase. Confirm the spelling shown on Hacker News to apply each tag to that account only.",
                    modifier = Modifier.fillMaxWidth().themeBackground { settingsCardBackground }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    fontFamily = AppUiFontFamily, fontSize = 14.sp, lineHeight = 18.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                SettingsDivider()
                state.legacyTags.forEachIndexed { index, entry ->
                    SettingRow(
                        title = entry.username,
                        summary = entry.tag,
                        summaryColor = userTagColor(entry.color),
                        icon = Res.drawable.ic_person,
                        onClick = { onProfileRequested(entry.username) },
                        trailing = {
                            Row {
                                IconButton(onClick = { onLegacyTagReviewRequested(entry.username) }) {
                                    Icon(painterResource(Res.drawable.ic_edit),
                                        "Review saved tag for ${entry.username}")
                                }
                                IconButton(onClick = { onLegacyTagDeleteRequested(entry.username) }) {
                                    Icon(painterResource(Res.drawable.ic_delete),
                                        "Remove saved tag for ${entry.username}")
                                }
                            }
                        },
                    )
                    if (index != state.legacyTags.lastIndex) SettingsDivider()
                }
            }
        }
    }
}
