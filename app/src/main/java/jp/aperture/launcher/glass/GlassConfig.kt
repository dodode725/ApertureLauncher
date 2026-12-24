package jp.aperture.launcher.glass

import android.content.Context
import org.json.JSONObject

enum class Group(val label: String) {
    OPTICS("光学"), LIGHT("光沢・反射"), COLOR("色・影"), MOTION("形状・動き"), PERFORMANCE("描画品質")
}

enum class Parameter(
    val group: Group,
    val label: String,
    val unit: String,
    val min: Float,
    val max: Float,
    val default: Float,
) {
    STRENGTH(Group.OPTICS, "Refraction Strength", "", 0f, 2f, .9f),
    DISPLACEMENT(Group.OPTICS, "Refraction Displacement", "dp", 0f, 72f, 32f),
    IOR(Group.OPTICS, "Refractive Index", "", 1f, 2.2f, 1.48f),
    THICKNESS(Group.OPTICS, "Glass Thickness", "dp", 0f, 48f, 22f),
    CURVE(Group.OPTICS, "Surface Curvature", "", .25f, 2.5f, 1.05f),
    BEZEL(Group.OPTICS, "Bezel Width", "dp", 1f, 42f, 17f),
    DISPERSION(Group.OPTICS, "Chromatic Aberration", "", 0f, 1f, .24f),
    BLUR(Group.OPTICS, "Blur Radius", "dp", 0f, 28f, 3f),
    SOFTNESS(Group.OPTICS, "Edge Softness", "dp", .35f, 4f, .75f),
    FRESNEL(Group.LIGHT, "Fresnel Intensity", "", 0f, 1.5f, .55f),
    SPECULAR(Group.LIGHT, "Specular Intensity", "", 0f, 1.8f, .78f),
    SPECULAR_WIDTH(Group.LIGHT, "Specular Width", "", .05f, 1f, .4f),
    DIRECTION(Group.LIGHT, "Light Direction", "°", -180f, 180f, -112f),
    AMBIENT(Group.LIGHT, "Ambient Response", "", 0f, 1f, .26f),
    RIM(Group.LIGHT, "Rim Highlight", "", 0f, 1f, .35f),
    INNER(Group.LIGHT, "Inner Reflection", "", 0f, 1f, .34f),
    TINT_ALPHA(Group.COLOR, "Tint Alpha", "", 0f, .9f, .105f),
    SATURATION(Group.COLOR, "Saturation", "×", 0f, 2f, 1.12f),
    BRIGHTNESS(Group.COLOR, "Brightness", "", -.45f, .45f, .025f),
    CONTRAST(Group.COLOR, "Contrast", "×", .4f, 1.8f, 1.04f),
    SHADOW_RADIUS(Group.COLOR, "Shadow Radius", "dp", 0f, 24f, 12f),
    SHADOW_OPACITY(Group.COLOR, "Shadow Opacity", "", 0f, .85f, .34f),
    CORNER(Group.MOTION, "Corner Radius", "dp", 1f, 60f, 24f),
    SMOOTHING(Group.MOTION, "Corner Smoothing", "", 0f, 1f, .3f),
    PRESS(Group.MOTION, "Press Scale", "×", 1f, 1.25f, 1.065f),
    STIFFNESS(Group.MOTION, "Spring Stiffness", "s⁻²", 50f, 650f, 310f),
    DAMPING(Group.MOTION, "Spring Damping", "", .22f, 1f, .58f),
    STRETCH(Group.MOTION, "Drag Stretch", "", 0f, 1f, .45f),
    MERGE(Group.MOTION, "Merge Strength", "dp", 0f, 46f, 26f),
}

enum class EffectQuality(val label: String, val maxTaps: Int) {
    ULTRA("Ultra", 9), HIGH("High", 9), BALANCED("Balanced", 5),
    PERFORMANCE("Performance", 3), COMPATIBILITY("Compatibility", 0)
}

enum class SamplingQuality(val label: String, val taps: Int) {
    LOW("3 サンプル", 3), STANDARD("5 サンプル", 5), HIGH("9 サンプル", 9)
}

enum class GlassShape(val label: String) {
    CAPSULE("カプセル"), CIRCLE("円"), ROUNDED("角丸長方形"), ASYMMETRIC("非対称")
}

enum class Comparison(val label: String) {
    BACKGROUND("元の背景"), TRANSLUCENT("半透明のみ"), BLUR("ぼかしのみ"),
    REFRACTION("屈折のみ"), GLOSS("光沢のみ"), FULL("すべて")
}

enum class DebugLayer(val label: String) {
    OFF("オフ"), SDF("SDF"), VECTOR("屈折ベクトル"), NORMAL("ガラスの法線"),
    SAMPLE("サンプリング座標"), PROFILE("ガラス断面"), GLOSS("光沢マスク")
}

