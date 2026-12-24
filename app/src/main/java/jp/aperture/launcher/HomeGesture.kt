package jp.aperture.launcher

import android.content.pm.ShortcutInfo
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.IntSize
import jp.aperture.launcher.glass.GlassConfig

@Composable
internal fun HomeGesture(
    apps: List<InstalledApp>, favorites: List<String>, request: Int, time: String, date: String,
    wallpaper: HomeWallpaper, viewport: IntSize, glass: HomeGlassPreferences, material: GlassConfig?,
    initialHint: Boolean, learned: () -> Unit, icon: @Composable (InstalledApp) -> ImageBitmap?,
    launchApp: (InstalledApp) -> Boolean, settings: SettingsPage?,
    showSettings: (SettingsPage) -> Unit, backSettings: () -> Unit, dismissSettings: () -> Unit,
    settingsContent: @Composable ColumnScope.(SettingsPage) -> Unit,
    chooseHome: () -> Unit, glassLab: () -> Unit, options: HomeAppearance,
    notificationAccess: Boolean, openNotification: (InstalledApp, NotificationPreview) -> Boolean,
    commands: (InstalledApp) -> List<AppCommand>,
    fetchShortcuts: suspend (InstalledApp) -> List<ShortcutInfo>, startShortcut: (ShortcutInfo) -> Boolean,
) {
    var surface by rememberSaveable { mutableStateOf(Surface.HOME) }
    var origin by rememberSaveable { mutableStateOf(Surface.HOME) }
    var edge by rememberSaveable { mutableStateOf(Edge.RIGHT) }
    var letter by rememberSaveable { mutableStateOf('A') }
    var followsList by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var help by rememberSaveable { mutableStateOf(false) }
    var helpBounds by remember { mutableStateOf<Rect?>(null) }
    var lastSettings by remember { mutableStateOf<SettingsPage?>(null) }
    var hint by rememberSaveable { mutableStateOf(initialHint) }
    val gesture = remember { mutableStateOf<Motion?>(null) }
    var motion by gesture
    val route by remember { derivedStateOf { gesture.value?.route } }
    var last by remember { mutableStateOf<Motion?>(null) }
    var fromLens by remember { mutableStateOf<Lens?>(null) }
    var field by remember { mutableStateOf<Rect?>(null) }
    var favoritesArea by remember { mutableStateOf<Rect?>(null) }
    var catalogArea by remember { mutableStateOf<Rect?>(null) }
    val rows = remember { mutableMapOf<String, Pair<InstalledApp, Rect>>() }
    val recordRow: (InstalledApp, Rect?) -> Unit = remember {
        { app, rect -> if (rect == null) rows.remove(app.id) else rows[app.id] = app to rect }
    }
    var panel by remember { mutableStateOf<RowLens?>(null) }
    var openPanel by remember { mutableStateOf(false) }
    val dragProgress = remember { mutableStateOf<Float?>(null) }
    val reverseProgress = remember { mutableStateOf<Float?>(null) }
    var settlement by remember { mutableIntStateOf(0) }
    val contact = remember { mutableStateOf<Offset?>(null) }
    val dragging by remember { derivedStateOf { dragProgress.value != null } }
    val panelProgress = remember { Animatable(0f) }
    val settledFrom = remember { mutableStateOf<Float?>(null) }
    val hapticEnabled by rememberUpdatedState(glass.haptics)
    val optMotion = if (glass.reducedMotion) snap<Float>() else spring<Float>(dampingRatio = 1f, stiffness = 410f)

    LaunchedEffect(openPanel, panel?.app?.id, dragging, glass.reducedMotion, settlement) {
        if (dragProgress.value != null) return@LaunchedEffect
        settledFrom.value?.let { panelProgress.snapTo(it); settledFrom.value = null }
        panelProgress.animateTo(if (openPanel) 1f else 0f, optMotion)
        if (!openPanel) panel = null
    }
    fun closePanel() {
        openPanel = false
        reverseProgress.value = null
    }
    val list = rememberLazyListState()
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val safeInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val touchInsets = safeInsets.union(WindowInsets.systemGestures)
    val searching = surface == Surface.SEARCH
    val previewLayout = settings == SettingsPage.HOME_LAYOUT
    val sections = remember(apps) {
        buildMap { apps.forEachIndexed { index, app -> if (!containsKey(app.section)) put(app.section, index) } }
    }
    val letters = remember(sections) { sections.keys.toList() }
    val favoriteApps = remember(apps, favorites) { val byId = apps.associateBy { it.id }
        favorites.mapNotNull(byId::get) }
    val matches = remember(apps, favoriteApps, query) {
        if (query.isBlank()) favoriteApps.ifEmpty { apps.take(5) } else {
            val needle = AppQuery(query)
            apps.filter { it.search.matches(needle) }
        }
    }
    val tone = remember(wallpaper, viewport) { wallpaperTone(wallpaper, viewport) }
    val listLetter by remember(apps, list) {
        derivedStateOf { apps.getOrNull(list.firstVisibleItemIndex)?.section }
    }
    val activeLetter = (if (followsList) listLetter else letter)?.takeIf { it in sections }
        ?: letters.firstOrNull() ?: '#'

    fun forgetHint() {
        if (hint) learned()
        hint = false
    }
    fun search(lens: Lens?) {
        origin = surface
        fromLens = lens
        field = null
        query = ""
        surface = Surface.SEARCH
        help = false
        forgetHint()
    }
    fun openIndex(side: Edge, target: Char?, jump: Boolean = true) {
        surface = Surface.INDEX
        edge = side
        letter = target ?: activeLetter
        followsList = false
        if (jump) sections[letter]?.let { list.requestScrollToItem(it) }
        help = false
        forgetHint()
    }
    fun closeSearch() {
        keyboard?.hide()
        surface = origin
        field = null
        fromLens = null
        query = ""
    }
    fun resetHome() {
        keyboard?.hide()
        field = null
        fromLens = null
        query = ""
        help = false
        surface = Surface.HOME
        motion = null
        closePanel()
    }
    fun activate(app: InstalledApp) {
        if (launchApp(app)) resetHome()
    }

    LaunchedEffect(request) {
        if (request > 0) {
            dismissSettings()
            resetHome()
        }
    }
    LaunchedEffect(surface, list) {
        if (surface == Surface.INDEX) list.interactionSource.interactions.collect {
            if (it is DragInteraction.Start) followsList = true
        }
    }
    BackHandler(enabled = settings != null || openPanel || help || surface != Surface.HOME) {
        when {
            settings != null -> backSettings()
            openPanel -> closePanel()
            help -> help = false
            searching -> closeSearch()
            else -> resetHome()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = with(density) { maxWidth.toPx() }
        val height = with(density) { maxHeight.toPx() }
        fun frame(insets: WindowInsets) = Rect(
            insets.getLeft(density, layoutDirection).toFloat(), insets.getTop(density).toFloat(),
            width - insets.getRight(density, layoutDirection), height - insets.getBottom(density),
        )
        val startBounds = frame(touchInsets)
        val layout = Layout(width, height, frame(safeInsets), startBounds, density.density, letters)
        fun catalogRow(key: String? = null, point: Offset? = null): Pair<String, Rect>? {
            val area = catalogArea ?: return null
            if (point != null && !area.contains(point)) return null
            val info = list.layoutInfo
            for (item in info.visibleItemsInfo) {
                val id = item.key as? String ?: continue
                if (key != null && key != id) continue
                val rawTop = area.top + item.offset - info.viewportStartOffset
                val top = maxOf(area.top, rawTop)
                val bottom = minOf(area.bottom, rawTop + item.size - layout.dp(1f))
                if (bottom > top && (point == null || point.y in top..<bottom)) {
                    return id to Rect(area.left, top, area.right, bottom)
                }
            }
            return null
        }
        val currentApps by rememberUpdatedState(apps)
        fun showActions(app: InstalledApp) {
            val anchor = if (surface == Surface.INDEX) catalogRow(key = app.id)?.second else rows[app.id]?.second
            val row = anchor ?: Rect(layout.safe.left + layout.dp(16f),
                layout.safe.center.y - layout.dp(24f), layout.safe.right - layout.dp(16f), layout.safe.center.y + layout.dp(24f))
            if (searching) keyboard?.hide()
            contact.value = null
            panel = rowLens(app, row, edge, layout)
            openPanel = true
            forgetHint()
        }
        val currentLayout by rememberUpdatedState(layout)
        val currentSections by rememberUpdatedState(sections)
        val currentLetter by rememberUpdatedState(activeLetter)
        val dragSide by remember { derivedStateOf { gesture.value?.edge } }
        val dragLetter by remember { derivedStateOf { gesture.value?.takeIf { it.edge != null }?.letter } }
        val catalogSide = dragSide ?: edge.takeIf { surface == Surface.INDEX }
        val interpret by rememberUpdatedState<(Motion) -> Unit> { contact ->
            when (contact.route) {
                Route.CUE -> Unit
                Route.SEARCH -> search(lensFor(contact, layout))
                Route.INDEX -> openIndex(checkNotNull(contact.edge), contact.letter, jump = false)
            }
        }
        fun showHelp() {
            forgetHint()
            help = true
        }
        val gate = Modifier.matchParentSize().pointerInput(startBounds, layout.safe, surface, edge, help, settings, openPanel) {
            if (surface == Surface.SEARCH || help || settings != null || openPanel) return@pointerInput
            val browsing = surface == Surface.INDEX
            awaitEachGesture {
                val first = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (first.isConsumed || !startBounds.contains(first.position)) return@awaitEachGesture
                if (first.type != PointerType.Touch && first.type != PointerType.Stylus) return@awaitEachGesture
                val gestureLayout = currentLayout
                val gestureSections = currentSections
                val startLetter = if (browsing) currentLetter else gestureLayout.letters.firstOrNull() ?: '#'
                val railLetter = if (browsing && gestureLayout.rail(edge).contains(first.position))
                    gestureLayout.letterAt(first.position.y) else null
                val onRail = railLetter != null
                val scrollArea = if (browsing) catalogArea else favoritesArea
                val row = when {
                    onRail -> null
                    browsing -> catalogRow(point = first.position)?.let { (id, bounds) ->
                        currentApps.firstOrNull { it.id == id }?.let { it to bounds }
                    }
                    else -> rows.values.firstOrNull { (_, bounds) -> bounds.contains(first.position) }
                }
                val canScroll = row != null || scrollArea?.contains(first.position) == true
                var velocity: VelocityTracker? = null
                var rowAction: RowLens? = null
                var rowFinish = false
                var releaseProgress = 0f
                var state: Motion? = railLetter?.let {
                    first.consume()
                    Motion(first.position, first.position, Route.INDEX, SwipeDirection.INDEX,
                        edge = edge, letter = it, wasArmed = true)
                }
                var released = false
                val previousIndex = list.firstVisibleItemIndex
                val previousOffset = list.firstVisibleItemScrollOffset
                var jumped = false
                fun goTo(section: Char) {
                    gestureSections[section]?.let {
                        list.requestScrollToItem(it)
                        jumped = true
                    }
                }
                if (onRail) {
                    goTo(checkNotNull(railLetter))
                    motion = state
                    last = state
                }
                try {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Initial)
                        val p = event.changes.firstOrNull { it.id == first.id } ?: break
                        if (p.isConsumed || event.changes.any { it.id != first.id && it.pressed }) break
                        if (rowAction != null) {
                            val distance = (p.position.x - first.position.x) * rowAction.direction
                            val tracker = checkNotNull(velocity)
                            tracker.addPosition(p.uptimeMillis, p.position)
                            if (!p.pressed) {
                                val speed = tracker.calculateVelocity().x * rowAction.direction
                                val committed = distance >= gestureLayout.dp(59f) ||
                                    distance >= gestureLayout.dp(36f) && speed > gestureLayout.dp(770f)
                                rowFinish = committed && gestureLayout.safe.contains(p.position)
                                p.consume()
                                break
                            }
                            releaseProgress = (distance / gestureLayout.dp(118f)).coerceIn(0f, .88f)
                            dragProgress.value = releaseProgress
                            contact.value = p.position
                            p.consume()
                            continue
                        }
                        if (state?.edge != null && currentSections !== gestureSections) break
                        if (!p.pressed) {
                            if (state != null) {
                                p.consume()
                                released = gestureLayout.safe.contains(p.position)
                            }
                            break
                        }
                        val previous = state ?: run {
                            val delta = p.position - first.position
                            if (delta.getDistance() < viewConfiguration.touchSlop) null else {
                                val direction = SwipeDirection.of(delta, canScroll)
                                if (direction == SwipeDirection.INDEX && row != null) {
                                    val side = if (delta.x < 0) Edge.LEFT else Edge.RIGHT
                                    rowAction = rowLens(row.first, row.second, side, gestureLayout)
                                    velocity = VelocityTracker().apply {
                                        addPosition(first.uptimeMillis, first.position)
                                        addPosition(p.uptimeMillis, p.position)
                                    }
                                    releaseProgress = (abs(delta.x) / gestureLayout.dp(118f)).coerceIn(0f, .88f)
                                    dragProgress.value = releaseProgress
                                    panel = rowAction
                                    p.consume()
                                    null
                                } else Motion(first.position, first.position, Route.CUE, direction, letter = startLetter)
                            }
                        } ?: continue
                        if (previous.direction == SwipeDirection.SCROLL ||
                            (previous.direction == SwipeDirection.INDEX && gestureLayout.letters.isEmpty())) break
                        val next = previous.move(p.position, gestureLayout, onRail)
                        val selectionChanged = next.route == Route.INDEX &&
                            (previous.route != Route.INDEX || next.letter != previous.letter)
                        if (selectionChanged) goTo(next.letter)
                        if (selectionChanged || next.route != previous.route) {
                            if (hapticEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        state = next
                        motion = state
                        last = state
                        p.consume()
                    }
                } finally {
                    if (rowAction != null) {
                        if (rowFinish) {
                            openPanel = true
                            forgetHint()
                            if (hapticEnabled) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        // Start the settlement at the final drag geometry, including a reversal.
                        settledFrom.value = releaseProgress
                        dragProgress.value = null
                    }
                    if (released) state?.let(interpret)
                    if (browsing && jumped && (!released || state?.route != Route.INDEX)) {
                        list.requestScrollToItem(previousIndex, previousOffset)
                    }
                    motion = null
                }
            }
        }

        Box(gate) {
            val emphasis = animateFloatAsState(if (route != null || searching) 1f else 0f,
                if (glass.reducedMotion) snap() else spring(dampingRatio = 1f, stiffness = 520f), label = "Lens opening")
            val docking = animateFloatAsState(if (searching && field != null) 1f else 0f,
                if (glass.reducedMotion) snap() else spring(dampingRatio = 1f, stiffness = 370f), label = "Search dock")
            val veil = animateFloatAsState(
                when {
                    searching || catalogSide != null -> 1f
                    help || settings != null && !previewLayout -> .36f
                    route != null -> .34f
                    else -> 0f
                },
                optMotion, label = "Reading plane",
            )
            val currentSettings = settings
            if (currentSettings != null) SideEffect { lastSettings = currentSettings }
            val settingsProgress = animateFloatAsState(if (currentSettings == null) 0f else 1f,
                optMotion, label = "Settings glass")
            val closingSettings by remember { derivedStateOf { settingsProgress.value > .015f } }
            val settingsLens = (currentSettings ?: lastSettings.takeIf { closingSettings && panel == null })
                ?.let { settingsBounds(layout, it) }
            val helpLens = helpBounds?.takeIf { help }?.let(Lens::from)
            OpticalField(Modifier.matchParentSize(), wallpaper, viewport, tone, material, glass,
                rail = catalogSide?.let { layout.rail(it) }?.takeIf { letters.isNotEmpty() },
                activeRail = { route == Route.INDEX }, hasAction = panel != null, action = { panel?.let { spec -> contact.value?.let { spec.copy(point = it) } ?: spec } },
                actionProgress = { dragProgress.value ?: reverseProgress.value ?: settledFrom.value ?: panelProgress.value },
                sheet = helpLens ?: settingsLens, sheetProgress = { if (helpLens != null) 1f else settingsProgress.value },
                lens = {
                    if (searching) {
                        val base = fromLens ?: Lens.around(Offset(layout.cx, layout.floor - layout.dp(38f)),
                            layout.dp(58f), layout.dp(40f))
                        field?.let { base.toward(Lens.from(it), docking.value.coerceIn(0f, 1f)) } ?: base
                    } else (motion ?: last)?.takeIf { it.edge == null && it.direction == SwipeDirection.SEARCH }
                        ?.let { lensFor(it, layout) }
                }, touch = { motion ?: last }, amount = { emphasis.value.coerceIn(0f, 1f) },
                veil = { veil.value }, search = { searching }) {
                if (searching) {
                    SearchSurface(query, { query = it }, { field = it }, docking, matches, icon,
                        ::closeSearch, ::activate, ::showActions, options, recordRow)
                } else {
                    if (catalogSide != null) {
                        CatalogSurface(layout, catalogSide, list, { dragLetter ?: currentLetter }, apps, sections, icon,
                            { openIndex(catalogSide, it) }, ::activate, ::showActions, { catalogArea = it }, options, ::showActions)
                    } else {
                        HomeComposition(
                            Modifier.fillMaxWidth().fillMaxHeight(if (previewLayout) .45f else 1f).windowInsetsPadding(safeInsets),
                            tone, time, date, if (previewLayout && favoriteApps.isEmpty()) apps.take(3) else favoriteApps,
                            icon,
                            interactions = if (previewLayout) null else AppRowInteractions(
                                open = ::activate, menu = ::showActions, onRow = recordRow, actions = ::showActions,
                            ),
                            options = options, onScrollArea = { favoritesArea = it },
                        )
                    }
                    if (route != null && route != Route.INDEX) ActiveGesture(layout, gesture)
                    else if (!help && settings == null) HomeControls(Modifier.align(
                        if (catalogSide == null && tone.right) Alignment.TopStart else Alignment.TopEnd,
                    )
                        .windowInsetsPadding(safeInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)),
                        hint && catalogSide == null, catalogSide != null,
                        if (catalogSide != null) ::resetHome else ::showHelp,
                        { search(null) }, { openIndex(edge, letters.firstOrNull()) })

                }
            }
            if (help) {
                DisposableEffect(Unit) { onDispose { helpBounds = null } }
                HelpSurface(layout, { help = false }, { search(null) }, { openIndex(edge, letters.firstOrNull()) },
                    { help = false; showSettings(SettingsPage.APPEARANCE) },
                    { help = false; chooseHome() }, { help = false; glassLab() },
                    { help = false; showSettings(SettingsPage.HOME_LAYOUT) },
                    { help = false; showSettings(SettingsPage.NOTIFICATIONS) },
                    { help = false; showSettings(SettingsPage.HIDDEN) }, { helpBounds = it })
            }
            val settingsReady by remember { derivedStateOf { settingsProgress.value >= .94f } }
            if (currentSettings != null && settingsLens != null && settingsReady) {
                GlassSettingsSheet(currentSettings, settingsLens, layout, dismissSettings) {
                    settingsContent(currentSettings)
                }
            }
            val contentReady by remember { derivedStateOf { panelProgress.value >= .94f } }
            val currentPanel = panel
            val reversing by remember { derivedStateOf { reverseProgress.value != null } }
            if (openPanel && (contentReady || reversing) && currentPanel != null) {
                ActionSurface(currentPanel, layout, icon, fetchShortcuts, startShortcut, commands,
                    notificationAccess, openNotification,
                    ::closePanel, ::resetHome, { reverseProgress.value ?: panelProgress.value },
                    { reverseProgress.value = it },
                    { dismiss ->
                        settledFrom.value = reverseProgress.value
                        reverseProgress.value = null
                        if (dismiss) closePanel()
                        settlement++
                    })
            } else if (openPanel || currentSettings != null && !settingsReady) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown().consume()
                        awaitPointerEvent()
                    }
                })
            }

        }
    }
}

@Composable
private fun ActiveGesture(layout: Layout, motion: State<Motion?>) {
    motion.value?.takeIf { it.edge == null }?.let { GestureOverlay(layout, it) }
}

