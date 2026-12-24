package jp.aperture.launcher

import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.view.FrameMetrics
import android.view.Window
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import jp.aperture.launcher.glass.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

private enum class LabTab(val label: String) { SCENE("シーン"), MATERIAL("マテリアル"), DIAGNOSTICS("診断") }

private val SettingsSaver = Saver<LabSettings, String>(
    save = { ConfigJson.encode(it) },
    restore = ConfigJson::decode,
)

class GlassLabActivity : ComponentActivity() {
    private val store by lazy { LabSettingsStore(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent { ApertureTheme { Lab() } }
    }

    @Composable
    @OptIn(ExperimentalMaterial3Api::class)
    private fun Lab() {
        var settings by rememberSaveable(stateSaver = SettingsSaver) { mutableStateOf(store.load()) }
        var shape by rememberSaveable { mutableStateOf(GlassShape.CAPSULE) }
        var comparison by rememberSaveable { mutableStateOf(Comparison.FULL) }
        var debug by rememberSaveable { mutableStateOf(DebugLayer.OFF) }
        var backdrop by rememberSaveable { mutableStateOf(TestBackdrop.GRID) }
        var gesture by rememberSaveable { mutableStateOf(GestureTool.LENS) }
        var combine by rememberSaveable { mutableStateOf(false) }
        var resetToken by rememberSaveable { mutableIntStateOf(0) }
        var tab by rememberSaveable { mutableStateOf(LabTab.SCENE) }
        var group by rememberSaveable { mutableStateOf(Group.OPTICS) }
        var backend by remember { mutableStateOf("確認中") }
        var metricsOn by rememberSaveable { mutableStateOf(false) }
        var stat by remember { mutableStateOf<LabFrameStats?>(null) }
        var photo by remember { mutableStateOf<Bitmap?>(null) }
        var photoUri by rememberSaveable { mutableStateOf<String?>(null) }
        var menu by remember { mutableStateOf(false) }
        var exportText by rememberSaveable { mutableStateOf<String?>(null) }
        val snack = remember { SnackbarHostState() }
        val scope = rememberCoroutineScope()

        fun announce(message: String) { scope.launch { snack.showSnackbar(message) } }
        fun change(config: GlassConfig) { settings = settings.copy(config = config, preset = GlassPreset.CUSTOM) }

        val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
            uri?.let {
                photoUri = it.toString()
                backdrop = TestBackdrop.PHOTO
            }
        }
        LaunchedEffect(photoUri) {
            val uri = photoUri ?: return@LaunchedEffect
            try {
                photo = withContext(Dispatchers.IO) { loadBackdropPhoto(contentResolver, Uri.parse(uri), 1536) }
            } catch (failure: CancellationException) {
                throw failure
            } catch (_: Exception) {
                photoUri = null
                if (photo == null) backdrop = TestBackdrop.GRID
                announce("写真を読み込めませんでした")
            }
        }
        val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        ConfigJson.decode(contentResolver.openInputStream(uri)?.use {
                            val bytes = ByteArray(32769)
                            var size = 0
                            while (size < bytes.size) {
                                val count = it.read(bytes, size, bytes.size - size)
                                if (count < 0) break
                                size += count
                            }
                            require(size <= 32768)
                            String(bytes, 0, size, Charsets.UTF_8)
                        } ?: throw IOException("No input stream"))
                    }
                }
                imported.onSuccess {
                    settings = it
                    store.save(it)
                }
                announce(if (imported.isSuccess) "プリセットを読み込み、保存しました" else "対応するバージョンと値の範囲を確認してください")
            }
        }
        val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val data = exportText
            exportText = null
            if (uri != null && data != null) scope.launch {
                val success = withContext(Dispatchers.IO) {
                    runCatching {
                        val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream")
                        output.bufferedWriter(Charsets.UTF_8).use { it.write(data) }
                    }.isSuccess
                }
                announce(if (success) "JSON を書き出しました" else "JSON を書き出せませんでした")
            }
        }
        DisposableEffect(metricsOn) {
            stat = null
            val monitor = if (metricsOn) LabFrameMonitor(window) { result ->
                runOnUiThread { if (metricsOn) stat = result }
            } else null
            onDispose { monitor?.close() }
        }

        Scaffold(containerColor = Night, snackbarHost = { SnackbarHost(snack) }, contentWindowInsets = WindowInsets.safeDrawing) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 60.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedButton(onClick = { finish() }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("戻る") }
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text("Glass Lab", fontSize = 27.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-.65).sp, lineHeight = 29.sp)
                        Text(settings.preset.label, color = Quiet, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                    }
                    Box {
                        TextButton(onClick = { menu = true }) { Text("操作") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text("プリセットを保存") }, onClick = {
                                menu = false
                                store.save(settings)
                                announce("プリセットを保存しました")
                            })
                            DropdownMenuItem(text = { Text("ホームのガラスに適用") }, onClick = {
                                menu = false
                                store.applyToHome(settings)
                                announce("検索バーと A–Z 索引に質感を適用しました")
                            })
                            DropdownMenuItem(text = { Text("JSON を読み込む") }, onClick = {
                                menu = false
                                import.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                            })
                            DropdownMenuItem(text = { Text("JSON を書き出す") }, onClick = {
                                menu = false
                                exportText = ConfigJson.encode(settings)
                                export.launch("aperture-glass.json")
                            })
                            DropdownMenuItem(text = { Text("レンズと背景の位置を戻す") }, onClick = {
                                menu = false
                                resetToken++
                            })
                        }
                    }
                }

                BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                    val wide = maxWidth > 620.dp && maxWidth > maxHeight
                    val portraitPreviewHeight = (maxHeight * .52f).coerceIn(166.dp, 410.dp)
                    val viewport: @Composable (Modifier) -> Unit = { modifier ->
                        Column(modifier) {
                            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("プレビュー", color = Quiet, fontSize = 12.sp)
                                Text(backend, color = Ice, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                            }
                            Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(18.dp)).background(SurfaceBlue)) {
                                AndroidView(
                                    factory = { GlassPlaygroundView(it) }, modifier = Modifier.fillMaxSize(),
                                    update = { view ->
                                        view.update(settings, shape, comparison, debug, backdrop, photo, combine, gesture,
                                            resetToken, { backend = it }, { combine = it })
                                    },
                                )
                                if (metricsOn) Text(
                                    stat?.formatted() ?: "計測中",
                                    color = Color.White, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
                                    modifier = Modifier.align(Alignment.TopStart).padding(8.dp)
                                        .background(Color(0xcf0f131c), RoundedCornerShape(5.dp)).padding(6.dp),
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(top = 4.dp).horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Selector("比較", comparison, Comparison.entries, { it.label }) { comparison = it }
                                Selector("背景", backdrop, TestBackdrop.entries, { it.label }) { choice ->
                                    if (choice == TestBackdrop.PHOTO) {
                                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                                    } else backdrop = choice
                                }
                            }
                        }
                    }
                    val editor: @Composable (Modifier) -> Unit = { modifier ->
                        Column(modifier) {
                            PrimaryTabRow(selectedTabIndex = tab.ordinal, containerColor = Night, contentColor = Ice) {
                                LabTab.entries.forEach { item ->
                                    Tab(selected = item == tab, onClick = { tab = item }, text = { Text(item.label) })
                                }
                            }
                            key(tab, if (tab == LabTab.MATERIAL) group else Unit) {
                                Column(
                                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState())
                                        .padding(top = 10.dp, bottom = 18.dp),
                                ) {
                                    when (tab) {
                                        LabTab.SCENE -> {
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                                Selector("プリセット", settings.preset, GlassPreset.entries, { it.label }) {
                                                    settings = settings.copy(preset = it,
                                                        config = if (it == GlassPreset.CUSTOM) store.custom() else it.config())
                                                }
                                                Selector("形状", shape, GlassShape.entries, { it.label }) { shape = it }
                                            }
                                            Text("ジェスチャー", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp))
                                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                                GestureTool.entries.forEach { item ->
                                                    FilterChip(gesture == item, onClick = { gesture = item }, label = { Text(item.label) })
                                                }
                                            }
                                            Text(when (gesture) {
                                                GestureTool.LENS -> "ドラッグで移動。2 本の指で拡大・縮小と回転。長押しで融合を切り替えます。"
                                                GestureTool.BACKGROUND -> "ドラッグで背景を移動します。"
                                                GestureTool.LIGHT -> "タップまたはドラッグで光源を移動します。"
                                                GestureTool.PANEL -> "上にスワイプして開き、下にスワイプして閉じます。タップでも切り替えられます。"
                                                GestureTool.RAIL -> "右端を上下にドラッグして、文字とレンズを移動します。"
                                            }, color = Quiet, fontSize = 13.sp, modifier = Modifier.padding(vertical = 4.dp))
                                            Toggle("2 枚のガラスを融合", combine) { combine = it }
                                            Toggle("動きを減らす", settings.reducedMotion) { settings = settings.copy(reducedMotion = it) }
                                        }
                                        LabTab.MATERIAL -> {
                                            Selector("調整項目", group, Group.entries, { it.label }) { group = it }
                                            if (group == Group.PERFORMANCE) {
                                                Selector("Effect Quality", settings.config.quality, EffectQuality.entries, { it.label }) {
                                                    change(settings.config.copy(quality = it))
                                                }
                                                Selector("Sampling Quality", settings.config.sampling, SamplingQuality.entries, { it.label }) {
                                                    change(settings.config.copy(sampling = it))
                                                }
                                                Text("Render Scale は未対応。画面解像度で合成します。", color = Quiet, fontSize = 13.sp)
                                            }
                                            if (group == Group.COLOR) TintEditor(settings.config.tint) { change(settings.config.copy(tint = it)) }
                                            for (parameter in Parameter.entries.filter { it.group == group }) {
                                                ParameterSlider(parameter, settings.config[parameter]) { change(settings.config.with(parameter, it)) }
                                            }
                                        }
                                        LabTab.DIAGNOSTICS -> {
                                            Selector("オーバーレイ", debug, DebugLayer.entries, { it.label }) {
                                                debug = it
                                                if (it != DebugLayer.OFF && comparison == Comparison.BACKGROUND) comparison = Comparison.FULL
                                            }
                                            if (backend != "AGSL") Text("SDF などの光学デバッグ表示は AGSL 描画時に利用できます。",
                                                color = Quiet, fontSize = 13.sp)
                                            Toggle("FPS・フレーム時間を表示", metricsOn) { metricsOn = it }
                                            Text("連続した描画フレームを計測します。GPU 時間は取得できる端末で表示します。",
                                                color = Quiet, fontSize = 13.sp)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (wide) {
                        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            viewport(Modifier.weight(1.15f).fillMaxHeight())
                            editor(Modifier.weight(1f).fillMaxHeight())
                        }
                    } else {
                        Column(Modifier.fillMaxSize()) {
                            viewport(Modifier.fillMaxWidth().height(portraitPreviewHeight))
                            editor(Modifier.weight(1f).fillMaxWidth())
                        }
                    }
                }
            }
        }
    }

}