data class GlassConfig(
    val values: Map<Parameter, Float> = emptyMap(),
    val tint: Int = 0xffbfdffe.toInt(),
    val quality: EffectQuality = EffectQuality.BALANCED,
    val sampling: SamplingQuality = SamplingQuality.HIGH,
) {
    operator fun get(parameter: Parameter) = values[parameter] ?: parameter.default
    fun with(parameter: Parameter, value: Float) = copy(values = values + (parameter to value))
}

enum class GlassPreset(val label: String) {
    CLEAR("Clear Glass"), REGULAR("Regular Glass"), THIN("Thin Glass"), THICK("Thick Glass"),
    FROSTED("Frosted Glass"), DARK("Dark Glass"), HIGH_REFRACTION("High Refraction"),
    PERFORMANCE("Performance"), CUSTOM("Custom");

    fun config(): GlassConfig = when (this) {
        CLEAR -> GlassConfig().with(Parameter.BLUR, 0f).with(Parameter.TINT_ALPHA, .035f)
        REGULAR, CUSTOM -> GlassConfig()
        THIN -> GlassConfig().with(Parameter.THICKNESS, 9f).with(Parameter.BEZEL, 10f)
        THICK -> GlassConfig().with(Parameter.THICKNESS, 37f).with(Parameter.BEZEL, 25f)
        FROSTED -> GlassConfig().with(Parameter.BLUR, 20f).with(Parameter.TINT_ALPHA, .32f)
        DARK -> GlassConfig(tint = 0xff172339.toInt()).with(Parameter.TINT_ALPHA, .48f)
        HIGH_REFRACTION -> GlassConfig(quality = EffectQuality.HIGH)
            .with(Parameter.STRENGTH, 1.4f).with(Parameter.DISPLACEMENT, 54f)
            .with(Parameter.THICKNESS, 33f).with(Parameter.DISPERSION, .55f)
        PERFORMANCE -> GlassConfig(quality = EffectQuality.PERFORMANCE, sampling = SamplingQuality.LOW)
            .with(Parameter.BLUR, 0f).with(Parameter.DISPERSION, 0f).with(Parameter.SHADOW_RADIUS, 6f)
    }
}

data class LabSettings(
    val config: GlassConfig = GlassConfig(),
    val preset: GlassPreset = GlassPreset.REGULAR,
    val reducedMotion: Boolean = false,
)

object ConfigJson {
    fun encode(settings: LabSettings): String = JSONObject().apply {
        put("version", 1)
        put("preset", settings.preset.name)
        put("reducedMotion", settings.reducedMotion)
        put("tint", "%06X".format(settings.config.tint and 0xffffff))
        put("quality", settings.config.quality.name)
        put("sampling", settings.config.sampling.name)
        put("values", JSONObject().apply {
            Parameter.entries.forEach { put(it.name, settings.config[it].toDouble()) }
        })
    }.toString(2)

    fun decode(json: String): LabSettings {
        val root = JSONObject(json)
        require(root.getInt("version") == 1)
        val fields = root.getJSONObject("values")
        val values = buildMap {
            Parameter.entries.filter { fields.has(it.name) }.forEach { parameter ->
                val number = fields.getDouble(parameter.name)
                require(number.isFinite() && number.toFloat() in parameter.min..parameter.max)
                put(parameter, number.toFloat())
            }
        }
        val tint = root.getString("tint")
        require(tint.matches(Regex("[0-9a-fA-F]{6}")))
        return LabSettings(
            GlassConfig(
                values,
                (0xff000000L or tint.toLong(16)).toInt(),
                EffectQuality.valueOf(root.getString("quality")),
                SamplingQuality.valueOf(root.getString("sampling")),
            ),
            GlassPreset.valueOf(root.getString("preset")),
            root.optBoolean("reducedMotion"),
        )
    }
}

class LabSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("glass_lab_v1", Context.MODE_PRIVATE)

    fun load(): LabSettings = read("selected") ?: LabSettings()
    fun custom(): GlassConfig = read("custom")?.config ?: GlassConfig()
    fun homeConfig(): GlassConfig? = read("home")?.config
    fun applyToHome(settings: LabSettings) {
        prefs.edit().putString("home", ConfigJson.encode(settings)).apply()
    }
    fun clearHomeConfig() {
        prefs.edit().remove("home").apply()
    }

    fun save(settings: LabSettings) {
        val json = ConfigJson.encode(settings)
        prefs.edit().apply {
            putString("selected", json)
            if (settings.preset == GlassPreset.CUSTOM) putString("custom", json)
        }.apply()
    }

    private fun read(key: String) = prefs.getString(key, null)
        ?.let { runCatching { ConfigJson.decode(it) }.getOrNull() }
}

