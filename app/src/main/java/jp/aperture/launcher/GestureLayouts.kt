package jp.aperture.launcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

private val Foreground = Color(0xfff4f5ed)
private val Soft = Color(0xffc4cec8)
private val Rule = Color(0x586c8587)

private fun Modifier.at(x: Float, y: Float) = absoluteOffset { IntOffset(x.roundToInt(), y.roundToInt()) }

private fun Modifier.readingShade(ink: Color, shade: Float): Modifier {
    if (shade <= 0f) return this
    val color = if (ink.red > .5f) Color(0xff101518) else Color(0xfff2f1e8)
    return background(Brush.horizontalGradient(listOf(color.copy(alpha = shade), color.copy(alpha = shade * .88f))),
        RoundedCornerShape(4.dp)).padding(horizontal = 4.dp, vertical = 1.dp)
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun HomeComposition(modifier: Modifier, tone: WallpaperTone, time: String, date: String,
    favorites: List<InstalledApp>, icon: @Composable (InstalledApp) -> ImageBitmap?,
    interactions: AppRowInteractions?, options: HomeAppearance, onScrollArea: (Rect?) -> Unit) {
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val rowHeight = remember(measurer, density, options) {
        val textHeight = measurer.measure("Agあ国", style = labelTextStyle(options.textSize), maxLines = 1).size.height
        with(density) {
            val iconHeight = if (options.icons) options.iconSize.dp.roundToPx() else 0
            val padding = 8.dp.roundToPx()
            val content = maxOf(48.dp.roundToPx(), textHeight + padding, iconHeight + padding)
            content + options.rowGap.dp.roundToPx()
        }
    }
    SubcomposeLayout(modifier) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        if (width == 0 || height == 0) return@SubcomposeLayout layout(width, height) {}

        val margin = minOf(width / 5, options.margin.dp.roundToPx())
        val columnWidth = minOf(width - 2 * margin, 420.dp.roundToPx())
        val right = options.place == ClockPlace.RIGHT || (options.place == ClockPlace.AUTO && tone.right)
        val centered = options.place == ClockPlace.CENTER
        val columnX = when {
            centered -> (width - columnWidth) / 2
            right -> width - margin - columnWidth
            else -> margin
        }
        val gap = (height * .022f).roundToInt().coerceIn(4.dp.roundToPx(), 12.dp.roundToPx())
        val contentHeight = (height - 3 * gap).coerceAtLeast(0)
        val headerBudget = if (favorites.isNotEmpty() && contentHeight - rowHeight >= 56.dp.roundToPx()) {
            contentHeight - rowHeight
        } else contentHeight
        val clockLimit = options.clockSize
        val clockSize = minOf(columnWidth / 2.02f, headerBudget * .60f).toDp().value
            .div(fontScale).toInt().coerceIn(14, clockLimit)
        val header = subcompose("header") {
            val align = if (centered) Alignment.CenterHorizontally else if (right) AbsoluteAlignment.Right else AbsoluteAlignment.Left
            val reading = if (right) tone.rightPatch else if (centered) tone.center else tone.left
            val ink = reading.ink
            val family = when (options.face) { ClockFace.SERIF -> FogSerif; ClockFace.SANS -> Grotesk; ClockFace.MONO -> Plex }
            Column(horizontalAlignment = align) {
                Label(time, clockSize, ink, Modifier.readingShade(ink, reading.shade), family = family)
                if (date.isNotBlank()) Label(date, 14, ink, Modifier.readingShade(ink, reading.shade), tracking = 1.1f)
            }
        }.single().measure(Constraints(minWidth = columnWidth, maxWidth = columnWidth, maxHeight = headerBudget))

        // Keep the viewport an exact multiple of the measured row height, including at the end of the list.
        val visibleRows = minOf(favorites.size, (contentHeight - header.height).coerceAtLeast(0) / rowHeight)
        val listHeight = visibleRows * rowHeight
        val spare = contentHeight - header.height - listHeight
        val headerY = gap + minOf((spare * options.clockRise).roundToInt(), 120.dp.roundToPx())
        val bottomGap = gap + minOf((spare * .17f).roundToInt(), 22.dp.roundToPx())
        val list = if (visibleRows == 0) null else {
            subcompose("favorites") {
                val scrollable = visibleRows < favorites.size
                val scrollArea = if (scrollable) {
                    DisposableEffect(Unit) { onDispose { onScrollArea(null) } }
                    Modifier.onGloballyPositioned { onScrollArea(it.boundsInRoot()) }
                } else Modifier
                LaunchedEffect(visibleRows, rowHeight, favorites.size) {
                    if (listState.firstVisibleItemScrollOffset != 0) {
                        listState.requestScrollToItem(listState.firstVisibleItemIndex.coerceAtMost(favorites.size - visibleRows))
                    }
                }
                LazyColumn(
                    scrollArea.semantics {
                        contentDescription = if (interactions == null) "ホームのプレビュー" else "お気に入り"
                    },
                    state = listState,
                    flingBehavior = rememberSnapFlingBehavior(listState, SnapPosition.Start),
                    userScrollEnabled = scrollable,
                ) {
                    items(favorites, key = { it.id }) { app ->
                        AppLine(app, null, icon, interactions, alignRight = right, showRule = false,
                            rowHeight = with(density) { rowHeight.toDp() }, options = options, ink = tone.rows.ink, shade = tone.rows.shade)
                    }
                }
            }.single().measure(Constraints.fixed(columnWidth, listHeight))
        }
        layout(width, height) {
            header.place(columnX, headerY)
            val from = headerY + header.height + gap
            val to = maxOf(from, height - bottomGap - listHeight)
            list?.place(columnX, from + ((to - from) * options.favoriteStart).roundToInt())
        }
    }
}

