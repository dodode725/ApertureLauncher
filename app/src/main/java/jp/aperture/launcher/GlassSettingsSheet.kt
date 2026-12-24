package jp.aperture.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal enum class SettingsPage(val title: String, val fraction: Float, val maxHeight: Float) {
    APPEARANCE("壁紙とガラス", .86f, 650f),
    HIDDEN("非表示のアプリ", .66f, 540f),
    NOTIFICATIONS("通知プレビュー", .50f, 310f),
    SYSTEM_WALLPAPER("システム壁紙を変更", .44f, 260f),
    HOME_LAYOUT("ホームのレイアウト", .55f, 510f),
}

internal fun settingsBounds(layout: Layout, page: SettingsPage): Lens {
    val safeHeight = layout.safe.height.coerceAtLeast(0f)
    val gutter = minOf(layout.dp(12f), layout.contentWidth * .05f)
    val width = minOf((layout.contentWidth - gutter * 2f).coerceAtLeast(0f), layout.dp(498f))
    val height = minOf(safeHeight * page.fraction, layout.dp(page.maxHeight))
        .coerceAtLeast(minOf(layout.dp(176f), safeHeight * .92f))
    val bottom = layout.floor - minOf(layout.dp(8f), safeHeight * .03f)
    return Lens(layout.cx - width / 2f, bottom - height, layout.cx + width / 2f, bottom)
}

@Composable
internal fun GlassSettingsSheet(
    page: SettingsPage, bounds: Lens, layout: Layout, dismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scrollStates = rememberSaveableStateHolder()
    if (page != SettingsPage.HOME_LAYOUT) {
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "設定を閉じる", onClick = dismiss)
            .semantics { contentDescription = "設定パネルの外側" })
    }
    Column(Modifier.absoluteOffset { IntOffset(bounds.left.roundToInt(), bounds.top.roundToInt()) }
        .size(((bounds.right - bounds.left) / layout.scale).dp, ((bounds.bottom - bounds.top) / layout.scale).dp)
        .clip(RoundedCornerShape(18.dp))
        // Give the panel its own hit region so tapping blank space can't dismiss it.
        .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Final) } }
        .semantics { paneTitle = page.title; dismiss { dismiss(); true } }
        .padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            Label(page.title, 22, PanelInk, Modifier.weight(1f).semantics { heading() }, lines = 2, family = FogSerif)
            SymbolButton(Symbol.CLOSE, if (page == SettingsPage.HOME_LAYOUT) "レイアウト設定を閉じる" else "設定を閉じる", PanelInk, dismiss)
        }
        SettingsRule()
        scrollStates.SaveableStateProvider(page.name) {
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(top = 8.dp, bottom = 12.dp), content = content)
        }
    }
}

@Composable
internal fun SettingsRule() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x426ad0d5)))
}

@Composable
internal fun SettingsHeading(title: String) {
    Label(title, 12, PanelHint, Modifier.padding(top = 14.dp, bottom = 2.dp).semantics { heading() })
}

@Composable
internal fun SettingsLink(title: String, enabled: Boolean = true, leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        leading?.invoke()
        Label(title, 15, if (enabled) PanelInk else PanelHint.copy(alpha = .59f), Modifier.weight(1f), lines = 3)
        if (enabled) Label("›", 19, PanelHint, Modifier.clearAndSetSemantics { })
    }
}

@Composable
internal fun GlassThemeChoice(current: GlassTheme, set: (GlassTheme) -> Unit) {
    Column(Modifier.selectableGroup()) {
        GlassTheme.entries.forEach { item ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(item == current, role = Role.RadioButton) { set(item) },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(7.dp).background(if (item == current) Color(0xffa3ecd4) else Color(0x547da9a5), RoundedCornerShape(50)))
                Label(item.label, 15, if (item == current) Color(0xffa3ecd4) else PanelInk)
            }
        }
    }
}
