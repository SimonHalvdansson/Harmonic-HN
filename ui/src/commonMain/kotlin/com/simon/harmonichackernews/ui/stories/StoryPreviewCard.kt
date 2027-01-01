package com.simon.harmonichackernews.ui.stories

import androidx.compose.animation.SizeTransform
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.resources.*
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import com.simon.harmonichackernews.ui.common.rememberTimeOnResume
import com.simon.harmonichackernews.ui.common.HarmonicLoadingIndicator
import com.simon.harmonichackernews.ui.common.ElevatedButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import com.simon.harmonichackernews.ui.common.shimmerBackground
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.presentation.StoryPreviewActionKind
import com.simon.harmonichackernews.data.ItemTimeFormatter
import com.simon.harmonichackernews.presentation.StoryListItemSnapshot
import com.simon.harmonichackernews.ui.content.linkPreviewDescription
import com.simon.harmonichackernews.network.LinkSummary
import com.simon.harmonichackernews.network.StoryPreviewResourceState
import com.simon.harmonichackernews.ui.content.rememberContentTypography
import com.simon.harmonichackernews.ui.content.NetworkImage
import com.simon.harmonichackernews.ui.content.StoryTitleText
import com.simon.harmonichackernews.ui.content.storyTitlePresentation
import com.simon.harmonichackernews.ui.content.StoryAuthorTag
import com.simon.harmonichackernews.ui.content.StoryCategoryLabels
import com.simon.harmonichackernews.ui.content.CategoryLabelText
import com.simon.harmonichackernews.ui.content.storyCategoryFontSize
import com.simon.harmonichackernews.ui.content.storyCategoryColors
import com.simon.harmonichackernews.ui.content.rememberArticleCategoryPresentation
import com.simon.harmonichackernews.ui.LocalHarmonicUiDependencies
import com.simon.harmonichackernews.settings.CategoryTagLocation
import com.simon.harmonichackernews.ui.common.AnimatedBookmarkIcon
import com.simon.harmonichackernews.utils.DomainNamePolicy
import com.simon.harmonichackernews.utils.HtmlTextUtils
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

private const val TextStorySummaryMaxChars = 600

internal fun shouldReserveStoryPreviewImage(
    canLoadLinkPreview: Boolean,
    displayedImageUrl: String?,
    imageLoadFailed: Boolean,
    previewResource: StoryPreviewResourceState?,
    imageKnownAbsent: Boolean = false,
): Boolean = canLoadLinkPreview && displayedImageUrl == null && !imageLoadFailed &&
    !imageKnownAbsent && previewResource?.contentLoadFailed != true &&
    previewResource?.imageUrlResolved != true

data class StoryPreviewSummaryState(
    val result: LinkSummary? = null,
)

