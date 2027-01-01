package com.simon.harmonichackernews.ui.settings

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// A wrap-content lazy list clips placement animations to its new height. Keep the
// departing row in the measurement until its space has closed so the last row and
// dialog actions follow it, even when the removed title wraps to several lines.
internal class SettingsRowMotion<T>(
    val item: T,
    val present: Boolean = true,
    val progress: State<Float>? = null,
) {
    fun modifier(): Modifier {
        val animation = progress ?: return Modifier
        val semantics = if (present) Modifier else Modifier.clearAndSetSemantics {}
        return semantics.layout { measurable, constraints ->
            val child = measurable.measure(constraints)
            // Fade only at full height. Use a symmetric ease so an empty message and
            // the row it replaces exchange space without overshooting either height.
            val t = ((animation.value - 0.2f) / 0.6f).coerceIn(0f, 1f)
            val height = child.height * t * t * (3f - 2f * t)
            layout(child.width, height.roundToInt()) {
                if (t == 1f) {
                    child.placeWithLayer(0, 0) {
                        alpha = ((animation.value - 0.8f) * 5f).coerceIn(0f, 1f)
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T, K> rememberSettingsRows(
    items: List<T>,
    durationMillis: Int,
    key: (T) -> K,
): List<SettingsRowMotion<T>> {
    var rows by remember { mutableStateOf(items.map { SettingsRowMotion(it) }) }
    // Own the animations outside the lazy items. Scrolling an exit offscreen cannot
    // leave a stale row behind, and rapid reversals resume from the displayed size.
    LaunchedEffect(items) {
        if (rows.size == items.size && rows.indices.all { rows[it].progress == null && rows[it].item == items[it] }) {
            return@LaunchedEffect
        }
        val current = rows.associateBy { key(it.item) }
        val active = items.mapTo(mutableSetOf(), key)
        // Rows added in one paste (or removed by one filter) share a single animation.
        coroutineScope {
            val animations = mutableMapOf<Pair<Float, Float>, State<Float>>()
            fun motion(from: Float, target: Float): State<Float>? {
                if (from == target) return null
                return animations.getOrPut(from to target) {
                    val value = Animatable(from)
                    launch { value.animateTo(target, tween(durationMillis, easing = LinearEasing)) }
                    value.asState()
                }
            }
            val next = items.map { item ->
                val old = current[key(item)]
                val start = old?.progress?.value ?: if (old == null) 0f else 1f
                SettingsRowMotion(item, progress = motion(start, 1f))
            }.toMutableList()
            rows.forEachIndexed { index, row ->
                if (key(row.item) !in active) {
                    val exit = motion(row.progress?.value ?: 1f, 0f)
                    if (exit != null) next.add(index.coerceAtMost(next.size), SettingsRowMotion(row.item, false, exit))
                }
            }
            rows = next
        }
        rows = items.map { SettingsRowMotion(it) }
    }
    return rows
}
