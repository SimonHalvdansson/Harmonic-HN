package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.simon.harmonichackernews.ui.theme.pageBackground
import com.simon.harmonichackernews.StoryType
import com.simon.harmonichackernews.StoryTypeMenuPolicy
import com.simon.harmonichackernews.resources.*
import com.simon.harmonichackernews.settings.AppSettingsRepository
import com.simon.harmonichackernews.ui.common.captureSharedTransformSourceContent
import com.simon.harmonichackernews.ui.common.currentSharedHazeState
import com.simon.harmonichackernews.ui.navigation.ActivityNavigationTransitionDurationMillis
import com.simon.harmonichackernews.ui.stories.menuIcon
import com.simon.harmonichackernews.ui.stories.menuLabel
import com.simon.harmonichackernews.ui.theme.HarmonicRipple
import com.simon.harmonichackernews.ui.theme.HarmonicTheme
import com.simon.harmonichackernews.ui.theme.AppUiFontFamily
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
fun ManageFrontpagesSettingsRoute(
    repository: AppSettingsRepository,
    onBack: () -> Unit,
    focusFrontpage: StoryType? = if (LocalSettingsParentSection.current == SettingsSection.FiltersTags) StoryType.UNSLOP else null,
    hasAccount: Boolean = false,
) {
    val settings by repository.updates.collectAsStateWithLifecycle(initialValue = repository.snapshot())
    val story = settings.story
    val frontpages = StoryTypeMenuPolicy.availableTypes(
        story.additionalFrontpages, hasAccount, story.frontpageOrder, settings.general.bookmarksEnabled,
    )
    val available = StoryType.additionalFrontpages.filterNot { it in frontpages }

    ManageFrontpagesSettingsScreen(
        frontpages = frontpages,
        focusFrontpage = focusFrontpage,
        defaultLabel = StoryTypeMenuPolicy.preferred(story.preferredStoryType, frontpages).label,
        available = available,
        onBack = onBack,
        onDefaultSelected = { repository.setPreferredStoryType(it.label) },
        onOrderChanged = repository::setVisibleFrontpageOrder,
        onReset = {
            repository.setAdditionalFrontpages(emptySet())
            repository.setFrontpageOrder(emptyList())
            repository.setPreferredStoryType(StoryType.TOP_STORIES.label)
        },
        onRemove = { type ->
            val current = repository.snapshot().story
            repository.setAdditionalFrontpages(current.additionalFrontpages - type.label)
            repository.setFrontpageOrder(current.frontpageOrder.filterNot { it == type.name })
        },
        onAdd = { type ->
            val current = repository.snapshot().story
            val allPages = StoryTypeMenuPolicy.availableTypes(
                current.additionalFrontpages, hasAccount = true, frontpageOrder = current.frontpageOrder,
            )
            repository.setFrontpageOrder((allPages + type).map(StoryType::name))
            repository.setAdditionalFrontpages(current.additionalFrontpages + type.label)
        },
    )
}

