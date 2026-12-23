package com.glasstv.launcher

import android.content.Context
import android.graphics.Color
import android.os.Environment
import org.json.JSONObject
import java.io.File

data class ThemeConfig(
    val themeName: String = "Obsidian Glass",
    val backgroundColor: Int = Color.parseColor("#050608"),
    val defaultGlowColor: Int = Color.parseColor("#38BDF8"),
    val dockSize: Int = 5,
    val gridColumns: Int = 5,
    val showStats: Boolean = false,
    val screensaverTimeoutSec: Int = 180,
    val wallpaperPath: String? = null,
    val pinnedPackages: MutableList<String> = mutableListOf(),
    val hiddenPackages: MutableSet<String> = mutableSetOf()
) {
    companion object {
        private const val PREFS_NAME = "glass_tv_prefs"

        fun load(context: Context): ThemeConfig {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedPinned = prefs.getString("pinned_packages", null)
            val savedHidden = prefs.getStringSet("hidden_packages", emptySet()) ?: emptySet()

            val externalConfig = File(Environment.getExternalStorageDirectory(), "GlassTV/config.json")
            var themeName = "Obsidian Glass"
            var bgColor = Color.parseColor("#050608")
            var glowColor = Color.parseColor("#38BDF8")
            var dockSize = 5
            var gridColumns = 5
            var showStats = false
            var timeoutSec = 180
            var wallpaperPath: String? = null
            val pinned = mutableListOf<String>()
            val hidden = savedHidden.toMutableSet()

            if (externalConfig.exists()) {
                try {
                    val json = JSONObject(externalConfig.readText())
                    themeName = json.optString("theme_name", themeName)
                    bgColor = parseHex(json.optString("background_color", "#050608"), bgColor)
                    glowColor = parseHex(json.optString("default_glow_color", "#38BDF8"), glowColor)
                    dockSize = json.optInt("dock_size", 5).coerceIn(3, 7)
                    gridColumns = json.optInt("grid_columns", 5).coerceIn(3, 7)
                    showStats = json.optBoolean("show_stats", false)
                    timeoutSec = json.optInt("screensaver_timeout_sec", 180).coerceAtLeast(30)
                    wallpaperPath = json.optString("wallpaper_path", "").takeIf { it.isNotEmpty() }

                    val jsonPinned = json.optJSONArray("pinned_packages")
                    if (jsonPinned != null && savedPinned == null) {
                        for (i in 0 until jsonPinned.length()) {
                            pinned.add(jsonPinned.getString(i))
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (savedPinned != null) {
                pinned.clear()
                savedPinned.split(",").filter { it.isNotBlank() }.forEach { pinned.add(it) }
            }

            return ThemeConfig(
                themeName = themeName,
                backgroundColor = bgColor,
                defaultGlowColor = glowColor,
                dockSize = dockSize,
                gridColumns = gridColumns,
                showStats = showStats,
                screensaverTimeoutSec = timeoutSec,
                wallpaperPath = wallpaperPath,
                pinnedPackages = pinned,
                hiddenPackages = hidden
            )
        }

        fun saveUserCustomization(context: Context, config: ThemeConfig) {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putString("pinned_packages", config.pinnedPackages.joinToString(","))
                .putStringSet("hidden_packages", config.hiddenPackages)
                .apply()
        }

        private fun parseHex(hex: String, fallback: Int): Int {
            return try {
                Color.parseColor(hex)
            } catch (_: Exception) {
                fallback
            }
        }
    }
}