@Composable
internal fun HomeControls(modifier: Modifier, intro: Boolean, returnHome: Boolean,
    tap: () -> Unit, search: () -> Unit, index: () -> Unit) {
    Row(modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (intro) Label("斜めで検索・横で索引", 11, Foreground)
        Box(Modifier.size(48.dp).clickable(role = Role.Button, onClick = tap).semantics {
            contentDescription = if (returnHome) "ホームに戻る" else "操作と設定"
            customActions = listOf(
                CustomAccessibilityAction("検索") { search(); true },
                CustomAccessibilityAction("アプリ一覧") { index(); true },
            )
        }, contentAlignment = Alignment.Center) {
            Glyph(if (returnHome) Symbol.CLOSE else Symbol.SETTINGS, Foreground, 18)
        }
    }
}

@Composable
internal fun GestureOverlay(layout: Layout, motion: Motion) {
    val lens = lensFor(motion, layout)
    val indexSwipe = motion.direction == SwipeDirection.INDEX
    Box(Modifier.at(lens.left, lens.top).size(((lens.right - lens.left) / layout.scale).dp,
        ((lens.bottom - lens.top) / layout.scale).dp), contentAlignment = Alignment.Center) {
        Glyph(if (indexSwipe) Symbol.INDEX else Symbol.SEARCH, Foreground, 19)
    }
    val badgeWidth = minOf(layout.dp(196f), layout.contentWidth)
    val badgeX = (lens.center.x - badgeWidth / 2).coerceIn(layout.safe.left, layout.safe.right - badgeWidth)
    val badgeY = if (lens.top - layout.dp(28f) >= layout.safe.top) lens.top - layout.dp(28f)
        else (lens.bottom + layout.dp(5f)).coerceAtMost(layout.floor - layout.dp(21f))
    Row(Modifier.at(badgeX, badgeY).width((badgeWidth / layout.scale).dp),
        horizontalArrangement = Arrangement.Center) {
        Label(when {
            motion.route == Route.SEARCH -> "離して検索"
            motion.wasArmed -> "離してキャンセル"
            indexSwipe -> "横に動かして索引"
            else -> "引いて検索"
        }, 12, Foreground)
    }
}

