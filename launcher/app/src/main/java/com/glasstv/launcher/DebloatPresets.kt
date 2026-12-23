package com.glasstv.launcher

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CleanedTvRecord(
    val id: String,
    val modelName: String,
    val ipAddress: String,
    val cleanedAt: String,
    val cleanHomeActive: Boolean,
    val disabledPackages: List<String>
)

object DebloatPresets {

    val PRESET_NAMES = listOf(
        "Smart Auto-Detect (All Brands)",
        "Google TV / Android TV Stock",
        "TCL Android TV",
        "Xiaomi / Mi TV",
        "Changhong / Coocaa / Skyworth / Polytron",
        "Sony Bravia TV"
    )

    private val COMMON_GOOGLE_BLOAT = listOf(
        "com.google.android.apps.tv.launcherx",
        "com.google.android.tvlauncher",
        "com.google.android.tvrecommendations",
        "com.google.android.tv.bugreportsender",
        "com.google.android.feedback",
        "com.google.android.partnersetup",
        "com.google.android.videos",
        "com.google.android.music"
    )

    private val BRAND_EXTRAS = mapOf(
        "TCL" to listOf(
            "com.tcl.bi", "com.tcl.messagebox", "com.tcl.partnercustomizer",
            "com.tcl.appmarket2", "com.tcl.gamecenter", "com.tcl.usercenter",
            "com.tcl.overseas.live"
        ),
        "XIAOMI" to listOf(
            "com.mitv.tvhome.atv", "com.xiaomi.mitv.advertise",
            "com.xiaomi.mitv.updateservice", "com.xiaomi.mitv.appstore",
            "com.mitv.videoplayer"
        ),
        "CHANGHONG" to listOf(
            "com.skyworth.homepage.global", "com.coocaa.appstore",
            "com.coocaa.activeid", "com.skyworth.lafite.srtnj.speechserver",
            "com.changhong.tvos.launcher", "com.changhong.appstore"
        ),
        "SONY" to listOf(
            "com.sony.dtv.demomode", "com.sony.dtv.interactivetvutil",
            "com.sony.dtv.osat.video", "com.sony.dtv.scif.tv.service",
            "com.sony.dtv.smarthelp"
        )
    )

    private val SAFE_BLOAT_KEYWORDS = listOf(
        "adservice", "advertise", "analytics", "telemetry", "tracker",
        "recommendation", "sponsor", "promo", "gamecenter",
        "bugreport", "feedback", "sogou", "partnercustomizer"
    )

    private val PROTECTED_KEYWORDS = listOf(
        "bluetooth", "wifi", "network", "input", "hdmi", "settings",
        "chromecast", "mediashell", "gms", "gsf", "vending", "webview",
        "audio", "display", "systemui", "keychain", "glasstv"
    )

    fun buildTargetPackages(
        presetIndex: Int,
        installedPackages: Set<String>,
        includeLauncherSwitch: Boolean
    ): List<String> {
        val candidates = LinkedHashSet<String>()
        candidates.addAll(COMMON_GOOGLE_BLOAT)

        when (presetIndex) {
            0 -> {
                BRAND_EXTRAS.values.forEach { candidates.addAll(it) }
                for (pkg in installedPackages) {
                    val low = pkg.lowercase()
                    if (PROTECTED_KEYWORDS.none { low.contains(it) } &&
                        SAFE_BLOAT_KEYWORDS.any { low.contains(it) }
                    ) {
                        candidates.add(pkg)
                    }
                }
            }
            2 -> candidates.addAll(BRAND_EXTRAS["TCL"].orEmpty())
            3 -> candidates.addAll(BRAND_EXTRAS["XIAOMI"].orEmpty())
            4 -> candidates.addAll(BRAND_EXTRAS["CHANGHONG"].orEmpty())
            5 -> candidates.addAll(BRAND_EXTRAS["SONY"].orEmpty())
        }

        if (!includeLauncherSwitch) {
            candidates.remove("com.google.android.apps.tv.launcherx")
            candidates.remove("com.google.android.tvlauncher")
            candidates.remove("com.mitv.tvhome.atv")
            candidates.remove("com.skyworth.homepage.global")
            candidates.remove("com.changhong.tvos.launcher")
        }

        return candidates.filter { installedPackages.contains(it) }
    }

    private const val PREFS_HISTORY = "glasstv_cleaned_history"

    fun loadHistory(context: Context): MutableList<CleanedTvRecord> {
        val raw = context.getSharedPreferences(PREFS_HISTORY, Context.MODE_PRIVATE)
            .getString("records", "[]") ?: "[]"
        val list = mutableListOf<CleanedTvRecord>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val pkgsArr = obj.optJSONArray("disabledPackages") ?: JSONArray()
                val pkgs = mutableListOf<String>()
                for (j in 0 until pkgsArr.length()) {
                    pkgs.add(pkgsArr.getString(j))
                }
                list.add(
                    CleanedTvRecord(
                        id = obj.optString("id"),
                        modelName = obj.optString("modelName"),
                        ipAddress = obj.optString("ipAddress"),
                        cleanedAt = obj.optString("cleanedAt"),
                        cleanHomeActive = obj.optBoolean("cleanHomeActive", true),
                        disabledPackages = pkgs
                    )
                )
            }
        } catch (_: Exception) {
        }
        return list
    }

    fun saveRecord(context: Context, record: CleanedTvRecord) {
        val list = loadHistory(context)
        list.removeAll { it.ipAddress == record.ipAddress }
        list.add(0, record)
        persistList(context, list)
    }

    fun removeRecord(context: Context, id: String) {
        val list = loadHistory(context)
        list.removeAll { it.id == id }
        persistList(context, list)
    }

    private fun persistList(context: Context, list: List<CleanedTvRecord>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("modelName", item.modelName)
            obj.put("ipAddress", item.ipAddress)
            obj.put("cleanedAt", item.cleanedAt)
            obj.put("cleanHomeActive", item.cleanHomeActive)
            val pkgsArr = JSONArray()
            item.disabledPackages.forEach { pkgsArr.put(it) }
            obj.put("disabledPackages", pkgsArr)
            arr.put(obj)
        }
        context.getSharedPreferences(PREFS_HISTORY, Context.MODE_PRIVATE)
            .edit()
            .putString("records", arr.toString())
            .apply()
    }
}
