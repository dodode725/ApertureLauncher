package jp.aperture.launcher

import android.content.SharedPreferences
import jp.aperture.launcher.glass.ConfigJson
import jp.aperture.launcher.glass.GlassConfig
import jp.aperture.launcher.glass.LabSettings

internal enum class GlassTheme(val label: String) {
    ORIGINAL("Original"), MINIMAL("Minimal Glass"), FLOATING("Floating Glass"),
    DYNAMIC("Dynamic Glass"), CUSTOM("Custom")
}

internal enum class GlassPart(val label: String) {
    SEARCH("検索"), INDEX("A–Z 索引"), ACTION("アプリアクション")
}

internal data class HomeGlassPreferences(
    val theme: GlassTheme = GlassTheme.CUSTOM,
    val search: Boolean = true,
    val index: Boolean = true,
    val action: Boolean = true,
    val floating: Boolean = true,
    val dynamic: Boolean = false,
    val haptics: Boolean = true,
    val reducedMotion: Boolean = false,
    val finishes: Map<GlassPart, GlassConfig> = emptyMap(),
) {
    val movement get() = !reducedMotion && (theme == GlassTheme.DYNAMIC || theme == GlassTheme.CUSTOM && dynamic)
    fun uses(part: GlassPart, active: Boolean = true) = when (theme) {
        GlassTheme.ORIGINAL -> false
        GlassTheme.MINIMAL -> part != GlassPart.INDEX || active
        GlassTheme.FLOATING, GlassTheme.DYNAMIC -> true
        GlassTheme.CUSTOM -> when (part) {
            GlassPart.SEARCH -> search
            GlassPart.INDEX -> index && (floating || active)
            GlassPart.ACTION -> action
        }
    }

    fun store(prefs: SharedPreferences) {
        val update = prefs.edit().putString("glass_theme", theme.name)
            .putBoolean("glass_search", search).putBoolean("glass_index", index).putBoolean("glass_action", action)
            .putBoolean("glass_floating", floating).putBoolean("glass_dynamic", dynamic)
            .putBoolean("gesture_haptics", haptics).putBoolean("gesture_reduce_motion", reducedMotion)
        GlassPart.entries.forEach { part ->
            val key = "glass_material_" + part.name
            val finish = finishes[part]
            if (finish == null) update.remove(key) else update.putString(key, ConfigJson.encode(LabSettings(finish)))
        }
        update.apply()
    }

    companion object {
        fun read(prefs: SharedPreferences) = HomeGlassPreferences(
            theme = GlassTheme.entries.firstOrNull { it.name == prefs.getString("glass_theme", null) } ?: GlassTheme.CUSTOM,
            search = prefs.getBoolean("glass_search", true), index = prefs.getBoolean("glass_index", true),
            action = prefs.getBoolean("glass_action", true), floating = prefs.getBoolean("glass_floating", true),
            dynamic = prefs.getBoolean("glass_dynamic", false), haptics = prefs.getBoolean("gesture_haptics", true),
            reducedMotion = prefs.getBoolean("gesture_reduce_motion", false),
            finishes = GlassPart.entries.mapNotNull { part ->
                val json = prefs.getString("glass_material_" + part.name, null) ?: return@mapNotNull null
                runCatching { part to ConfigJson.decode(json).config }.getOrNull()
            }.toMap(),
        )
    }
}