@Composable
fun StoryPreviewCard(
    controller: StoriesScreenController,
    story: StoryListItemSnapshot,
    page: Int,
    cardColor: Color,
    settings: StoryDisplaySettings,
    summaryState: StoryPreviewSummaryState,
    previewResource: StoryPreviewResourceState? = null,
    hasAccount: Boolean,
    bookmarksEnabled: Boolean,
    faviconUrl: String?,
    textStyle: TextStyle,
    htmlToPlainText: (String) -> String,
    onPreviewImageLoaded: (storyId: Int, pageUrl: String, imageUrl: String) -> Unit =
        { _, _, _ -> },
    onPreviewImageError: (storyId: Int, pageUrl: String, imageUrl: String) -> Unit = { _, _, _ -> },
    modifier: Modifier = Modifier,
) {
    val typography = rememberContentTypography(
        settings.font,
        settings.storyTextSize,
        settings.commentTextSize,
    )
    val contentVersion = controller.contentVersion
    val upvoted = remember(contentVersion, story.id) { controller.isUpvoted(story.id) }
    val bookmarked = remember(contentVersion, story.id) { controller.isBookmarked(story.id) }
    val favorited = remember(contentVersion, story.id) { controller.isFavorited(story.id) }
    val read = controller.isStoryPreviewRead(story.id, story.isRead)
    val commented = story.id in controller.commentedStoryIds
    val voteLoading = controller.isStoryPreviewVoteLoading(story.id)
    val favoriteLoading = controller.isStoryPreviewFavoriteLoading(story.id)
    val imageUrl = summaryState.result?.imageUrl?.takeIf(String::isNotBlank)
        ?: previewResource?.imageUrl?.takeIf(String::isNotBlank)
        ?: story.presentation.previewImage.url?.takeIf(String::isNotBlank)
    var imageLoadFailed by remember(story.id, imageUrl, previewResource?.imageLoadFailed) {
        mutableStateOf(
            imageUrl != null &&
                previewResource?.imageLoadFailed == true &&
                previewResource.imageUrl == imageUrl,
        )
    }
    val displayedImageUrl = imageUrl?.takeIf { !imageLoadFailed }
    val rawDescription = if (story.isLink) {
        story.linkPreviewDescription(summaryState.result?.description)
    } else {
        remember(story.id, story.text) {
            story.text
                ?.takeIf(String::isNotBlank)
                ?.let(htmlToPlainText)
                ?.let { HtmlTextUtils.normalizeAndTruncatePlainText(it, TextStorySummaryMaxChars) }
                .orEmpty()
        }
    }
    val description = remember(rawDescription) { rawDescription?.let(HtmlTextUtils::decodeEntities) }
    val canLoadLinkPreview = story.isLink && !story.url.isNullOrBlank()
    val contentLoadFailed = previewResource?.contentLoadFailed == true
    val imagePending = shouldReserveStoryPreviewImage(
        canLoadLinkPreview = canLoadLinkPreview,
        displayedImageUrl = displayedImageUrl,
        imageLoadFailed = imageLoadFailed,
        previewResource = previewResource,
        imageKnownAbsent = controller.isStoryPreviewImageKnownAbsent(story.id),
    )
    val summaryResolved = previewResource?.summaryResolved == true ||
        story.presentation.linkSummaryLoaded
    val descriptionPending = canLoadLinkPreview && description.isNullOrBlank() &&
        !contentLoadFailed && !summaryResolved
    val storyTitle = remember(
        story.title,
        story.presentation.pdfTitle,
        story.presentation.videoTitle,
    ) {
        storyTitlePresentation(
            title = story.title,
            pdfTitle = story.presentation.pdfTitle,
            videoTitle = story.presentation.videoTitle,
        )
    }
    val rawTitle = if (storyTitle.badge != null) {
        storyTitle.text
    } else {
        summaryState.result?.title?.takeIf(String::isNotBlank) ?: storyTitle.text
    }
    val title = remember(rawTitle) { HtmlTextUtils.decodeEntities(rawTitle) }
    val domain = remember(story.isLink, story.url, story.author) {
        if (story.isLink) {
            story.url?.let { DomainNamePolicy.fromUrl(it) ?: it }
        } else {
            story.author
        }
    }
    val nowMillis = rememberTimeOnResume(story.id, story.createdAtEpochSeconds)
    val meta = remember(story.score, story.createdAtEpochSeconds, domain, nowMillis) {
        buildString {
            append(story.score)
            append(if (story.score == 1) " point" else " points")
            if (!domain.isNullOrBlank()) append(" • ").append(domain)
            append(" • ").append(ItemTimeFormatter.format(story.createdAtEpochSeconds, nowMillis))
        }
    }
    val dependencies = LocalHarmonicUiDependencies.current
    val userTags = dependencies.userTags
    val authorTags by userTags.updates.collectAsStateWithLifecycle(
        initialValue = remember(userTags) { userTags.current() },
    )
    val authorTag = authorTags.tagFor(story.author)
    val categorySettings = dependencies.articleCategorySettings
    val categoryPreferences by categorySettings.updates.collectAsStateWithLifecycle(
        initialValue = remember(categorySettings) { categorySettings.snapshot() },
    )
    val categoryRuntimeState by dependencies.articleCategories.state.collectAsStateWithLifecycle()
    val categories = rememberArticleCategoryPresentation(
        storyId = story.id,
        title = story.title,
        url = story.url,
        description = description,
        preferences = categoryPreferences,
        runtime = dependencies.articleCategories,
        runtimeState = categoryRuntimeState,
        eligible = !story.isFrontpageLink,
    )
    val categoryLabels: @Composable () -> Unit = {
        StoryCategoryLabels(
            labels = categories.labels,
            alpha = 1f,
            tintedSurface = if (settings.tintCardsFromImages) ({ cardColor }) else null,
            topSpacing = 6.dp,
            bottomSpacing = 0.dp,
            categoryIds = categories.categoryIds,
            fontSize = storyCategoryFontSize(settings.storyTextSize),
        )
    }

    Box(modifier = modifier) {
        StoryPreviewContainerBackground(
            color = cardColor,
            modifier = Modifier.matchParentSize(),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 720.dp)
                .clip(RoundedCornerShape(28.dp))
                .verticalScroll(rememberScrollState()),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { controller.onStoryPreviewNavigate(page, story.isLink) },
            ) {
                AnimatedVisibility(
                    visible = displayedImageUrl != null || imagePending,
                    modifier = Modifier.clipToBounds(),
                    enter = expandVertically(
                        animationSpec = tween(175, easing = FastOutSlowInEasing),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(tween(160)),
                    exit = shrinkVertically(
                        animationSpec = tween(175, easing = FastOutSlowInEasing),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(tween(90)),
                    label = "story preview image area",
                ) {
                    val currentImageUrl = displayedImageUrl
                    if (currentImageUrl != null) {
                        StoryPreviewSharedElement(
                            element = StoryPreviewSharedElement.Image,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2.15f),
                        ) {
                            StoryPreviewNetworkImage(
                                storyId = story.id,
                                pageUrl = story.url.orEmpty(),
                                imageUrl = currentImageUrl,
                                initiallyLoaded = previewResource?.imageLoaded == true &&
                                    previewResource.imageUrl == currentImageUrl,
                                onLoaded = onPreviewImageLoaded,
                                onError = {
                                    imageLoadFailed = true
                                    onPreviewImageError(story.id, story.url.orEmpty(), currentImageUrl)
                                },
                            )
                        }
                    } else {
                        // A speculative placeholder affects dialog layout, but is not a shared
                        // element. If parsing confirms a miss, there is no stale image layer for
                        // the container transform to keep drawing while this area collapses.
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(2.15f)
                                .clip(
                                    RoundedCornerShape(
                                        topStart = 28.dp,
                                        topEnd = 28.dp,
                                    ),
                                ),
                        ) {
                            StoryPreviewShimmer(Modifier.fillMaxSize())
                        }
                    }
                }

                Column(
                    Modifier.padding(start = 20.dp, top = 18.dp, end = 20.dp, bottom = 7.dp),
                ) {
                    StoryPreviewSharedElement(StoryPreviewSharedElement.Title) {
                        Column {
                            AnimatedContent(
                                targetState = title,
                                transitionSpec = {
                                    (fadeIn(tween(123, 42)) togetherWith fadeOut(tween(65)))
                                        .using(SizeTransform { _, _ -> tween(175, easing = FastOutSlowInEasing) })
                                },
                                label = "story preview title content",
                            ) { currentTitle ->
                                StoryTitleText(
                                    text = currentTitle,
                                    badge = storyTitle.badge,
                                    isDead = story.isDead && !story.isComment,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontFamily = typography.family,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = (typography.storyTitleSize + 2.5f).sp,
                                    lineHeight = (typography.storyTitleSize + 5.5f).sp,
                                )
                            }
                            if (settings.categoryTagLocation == CategoryTagLocation.TITLE) categoryLabels()
                        }
                    }
                    StoryPreviewSharedElement(
                        element = StoryPreviewSharedElement.Meta,
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            itemVerticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (faviconUrl != null) {
                                    AsyncImage(
                                        model = faviconUrl,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp),
                                        placeholder = tintedPainterResource(
                                            Res.drawable.ic_public,
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        error = tintedPainterResource(
                                            Res.drawable.ic_public,
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                        fallback = tintedPainterResource(
                                            Res.drawable.ic_public,
                                            MaterialTheme.colorScheme.onSurfaceVariant,
                                        ),
                                    )
                                    Spacer(Modifier.width(4.dp))
                                }
                                Text(
                                    text = meta,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    fontFamily = typography.storyMetaFamily,
                                    fontSize = typography.storyMetaSize.sp,
                                    lineHeight = (typography.storyMetaSize + 3f).sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    style = storyPreviewMetaTextStyle,
                                )
                            }
                            if (settings.categoryTagLocation == CategoryTagLocation.METADATA) {
                                val colors = storyCategoryColors(if (settings.tintCardsFromImages) ({ cardColor }) else null)
                                categories.labels.forEachIndexed { index, label ->
                                    CategoryLabelText(label, colors, fontSize = storyCategoryFontSize(settings.storyTextSize),
                                        categoryId = categories.categoryIds.getOrNull(index))
                                }
                            }
                        }
                    }
                    if (authorTag.isNotBlank()) {
                        StoryPreviewSharedElement(StoryPreviewSharedElement.Author, Modifier.padding(top = 6.dp)) {
                            StoryAuthorTag(story.author.orEmpty(), authorTag,
                                authorTags.colorFor(story.author),
                                typography, if (settings.tintCardsFromImages) ({ cardColor }) else null)
                        }
                    }
                }
            }

            Column(
                Modifier.padding(start = 20.dp, top = 7.dp, end = 20.dp, bottom = 18.dp),
            ) {
                StoryPreviewSharedElement(StoryPreviewSharedElement.Summary) {
                    StoryPreviewDescriptionVisibility(
                        visible = !description.isNullOrBlank() || descriptionPending,
                    ) {
                        AnimatedContent(
                            targetState = description,
                            transitionSpec = {
                                (fadeIn(tween(123, 42)) togetherWith fadeOut(tween(65)))
                                    .using(SizeTransform { _, _ -> tween(175, easing = FastOutSlowInEasing) })
                            },
                            label = "story preview description content",
                        ) { currentDescription ->
                            if (!currentDescription.isNullOrBlank()) {
                                SelectionContainer {
                                    Text(
                                        text = currentDescription,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        fontFamily = typography.family,
                                        fontSize = typography.commentTextSize.sp,
                                        lineHeight = (typography.commentTextSize + 2f).sp,
                                        style = textStyle,
                                    )
                                }
                            } else {
                                DescriptionShimmer()
                            }
                        }
                    }
                }
                StoryPreviewSharedElement(
                    element = StoryPreviewSharedElement.Supplementary,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(top = 10.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.62f),
                        )
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                        ) {
                            val count = story.descendantCount.toString()
                            val commentLabel = if (story.descendantCount == 1) "1 comment" else "$count comments"
                            val inlineLabel = if (hasAccount) count else commentLabel
                            val actions = (if (hasAccount) 3 else 1) + (if (bookmarksEnabled) 1 else 0)
                            val measure = rememberTextMeasurer()
                            val widthPx = measure.measure(
                                inlineLabel,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                maxLines = 1,
                                softWrap = false,
                            ).size.width
                            val labelWidth = with(LocalDensity.current) { widthPx.toDp() }
                            // Allow for the icon, gap, content padding and the gap before the button.
                            val crowded = maxWidth < 56.dp * actions + 80.dp + labelWidth
                            val compact = crowded && hasAccount && LocalDensity.current.fontScale <= 1.6f &&
                                maxWidth >= 48.dp * actions + maxOf(48.dp, labelWidth + 10.dp)
                            val separate = crowded && !compact
                            val label = if (separate) commentLabel else inlineLabel
                            val unitSize = if (compact || maxWidth < 56.dp * actions) 48.dp else 56.dp
                            val icons: @Composable RowScope.() -> Unit = {
                                if (hasAccount) {
                                    StoryPreviewActionIcon(
                                        frameWidth = unitSize,
                                        icon = if (upvoted) {
                                            Res.drawable.ic_thumb_up_filled
                                        } else {
                                            Res.drawable.ic_thumb_up
                                        },
                                        description = if (upvoted) "Remove upvote" else "Upvote",
                                        loading = voteLoading,
                                    ) {
                                        controller.onStoryPreviewAction(
                                            page,
                                            StoryPreviewActionKind.Vote,
                                        )
                                    }
                                }
                                StoryPreviewActionIcon(
                                        frameWidth = unitSize,
                                    icon = if (read) {
                                        Res.drawable.ic_visibility_off
                                    } else {
                                        Res.drawable.ic_visibility
                                    },
                                    description = if (read) {
                                        "Mark as unread"
                                    } else {
                                        "Mark as read"
                                    },
                                ) {
                                    controller.onStoryPreviewAction(
                                        page,
                                        StoryPreviewActionKind.Read,
                                    )
                                }
                                if (bookmarksEnabled) {
                                    StoryPreviewActionIcon(
                                        frameWidth = unitSize,
                                        icon = if (bookmarked) {
                                            Res.drawable.ic_bookmark_filled
                                        } else {
                                            Res.drawable.ic_bookmark
                                        },
                                        description = if (bookmarked) {
                                            "Remove bookmark"
                                        } else {
                                            "Bookmark"
                                        },
                                        iconContent = { AnimatedBookmarkIcon(bookmarked, story.id) },
                                    ) {
                                        controller.onStoryPreviewAction(
                                            page,
                                            StoryPreviewActionKind.Bookmark,
                                        )
                                    }
                                }
                                if (hasAccount) {
                                    StoryPreviewActionIcon(
                                        frameWidth = unitSize,
                                        icon = if (favorited) {
                                            Res.drawable.ic_star_filled
                                        } else {
                                            Res.drawable.ic_star
                                        },
                                        description = if (favorited) {
                                            "Remove favorite"
                                        } else {
                                            "Favorite"
                                        },
                                        loading = favoriteLoading,
                                    ) {
                                        controller.onStoryPreviewAction(
                                            page,
                                            StoryPreviewActionKind.Favorite,
                                        )
                                    }
                                }
                            }
                            val comments: @Composable (Modifier) -> Unit = { slot ->
                                StoryPreviewTooltip(
                                    description = "Comments",
                                    enabled = hasAccount,
                                    modifier = slot,
                                ) {
                                    ElevatedButton(
                                        contentPadding = if (compact) PaddingValues(0.dp) else ButtonDefaults.ContentPadding,
                                        onClick = {
                                            controller.onStoryPreviewNavigate(page, false)
                                        },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .trackStoryPreviewCommentsButton()
                                            .semantics {
                                                contentDescription =
                                                    "Comments (${story.descendantCount})" +
                                                        if (commented) ", you commented" else ""
                                            },
                                        colors = ButtonDefaults.elevatedButtonColors(
                                            containerColor =
                                                MaterialTheme.colorScheme.cardBackground,
                                            contentColor = MaterialTheme.colorScheme.onSurface,
                                        ),
                                    ) {
                                        val mark: @Composable () -> Unit = {
                                            Icon(
                                                painterResource(
                                                    if (commented) {
                                                        Res.drawable.ic_comment_filled
                                                    } else {
                                                        Res.drawable.ic_comment
                                                    },
                                                ),
                                                contentDescription = null,
                                                modifier = Modifier.size(20.dp),
                                                tint = if (commented) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    LocalContentColor.current
                                                },
                                            )
                                        }
                                        val count: @Composable () -> Unit = {
                                            Text(
                                                label,
                                                maxLines = if (separate) 2 else 1,
                                                overflow = TextOverflow.Ellipsis,
                                                fontSize = 13.sp,
                                            )
                                        }
                                        if (compact) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                mark()
                                                count()
                                            }
                                        } else {
                                            mark()
                                            Spacer(Modifier.width(4.dp))
                                            count()
                                        }
                                    }
                                }
                            }
                            if (separate) {
                                Column {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceEvenly,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) { icons() }
                                    Spacer(Modifier.height(6.dp))
                                    comments(Modifier.fillMaxWidth())
                                }
                            } else {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    icons()
                                    comments(Modifier.weight(1f).padding(start = if (compact) 0.dp else 4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryPreviewDescriptionVisibility(
    visible: Boolean,
    content: @Composable () -> Unit,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = Modifier.clipToBounds(),
        enter = expandVertically(
            animationSpec = tween(180, easing = FastOutSlowInEasing),
            expandFrom = Alignment.Top,
        ) + fadeIn(tween(160)),
        exit = shrinkVertically(
            animationSpec = tween(180, easing = FastOutSlowInEasing),
            shrinkTowards = Alignment.Top,
        ) + fadeOut(tween(90)),
        label = "story preview description area",
    ) {
        content()
    }
}

@Composable
private fun StoryPreviewNetworkImage(
    storyId: Int,
    pageUrl: String,
    imageUrl: String,
    initiallyLoaded: Boolean,
    onLoaded: (storyId: Int, pageUrl: String, imageUrl: String) -> Unit,
    onError: () -> Unit,
) {
    var loaded by remember(imageUrl) { mutableStateOf(initiallyLoaded) }
    val imageAlpha by animateFloatAsState(
        targetValue = if (loaded) 1f else 0f,
        animationSpec = tween(220),
        label = "story preview loaded image alpha",
    )
    Box(Modifier.fillMaxSize()) {
        if (imageAlpha < 1f) {
            StoryPreviewShimmer(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = 1f - imageAlpha },
            )
        }
        NetworkImage(
            url = imageUrl,
            contentDescription = null,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = imageAlpha },
            contentScale = androidx.compose.ui.layout.ContentScale.Crop,
            // The shared-element transform supplies its own source/destination blend. This local
            // alpha starts only after Coil succeeds, so cold late arrivals fade over the shimmer
            // without making the opening transform's captured destination translucent.
            crossfade = false,
            onSuccess = {
                loaded = true
                onLoaded(storyId, pageUrl, imageUrl)
            },
            onError = onError,
        )
    }
}

