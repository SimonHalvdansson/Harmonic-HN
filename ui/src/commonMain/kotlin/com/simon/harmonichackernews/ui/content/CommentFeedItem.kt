package com.simon.harmonichackernews.ui.content

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.LinkInteractionListener
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simon.harmonichackernews.settings.UserAvatarOptions
import com.simon.harmonichackernews.ui.theme.cardBackground
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.presentation.StoryDisplaySettings
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.ui.common.TextButton
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import com.simon.harmonichackernews.utils.HtmlTextUtils
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource

/** The same comment card is used in saved feeds and user submissions. */
@Composable
fun CommentFeedItem(
    rootStoryTitle: String?,
    timeText: String,
    html: String,
    canOpenStory: Boolean,
    displaySettings: StoryDisplaySettings,
    onOpenLink: (String) -> Unit,
    onStoryClick: () -> Unit,
    onRepliesClick: () -> Unit,
    author: String? = null,
    avatar: UserAvatarOptions? = null,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val fullByline = LocalDensity.current.fontScale >= 1.65f
    // Relative times normally have no descenders; years and "just now" do.
    // Center the visible Product Sans glyphs, with a font-scaled optical correction.
    val timeOpticalOffset = with(LocalDensity.current) {
        if (timeText.any { it in "gjpqy" }) (-1).sp.toDp() else 0.dp
    }
    val cardStyle = displaySettings.cardStyle
    val cardBackground = if (displaySettings.hasBackground) {
        colors.cardBackground
    } else {
        colors.pageBackground
    }
    val shape = RoundedCornerShape(8.dp)
    val container = modifier
        .fillMaxWidth()
        .padding(
            horizontal = displaySettings.cardHorizontalPadding,
            vertical = 4.dp,
        )
        .shadow(if (cardStyle) 1.dp else 0.dp, shape, clip = false)
        .clip(shape)
        .background(cardBackground)
        .border(
            1.dp,
            if (displaySettings.outline) colors.outlineVariant else Color.Transparent,
            shape,
        )

    Column(
        modifier = container.padding(
            start = 16.dp,
            top = 10.dp,
            end = 16.dp,
            bottom = 4.dp,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 4.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AnimatedContent(
                targetState = rootStoryTitle,
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    (fadeIn(tween(140, 60)) togetherWith fadeOut(tween(75)))
                        .using(SizeTransform { _, _ -> tween(200) })
                }, label = "Parent story",
            ) { heading ->
                if (heading.isNullOrBlank() && !canOpenStory) {
                    Text(
                        text = "Comment",
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        style = legacyTextStyle,
                    )
                } else if (heading.isNullOrBlank()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "On",
                            color = colors.onSurfaceVariant,
                            fontFamily = AppUiFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            style = legacyTextStyle,
                        )
                        CommentStoryTitleShimmer(
                            Modifier.padding(start = 6.dp).weight(1f).height(17.dp),
                        )
                    }
                } else {
                    Text(
                        text = "On \"$heading\"",
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        style = legacyTextStyle,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .padding(start = 8.dp)
                    .defaultMinSize(minHeight = 22.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surfaceContainerHighest)
                    .border(
                        1.dp,
                        colors.outlineVariant,
                        RoundedCornerShape(8.dp),
                    )
                    .padding(horizontal = 7.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = timeText,
                    modifier = Modifier.offset(y = timeOpticalOffset),
                    color = colors.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    style = legacyTextStyle,
                )
            }
        }

        CommentFeedBody(
            html = html,
            preferredFont = displaySettings.font,
            textSize = displaySettings.commentTextSize,
            background = cardBackground,
            onOpenLink = onOpenLink,
        )

        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 6.dp)) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val tight = maxWidth < 100.dp + 108.dp * scale
            val stacked = maxWidth < 132.dp + 200.dp * scale
            val withAuthor = !author.isNullOrBlank()
            @Composable fun AuthorName(modifier: Modifier) {
                if (author.isNullOrBlank()) return
                Row(
                    modifier = modifier.clearAndSetSemantics { contentDescription = "Comment by $author" },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (avatar != null && !fullByline) {
                        UserAvatar(author, Modifier.padding(end = 5.dp).size(19.dp), avatar)
                    }
                    Text(
                        author, maxLines = if (stacked) 2 else 1, overflow = TextOverflow.Ellipsis,
                        fontFamily = AppUiFontFamily, fontWeight = FontWeight.Medium,
                        fontSize = 13.sp, color = colors.onSurfaceVariant, style = legacyTextStyle,
                    )
                }
            }
            Column {
                if (withAuthor && stacked) AuthorName(Modifier.padding(vertical = 5.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (withAuthor && !stacked) AuthorName(Modifier.weight(1f))
                    if (canOpenStory) {
                        CommentFeedActionButton(
                            label = "Story", icon = Res.drawable.ic_newspaper, compact = tight,
                            onClick = onStoryClick,
                        )
                    }
                    CommentFeedActionButton(
                        label = "Replies", icon = Res.drawable.ic_reply, compact = tight,
                        onClick = onRepliesClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun CommentFeedBody(
    html: String,
    preferredFont: String,
    textSize: Float,
    background: Color,
    onOpenLink: (String) -> Unit,
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val linkListener = remember(onOpenLink) {
        LinkInteractionListener { annotation ->
            if (annotation is LinkAnnotation.Url) {
                onOpenLink(annotation.url)
            }
        }
    }
    val formatted = remember(html, linkColor, linkListener) {
        htmlAnnotatedString(
            HtmlTextUtils.expandShortenedAnchorText(html).orEmpty(),
            linkColor,
            linkListener,
        )
    }
    val typography = rememberContentTypography(
        preferredFont = preferredFont,
        commentTextSize = textSize,
    )
    val truncated = remember(formatted) { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = formatted,
            color = MaterialTheme.colorScheme.onSurface,
            fontFamily = typography.family,
            fontSize = typography.commentTextSize.sp,
            maxLines = 16,
            overflow = TextOverflow.Ellipsis,
            style = legacyTextStyle,
            onTextLayout = { truncated.value = it.hasVisualOverflow },
            modifier = Modifier.drawWithCache {
                val fade = Brush.verticalGradient(
                    listOf(Color.Transparent, background),
                    startY = (size.height - 16.dp.toPx()).coerceAtLeast(0f),
                    endY = size.height,
                )
                onDrawWithContent {
                    drawContent()
                    if (truncated.value) {
                        val height = 16.dp.toPx().coerceAtMost(size.height)
                        drawRect(fade, topLeft = Offset(0f, size.height - height),
                            size = androidx.compose.ui.geometry.Size(size.width, height))
                    }
                }
            },
        )
    }
}

@Composable
private fun CommentFeedActionButton(
    label: String,
    icon: DrawableResource,
    compact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 42.dp),
        contentPadding = if (compact) PaddingValues(horizontal = 8.dp, vertical = 8.dp) else ButtonDefaults.TextButtonContentPadding,
        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.primary),
    ) {
        if (!compact) Icon(
            painter = painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
        )
        Text(
            text = label,
            modifier = Modifier.padding(start = if (compact) 0.dp else 8.dp),
            fontFamily = AppUiFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun CommentStoryTitleShimmer(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "comment story loading")
    val progress by transition.animateFloat(
        initialValue = -1f,
        targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1_100, easing = LinearEasing)),
        label = "comment story shimmer",
    )
    val base = MaterialTheme.colorScheme.surfaceContainerHighest
    val highlight = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
    Box(modifier.widthIn(max = 150.dp).clip(RoundedCornerShape(5.dp)).drawWithCache {
        onDrawBehind {
            drawRect(base)
            val x = size.width * progress
            drawRect(Brush.linearGradient(
                listOf(Color.Transparent, highlight, Color.Transparent),
                start = Offset(x - size.width * 0.5f, 0f),
                end = Offset(x + size.width * 0.5f, size.height),
            ))
        }
    })
}

private val legacyTextStyle = TextStyle()
