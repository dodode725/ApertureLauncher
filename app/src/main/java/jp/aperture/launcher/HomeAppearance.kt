package jp.aperture.launcher

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import kotlin.math.roundToInt

internal enum class ClockFace(val title: String) { SERIF("セリフ"), SANS("サンセリフ"), MONO("等幅") }
internal enum class ClockPlace(val title: String) { AUTO("自動"), LEFT("左"), CENTER("中央"), RIGHT("右") }
internal enum class ClockFormat(val title: String) { SYSTEM("端末"), TWELVE("12時間"), TWENTY_FOUR("24時間") }
internal enum class DateFormat(val title: String, val pattern: String) {
    JAPANESE("曜日つき", "M月d日 EEEE"), SLASH("月／日", "M/d"), ISO("年月日", "yyyy-MM-dd"), HIDDEN("非表示", "")
}

internal data class HomeAppearance(
    val clockSize: Int = 110, val face: ClockFace = ClockFace.SERIF,
    val place: ClockPlace = ClockPlace.AUTO, val clockRise: Float = .30f,
    val format: ClockFormat = ClockFormat.SYSTEM, val date: DateFormat = DateFormat.JAPANESE,
    val favoriteStart: Float = 1f, val iconSize: Int = 24, val textSize: Int = 18,
    val rowGap: Int = 0, val margin: Int = 26, val icons: Boolean = true,
) {
    fun store(prefs: SharedPreferences) {
        val value = JSONObject().put("clock", clockSize).put("face", face.name).put("place", place.name)
            .put("rise", clockRise.toDouble()).put("format", format.name).put("date", date.name)
            .put("start", favoriteStart.toDouble()).put("icon", iconSize).put("text", textSize)
            .put("gap", rowGap).put("margin", margin).put("icons", icons)
        prefs.edit().putString("layout_v1", value.toString()).apply()
    }

    companion object {
        fun read(prefs: SharedPreferences): HomeAppearance {
            val data = runCatching { JSONObject(prefs.getString("layout_v1", "{}") ?: "{}") }
                .getOrElse { JSONObject() }
            return HomeAppearance(data.optInt("clock", 110).coerceIn(42, 132),
                ClockFace.entries.firstOrNull { it.name == data.optString("face") } ?: ClockFace.SERIF,
                ClockPlace.entries.firstOrNull { it.name == data.optString("place") } ?: ClockPlace.AUTO,
                data.optDouble("rise", .30).coerceIn(0.0, .75).toFloat(),
                ClockFormat.entries.firstOrNull { it.name == data.optString("format") } ?: ClockFormat.SYSTEM,
                DateFormat.entries.firstOrNull { it.name == data.optString("date") } ?: DateFormat.JAPANESE,
                data.optDouble("start", 1.0).coerceIn(0.0, 1.0).toFloat(),
                data.optInt("icon", 24).coerceIn(16, 40), data.optInt("text", 18).coerceIn(14, 26),
                data.optInt("gap", 0).coerceIn(0, 16), data.optInt("margin", 26).coerceIn(12, 46),
                data.optBoolean("icons", true))
        }
    }
}

internal val PanelInk = Color(0xffedf3ed)
internal val PanelHint = Color(0xffa9c4bb)

@Composable
internal fun HomeAppearanceControls(value: HomeAppearance, set: (HomeAppearance) -> Unit) {
    SettingSlider("時計のサイズ", value.clockSize.toFloat(), 42f..132f) { set(value.copy(clockSize = it.roundToInt())) }
    SettingChoice("時計の書体", ClockFace.entries, value.face, { it.title }) { set(value.copy(face = it)) }
    SettingChoice("時計の横位置", ClockPlace.entries, value.place, { it.title }) { set(value.copy(place = it)) }
    SettingSlider("時計の縦位置", value.clockRise * 100, 0f..75f) { set(value.copy(clockRise = it / 100)) }
    SettingChoice("時刻表示", ClockFormat.entries, value.format, { it.title }) { set(value.copy(format = it)) }
    SettingChoice("日付の形式", DateFormat.entries, value.date, { it.title }) { set(value.copy(date = it)) }
    SettingSlider("お気に入りの開始位置", value.favoriteStart * 100, 0f..100f) { set(value.copy(favoriteStart = it / 100)) }
    SettingSlider("アイコンのサイズ", value.iconSize.toFloat(), 16f..40f) { set(value.copy(iconSize = it.roundToInt())) }
    SettingSlider("アプリ名の文字サイズ", value.textSize.toFloat(), 14f..26f) { set(value.copy(textSize = it.roundToInt())) }
    SettingSlider("一覧の行間", value.rowGap.toFloat(), 0f..16f) { set(value.copy(rowGap = it.roundToInt())) }
    SettingSlider("左右の余白", value.margin.toFloat(), 12f..46f) { set(value.copy(margin = it.roundToInt())) }
    SettingToggle("アイコンを表示", value.icons) { set(value.copy(icons = it)) }
}

@Composable
internal fun SettingSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>,
    unit: String = "", set: (Float) -> Unit) {
    Label("$title  ${value.roundToInt()}$unit", 13, PanelHint)
    Slider(value, set, valueRange = range, modifier = Modifier.semantics { contentDescription = title },
        colors = SliderDefaults.colors(thumbColor = Color(0xffa3ecd4), activeTrackColor = Color(0xffa3ecd4),
            inactiveTrackColor = Color(0x486ca99e)))
}

@Composable
internal fun <T> SettingChoice(title: String, values: List<T>, current: T, label: (T) -> String, set: (T) -> Unit) {
    Label(title, 13, PanelHint)
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        values.forEach { item ->
            Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selected = item == current, role = Role.RadioButton, onClick = { set(item) })
                .padding(end = 5.dp), contentAlignment = Alignment.CenterStart) {
                Label(label(item), 13, if (item == current) Color(0xffa3ecd4) else PanelInk, lines = 2)
            }
        }
    }
}

@Composable
internal fun SettingToggle(title: String, active: Boolean, set: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(active, role = Role.Switch, onValueChange = set),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Label(title, 14, PanelInk, Modifier.weight(1f), lines = 3)
        Box(Modifier.size(37.dp, 20.dp).background(if (active) Color(0xff2c6b60) else Color(0x6767807d),
            RoundedCornerShape(50)).padding(3.dp),
            contentAlignment = if (active) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(14.dp).background(if (active) Color(0xffa3ecd4) else PanelHint, RoundedCornerShape(50)))
        }
    }
}