@Composable
private fun IndexScale(layout: Layout, rail: Rect, active: () -> Char, change: (Char) -> Unit) {
    val selected = active()
    val letters = layout.letters
    if (letters.isEmpty() || rail.height <= 0f || rail.width <= 0f) return
    val selectedIndex = letters.indexOf(selected).coerceAtLeast(0)
    val minSpacing = with(LocalDensity.current) { 12.sp.toPx() + 4.dp.toPx() }
    val interval = ceil(minSpacing / layout.letterPitch).toInt().coerceAtLeast(1)
    Box(Modifier.at(rail.left, rail.top).size((rail.width / layout.scale).dp, (rail.height / layout.scale).dp)
        .semantics {
            contentDescription = "A–Z 索引"
            stateDescription = selected.toString()
            if (letters.lastIndex > 0) progressBarRangeInfo = ProgressBarRangeInfo(
                selectedIndex.toFloat(), 0f..letters.lastIndex.toFloat(), (letters.lastIndex - 1).coerceAtLeast(0))
            setProgress {
                change(letters[it.roundToInt().coerceIn(letters.indices)])
                true
            }
        }) {
        letters.forEachIndexed { index, value ->
            val highlighted = index == selectedIndex
            val showLabel = highlighted || (index % interval == 0 || index == letters.lastIndex) &&
                abs(index - selectedIndex) >= interval
            val center = layout.yFor(value) - rail.top
            if (showLabel) {
                val height = minOf(rail.height, maxOf(minSpacing, layout.letterPitch))
                val top = (center - height / 2).coerceIn(0f, rail.height - height)
                Box(Modifier.at(0f, top).fillMaxWidth().height((height / layout.scale).dp).padding(horizontal = 4.dp)
                    .then(if (highlighted) Modifier.background(Color(0xffd4eeee), RoundedCornerShape(50)) else Modifier),
                    contentAlignment = Alignment.Center) {
                    Label(value.toString(), 11, if (highlighted) Color(0xff132c33) else Foreground, family = Plex)
                }
            } else {
                Box(Modifier.at(rail.width / 2 - layout.dp(2f), center).size(4.dp, 1.dp)
                    .background(Soft.copy(alpha = .62f)))
            }
        }
    }
}

@Composable
internal fun CatalogSurface(layout: Layout, edge: Edge, state: LazyListState, selected: () -> Char,
    apps: List<InstalledApp>, sections: Map<Char, Int>, icon: @Composable (InstalledApp) -> ImageBitmap?,
    select: (Char) -> Unit, open: (InstalledApp) -> Unit, menu: (InstalledApp) -> Unit,
    onScrollArea: (Rect?) -> Unit, options: HomeAppearance,
    actions: (InstalledApp) -> Unit) {
    val rail = layout.rail(edge)
    val margin = minOf(layout.dp(options.margin.toFloat()), layout.contentWidth / 5)
    val gap = layout.dp(15f)
    val railLeft = edge == Edge.LEFT && layout.letters.isNotEmpty()
    val left = if (railLeft) rail.right + gap else layout.safe.left + margin
    val right = if (edge == Edge.RIGHT && layout.letters.isNotEmpty()) rail.left - gap else layout.safe.right - margin
    val width = (right - left).coerceAtLeast(0f)
    val interactions = AppRowInteractions(open, menu, actions = actions)
    CatalogHeading(layout, left, width, railLeft, selected)
    DisposableEffect(Unit) { onDispose { onScrollArea(null) } }
    LazyColumn(Modifier.at(left, layout.catalogTop).width((width / layout.scale).dp)
        .height(((layout.floor - layout.catalogTop) / layout.scale).dp).clipToBounds()
        .onGloballyPositioned { onScrollArea(it.boundsInRoot()) },
        state = state, contentPadding = PaddingValues(bottom = 110.dp)) {
        items(apps, key = { it.id }) { app ->
            val first = sections[app.section]?.let(apps::get)?.id == app.id
            AppLine(app, if (first) app.section.toString() else "", icon, interactions, options = options)
        }
    }
    IndexScale(layout, rail, selected, select)
}

