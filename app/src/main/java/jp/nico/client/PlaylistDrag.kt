package jp.nico.client

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@Composable
internal fun rememberPlaylistDrag(
    list: LazyListState, keys: List<String>, saveOrder: (List<String>) -> Unit,
): PlaylistDrag {
    val currentKeys by rememberUpdatedState(keys)
    val currentSave by rememberUpdatedState(saveOrder)
    val drag = remember(list) { PlaylistDrag(list, { currentKeys }, { currentSave(it) }) }
    val edge = with(LocalDensity.current) { 48.dp.toPx() }
    LaunchedEffect(drag.activeKey, edge) {
        while (drag.activeKey != null) {
            withFrameNanos { }
            drag.advance(edge)
        }
    }
    return drag
}

internal class PlaylistDrag(
    private val list: LazyListState,
    private val keys: () -> List<String>,
    private val saveOrder: (List<String>) -> Unit,
) {
    private var draft by mutableStateOf<List<String>?>(null)
    val order: List<String> get() = draft ?: keys()
    var activeKey by mutableStateOf<String?>(null)
        private set
    private var top by mutableFloatStateOf(0f)

    fun start(key: String) {
        val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        top = item.offset.toFloat()
        draft = keys()
        activeKey = key
    }

    fun dragBy(delta: Float) { top += delta }

    fun finish(save: Boolean) {
        val updated = draft
        activeKey = null
        draft = null
        if (save && updated != null && updated != keys()) saveOrder(updated)
    }

    suspend fun advance(edge: Float) {
        val key = activeKey ?: return
        val layout = list.layoutInfo
        val item = layout.visibleItemsInfo.firstOrNull { it.key == key } ?: return
        val center = top + item.size / 2f
        val current = order.indexOf(key)
        val valid = order.toHashSet()
        val target = layout.visibleItemsInfo
            .filter { it.key != key && it.key is String && valid.contains(it.key as String) }
            .minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - center) }
        if (target != null) {
            val index = order.indexOf(target.key as String)
            val targetCenter = target.offset + target.size / 2f
            if ((index < current && center <= targetCenter) || (index > current && center >= targetCenter)) {
                draft = order.moving(current, index)
            }
        }
        val edgeStart = layout.viewportStartOffset + edge
        val edgeEnd = (layout.viewportEndOffset - layout.afterContentPadding - edge).coerceAtLeast(edgeStart)
        val scroll = when {
            center < edgeStart -> -((edgeStart - center) / edge).coerceAtMost(1f)
            center > edgeEnd -> ((center - edgeEnd) / edge).coerceAtMost(1f)
            else -> 0f
        }
        if (scroll != 0f && activeKey == key) list.scrollBy(scroll * edge / 4)
    }

    fun position(key: String): Modifier = if (key == activeKey) {
        Modifier.zIndex(1f).graphicsLayer {
            val item = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
            translationY = if (item == null) 0f else top - item.offset
        }
    } else Modifier

    fun move(key: String, direction: Int): Boolean {
        val current = keys()
        val from = current.indexOf(key)
        val to = from + direction
        if (activeKey != null || from < 0 || to !in current.indices) return false
        saveOrder(current.moving(from, to))
        return true
    }
}

private fun List<String>.moving(from: Int, to: Int): List<String> =
    toMutableList().apply { add(to, removeAt(from)) }

@Composable
internal fun PlaylistDragHandle(key: String, label: String, drag: PlaylistDrag) {
    val index = drag.order.indexOf(key)
    Box(
        Modifier.size(48.dp).semantics {
            contentDescription = "${label}を並べ替え"
            customActions = buildList {
                if (index > 0) add(CustomAccessibilityAction("上に移動") { drag.move(key, -1) })
                if (index < drag.order.lastIndex) add(CustomAccessibilityAction("下に移動") { drag.move(key, 1) })
            }
        }.pointerInput(key, drag) {
            detectDragGesturesAfterLongPress(
                onDragStart = { drag.start(key) },
                onDragEnd = { drag.finish(save = true) },
                onDragCancel = { drag.finish(save = false) },
            ) { change, amount ->
                change.consume()
                drag.dragBy(amount.y)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        AppIcon(R.drawable.ic_drag_handle, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
