package com.glasstv.launcher

import android.app.ActivityManager
import android.app.AlertDialog
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    data class TvAppInfo(
        val packageName: String,
        val label: String,
        val icon: Drawable,
        val isBanner: Boolean
    )

    data class WallpaperPreset(
        val name: String,
        val colors: IntArray,
        val glowColor: Int
    )

    private val uiHandler = Handler(Looper.getMainLooper())
    private var allApps: List<TvAppInfo> = emptyList()
    private var dockApps: MutableList<TvAppInfo> = mutableListOf()
    private var isAppsGridOpen = false
    private var isScreensaverActive = false

    private var imgWallpaperBack: ImageView? = null
    private var imgWallpaperFront: ImageView? = null
    private var wallpaperDimOverlay: View? = null
    private var txtClock: TextView? = null
    private var txtDateGreeting: TextView? = null
    private var txtSystemStats: TextView? = null
    private var btnWallpaper: TextView? = null
    private var btnInputs: TextView? = null
    private var pillNetwork: TextView? = null
    private var btnSettings: TextView? = null
    private var txtFocusedAppName: TextView? = null
    private var dockWrapper: LinearLayout? = null
    private var appsGridRecyclerView: RecyclerView? = null
    private var screensaverOverlay: FrameLayout? = null
    private var screensaverClockBox: LinearLayout? = null
    private var txtScreensaverTime: TextView? = null
    private var txtScreensaverDate: TextView? = null

    private val prefs by lazy { getSharedPreferences("glasstv_launcher_prefs", Context.MODE_PRIVATE) }

    private val wallpaperPresets = listOf(
        WallpaperPreset("Midnight Glacier", intArrayOf(Color.parseColor("#060A12"), Color.parseColor("#0D1B2E"), Color.parseColor("#070D17")), Color.parseColor("#331D4ED8")),
        WallpaperPreset("Aurora Borealis", intArrayOf(Color.parseColor("#041218"), Color.parseColor("#0B2E36"), Color.parseColor("#081526")), Color.parseColor("#3310B981")),
        WallpaperPreset("Deep Ocean Abyss", intArrayOf(Color.parseColor("#040914"), Color.parseColor("#0A2240"), Color.parseColor("#050C1A")), Color.parseColor("#330284C7")),
        WallpaperPreset("Crimson Sunset Dusk", intArrayOf(Color.parseColor("#14070D"), Color.parseColor("#2B111E"), Color.parseColor("#0D0B14")), Color.parseColor("#33E11D48")),
        WallpaperPreset("Royal Purple Nebula", intArrayOf(Color.parseColor("#0D0717"), Color.parseColor("#21123B"), Color.parseColor("#090814")), Color.parseColor("#338B5CF6")),
        WallpaperPreset("Emerald Forest Mist", intArrayOf(Color.parseColor("#05120E"), Color.parseColor("#0E2920"), Color.parseColor("#060F0D")), Color.parseColor("#33059669")),
        WallpaperPreset("Graphite Studio", intArrayOf(Color.parseColor("#0E1015"), Color.parseColor("#1E222B"), Color.parseColor("#0B0D11")), Color.parseColor("#2664748B")),
        WallpaperPreset("OLED Pure Black", intArrayOf(Color.BLACK, Color.BLACK, Color.BLACK), Color.TRANSPARENT)
    )

    private val timerLabels = arrayOf(
        "Off (Manual Only)",
        "Every 15 Seconds",
        "Every 30 Seconds",
        "Every 1 Minute",
        "Every 5 Minutes",
        "Every 15 Minutes",
        "Every 30 Minutes",
        "Every 1 Hour"
    )

    private val timerIntervalsMs = longArrayOf(
        0L,
        15_000L,
        30_000L,
        60_000L,
        5 * 60_000L,
        15 * 60_000L,
        30 * 60_000L,
        60 * 60_000L
    )

    private val clockRunnable = object : Runnable {
        override fun run() {
            updateClockAndStatus()
            uiHandler.postDelayed(this, 15_000L)
        }
    }

    private val wallpaperTimerRunnable = object : Runnable {
        override fun run() {
            val interval = getWallpaperIntervalMs()
            if (interval > 0L && !isFinishing && !isDestroyed) {
                advanceToNextWallpaper(animate = true)
                uiHandler.postDelayed(this, interval)
            }
        }
    }

    private val screensaverTriggerRunnable = Runnable {
        showScreensaver()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!shouldRunAsTvLauncher(intent)) {
            startActivity(Intent(this, CompanionActivity::class.java))
            finish()
            return
        }

        try {
            setContentView(R.layout.activity_main)
            bindViewsSafely()
            setupTopPills()
            applyWallpaperDimness()
            applySavedWallpaper(animate = false)
            updateClockAndStatus()
            loadInstalledAppsAsync()
            scheduleWallpaperTimer()
            resetScreensaverTimer()
        } catch (e: Exception) {
            showEmergencyFallbackScreen(e.message ?: "Unknown UI error")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        dismissScreensaver()
        if (isAppsGridOpen) {
            toggleAppsGrid(false)
        }
        focusFirstDockItem()
    }

    override fun onResume() {
        super.onResume()
        uiHandler.removeCallbacks(clockRunnable)
        uiHandler.post(clockRunnable)
        scheduleWallpaperTimer()
        resetScreensaverTimer()
    }

    override fun onPause() {
        super.onPause()
        uiHandler.removeCallbacks(clockRunnable)
        uiHandler.removeCallbacks(wallpaperTimerRunnable)
        uiHandler.removeCallbacks(screensaverTriggerRunnable)
    }

    override fun onDestroy() {
        super.onDestroy()
        uiHandler.removeCallbacksAndMessages(null)
    }

    private fun shouldRunAsTvLauncher(launchIntent: Intent?): Boolean {
        if (launchIntent?.getBooleanExtra("FORCE_TV_MODE", false) == true) return true
        if (launchIntent?.hasCategory(Intent.CATEGORY_HOME) == true) return true
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        if (uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION) return true
        if (packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)) return true
        return false
    }

    private fun bindViewsSafely() {
        imgWallpaperBack = findViewById(R.id.imgWallpaperBack)
        imgWallpaperFront = findViewById(R.id.imgWallpaperFront)
        wallpaperDimOverlay = findViewById(R.id.wallpaperDimOverlay)
        txtClock = findViewById(R.id.txtClock)
        txtDateGreeting = findViewById(R.id.txtDateGreeting)
        txtSystemStats = findViewById(R.id.txtSystemStats)
        btnWallpaper = findViewById(R.id.btnWallpaper)
        btnInputs = findViewById(R.id.btnInputs)
        pillNetwork = findViewById(R.id.pillNetwork)
        btnSettings = findViewById(R.id.btnSettings)
        txtFocusedAppName = findViewById(R.id.txtFocusedAppName)
        dockWrapper = findViewById(R.id.dockWrapper)
        appsGridRecyclerView = findViewById(R.id.appsGridRecyclerView)
        screensaverOverlay = findViewById(R.id.screensaverOverlay)
        screensaverClockBox = findViewById(R.id.screensaverClockBox)
        txtScreensaverTime = findViewById(R.id.txtScreensaverTime)
        txtScreensaverDate = findViewById(R.id.txtScreensaverDate)

        appsGridRecyclerView?.apply {
            layoutManager = GridLayoutManager(this@MainActivity, 5)
            setHasFixedSize(false)
        }
    }

    private fun setupTopPills() {
        val pills = listOfNotNull(btnWallpaper, btnInputs, pillNetwork, btnSettings)
        for (pill in pills) {
            pill.isFocusable = true
            pill.isClickable = true
            stylePillView(pill, hasFocus = false)
            pill.setOnFocusChangeListener { v, hasFocus ->
                stylePillView(v, hasFocus)
                if (hasFocus) {
                    v.animate().scaleX(1.06f).scaleY(1.06f).setDuration(130L).start()
                    txtFocusedAppName?.text = (v as? TextView)?.text ?: "Control"
                } else {
                    v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(130L).start()
                }
            }
        }

        btnWallpaper?.setOnClickListener { showWallpaperSettingsDialog() }
        btnInputs?.setOnClickListener { openTvInputsSafe() }
        pillNetwork?.setOnClickListener { openWifiSettingsSafe() }
        btnSettings?.setOnClickListener { openSystemSettingsSafe() }
        btnSettings?.setOnLongClickListener {
            startActivity(Intent(this, CompanionActivity::class.java))
            true
        }
    }

    private fun stylePillView(view: View, hasFocus: Boolean) {
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 40f
            setColor(if (hasFocus) Color.parseColor("#1D3554") else Color.parseColor("#99121D2E"))
            setStroke(
                if (hasFocus) 2 else 0,
                if (hasFocus) Color.parseColor("#38BDF8") else Color.TRANSPARENT
            )
        }
        view.background = bg
    }

    private fun showWallpaperSettingsDialog() {
        val currentIdx = prefs.getInt("wallpaper_index", 0)
        val currentTimerIdx = prefs.getInt("wallpaper_timer_index", 0)
        val currentName = if (currentIdx == -1) {
            "Custom Gallery Image"
        } else {
            wallpaperPresets.getOrElse(currentIdx) { wallpaperPresets[0] }.name
        }

        val menuItems = arrayOf(
            "Next Wallpaper Now",
            "Choose Built-in Theme ($currentName)",
            "Select Image from TV Storage / USB",
            "Auto-Change Timer: ${timerLabels[currentTimerIdx]}",
            "Background Dimness Level"
        )

        AlertDialog.Builder(this)
            .setTitle("Wallpaper & Auto-Timer")
            .setItems(menuItems) { _, which ->
                when (which) {
                    0 -> advanceToNextWallpaper(animate = true)
                    1 -> showBuiltInWallpaperPicker()
                    2 -> openCustomWallpaperPickerSafe()
                    3 -> showWallpaperTimerPicker()
                    4 -> showDimnessPicker()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun showBuiltInWallpaperPicker() {
        val names = wallpaperPresets.map { it.name }.toTypedArray()
        val currentIdx = prefs.getInt("wallpaper_index", 0).coerceIn(0, names.lastIndex)
        AlertDialog.Builder(this)
            .setTitle("Choose Wallpaper Theme")
            .setSingleChoiceItems(names, currentIdx) { dialog, which ->
                prefs.edit()
                    .putInt("wallpaper_index", which)
                    .remove("custom_wallpaper_uri")
                    .apply()
                applySavedWallpaper(animate = true)
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openCustomWallpaperPickerSafe() {
        try {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "image/*"
                addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            @Suppress("DEPRECATION")
            startActivityForResult(intent, 1001)
        } catch (_: Exception) {
            try {
                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    type = "image/*"
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, 1001)
            } catch (_: Exception) {
                Toast.makeText(this, "No file picker available on this TV", Toast.LENGTH_SHORT).show()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1001 && resultCode == RESULT_OK) {
            val uri = data?.data
            if (uri != null) {
                try {
                    contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
                prefs.edit()
                    .putString("custom_wallpaper_uri", uri.toString())
                    .putInt("wallpaper_index", -1)
                    .apply()
                applySavedWallpaper(animate = true)
                Toast.makeText(this, "Custom wallpaper applied", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun showWallpaperTimerPicker() {
        val currentTimerIdx = prefs.getInt("wallpaper_timer_index", 0).coerceIn(0, timerLabels.lastIndex)
        AlertDialog.Builder(this)
            .setTitle("Auto-Change Wallpaper Timer")
            .setSingleChoiceItems(timerLabels, currentTimerIdx) { dialog, which ->
                prefs.edit().putInt("wallpaper_timer_index", which).apply()
                scheduleWallpaperTimer()
                Toast.makeText(this, "Timer: ${timerLabels[which]}", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showDimnessPicker() {
        val options = arrayOf("Low Dim (25%)", "Medium Dim (45%)", "Dark Dim (65%)")
        val alphas = intArrayOf(64, 115, 166)
        val currentAlpha = prefs.getInt("wallpaper_dim_alpha", 102)
        val selected = alphas.indexOfFirst { it == currentAlpha }.let { if (it == -1) 1 else it }

        AlertDialog.Builder(this)
            .setTitle("Background Dimness")
            .setSingleChoiceItems(options, selected) { dialog, which ->
                prefs.edit().putInt("wallpaper_dim_alpha", alphas[which]).apply()
                applyWallpaperDimness()
                dialog.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun applyWallpaperDimness() {
        val alpha = prefs.getInt("wallpaper_dim_alpha", 102)
        wallpaperDimOverlay?.setBackgroundColor(Color.argb(alpha, 5, 9, 17))
    }

    private fun getWallpaperIntervalMs(): Long {
        val idx = prefs.getInt("wallpaper_timer_index", 0).coerceIn(0, timerIntervalsMs.lastIndex)
        return timerIntervalsMs[idx]
    }

    private fun scheduleWallpaperTimer() {
        uiHandler.removeCallbacks(wallpaperTimerRunnable)
        val interval = getWallpaperIntervalMs()
        if (interval > 0L) {
            uiHandler.postDelayed(wallpaperTimerRunnable, interval)
        }
    }

    private fun advanceToNextWallpaper(animate: Boolean) {
        val currentIdx = prefs.getInt("wallpaper_index", 0)
        val nextIdx = if (currentIdx < 0) 0 else (currentIdx + 1) % wallpaperPresets.size
        prefs.edit()
            .putInt("wallpaper_index", nextIdx)
            .remove("custom_wallpaper_uri")
            .apply()
        applySavedWallpaper(animate = animate)
    }

    private fun applySavedWallpaper(animate: Boolean) {
        val front = imgWallpaperFront ?: return
        val back = imgWallpaperBack ?: return
        val customUriStr = prefs.getString("custom_wallpaper_uri", null)

        if (!customUriStr.isNullOrEmpty()) {
            try {
                val uri = Uri.parse(customUriStr)
                if (animate && front.drawable != null) {
                    back.setImageDrawable(front.drawable)
                    front.alpha = 0f
                    front.setImageURI(uri)
                    front.animate().alpha(1f).setDuration(550L).start()
                } else {
                    front.setImageURI(uri)
                    front.alpha = 1f
                }
                return
            } catch (_: Exception) {
            }
        }

        val idx = prefs.getInt("wallpaper_index", 0).coerceIn(0, wallpaperPresets.lastIndex)
        val drawable = buildPresetDrawable(wallpaperPresets[idx])

        if (animate && front.drawable != null) {
            back.setImageDrawable(front.drawable)
            front.alpha = 0f
            front.setImageDrawable(drawable)
            front.animate().alpha(1f).setDuration(550L).start()
        } else {
            front.setImageDrawable(drawable)
            front.alpha = 1f
        }
    }

    private fun buildPresetDrawable(preset: WallpaperPreset): Drawable {
        val base = GradientDrawable(GradientDrawable.Orientation.TL_BR, preset.colors)
        if (preset.glowColor == Color.TRANSPARENT) return base
        val glow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 750f
            setGradientCenter(0.18f, 0.22f)
            colors = intArrayOf(preset.glowColor, Color.TRANSPARENT)
        }
        return LayerDrawable(arrayOf(base, glow))
    }

    private fun updateClockAndStatus() {
        try {
            val now = Date()
            val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
            val dateStr = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.getDefault()).format(now)
            val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val greeting = when {
                hour < 12 -> "Good Morning"
                hour < 18 -> "Good Afternoon"
                else -> "Good Evening"
            }

            txtClock?.text = timeStr
            txtDateGreeting?.text = "$greeting  •  $dateStr"
            txtScreensaverTime?.text = timeStr
            txtScreensaverDate?.text = dateStr

            pillNetwork?.text = getNetworkLabelSafe()
            txtSystemStats?.text = getSystemStatsLabelSafe()
        } catch (_: Exception) {
        }
    }

    private fun getNetworkLabelSafe(): String {
        return try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return "📶 Network"
            val network = cm.activeNetwork ?: return "⚠️ Offline"
            val caps = cm.getNetworkCapabilities(network) ?: return "⚠️ Offline"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "🔌 Ethernet"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "📶 Wi-Fi"
                else -> "🌐 Connected"
            }
        } catch (_: Exception) {
            "📶 Wi-Fi"
        }
    }

    private fun getSystemStatsLabelSafe(): String {
        return try {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am?.getMemoryInfo(memInfo)
            val freeRamGb = memInfo.availMem / (1024.0 * 1024.0 * 1024.0)

            val statFs = StatFs(Environment.getDataDirectory().path)
            val freeStorageGb = (statFs.availableBlocksLong * statFs.blockSizeLong) /
                (1024.0 * 1024.0 * 1024.0)

            String.format(Locale.US, "RAM: %.1f GB free  •  Storage: %.1f GB free", freeRamGb, freeStorageGb)
        } catch (_: Exception) {
            "RAM: -- GB free  •  Storage: -- GB free"
        }
    }

    private fun loadInstalledAppsAsync() {
        thread {
            val loaded = queryAllLaunchableAppsSafe()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                allApps = loaded
                rebuildDockApps()
                appsGridRecyclerView?.adapter = AllAppsGridAdapter(allApps)
                focusFirstDockItem()
            }
        }
    }

    private fun queryAllLaunchableAppsSafe(): List<TvAppInfo> {
        val resultMap = LinkedHashMap<String, TvAppInfo>()
        val pm = packageManager
        val fallbackIcon = ContextCompat.getDrawable(this, R.drawable.ic_launcher)
            ?: ContextCompat.getDrawable(this, android.R.drawable.sym_def_app_icon)!!

        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        )

        for (queryIntent in intents) {
            try {
                val resolves = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.queryIntentActivities(queryIntent, PackageManager.ResolveInfoFlags.of(0L))
                } else {
                    @Suppress("DEPRECATION")
                    pm.queryIntentActivities(queryIntent, 0)
                }

                for (ri in resolves) {
                    val pkg = ri.activityInfo?.packageName ?: continue
                    if (pkg == packageName || resultMap.containsKey(pkg)) continue

                    val label = try {
                        ri.loadLabel(pm)?.toString()?.trim().takeUnless { it.isNullOrEmpty() } ?: pkg
                    } catch (_: Exception) {
                        pkg
                    }

                    val banner = try {
                        ri.activityInfo?.loadBanner(pm)
                    } catch (_: Exception) {
                        null
                    }

                    val icon = banner ?: try {
                        ri.loadIcon(pm)
                    } catch (_: Exception) {
                        null
                    } ?: fallbackIcon

                    resultMap[pkg] = TvAppInfo(
                        packageName = pkg,
                        label = label,
                        icon = icon,
                        isBanner = banner != null
                    )
                }
            } catch (_: Exception) {
            }
        }

        return resultMap.values.sortedBy { it.label.lowercase(Locale.getDefault()) }
    }

    private fun rebuildDockApps() {
        val container = dockWrapper ?: return
        container.removeAllViews()

        val savedOrder = prefs.getString("dock_packages", null)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()

        val appByPkg = allApps.associateBy { it.packageName }
        dockApps.clear()

        if (savedOrder.isNotEmpty()) {
            for (pkg in savedOrder) {
                appByPkg[pkg]?.let { dockApps.add(it) }
            }
        }

        if (dockApps.isEmpty()) {
            val preferredKeywords = listOf(
                "youtube", "netflix", "prime", "disney", "hotstar",
                "vidio", "spotify", "plex", "kodi", "vlc", "vending", "browser", "tv"
            )
            val prioritized = allApps.sortedBy { app ->
                val idx = preferredKeywords.indexOfFirst { kw ->
                    app.packageName.lowercase(Locale.US).contains(kw)
                }
                if (idx == -1) 999 else idx
            }
            dockApps.addAll(prioritized.take(7))
        }

        if (dockApps.isEmpty()) {
            val fallbackIcon = ContextCompat.getDrawable(this, R.drawable.ic_launcher)!!
            dockApps.add(TvAppInfo("android.settings", "System Settings", fallbackIcon, false))
        }

        for ((index, app) in dockApps.withIndex()) {
            container.addView(createDockBannerCard(app, index))
        }

        container.addView(createAllAppsBannerCard())
    }

    private fun createDockBannerCard(app: TvAppInfo, index: Int): View {
        val density = resources.displayMetrics.density
        val bannerWidth = (144 * density).toInt()
        val bannerHeight = (81 * density).toInt()
        val gap = (6 * density).toInt()

        val card = FrameLayout(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(bannerWidth, bannerHeight).apply {
                marginEnd = gap
            }
        }

        populateBannerContent(card, app)
        styleBannerTile(card, focused = false)

        card.setOnFocusChangeListener { v, hasFocus ->
            styleBannerTile(v, focused = hasFocus)
            if (hasFocus) {
                v.animate().scaleX(1.07f).scaleY(1.07f).setDuration(130L).start()
                txtFocusedAppName?.text = app.label
            } else {
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(130L).start()
            }
        }

        card.setOnClickListener { launchAppSafe(app.packageName) }
        card.setOnLongClickListener {
            showDockItemOptionsDialog(app, index)
            true
        }
        card.setOnKeyListener { _, keyCode, event ->
            if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                toggleAppsGrid(true)
                true
            } else {
                false
            }
        }

        return card
    }

    private fun createAllAppsBannerCard(): View {
        val density = resources.displayMetrics.density
        val bannerWidth = (112 * density).toInt()
        val bannerHeight = (81 * density).toInt()

        val card = FrameLayout(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            layoutParams = LinearLayout.LayoutParams(bannerWidth, bannerHeight)
        }

        val iconTxt = TextView(this).apply {
            text = "⊞"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 26f
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        card.addView(iconTxt)
        styleBannerTile(card, focused = false)

        card.setOnFocusChangeListener { v, hasFocus ->
            styleBannerTile(v, focused = hasFocus)
            if (hasFocus) {
                v.animate().scaleX(1.07f).scaleY(1.07f).setDuration(130L).start()
                txtFocusedAppName?.text = if (isAppsGridOpen) "Hide Apps" else "All Apps (${allApps.size})"
            } else {
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(130L).start()
            }
        }

        card.setOnClickListener {
            toggleAppsGrid(!isAppsGridOpen)
            txtFocusedAppName?.text = if (isAppsGridOpen) "All Apps (${allApps.size})" else "Hide Apps"
        }

        return card
    }

    private fun populateBannerContent(container: FrameLayout, app: TvAppInfo) {
        container.removeAllViews()
        val density = resources.displayMetrics.density
        val radiusPx = 12f * density

        container.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
            }
        }
        container.clipToOutline = true

        val lowerPkg = app.packageName.lowercase(Locale.US)
        if (lowerPkg.contains("youtube") && !lowerPkg.contains("music")) {
            container.addView(createCustomYouTubeBannerView())
            return
        }

        val iconView = ImageView(this)
        if (app.isBanner) {
            iconView.setImageDrawable(app.icon)
            iconView.scaleType = ImageView.ScaleType.CENTER_CROP
            iconView.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        } else {
            val iconSize = (42 * density).toInt()
            iconView.setImageDrawable(app.icon)
            iconView.scaleType = ImageView.ScaleType.FIT_CENTER
            iconView.layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
        }
        container.addView(iconView)
    }

    private fun createCustomYouTubeBannerView(): View {
        val density = resources.displayMetrics.density
        val wrapper = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(Color.parseColor("#2A2A2A"), Color.parseColor("#141414"))
            )
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val txtYou = TextView(this).apply {
            text = "You"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setPadding(0, 0, (4 * density).toInt(), 0)
        }

        val txtTube = TextView(this).apply {
            text = "Tube"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            setTypeface(Typeface.DEFAULT_BOLD, Typeface.BOLD)
            setPadding(
                (7 * density).toInt(),
                (2 * density).toInt(),
                (7 * density).toInt(),
                (2 * density).toInt()
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 8f * density
                setColor(Color.parseColor("#FF0000"))
            }
        }

        wrapper.addView(txtYou)
        wrapper.addView(txtTube)
        return wrapper
    }

    private fun styleBannerTile(view: View, focused: Boolean) {
        val density = resources.displayMetrics.density
        val bg = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 12f * density
            setColor(if (focused) Color.parseColor("#1A2E4C") else Color.parseColor("#CC111B2B"))
            if (focused) {
                setStroke((1.5f * density).toInt().coerceAtLeast(2), Color.parseColor("#38BDF8"))
            }
        }
        view.background = bg
        view.elevation = if (focused) 8f * density else 0f
    }

    private fun toggleAppsGrid(open: Boolean) {
        val grid = appsGridRecyclerView ?: return
        isAppsGridOpen = open
        if (open) {
            grid.visibility = View.VISIBLE
            grid.post {
                grid.getChildAt(0)?.requestFocus()
            }
        } else {
            grid.visibility = View.GONE
            focusFirstDockItem()
        }
    }

    private fun focusFirstDockItem() {
        dockWrapper?.post {
            dockWrapper?.getChildAt(0)?.requestFocus()
        }
    }

    private fun showDockItemOptionsDialog(app: TvAppInfo, index: Int) {
        val options = arrayOf(
            "Move Left",
            "Move Right",
            "Remove from Dock",
            "App Info"
        )
        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> if (index > 0) {
                        val item = dockApps.removeAt(index)
                        dockApps.add(index - 1, item)
                        saveDockPackages()
                        rebuildDockApps()
                    }
                    1 -> if (index < dockApps.size - 1) {
                        val item = dockApps.removeAt(index)
                        dockApps.add(index + 1, item)
                        saveDockPackages()
                        rebuildDockApps()
                    }
                    2 -> if (dockApps.size > 1) {
                        dockApps.removeAt(index)
                        saveDockPackages()
                        rebuildDockApps()
                    }
                    3 -> openAppInfoSafe(app.packageName)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveDockPackages() {
        val joined = dockApps.joinToString(",") { it.packageName }
        prefs.edit().putString("dock_packages", joined).apply()
    }

    private fun togglePinToDock(app: TvAppInfo) {
        val exists = dockApps.any { it.packageName == app.packageName }
        if (exists) {
            if (dockApps.size > 1) {
                dockApps.removeAll { it.packageName == app.packageName }
                Toast.makeText(this, "Removed ${app.label} from Dock", Toast.LENGTH_SHORT).show()
            }
        } else {
            dockApps.add(app)
            Toast.makeText(this, "Pinned ${app.label} to Dock", Toast.LENGTH_SHORT).show()
        }
        saveDockPackages()
        rebuildDockApps()
    }

    private fun launchAppSafe(pkg: String) {
        if (pkg == "android.settings") {
            openSystemSettingsSafe()
            return
        }
        try {
            val launchIntent = packageManager.getLeanbackLaunchIntentForPackage(pkg)
                ?: packageManager.getLaunchIntentForPackage(pkg)
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(launchIntent)
            } else {
                Toast.makeText(this, "Cannot launch $pkg", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(this, "Launch error: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openSystemSettingsSafe() {
        try {
            startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            Toast.makeText(this, "Settings unavailable", Toast.LENGTH_SHORT).show()
        }
    }

    private fun openWifiSettingsSafe() {
        try {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            openSystemSettingsSafe()
        }
    }

    private fun openTvInputsSafe() {
        try {
            val tvInputIntent = Intent("android.media.tv.action.SETUP_INPUTS").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tvInputIntent.resolveActivity(packageManager) != null) {
                startActivity(tvInputIntent)
            } else {
                openSystemSettingsSafe()
            }
        } catch (_: Exception) {
            openSystemSettingsSafe()
        }
    }

    private fun openAppInfoSafe(pkg: String) {
        try {
            val infoIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.parse("package:$pkg")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(infoIntent)
        } catch (_: Exception) {
            openSystemSettingsSafe()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        resetScreensaverTimer()
        if (isScreensaverActive) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                dismissScreensaver()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchTouchEvent(ev: MotionEvent?): Boolean {
        resetScreensaverTimer()
        if (isScreensaverActive) {
            dismissScreensaver()
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (isScreensaverActive) {
            dismissScreensaver()
            return
        }
        if (isAppsGridOpen) {
            toggleAppsGrid(false)
            return
        }
        if (intent?.getBooleanExtra("FORCE_TV_MODE", false) == true) {
            super.onBackPressed()
        }
    }

    private fun resetScreensaverTimer() {
        uiHandler.removeCallbacks(screensaverTriggerRunnable)
        uiHandler.postDelayed(screensaverTriggerRunnable, 5 * 60 * 1000L)
    }

    private fun showScreensaver() {
        val overlay = screensaverOverlay ?: return
        isScreensaverActive = true
        updateClockAndStatus()
        overlay.visibility = View.VISIBLE
        screensaverClockBox?.apply {
            translationX = Random.nextInt(-120, 120).toFloat()
            translationY = Random.nextInt(-80, 80).toFloat()
        }
    }

    private fun dismissScreensaver() {
        isScreensaverActive = false
        screensaverOverlay?.visibility = View.GONE
        resetScreensaverTimer()
    }

    private fun showEmergencyFallbackScreen(errorMsg: String) {
        val fallbackLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#070B12"))
            setPadding(48, 48, 48, 48)
        }
        val title = TextView(this).apply {
            text = "Glass TV Safe Mode"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
        }
        val desc = TextView(this).apply {
            text = "Recovered from error: $errorMsg"
            setTextColor(Color.LTGRAY)
            textSize = 14f
        }
        val btn = TextView(this).apply {
            text = "Open TV Settings"
            setTextColor(Color.CYAN)
            textSize = 16f
            isFocusable = true
            setPadding(32, 24, 32, 24)
            setOnClickListener { openSystemSettingsSafe() }
        }
        fallbackLayout.addView(title)
        fallbackLayout.addView(desc)
        fallbackLayout.addView(btn)
        setContentView(fallbackLayout)
    }

    inner class AllAppsGridAdapter(
        private val items: List<TvAppInfo>
    ) : RecyclerView.Adapter<AllAppsGridAdapter.AppViewHolder>() {

        inner class AppViewHolder(val card: FrameLayout) : RecyclerView.ViewHolder(card)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppViewHolder {
            val density = parent.resources.displayMetrics.density
            val gap = (3 * density).toInt()
            val card = FrameLayout(parent.context).apply {
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    (82 * density).toInt()
                ).apply {
                    setMargins(gap, gap, gap, gap)
                }
            }
            styleBannerTile(card, focused = false)
            return AppViewHolder(card)
        }

        override fun onBindViewHolder(holder: AppViewHolder, position: Int) {
            val app = items[position]
            populateBannerContent(holder.card, app)

            holder.card.setOnFocusChangeListener { v, hasFocus ->
                styleBannerTile(v, focused = hasFocus)
                if (hasFocus) {
                    v.animate().scaleX(1.06f).scaleY(1.06f).setDuration(130L).start()
                    txtFocusedAppName?.text = app.label
                } else {
                    v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(130L).start()
                }
            }

            holder.card.setOnClickListener { launchAppSafe(app.packageName) }
            holder.card.setOnLongClickListener {
                togglePinToDock(app)
                true
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
