package jp.aperture.launcher

import android.content.pm.ShortcutInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

internal data class AppCommand(val label: String, val closeOnInvoke: Boolean = true, val invoke: () -> Unit)

internal data class RowLens(
    val app: InstalledApp, val row: Rect, val side: Edge, val target: Lens,
    val point: Offset = row.center,
) {
    val direction get() = if (side == Edge.RIGHT) 1 else -1

    fun outline(progress: Float): Lens {
        val start = Lens.around(Offset(row.center.x + direction * row.width * .14f, row.center.y),
            row.width * .42f, row.height * .72f)
        return start.toward(target, progress.coerceIn(0f, 1f))
    }
}

internal fun rowLens(app: InstalledApp, row: Rect, side: Edge, layout: Layout): RowLens {
    val inset = minOf(layout.dp(13f), layout.contentWidth * .05f)
    val width = (layout.contentWidth - 2 * inset).coerceIn(0f, layout.dp(360f))
    val height = (layout.safe.height - 2 * inset).coerceIn(0f, layout.dp(328f))
    val x = if (side == Edge.LEFT) layout.safe.left + inset else layout.safe.right - inset - width
    val lowestTop = maxOf(layout.safe.top + inset, layout.floor - inset - height)
    val y = (row.center.y - height * .43f).coerceIn(layout.safe.top + inset, lowestTop)
    return RowLens(app, row, side, Lens(x, y, x + width, y + height))
}

@Composable
internal fun ActionSurface(
    spec: RowLens, layout: Layout, icon: @Composable (InstalledApp) -> ImageBitmap?,
    fetchShortcuts: suspend (InstalledApp) -> List<ShortcutInfo>, startShortcut: (ShortcutInfo) -> Boolean,
    commands: (InstalledApp) -> List<AppCommand>, notificationAccess: Boolean,
    openNotification: (InstalledApp, NotificationPreview) -> Boolean,
    close: () -> Unit, reset: () -> Unit,
    visibleProgress: () -> Float, reverse: (Float) -> Unit, finishReverse: (Boolean) -> Unit,
) {
    val shortcuts by produceState(emptyList<ShortcutInfo>(), spec.app.id) { value = fetchShortcuts(spec.app) }
    val ink = Color(0xfff4f5ed)
    val target = spec.target
    Box(Modifier.fillMaxSize().clickable(onClickLabel = "アクションを閉じる", onClick = close)
        .semantics { contentDescription = "パネルの外側" })
    Column(Modifier.absoluteOffset { IntOffset(target.left.roundToInt(), target.top.roundToInt()) }
        .size(((target.right - target.left) / layout.scale).dp, ((target.bottom - target.top) / layout.scale).dp)
        .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
        .pointerInput(spec.app.id, spec.side) {
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var claimed = false
                var dismiss = false
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val p = event.changes.firstOrNull { it.id == first.id } ?: break
                        if (p.isConsumed || event.changes.any { it.id != p.id && it.pressed }) break
                        val delta = p.position - first.position
                        val distance = -delta.x * spec.direction
                        if (!p.pressed) {
                            if (claimed) {
                                p.consume()
                                dismiss = distance >= 48.dp.toPx()
                            }
                            break
                        }
                        if (!claimed && delta.getDistance() >= viewConfiguration.touchSlop) {
                            claimed = distance > 0f && abs(delta.x) > abs(delta.y) * 1.4f
                            if (!claimed) break
                        }
                        if (claimed) {
                            reverse((1f - distance / 120.dp.toPx()).coerceIn(.05f, 1f))
                            p.consume()
                        }
                    }
                } finally {
                    if (claimed) finishReverse(dismiss)
                }
            }
        }.graphicsLayer { alpha = ((visibleProgress() - .65f) / .35f).coerceIn(0f, 1f) }.semantics {
            paneTitle = "アプリアクション"
            dismiss { close(); true }
        }.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            icon(spec.app)?.let { Image(it, null, Modifier.size(32.dp)) }
            Label(spec.app.label, 21, ink, Modifier.weight(1f).semantics { heading() }, lines = 2, family = FogSerif)
            SymbolButton(Symbol.CLOSE, "アクションを閉じる", ink, close)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x426ad0d5)))
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (notificationAccess) NotificationPreviewSection(spec.app, ink) { item ->
                if (openNotification(spec.app, item)) reset()
            }
            commands(spec.app).forEach { command ->
                ActionLine(command.label, ink) {
                    if (command.closeOnInvoke) close()
                    command.invoke()
                }
            }
            if (shortcuts.isNotEmpty()) {
                Label("ショートカット", 12, Color(0xffbbdbd9), Modifier.padding(top = 10.dp).semantics { heading() })
                shortcuts.forEach { shortcut ->
                    ActionLine((shortcut.longLabel ?: shortcut.shortLabel ?: return@forEach).toString(), ink) {
                        if (startShortcut(shortcut)) reset()
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationPreviewSection(app: InstalledApp, ink: Color, open: (NotificationPreview) -> Unit) {
    var resumed by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    if (!resumed) return
    val previews by produceState(emptyList<NotificationPreview>(), app.id) {
        ApertureNotificationListener.updates.collectLatest { source ->
            value = withContext(Dispatchers.IO) {
                source.listener?.previews(app.info.componentName.packageName, app.info.user).orEmpty()
            }
        }
    }
    if (previews.isEmpty()) return
    val hint = Color(0xffbbdbd9)
    Label("通知", 12, hint, Modifier.padding(top = 10.dp).semantics { heading() })
    previews.forEach { preview ->
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClickLabel = "通知を開く") { open(preview) }
            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                if (preview.title.isNotEmpty()) Label(preview.title, 15, ink, lines = 2)
                if (preview.body.isNotEmpty()) Label(preview.body, 13, hint, lines = 3)
            }
            Label("›", 19, hint, Modifier.clearAndSetSemantics { })
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x426ad0d5)))
}

@Composable
private fun ActionLine(title: String, ink: Color, click: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClick = click),
        verticalAlignment = Alignment.CenterVertically) {
        Label(title, 15, ink, Modifier.weight(1f).padding(end = 8.dp), lines = 2)
        Label("›", 19, Color(0xffb9d9d6))
    }
}