@Composable
private fun CatalogHeading(layout: Layout, left: Float, width: Float, railLeft: Boolean, selected: () -> Char) {
    val letter = selected()
    val headerTop = layout.safe.top + layout.dp(5f)
    val headerHeight = (layout.catalogTop - headerTop).coerceAtLeast(0f) / layout.scale
    val headerSize = (headerHeight / 1.4f / LocalDensity.current.fontScale).toInt().coerceIn(14, 51)
    Row(
        Modifier.at(left, headerTop).width(((width - if (railLeft) layout.dp(45f) else 0f)
            .coerceAtLeast(0f) / layout.scale).dp).height(headerHeight.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp, if (railLeft) Alignment.End else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (layout.letters.isNotEmpty()) Label(letter.toString(), headerSize, Foreground, Modifier.semantics {
            heading()
            contentDescription = "選択中の索引 $letter"
        }, family = FogSerif)
        Label("全アプリ", 13, Soft)
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun AppLine(app: InstalledApp, marker: String?, icon: @Composable (InstalledApp) -> ImageBitmap?,
    interactions: AppRowInteractions?, alignRight: Boolean = false,
    showRule: Boolean = true, rowHeight: Dp? = null, options: HomeAppearance,
    ink: Color = Foreground, shade: Float = 0f) {
    Column(Modifier.fillMaxWidth()) {
        val sizing = if (rowHeight == null) Modifier.heightIn(min = (48 + options.rowGap).dp) else Modifier.height(rowHeight)
        val onRow = interactions?.onRow
        val position = if (onRow != null) {
            DisposableEffect(app.id) { onDispose { onRow(app, null) } }
            Modifier.onGloballyPositioned { onRow(app, it.boundsInRoot()) }
        } else Modifier
        // Preview rows are readable text, not disabled buttons. Keep scrolling on the list.
        val input = if (interactions == null) Modifier else Modifier.semantics {
            interactions.actions?.let { actions ->
                customActions = listOf(CustomAccessibilityAction("アクションを開く") { actions(app); true })
            }
        }.combinedClickable(role = Role.Button,
            onClick = { interactions.open(app) }, onLongClickLabel = "アプリアクションを開く",
            onLongClick = { interactions.menu(app) })
        Row(sizing.fillMaxWidth().then(position).then(input),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (marker != null) Label(marker, 11, Soft, Modifier.width(19.dp), family = Plex)
            val bitmap = if (options.icons) icon(app) else null
            if (!alignRight && options.icons) Box(Modifier.size(options.iconSize.dp), contentAlignment = Alignment.Center) {
                bitmap?.let { Image(it, null, Modifier.fillMaxSize()) }
            }
            if (alignRight) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
                    Label(app.label, options.textSize, ink, Modifier.readingShade(ink, shade))
                }
                if (options.icons) Box(Modifier.size(options.iconSize.dp), contentAlignment = Alignment.Center) {
                    bitmap?.let { Image(it, null, Modifier.fillMaxSize()) }
                }
            } else Label(app.label, options.textSize, ink, Modifier.weight(1f).readingShade(ink, shade))
        }
        if (showRule) Box(Modifier.fillMaxWidth().height(1.dp).background(Rule))
    }
}

@Composable
internal fun SearchSurface(query: String, update: (String) -> Unit, bounds: (Rect) -> Unit,
    progress: State<Float>, matches: List<InstalledApp>, icon: @Composable (InstalledApp) -> ImageBitmap?,
    close: () -> Unit, open: (InstalledApp) -> Unit, menu: (InstalledApp) -> Unit, options: HomeAppearance,
    onRow: (InstalledApp, Rect?) -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focus) {
        focus.requestFocus()
        delay(230)
        keyboard?.show()
    }
    BoxWithConstraints(Modifier.fillMaxSize().navigationBarsPadding().imePadding()
        .padding(horizontal = options.margin.dp).padding(bottom = 4.dp)) {
        val tight = maxHeight < 180.dp
        if (!tight) {
            val interactions = AppRowInteractions(open, menu, onRow = onRow, actions = menu)
            LazyColumn(Modifier.align(Alignment.BottomCenter).padding(start = 9.dp, end = 9.dp, bottom = 71.dp)
                .fillMaxWidth().heightIn(max = (maxHeight - 83.dp).coerceAtMost(370.dp))
                .graphicsLayer { alpha = progress.value.coerceIn(0f, 1f) }) {
                items(matches, key = { it.id }) { app -> AppLine(app, null, icon, interactions, options = options) }
                if (matches.isEmpty()) item {
                    Label("一致するアプリがありません", 15, Foreground, Modifier.padding(vertical = 18.dp))
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().heightIn(min = 48.dp)
            .onGloballyPositioned { bounds(it.boundsInRoot()) }.padding(start = 14.dp)
            .graphicsLayer { alpha = progress.value.coerceIn(.02f, 1f) },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Glyph(Symbol.SEARCH, Foreground, 18)
            BasicTextField(query, update, Modifier.weight(1f).focusRequester(focus).semantics {
                contentDescription = "アプリを検索"
            }, textStyle = TextStyle(color = Foreground, fontSize = 19.sp, fontFamily = Grotesk,
                shadow = Shadow(Color(0xbd000000), Offset(0f, 1f), 3f)),
                cursorBrush = SolidColor(Foreground), singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { if (matches.size == 1) open(matches.first()) else keyboard?.hide() }),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 43.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Label("アプリを検索", 16, Foreground)
                        inner()
                    }
                })
            SymbolButton(Symbol.CLOSE, "検索を閉じる", Foreground, close)
        }
    }
}

