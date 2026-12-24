package jp.aperture.launcher

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Build
import android.os.Bundle
import android.os.UserManager
import android.os.UserHandle
import android.provider.Settings
import android.util.LruCache
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.lifecycleScope
import jp.aperture.launcher.glass.GlassConfig
import jp.aperture.launcher.glass.LabSettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.text.Collator
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE was added in API 36.
private const val START_ACTIVITY_IF_VISIBLE = 4

internal val Night = Color(0xff0f131c)
internal val SurfaceBlue = Color(0xff182130)
internal val Ice = Color(0xffb8e8fc)
internal val Quiet = Color(0xffa6b6c8)

@Composable
internal fun ApertureTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = Night, surface = Night, surfaceVariant = SurfaceBlue,
            primary = Ice, onPrimary = Color(0xff102534),
            secondaryContainer = Color(0xff244357), onSecondaryContainer = Color(0xffdef3ff), onSurface = Color(0xffecf3f8),
            onSurfaceVariant = Quiet, outline = Color(0xff60788e),
        ),
        content = content,
    )
}

internal data class InstalledApp(
    val info: LauncherActivityInfo,
    val id: String,
    val label: String,
    val search: AppSearchKey,
) {
    val section: Char get() = search.section
}

class HomeActivity : ComponentActivity() {
    private val refresh = MutableStateFlow(0)
    private val homeRequests = MutableStateFlow(0)
    private val launcher by lazy { getSystemService(LauncherApps::class.java) }
    private val prefs by lazy { getSharedPreferences("aperture_home", Context.MODE_PRIVATE) }
    private val wallpapers by lazy { WallpaperRepository(this) }
    private val lab by lazy { LabSettingsStore(this) }
    private val icons = LruCache<String, ImageBitmap>(192)
    private var iconGeneration by mutableIntStateOf(0)
    private val appChanges = object : LauncherApps.Callback() {
        private fun invalidate() {
            icons.evictAll()
            iconGeneration++
            refresh.value++
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) = invalidate()
        override fun onPackageRemoved(packageName: String, user: UserHandle) = invalidate()
        override fun onPackageChanged(packageName: String, user: UserHandle) = invalidate()
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = invalidate()
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) = invalidate()
    }
    private var wallpaper by mutableStateOf(HomeWallpaper())
    private var wallpaperBusy by mutableStateOf(false)
    private var wallpaperReady by mutableStateOf(false)
    private var notificationAccess by mutableStateOf(false)
    private var homeMaterial by mutableStateOf<GlassConfig?>(null)
    private val pickWallpaper = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        wallpaperBusy = true
        lifecycleScope.launch {
            try {
                wallpaper = wallpapers.import(uri)
            } catch (canceled: CancellationException) {
                throw canceled
            } catch (_: Exception) {
                Toast.makeText(this@HomeActivity, "壁紙を読み込めませんでした", Toast.LENGTH_SHORT).show()
            } finally {
                wallpaperReady = true
                wallpaperBusy = false
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcher.registerCallback(appChanges)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        lifecycleScope.launch {
            val saved = wallpapers.load()
            if (!wallpaperBusy && !wallpaperReady) {
                wallpaper = saved
                wallpaperReady = true
            }
        }
        setContent {
            val request by homeRequests.collectAsState()
            val generation by refresh.collectAsState()
            val apps by produceState(emptyList<InstalledApp>(), generation) { value = loadApps() }
            ApertureTheme {
                Surface(color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
                    HomeScreen(apps, request)
                }
            }
        }
    }

    override fun onDestroy() {
        launcher.unregisterCallback(appChanges)
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        notificationAccess = ApertureNotificationListener.hasAccess(this)
        homeMaterial = lab.homeConfig()
        refresh.value++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homeRequests.value++
    }

    private suspend fun loadApps(): List<InstalledApp> = withContext(Dispatchers.IO) {
        val users = getSystemService(UserManager::class.java)
        val collator = Collator.getInstance()
        launcher.profiles.flatMap { user ->
            runCatching { launcher.getActivityList(null, user) }.getOrDefault(emptyList()).mapNotNull { info ->
                if (info.applicationInfo.packageName == packageName) return@mapNotNull null
                val label = info.label.toString()
                val key = AppSearchLabels.key(label)
                InstalledApp(info, users.getSerialNumberForUser(user).toString() + "/" +
                    info.componentName.flattenToString(), label, key)
            }
        }.sortedWith { left, right ->
            if (left.section != right.section) compareValues(
                if (left.section == '#') Int.MAX_VALUE else left.section.code,
                if (right.section == '#') Int.MAX_VALUE else right.section.code,
            ) else collator.compare(left.label, right.label)
        }
    }

    private fun launchApp(app: InstalledApp): Boolean =
        runCatching { launcher.startMainActivity(app.info.componentName, app.info.user, null, null) }
            .onFailure { Toast.makeText(this, "アプリを開けませんでした", Toast.LENGTH_SHORT).show() }
            .isSuccess

    @Composable
    private fun appIcon(app: InstalledApp): ImageBitmap? {
        val generation = iconGeneration
        var icon by remember(app.id, generation) { mutableStateOf(icons.get(app.id)) }
        LaunchedEffect(app.id, generation) {
            if (icon == null) {
                icon = icons.get(app.id) ?: withContext(Dispatchers.IO) {
                    runCatching { app.info.getBadgedIcon(0).toBitmap(80, 80).asImageBitmap() }.getOrNull()
                }?.also { icons.put(app.id, it) }
            }
        }
        return icon
    }

    private suspend fun appShortcuts(app: InstalledApp): List<ShortcutInfo> = withContext(Dispatchers.IO) {
        runCatching {
            if (!launcher.hasShortcutHostPermission()) return@withContext emptyList()
            val query = LauncherApps.ShortcutQuery().setPackage(app.info.componentName.packageName)
                .setActivity(app.info.componentName).setQueryFlags(
                    LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or
                        LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
                )
            launcher.getShortcuts(query, app.info.user).orEmpty().filter { it.isEnabled }.sortedBy { it.rank }
        }.getOrDefault(emptyList())
    }

    private fun openShortcut(shortcut: ShortcutInfo): Boolean =
        runCatching { launcher.startShortcut(shortcut, null, null) }
            .onFailure { Toast.makeText(this, "ショートカットを開けませんでした", Toast.LENGTH_SHORT).show() }
            .isSuccess

    private fun appDetails(app: InstalledApp) {
        runCatching { launcher.startAppDetailsActivity(app.info.componentName, app.info.user, null, null) }
            .onFailure { Toast.makeText(this, "アプリ情報を開けませんでした", Toast.LENGTH_SHORT).show() }
    }

    private fun openNotification(app: InstalledApp, preview: NotificationPreview): Boolean {
        if (!hasWindowFocus() || getSystemService(KeyguardManager::class.java).isDeviceLocked) return false
        val intent = preview.open ?: return launchApp(app)
        return runCatching {
            if (Build.VERSION.SDK_INT >= 34 && intent.isActivity) {
                val options = ActivityOptions.makeBasic().apply {
                    pendingIntentBackgroundActivityStartMode = if (Build.VERSION.SDK_INT >= 36) {
                        START_ACTIVITY_IF_VISIBLE
                    } else ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }
                intent.send(options.toBundle())
            } else intent.send()
        }.isSuccess || launchApp(app)
    }

    private fun notificationSettings() {
        if (Build.VERSION.SDK_INT >= 30) {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ApertureNotificationListener.component(this).flattenToString())
            if (runCatching { startActivity(detail) }.isSuccess) return
        }
        runCatching { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            .onFailure { Toast.makeText(this, "通知アクセスの設定を開けませんでした", Toast.LENGTH_SHORT).show() }
    }

    private fun requestHomeRole() {
        if (Build.VERSION.SDK_INT >= 29) {
            val manager = getSystemService(RoleManager::class.java)
            if (manager.isRoleAvailable(RoleManager.ROLE_HOME) && !manager.isRoleHeld(RoleManager.ROLE_HOME)) {
                startActivity(manager.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        startActivity(Intent(android.provider.Settings.ACTION_HOME_SETTINGS))
    }

    @Composable
    private fun HomeScreen(apps: List<InstalledApp>, request: Int) {
        var favorites by remember { mutableStateOf(prefs.getStringSet("favorite_ids", emptySet()).orEmpty().toSet()) }
        var order by remember {
            mutableStateOf(runCatching {
                val json = JSONArray(prefs.getString("favorite_order", "[]"))
                List(json.length()) { json.getString(it) }
            }.getOrDefault(emptyList()))
        }
        val favoriteOrder = remember(favorites, order, apps) {
            (order.filter { it in favorites } + apps.map { it.id }.filter { it in favorites }).distinct()
        }
        var hidden by remember { mutableStateOf(prefs.getStringSet("hidden_ids", emptySet()).orEmpty().toSet()) }
        val activeApps = remember(apps, hidden) { apps.filterNot { it.id in hidden } }
        fun saveFavorites(ids: Set<String>, newOrder: List<String>) {
            favorites = ids
            order = newOrder
            prefs.edit().putStringSet("favorite_ids", ids).putString("favorite_order", JSONArray(newOrder).toString()).apply()
        }
        fun toggleFavorite(app: InstalledApp) {
            if (app.id in favorites) saveFavorites(favorites - app.id, favoriteOrder - app.id)
            else saveFavorites(favorites + app.id, favoriteOrder + app.id)
        }
        fun moveFavorite(at: Int, by: Int) {
            val to = at + by
            if (at !in favoriteOrder.indices || to !in favoriteOrder.indices) return
            val reordered = favoriteOrder.toMutableList()
            reordered.add(to, reordered.removeAt(at))
            saveFavorites(favorites, reordered)
        }
        fun setHidden(app: InstalledApp, hide: Boolean) {
            hidden = if (hide) hidden + app.id else hidden - app.id
            prefs.edit().putStringSet("hidden_ids", hidden).apply()
        }
        val scope = rememberCoroutineScope()
        var settings by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
        var settingsParent by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
        var options by remember { mutableStateOf(HomeAppearance.read(prefs)) }
        fun openSettings(page: SettingsPage, parent: SettingsPage? = null) {
            settingsParent = parent
            settings = page
        }
        fun dismissSettings() {
            settings = null
            settingsParent = null
        }
        fun backSettings() {
            settings = settingsParent
            settingsParent = null
        }
        var glass by remember {
            mutableStateOf(HomeGlassPreferences.read(prefs))
        }
        var viewport by remember { mutableStateOf(IntSize.Zero) }
        fun saveGlass(value: HomeGlassPreferences) {
            glass = value
            value.store(prefs)
        }
        fun setWallpaper(value: HomeWallpaper) {
            wallpaper = value
            wallpapers.saveSelection(value)
        }
        val now by produceState(LocalTime.now() to LocalDate.now()) {
            while (true) {
                value = LocalTime.now() to LocalDate.now()
                delay((60 - value.first.second) * 1000L)
            }
        }
        val use24 = when (options.format) {
            ClockFormat.SYSTEM -> android.text.format.DateFormat.is24HourFormat(this)
            ClockFormat.TWELVE -> false
            ClockFormat.TWENTY_FOUR -> true
        }
        val time = now.first.format(DateTimeFormatter.ofPattern(if (use24) "HH:mm" else "h:mm"))
        val day = if (options.date.pattern.isBlank()) "" else now.second.format(DateTimeFormatter.ofPattern(options.date.pattern, Locale.JAPANESE))
        val date = if (use24) day else (now.first.format(DateTimeFormatter.ofPattern("a", Locale.JAPANESE)) + "  " + day).trim()
        Box(Modifier.fillMaxSize().onSizeChanged { measured ->
            viewport = if (Build.VERSION.SDK_INT >= 30) {
                val bounds = windowManager.currentWindowMetrics.bounds
                IntSize(bounds.width(), bounds.height())
            } else measured
        }) {
            HomeGesture(apps = activeApps, favorites = favoriteOrder, request = request, time = time, date = date,
                wallpaper = wallpaper, viewport = viewport, glass = glass, material = homeMaterial,
                initialHint = !prefs.getBoolean("free_swipe_learned", false),
                learned = { prefs.edit().putBoolean("free_swipe_learned", true).apply() },
                icon = { appIcon(it) }, launchApp = ::launchApp, settings = settings,
                showSettings = { openSettings(it) }, backSettings = ::backSettings, dismissSettings = ::dismissSettings,
                fetchShortcuts = ::appShortcuts, startShortcut = ::openShortcut,
                notificationAccess = notificationAccess, openNotification = ::openNotification,
                commands = { app -> buildList {
                    add(AppCommand(if (app.id in favorites) "お気に入りから削除" else "お気に入りに追加") { toggleFavorite(app) })
                    add(AppCommand("アプリ情報") { appDetails(app) })
                    if (app.id in favorites) {
                        val visibleOrder = favoriteOrder.filterNot { it in hidden }
                        val at = visibleOrder.indexOf(app.id)
                        val source = favoriteOrder.indexOf(app.id)
                        visibleOrder.getOrNull(at - 1)?.let { previous ->
                            add(AppCommand("お気に入りを上へ", closeOnInvoke = false) {
                                moveFavorite(source, favoriteOrder.indexOf(previous) - source)
                            })
                        }
                        visibleOrder.getOrNull(at + 1)?.let { next ->
                            add(AppCommand("お気に入りを下へ", closeOnInvoke = false) {
                                moveFavorite(source, favoriteOrder.indexOf(next) - source)
                            })
                        }
                    }
                    add(AppCommand("アプリを非表示") { setHidden(app, true) })
                } },
                options = options, chooseHome = ::requestHomeRole,
                glassLab = { startActivity(Intent(this@HomeActivity, GlassLabActivity::class.java)) },
                settingsContent = { page ->
                    when (page) {
                        SettingsPage.HOME_LAYOUT -> HomeAppearanceControls(options) {
                            options = it
                            it.store(prefs)
                        }
                        SettingsPage.HIDDEN -> {
                            val hiddenApps = apps.filter { it.id in hidden }
                            if (hiddenApps.isEmpty()) {
                                Label("非表示のアプリはありません", 15, PanelHint, Modifier.padding(vertical = 12.dp))
                            }
                            hiddenApps.forEach { app ->
                                SettingsLink(app.label + "を再表示", leading = {
                                    appIcon(app)?.let { Image(it, null, Modifier.size(25.dp)) }
                                }) { setHidden(app, false) }
                            }
                        }
                        SettingsPage.NOTIFICATIONS -> {
                            Label("通知アクセスを許可すると、アプリ行のガラスパネルにそのアプリの通知を表示します。",
                                15, PanelInk, lines = 4)
                            Label("通知内容は履歴に保存しません。", 13, PanelHint, Modifier.padding(vertical = 8.dp), lines = 3)
                            Label(if (notificationAccess) "通知アクセスは許可されています" else "通知アクセスはオフです",
                                13, PanelHint, lines = 2)
                            SettingsLink("Androidの設定を開く", onClick = ::notificationSettings)
                        }
                        SettingsPage.SYSTEM_WALLPAPER -> {
                            Label("この写真を、現在の位置と拡大率でシステム壁紙に設定します。", 15, PanelInk, lines = 4)
                            SettingsLink("設定する") {
                                backSettings()
                                val selected = wallpaper
                                scope.launch {
                                    try {
                                        wallpapers.setSystemWallpaper(selected, viewport.width, viewport.height)
                                        Toast.makeText(this@HomeActivity, "システム壁紙を設定しました", Toast.LENGTH_SHORT).show()
                                    } catch (canceled: CancellationException) {
                                        throw canceled
                                    } catch (_: Exception) {
                                        Toast.makeText(this@HomeActivity, "システム壁紙を設定できませんでした", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            SettingsLink("キャンセル", onClick = ::backSettings)
                        }
                        SettingsPage.APPEARANCE -> {
                            SettingsLink("非表示のアプリを管理") { openSettings(SettingsPage.HIDDEN, SettingsPage.APPEARANCE) }
                            SettingsRule()
                            SettingsHeading("壁紙")
                            Label(if (wallpaper.visibleImage != null) "選んだ写真を壁紙と屈折に使用中"
                                else "システム壁紙を表示中。ガラスは半透明と光沢で表示します。",
                                13, PanelHint, lines = 3)
                            SettingsLink("写真を選ぶ", wallpaperReady && !wallpaperBusy) {
                                pickWallpaper.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                            if (wallpaper.image != null) {
                                SettingsLink(if (wallpaper.usePhoto) "システム壁紙を表示" else "選んだ写真を使う") {
                                    setWallpaper(wallpaper.copy(usePhoto = !wallpaper.usePhoto))
                                }
                            }
                            if (wallpaper.visibleImage != null) {
                                val placement = wallpaper.placement
                                SettingSlider("拡大", placement.zoom * 100, 100f..200f, unit = "%") {
                                    setWallpaper(wallpaper.copy(placement = placement.copy(zoom = it / 100f)))
                                }
                                SettingSlider("横位置", placement.x * 100, -100f..100f, unit = "%") {
                                    setWallpaper(wallpaper.copy(placement = placement.copy(x = it / 100f)))
                                }
                                SettingSlider("縦位置", placement.y * 100, -100f..100f, unit = "%") {
                                    setWallpaper(wallpaper.copy(placement = placement.copy(y = it / 100f)))
                                }
                                SettingsLink("システム壁紙にも設定", viewport.width > 0 && !wallpaperBusy) {
                                    openSettings(SettingsPage.SYSTEM_WALLPAPER, SettingsPage.APPEARANCE)
                                }
                            }
                            SettingsRule()
                            SettingsHeading("ガラステーマ")
                            GlassThemeChoice(glass.theme) { saveGlass(glass.copy(theme = it)) }
                            if (glass.theme == GlassTheme.CUSTOM) {
                                SettingToggle("検索レンズ", glass.search) { saveGlass(glass.copy(search = it)) }
                                SettingToggle("A–Z 索引", glass.index) { saveGlass(glass.copy(index = it)) }
                                SettingToggle("アクションパネル", glass.action) { saveGlass(glass.copy(action = it)) }
                                SettingToggle("索引を常時ガラス化", glass.floating) { saveGlass(glass.copy(floating = it)) }
                                SettingToggle("指への追従・形状の融合", glass.dynamic) { saveGlass(glass.copy(dynamic = it)) }
                                GlassPart.entries.forEach { part ->
                                    SettingsLink(part.label + if (part in glass.finishes) "の個別質感を解除" else "に現在のLab質感を保存") {
                                        val finish = if (part in glass.finishes) glass.finishes - part
                                            else glass.finishes + (part to lab.load().config)
                                        saveGlass(glass.copy(finishes = finish))
                                    }
                                }
                            }
                            if (homeMaterial != null) {
                                SettingsLink("ホームの標準質感に戻す") {
                                    lab.clearHomeConfig()
                                    homeMaterial = null
                                }
                            }
                            SettingsRule()
                            SettingsHeading("操作")
                            SettingToggle("ハプティクス", glass.haptics) { saveGlass(glass.copy(haptics = it)) }
                            SettingToggle("アニメーションを減らす", glass.reducedMotion) { saveGlass(glass.copy(reducedMotion = it)) }
                        }
                    }
                },
            )
        }
    }
}