@Composable
private fun RowScope.StoryPreviewActionIcon(
    frameWidth: Dp,
    icon: DrawableResource,
    description: String,
    loading: Boolean = false,
    iconContent: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .width(frameWidth)
            .height(56.dp),
        contentAlignment = Alignment.Center,
    ) {
        StoryPreviewTooltip(description) {
            if (iconContent != null) {
                IconButton(onClick = onClick) { iconContent() }
                return@StoryPreviewTooltip
            }
            AnimatedContent(
                targetState = StoryPreviewActionVisual(icon, description, loading),
                transitionSpec = {
                    (
                        fadeIn(
                            tween(
                                durationMillis = StoryPreviewActionIconSwapInDurationMillis,
                                delayMillis = StoryPreviewActionIconSwapOutDurationMillis,
                            ),
                        ) + scaleIn(
                            animationSpec = tween(
                                durationMillis = StoryPreviewActionIconSwapInDurationMillis,
                                delayMillis = StoryPreviewActionIconSwapOutDurationMillis,
                            ),
                            initialScale = StoryPreviewActionIconSwapMinScale,
                        )
                    ).togetherWith(
                        fadeOut(tween(StoryPreviewActionIconSwapOutDurationMillis)) + scaleOut(
                            animationSpec = tween(StoryPreviewActionIconSwapOutDurationMillis),
                            targetScale = StoryPreviewActionIconSwapMinScale,
                        ),
                    )
                },
                contentAlignment = Alignment.Center,
                label = "story preview action",
            ) { visual ->
                if (visual.loading) {
                    HarmonicLoadingIndicator(Modifier.size(28.dp))
                } else {
                    IconButton(onClick = onClick) {
                        Icon(
                            painterResource(visual.icon),
                            contentDescription = visual.description,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun StoryPreviewTooltip(
    description: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    if (!enabled) {
        Box(modifier = modifier) { content() }
        return
    }
    val state = rememberTooltipState()
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(state.isVisible) {
        if (state.isVisible) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(
            TooltipAnchorPosition.Above,
        ),
        tooltip = { PlainTooltip { Text(description) } },
        state = state,
        modifier = modifier,
        content = content,
    )
}

private const val StoryPreviewActionIconSwapOutDurationMillis = 90
private const val StoryPreviewActionIconSwapInDurationMillis = 150
private const val StoryPreviewActionIconSwapMinScale = 0.72f

private data class StoryPreviewActionVisual(
    val icon: DrawableResource,
    val description: String,
    val loading: Boolean,
)

@Composable
private fun StoryPreviewShimmer(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "story preview shimmer")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000),
            repeatMode = RepeatMode.Restart,
        ),
        label = "story preview shimmer progress",
    )
    val base = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
    val highlight = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.25f)
    Box(modifier.shimmerBackground(base, highlight) { progress })
}

@Composable
private fun DescriptionShimmer() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StoryPreviewShimmer(
            Modifier
                .fillMaxWidth()
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
        StoryPreviewShimmer(
            Modifier
                .fillMaxWidth(0.58f)
                .height(16.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    }
}

private val storyPreviewMetaTextStyle = TextStyle(
    textMotion = TextMotion.Static,
)