@Composable
private fun <T> Selector(label: String, selected: T, values: List<T>, caption: (T) -> String, choose: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }, contentPadding = PaddingValues(horizontal = 12.dp)) {
            Text(label + " · " + caption(selected), fontSize = 12.sp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            values.forEach { value ->
                DropdownMenuItem(text = { Text(caption(value)) }, onClick = { open = false; choose(value) })
            }
        }
    }
}

@Composable
private fun Toggle(label: String, selected: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.weight(1f), fontSize = 14.sp)
        Switch(checked = selected, onCheckedChange = onChange,
            modifier = Modifier.padding(start = 12.dp).semantics { contentDescription = label })
    }
}

@Composable
private fun ParameterSlider(parameter: Parameter, value: Float, change: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 9.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(parameter.label, fontSize = 14.sp)
            Text(number(value) + " " + parameter.unit, fontSize = 13.sp, color = Ice, fontFamily = FontFamily.Monospace)
        }
        Text(number(parameter.min) + "–" + number(parameter.max) + " " +
            parameter.unit + "  ·  初期値 " + number(parameter.default), color = Quiet, fontSize = 11.sp)
        Slider(value = value, onValueChange = change, valueRange = parameter.min..parameter.max,
            modifier = Modifier.fillMaxWidth())
    }
}