@Composable
fun ManageFrontpagesSettingsScreen(
    frontpages: List<StoryType>,
    defaultLabel: String,
    available: List<StoryType>,
    onBack: () -> Unit,
    onDefaultSelected: (StoryType) -> Unit,
    onOrderChanged: (List<StoryType>) -> Unit,
    onReset: () -> Unit,
    onRemove: (StoryType) -> Unit,
    onAdd: (StoryType) -> Unit,
    focusFrontpage: StoryType? = null,
    listState: LazyListState = rememberSettingsListState(),
) {
    var infoFrontpage by remember { mutableStateOf<FrontpageInfoSource?>(null) }
    var infoSourceCovered by remember { mutableStateOf(false) }
    val hazeState = currentSharedHazeState() ?: rememberSettingsBackdrop(SettingsSection.Frontpages)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var resetButtonHeight by remember { mutableStateOf(56.dp) }
    var askBeforeReset by rememberSaveable { mutableStateOf(false) }
    val selectedBackground = frontpageSelectionColor(
        pageBackground = MaterialTheme.colorScheme.pageBackground,
        selectedContainer = MaterialTheme.colorScheme.secondaryContainer,
    )
    // Persisting a drop must not replace the state that is still animating that drop.
    val reorder = remember(listState) { FrontpageReorderState(frontpages, listState) }
    val currentOnOrderChanged by rememberUpdatedState(onOrderChanged)
    LaunchedEffect(frontpages) { reorder.updateItems(frontpages) }
    val focusPulse = remember(focusFrontpage) { Animatable(0f) }
    var focusHandled by rememberSaveable(focusFrontpage) { mutableStateOf(false) }
    LaunchedEffect(focusFrontpage) {
        val target = focusFrontpage ?: return@LaunchedEffect
        if (focusHandled) return@LaunchedEffect
        // Let the destination finish opening before drawing attention to the target row.
        delay(ActivityNavigationTransitionDurationMillis.toLong())
        val activeIndex = reorder.items.indexOf(target)
        val availableIndex = available.indexOf(target)
        val index = when {
            activeIndex >= 0 -> activeIndex + 1
            availableIndex >= 0 -> reorder.items.size + 2 + availableIndex
            else -> return@LaunchedEffect
        }
        val durationScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
        withContext(object : MotionDurationScale {
            override val scaleFactor = durationScale * 1.5f
        }) {
            listState.animateScrollToItem(index, scrollOffset = with(density) { -16.dp.roundToPx() })
        }
        focusHandled = true
        focusPulse.animateTo(1f, tween(150, easing = FastOutSlowInEasing))
        delay(1_000)
        focusPulse.animateTo(0f, tween(350, easing = FastOutSlowInEasing))
    }
    val focusAccent = MaterialTheme.colorScheme.primary
    fun focusedBackground(type: StoryType, background: Color): Color =
        if (type == focusFrontpage) {
            focusAccent.copy(alpha = 0.12f * focusPulse.value).compositeOver(background)
        } else background

    val drop = reorder.drop
    LaunchedEffect(drop) {
        if (drop != null) {
            drop.progress.animateTo(1f, tween(200, easing = FastOutSlowInEasing))
            reorder.completeDrop(drop)
        }
    }
    val edgeSize = with(LocalDensity.current) { 56.dp.toPx() }
    LaunchedEffect(reorder.draggedType) {
        // Keep scrolling when the handle is held near an edge, even without pointer movement.
        while (reorder.draggedType != null) {
            withFrameMillis { }
            val info = listState.layoutInfo
            val scroll = when {
                reorder.draggedTop < info.viewportStartOffset + edgeSize ->
                    (reorder.draggedTop - info.viewportStartOffset - edgeSize).coerceAtLeast(-edgeSize)
                reorder.draggedBottom > info.viewportEndOffset - edgeSize ->
                    (reorder.draggedBottom - info.viewportEndOffset + edgeSize).coerceAtMost(edgeSize)
                else -> 0f
            }
            if (scroll != 0f) {
                listState.scrollBy(scroll * 0.15f)
                reorder.move(0f)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        SettingsPage(
            backdrop = hazeState,
            title = stringResource(Res.string.settings_section_frontpages),
            showNavigation = true,
            onBack = onBack,
            listState = listState,
            extraBottomPadding = resetButtonHeight + 16.dp,
            contentVersion = reorder.items.hashCode() + defaultLabel.hashCode(),
        ) {
            item(key = "frontpage-help", contentType = "frontpage-help") {
                Text(
                    text = "Drag to reorder",
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = AppUiFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                )
            }
            itemsIndexed(reorder.items, key = { _, type -> type.name }, contentType = { _, _ -> "reorder-frontpage" }) { index, type ->
                val lifted = reorder.draggedType == type || drop?.type == type
                val elevation by animateDpAsState(
                    if (lifted) 6.dp else 0.dp,
                    animationSpec = tween(160),
                    label = "frontpage lift",
                )
                var sourceBounds by remember { mutableStateOf<Rect?>(null) }
                var sourceLayer by remember { mutableStateOf<GraphicsLayer?>(null) }
                val selected = type.label == defaultLabel
                val accent = MaterialTheme.colorScheme.primary
                val selectedContent = frontpageSelectionContentColor(
                    selectedBackground, MaterialTheme.colorScheme.onSecondaryContainer,
                )
                val textColor = if (selected) selectedContent else MaterialTheme.colorScheme.onSurface
                val iconColor = if (selected) selectedContent else MaterialTheme.colorScheme.onSurfaceVariant
                val borderColor = accent.copy(alpha = maxOf(
                    if (selected) 0.35f else 0f,
                    if (type == focusFrontpage) 0.8f * focusPulse.value else 0f,
                ))
                val background by animateColorAsState(
                    targetValue = if (selected) {
                        selectedBackground
                    } else {
                        itemBackgroundColor()
                    },
                    animationSpec = tween(160),
                    label = "default frontpage background",
                )
                fun moveBy(delta: Int) {
                    onOrderChanged(reorder.items.toMutableList().apply {
                        add(index + delta, removeAt(index))
                    })
                }
                val actions = buildList {
                    if (index > 0) add(CustomAccessibilityAction("Move up") { moveBy(-1); true })
                    if (index < reorder.items.lastIndex) {
                        add(CustomAccessibilityAction("Move down") { moveBy(1); true })
                    }
                    if (type in StoryType.additionalFrontpages) {
                        add(CustomAccessibilityAction("Remove frontpage") { onRemove(type); true })
                    }
                }
                AdaptiveFrontpageRow(
                    modifier = Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .animateItem(fadeInSpec = tween(120, 65), fadeOutSpec = tween(70), placementSpec = if (lifted) null else tween(220))
                        .graphicsLayer { translationY = reorder.translationFor(type) }
                        .padding(horizontal = 16.dp, vertical = 2.dp)
                        .onGloballyPositioned { sourceBounds = it.boundsInWindow() }
                        .drawWithContent {
                            if (!infoSourceCovered || infoFrontpage?.type != type) drawContent()
                        }
                        .shadow(elevation, RoundedCornerShape(12.dp), clip = false)
                        .clip(RoundedCornerShape(12.dp))
                        .background(focusedBackground(type, background))
                        .border(
                            width = 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 52.dp)
                        .captureSharedTransformSourceContent { sourceLayer = it }
                        .padding(end = 4.dp),
                    label = { labelModifier ->
                        // Only the name/icon area selects the default. The drag and remove controls
                        // are siblings, so a short tap on the handle cannot bubble into selection.
                        CompositionLocalProvider(
                            LocalIndication provides HarmonicRipple(
                                color = if (HarmonicTheme.isDark) Color.White else LocalContentColor.current,
                                rippleAlpha = RippleAlpha(
                                    draggedAlpha = 0.08f, focusedAlpha = 0.06f,
                                    hoveredAlpha = 0.02f, pressedAlpha = 0.06f,
                                ),
                            ),
                        ) {
                            Row(
                                modifier = labelModifier
                                    .defaultMinSize(minHeight = 52.dp)
                                    .selectable(selected, role = Role.RadioButton, onClick = { onDefaultSelected(type) })
                                    .semantics { customActions = actions }
                                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    painterResource(type.menuIcon),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = iconColor,
                                )
                                Spacer(Modifier.width(12.dp))
                                FlowRow(
                                    modifier = Modifier.weight(1f),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Text(
                                        text = type.menuLabel,
                                        color = textColor,
                                        fontFamily = AppUiFontFamily,
                                        fontSize = 16.sp,
                                        lineHeight = 20.sp,
                                    )
                                    if (selected) {
                                        Text(
                                            text = "DEFAULT",
                                            modifier = Modifier
                                                .background(selectedContent.copy(alpha = 0.12f), RoundedCornerShape(5.dp))
                                                .padding(horizontal = 6.dp, vertical = 3.dp),
                                            color = selectedContent,
                                            fontFamily = AppUiFontFamily,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 9.sp,
                                            lineHeight = 12.sp,
                                            letterSpacing = 0.5.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    },
                    actions = {
                        if (type in StoryType.additionalFrontpages) {
                            IconButton(onClick = { onRemove(type) }) {
                                Icon(
                                    painterResource(Res.drawable.ic_close),
                                    contentDescription = "Remove ${type.menuLabel}",
                                    modifier = Modifier.size(20.dp),
                                    tint = iconColor,
                                )
                            }
                            FrontpageInfoButton(
                                type,
                                tint = iconColor,
                                isTransformSource = infoFrontpage?.type == type,
                            ) {
                                infoFrontpage = FrontpageInfoSource(type, sourceBounds, background, sourceLayer, borderColor)
                            }
                        }
                        Box(
                            modifier = Modifier.size(48.dp).semantics {
                                contentDescription = "Drag to reorder ${type.menuLabel}"
                                customActions = actions
                            }.pointerInput(reorder, type) {
                                detectDragGestures(
                                    onDragStart = { reorder.start(type) },
                                    onDragEnd = { reorder.finish(); currentOnOrderChanged(reorder.items) },
                                    onDragCancel = reorder::cancel,
                                    onDrag = { change, amount -> change.consume(); reorder.move(amount.y) },
                                )
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painterResource(Res.drawable.ic_drag_handle),
                                contentDescription = null,
                                tint = iconColor,
                            )
                        }
                    },
                )
            }
            if (available.isNotEmpty()) {
                item(key = "add-frontpages-heading", contentType = "heading") {
                    Text(
                        text = "Additional frontpages",
                        modifier = Modifier.animateItem(fadeInSpec = tween(110, 70), placementSpec = tween(190), fadeOutSpec = tween(70)).padding(start = 24.dp, top = 20.dp, bottom = 8.dp)
                            .semantics { heading() },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        fontFamily = AppUiFontFamily,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp,
                    )
                }
                items(available, key = { "add-${it.name}" }, contentType = { "add-frontpage" }) { type ->
                    var sourceBounds by remember { mutableStateOf<Rect?>(null) }
                    var sourceLayer by remember { mutableStateOf<GraphicsLayer?>(null) }
                    val background = focusedBackground(type, itemBackgroundColor())
                    val borderColor = focusAccent.copy(
                        alpha = if (type == focusFrontpage) 0.8f * focusPulse.value else 0f,
                    )
                    AdaptiveFrontpageRow(
                        optional = true,
                        modifier = Modifier.animateItem(fadeInSpec = tween(120, 65), placementSpec = tween(200), fadeOutSpec = tween(70))
                            .padding(horizontal = 16.dp, vertical = 2.dp)
                            .onGloballyPositioned { sourceBounds = it.boundsInWindow() }
                            .drawWithContent {
                                if (!infoSourceCovered || infoFrontpage?.type != type) drawContent()
                            }
                            .clip(RoundedCornerShape(12.dp))
                            .background(background)
                            .border(
                                1.dp,
                                borderColor,
                                RoundedCornerShape(12.dp),
                            )
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .captureSharedTransformSourceContent { sourceLayer = it }
                            .clickable(role = Role.Button, onClick = { onAdd(type) })
                            .semantics { contentDescription = "Add ${type.menuLabel}" }
                            .padding(start = 16.dp, end = 4.dp),
                        label = { labelModifier ->
                            Row(labelModifier.defaultMinSize(minHeight = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    painterResource(type.menuIcon),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f).padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(type.menuLabel, color = MaterialTheme.colorScheme.onSurface,
                                        fontFamily = AppUiFontFamily, fontWeight = FontWeight.Medium,
                                        fontSize = 16.sp, lineHeight = 20.sp)
                                    Text(type.frontpageHint, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontFamily = AppUiFontFamily, fontSize = 13.sp, lineHeight = 17.sp)
                                }
                            }
                        },
                        actions = {
                            FrontpageInfoButton(
                                type,
                                isTransformSource = infoFrontpage?.type == type,
                            ) {
                                infoFrontpage = FrontpageInfoSource(type, sourceBounds, background, sourceLayer, borderColor)
                            }
                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                Icon(
                                    painterResource(Res.drawable.ic_add),
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        },
                    )
                }
            }
        }
        SettingsResetButton(
            description = "Reset frontpages",
            hazeState = hazeState,
            onHeightChanged = { resetButtonHeight = it },
            onReset = { askBeforeReset = true },
        )
        if (askBeforeReset) {
            val extras = frontpages.count { it in StoryType.additionalFrontpages }
            SettingsAlertDialog(
                onDismissRequest = { askBeforeReset = false },
                title = { SettingsDialogTitle("Reset frontpages?") },
                text = {
                    val removal = when (extras) {
                        0 -> ""
                        1 -> " Your one added feed will leave the menu."
                        else -> " Your $extras added feeds will leave the menu."
                    }
                    SettingsDialogBodyText("Restore the original order and make Top Stories the default.$removal")
                },
                dismissButton = {
                    SettingsDialogTextButton(onClick = { askBeforeReset = false }) { Text("Cancel") }
                },
                confirmButton = {
                    SettingsDialogTextButton(onClick = {
                        askBeforeReset = false
                        onReset()
                        scope.launch { listState.animateScrollToItem(0) }
                    }) { Text("Reset") }
                },
            )
        }
    }
    infoFrontpage?.let { source ->
        FrontpageInfoDialog(
            source = source,
            onSourceReadyToCover = { infoSourceCovered = true },
            onSourceReadyToReveal = { infoSourceCovered = false },
            onDismiss = {
                infoSourceCovered = false
                infoFrontpage = null
            },
        )
    }
}

/** Owns only the in-progress gesture; the completed order is persisted by the route. */
private class FrontpageReorderState(initial: List<StoryType>, private val listState: LazyListState) {
    var items by mutableStateOf(initial)
        private set
    var draggedType by mutableStateOf<StoryType?>(null)
        private set
    var draggedTop by mutableFloatStateOf(0f)
        private set
    var drop by mutableStateOf<FrontpageDrop?>(null)
        private set
    private var draggedHeight = 0
    private var orderBeforeDrag = initial
    val draggedBottom get() = draggedTop + draggedHeight
    private val draggedItem get() = listState.layoutInfo.visibleItemsInfo.find { it.key == draggedType?.name }

    fun translationFor(type: StoryType): Float {
        val offset = listState.layoutInfo.visibleItemsInfo.find { it.key == type.name }?.offset ?: return 0f
        if (type == draggedType) return draggedTop - offset
        val settling = drop?.takeIf { it.type == type } ?: return 0f
        // Keep the released surface in place if the last reorder has not been laid out yet,
        // then interpolate to its actual slot. Persistence and remeasurement cannot snap it.
        return (settling.top - offset) * (1f - settling.progress.value)
    }

    fun updateItems(next: List<StoryType>) {
        if (next == items) return
        items = next
        orderBeforeDrag = next
        draggedType = null
        drop = null
    }

    fun start(type: StoryType) {
        val item = listState.layoutInfo.visibleItemsInfo.find { it.key == type.name } ?: return
        orderBeforeDrag = items
        drop = null
        draggedType = type
        draggedTop = item.offset.toFloat()
        draggedHeight = item.size
    }

    fun move(delta: Float) {
        val type = draggedType ?: return
        draggedTop += delta
        val center = draggedTop + draggedHeight / 2f
        val target = listState.layoutInfo.visibleItemsInfo.find {
            it.key != type.name && center >= it.offset && center < it.offset + it.size &&
                items.any { type -> type.name == it.key }
        } ?: return
        val from = items.indexOf(type)
        val to = items.indexOfFirst { it.name == target.key }
        // Wait for the lazy layout to reflect the previous move before moving again.
        if (draggedItem?.index != from + 1) return
        items = items.toMutableList().apply { add(to, removeAt(from)) }
    }

    fun finish() {
        drop = draggedType?.let { FrontpageDrop(it, draggedTop) }
        draggedType = null
    }

    fun completeDrop(completed: FrontpageDrop) {
        if (drop === completed) drop = null
    }

    fun cancel() {
        items = orderBeforeDrag
        finish()
    }
}

private class FrontpageDrop(val type: StoryType, val top: Float) {
    val progress = Animatable(0f)
}

private val StoryType.frontpageHint: String
    get() = when (this) {
        StoryType.CLASSIC -> "Votes from HN’s oldest accounts"
        StoryType.BEST_COMMENTS -> "Top comments in the last 48 hours"
        StoryType.HIGHLIGHTS -> "Standout discussions from the archives"
        StoryType.ACTIVE -> "Busy discussions right now"
        StoryType.POOL -> "Stories up for a second chance"
        StoryType.ASKNEW -> "Every Ask HN post, newest first"
        StoryType.INVITED -> "Stories reposted by invitation"
        StoryType.LAUNCHES -> "Launches from YC startups"
        StoryType.SHOWNEW -> "Every Show HN post, newest first"
        StoryType.OVER_POINTS -> "Stories with at least 100 points"
        StoryType.FRONT -> "Browse a previous day’s front page"
        StoryType.UNSLOP -> "HN with AI topics filtered out"
        else -> ""
    }