@Composable
internal fun HelpSurface(layout: Layout, close: () -> Unit, search: () -> Unit, index: () -> Unit,
    appearance: () -> Unit, chooseHome: () -> Unit, glassLab: () -> Unit, customize: () -> Unit,
    notifications: () -> Unit, hidden: () -> Unit, bounds: (Rect) -> Unit) {
    Box(Modifier.fillMaxSize().clickable(onClickLabel = "設定を閉じる") { close() })
    Box(Modifier.fillMaxSize().navigationBarsPadding().padding(horizontal = 20.dp)) {
        Column(Modifier.align(Alignment.BottomCenter).widthIn(max = 580.dp).fillMaxWidth()
            .heightIn(max = (layout.safe.height / layout.scale * .92f).coerceAtLeast(0f).dp)
            .onGloballyPositioned { bounds(it.boundsInRoot()) }
            .clip(RoundedCornerShape(18.dp)).semantics { paneTitle = "操作と設定" }
            .verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Label("操作と設定", 18, Foreground, Modifier.weight(1f))
                SymbolButton(Symbol.CLOSE, "設定を閉じる", Foreground, close)
            }
            if (layout.height / layout.scale > 430) {
                Label("斜めで検索。空白を横になぞると索引。", 13, Soft)
                Label("アプリ行を左右になぞるとアクション。長押しでも開けます。", 13, Soft, lines = 2)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                HelpAction("検索を開く", Modifier.weight(1f), search)
                HelpAction("一覧を開く", Modifier.weight(1f), index)
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Rule))
            Row(Modifier.fillMaxWidth()) {
                HelpAction("壁紙とガラス", Modifier.weight(1f), appearance)
                HelpAction("既定のホーム", Modifier.weight(1f), chooseHome)
            }
            Row(Modifier.fillMaxWidth()) {
                HelpAction("ホームのレイアウト", Modifier.weight(1f), customize)
                HelpAction("Glass Lab", Modifier.weight(1f), glassLab)
            }
            Row(Modifier.fillMaxWidth()) {
                HelpAction("通知プレビュー", Modifier.weight(1f), notifications)
                HelpAction("非表示のアプリ", Modifier.weight(1f), hidden)
            }
        }
    }
}

@Composable
private fun HelpAction(label: String, modifier: Modifier, action: () -> Unit) {
    Box(modifier.heightIn(min = 48.dp).clickable(role = Role.Button, onClick = action),
        contentAlignment = Alignment.CenterStart) {
        Label(label, 14, Foreground, lines = 2)
    }
}