@Composable
private fun TintEditor(tint: Int, onChange: (Int) -> Unit) {
    var value by rememberSaveable(tint) { mutableStateOf("%06X".format(tint and 0xffffff)) }
    val valid = value.matches(Regex("[a-fA-F0-9]{6}"))
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(value, { value = it.take(6) }, label = { Text("Tint Color · RGB (16進)") },
            isError = !valid, singleLine = true, modifier = Modifier.weight(1f))
        TextButton(enabled = valid, onClick = { onChange((0xff000000L or value.toLong(16)).toInt()) }) { Text("適用") }
    }
    Text("初期値 #BFDFFE", color = Quiet, fontSize = 11.sp)
}

private fun number(value: Float): String =
    if (value.toInt().toFloat() == value) value.toInt().toString() else String.format(Locale.ROOT, "%.2f", value)

private data class LabFrameStats(val fps: Double, val averageMs: Double, val gpuMs: Double?) {
    fun formatted(): String = String.format(Locale.ROOT, "%.0f FPS  /  %.1f ms", fps, averageMs) +
        (gpuMs?.let { String.format(Locale.ROOT, "  /  GPU %.1f ms", it) } ?: "")
}

private class LabFrameMonitor(private val window: Window, report: (LabFrameStats) -> Unit) {
    private val worker = HandlerThread("glass-frame-metrics").apply { start() }
    private var lastVsync = 0L
    private var frames = 0
    private var time = 0L
    private var intervalTotal = 0L
    private var gpu = 0L
    private var gpuFrames = 0
    private val listener = Window.OnFrameMetricsAvailableListener { _, metrics, _ ->
        val vsync = metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP)
        val interval = vsync - lastVsync
        lastVsync = vsync
        if (interval <= 0 || interval > 150_000_000L) {
            frames = 0
            time = 0
            intervalTotal = 0
            gpu = 0
            gpuFrames = 0
        } else {
            val total = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (total > 0) {
                frames++
                time += total
                intervalTotal += interval
                if (Build.VERSION.SDK_INT >= 31) {
                    val duration = metrics.getMetric(FrameMetrics.GPU_DURATION)
                    if (duration > 0) {
                        gpu += duration
                        gpuFrames++
                    }
                }
                if (frames % 12 == 0) report(LabFrameStats(
                    1_000_000_000.0 * frames / intervalTotal, time / (1_000_000.0 * frames),
                    if (gpuFrames == 0) null else gpu / (1_000_000.0 * gpuFrames),
                ))
            }
        }
    }

    init { window.addOnFrameMetricsAvailableListener(listener, Handler(worker.looper)) }
    fun close() {
        window.removeOnFrameMetricsAvailableListener(listener)
        worker.quitSafely()
    }
}




