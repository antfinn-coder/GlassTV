package com.glasstv.launcher

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.app.AlertDialog
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.glasstv.launcher.databinding.ActivityMainBinding
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.random.Random

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var config: ThemeConfig
    private var allApps: List<AppInfo> = emptyList()
    private var currentGlowColor: Int = Color.parseColor("#38BDF8")

    private val handler = Handler(Looper.getMainLooper())
    private var isGridExpanded = false
    private var idleSeconds = 0

    private val tickerRunnable = object : Runnable {
        override fun run() {
            updateClockAndStats()
            idleSeconds++
            if (idleSeconds >= config.screensaverTimeoutSec && binding.screensaverOverlay.visibility != View.VISIBLE) {
                showScreensaver()
            } else if (binding.screensaverOverlay.visibility == View.VISIBLE && idleSeconds % 15 == 0) {
                driftScreensaverClock()
            }
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val forceTvMode = intent.getBooleanExtra("FORCE_TV_MODE", false)
        val isHomeIntent = intent.hasCategory(Intent.CATEGORY_HOME)
        val uiModeManager = getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
        val isTvDevice = uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
            packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

        if (!forceTvMode && !isHomeIntent && !isTvDevice) {
            startActivity(Intent(this, CompanionActivity::class.java))
            finish()
            return
        }

        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupTopButtons()
        reloadLauncher()
    }

    override fun onResume() {
        super.onResume()
        if (!::binding.isInitialized) return
        resetIdleTimer()
        reloadLauncher()
        handler.removeCallbacks(tickerRunnable)
        handler.post(tickerRunnable)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(tickerRunnable)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        if (::binding.isInitialized) resetIdleTimer()
    }

    private fun resetIdleTimer() {
        idleSeconds = 0
        if (binding.screensaverOverlay.visibility == View.VISIBLE) {
            binding.screensaverOverlay.visibility = View.GONE
        }
    }

    private fun reloadLauncher() {
        config = ThemeConfig.load(this)
        binding.rootContainer.setBackgroundColor(config.backgroundColor)

        val wpPath = config.wallpaperPath
        if (wpPath != null && File(wpPath).exists()) {
            binding.wallpaperView.setImageBitmap(BitmapFactory.decodeFile(wpPath))
            binding.wallpaperView.visibility = View.VISIBLE
        } else {
            binding.wallpaperView.visibility = View.GONE
        }

        binding.txtSystemStats.visibility = if (config.showStats) View.VISIBLE else View.GONE
        updateNetworkPill()

        allApps = AppRepository.loadLaunchableApps(this, config.hiddenPackages)
        if (config.pinnedPackages.isEmpty() && allApps.isNotEmpty()) {
            allApps.take(config.dockSize).forEach { config.pinnedPackages.add(it.packageName) }
            ThemeConfig.saveUserCustomization(this, config)
        }

        renderDock()
        setupAllAppsGrid()
        updateAmbientGlow(config.defaultGlowColor)
    }

    private fun setupTopButtons() {
        binding.btnInputs.setOnClickListener { showInputsDialog() }
        binding.btnSettings.setOnClickListener {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
        binding.pillNetwork.setOnClickListener {
            startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
        }
        binding.screensaverOverlay.setOnClickListener {
            resetIdleTimer()
        }
    }

    private fun renderDock() {
        binding.dockWrapper.removeAllViews()
        val dockApps = config.pinnedPackages
            .mapNotNull { pkg -> allApps.find { it.packageName == pkg } }
            .take(config.dockSize)
            .ifEmpty { allApps.take(config.dockSize) }

        val inflater = LayoutInflater.from(this)
        dockApps.forEachIndexed { index, app ->
            val tile = inflater.inflate(R.layout.item_app_tile, binding.dockWrapper, false)
            val iconView = tile.findViewById<ImageView>(R.id.imgAppIcon)
            val labelView = tile.findViewById<TextView>(R.id.txtAppLabel)

            iconView.setImageDrawable(app.icon)
            labelView.text = app.label

            tile.setOnFocusChangeListener { v, hasFocus ->
                animateTileFocus(v, hasFocus)
                if (hasFocus) {
                    binding.txtFocusedAppName.text = app.label
                    binding.txtShelfBadge.text = "GLASS TV • PINNED DOCK"
                    updateAmbientGlow(app.dominantColor)
                }
            }

            tile.setOnClickListener { launchApp(app) }
            tile.setOnLongClickListener {
                showAppOptionsDialog(app, isPinned = true)
                true
            }

            binding.dockWrapper.addView(tile)
            if (index == 0) {
                tile.requestFocus()
            }
        }
    }

    private fun setupAllAppsGrid() {
        binding.appsGridRecyclerView.layoutManager = GridLayoutManager(this, config.gridColumns)
        binding.appsGridRecyclerView.adapter = AppGridAdapter(allApps)
    }

    private fun animateTileFocus(view: View, hasFocus: Boolean) {
        val targetScale = if (hasFocus) 1.09f else 1.0f
        view.animate()
            .scaleX(targetScale)
            .scaleY(targetScale)
            .setDuration(170L)
            .start()
    }

    private fun updateAmbientGlow(targetColor: Int) {
        val startColor = currentGlowColor
        val animator = ValueAnimator.ofArgb(startColor, targetColor)
        animator.duration = 360L
        animator.addUpdateListener { anim ->
            val color = anim.animatedValue as Int
            val radial = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(
                    Color.argb(95, Color.red(color), Color.green(color), Color.blue(color)),
                    Color.argb(24, Color.red(color), Color.green(color), Color.blue(color)),
                    Color.TRANSPARENT
                )
            )
            binding.ambientGlowView.background = radial
        }
        animator.start()
        currentGlowColor = targetColor
    }

    private fun launchApp(app: AppInfo) {
        val pm = packageManager
        val launchIntent = pm.getLeanbackLaunchIntentForPackage(app.packageName)
            ?: pm.getLaunchIntentForPackage(app.packageName)
        if (launchIntent != null) {
            startActivity(launchIntent)
        } else {
            Toast.makeText(this, "Cannot launch ${app.label}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun showAppOptionsDialog(app: AppInfo, isPinned: Boolean) {
        val options = mutableListOf<String>()
        if (isPinned) {
            options.add("Remove from Dock")
            options.add("Move Left in Dock")
            options.add("Move Right in Dock")
        } else {
            options.add("Pin to Glass Dock")
        }
        options.add("Hide App from Glass TV")

        AlertDialog.Builder(this)
            .setTitle(app.label)
            .setItems(options.toTypedArray()) { _, which ->
                when (options[which]) {
                    "Pin to Glass Dock" -> {
                        if (!config.pinnedPackages.contains(app.packageName)) {
                            config.pinnedPackages.add(app.packageName)
                        }
                    }
                    "Remove from Dock" -> config.pinnedPackages.remove(app.packageName)
                    "Move Left in Dock" -> {
                        val idx = config.pinnedPackages.indexOf(app.packageName)
                        if (idx > 0) {
                            config.pinnedPackages.removeAt(idx)
                            config.pinnedPackages.add(idx - 1, app.packageName)
                        }
                    }
                    "Move Right in Dock" -> {
                        val idx = config.pinnedPackages.indexOf(app.packageName)
                        if (idx >= 0 && idx < config.pinnedPackages.size - 1) {
                            config.pinnedPackages.removeAt(idx)
                            config.pinnedPackages.add(idx + 1, app.packageName)
                        }
                    }
                    "Hide App from Glass TV" -> {
                        config.pinnedPackages.remove(app.packageName)
                        config.hiddenPackages.add(app.packageName)
                    }
                }
                ThemeConfig.saveUserCustomization(this, config)
                reloadLauncher()
            }
            .show()
    }

    private fun showInputsDialog() {
        val inputItems = mutableListOf<Pair<String, TvInputInfo?>>()
        val tvManager = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
        if (tvManager != null) {
            for (info in tvManager.tvInputList) {
                val label = info.loadLabel(this)?.toString() ?: info.id
                val state = try {
                    when (tvManager.getInputState(info.id)) {
                        TvInputManager.INPUT_STATE_CONNECTED -> " • Connected"
                        TvInputManager.INPUT_STATE_CONNECTED_STANDBY -> " • Standby"
                        else -> ""
                    }
                } catch (_: Exception) {
                    ""
                }
                inputItems.add("$label$state" to info)
            }
        }
        if (inputItems.isEmpty()) {
            inputItems.add("HDMI 1" to null)
            inputItems.add("HDMI 2" to null)
            inputItems.add("HDMI 3" to null)
            inputItems.add("Live TV / AV" to null)
        }

        val labels = inputItems.map { it.first }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.select_input))
            .setItems(labels) { _, idx ->
                val selected = inputItems[idx].second
                if (selected != null) {
                    val intent = Intent(Intent.ACTION_VIEW).apply {
                        putExtra(TvInputInfo.EXTRA_INPUT_ID, selected.id)
                    }
                    try {
                        startActivity(intent)
                    } catch (_: Exception) {
                        Toast.makeText(this, "Switched to ${inputItems[idx].first}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .show()
    }

    @Suppress("DEPRECATION")
    private fun updateNetworkPill() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val status = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val net = cm.activeNetwork
            val caps = cm.getNetworkCapabilities(net)
            when {
                caps == null -> "Offline"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet • Connected"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi • Connected"
                else -> "Online"
            }
        } else {
            val info = cm.activeNetworkInfo
            if (info != null && info.isConnected) "Connected" else "Offline"
        }
        binding.pillNetwork.text = status
    }

    private fun updateClockAndStats() {
        val now = Date()
        val timeStr = SimpleDateFormat("HH:mm", Locale.getDefault()).format(now)
        val dateStr = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val greeting = when (hour) {
            in 5..11 -> "Good Morning"
            in 12..17 -> "Good Afternoon"
            else -> "Good Evening"
        }
        binding.txtClock.text = timeStr
        binding.txtScreensaverTime.text = timeStr
        binding.txtDateGreeting.text = "$greeting • $dateStr"

        if (config.showStats) {
            val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            val freeRamMb = memInfo.availMem / (1024 * 1024)

            val statFs = StatFs(Environment.getDataDirectory().path)
            val freeStorageGb = (statFs.availableBlocksLong * statFs.blockSizeLong) / (1024.0 * 1024.0 * 1024.0)
            binding.txtSystemStats.text = String.format(
                Locale.US,
                "Theme: %s • Free RAM: %d MB • Free Storage: %.1f GB",
                config.themeName,
                freeRamMb,
                freeStorageGb
            )
        }
    }

    private fun showScreensaver() {
        binding.screensaverOverlay.visibility = View.VISIBLE
        driftScreensaverClock()
    }

    private fun driftScreensaverClock() {
        val dx = Random.nextInt(-180, 180).toFloat()
        val dy = Random.nextInt(-90, 90).toFloat()
        binding.screensaverClockBox.animate()
            .translationX(dx)
            .translationY(dy)
            .setDuration(2400L)
            .start()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!::binding.isInitialized) return super.dispatchKeyEvent(event)
        resetIdleTimer()
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && !isGridExpanded) {
                isGridExpanded = true
                binding.appsGridRecyclerView.visibility = View.VISIBLE
                binding.appsGridRecyclerView.requestFocus()
                return true
            } else if (event.keyCode == KeyEvent.KEYCODE_BACK && isGridExpanded) {
                isGridExpanded = false
                binding.appsGridRecyclerView.visibility = View.GONE
                binding.dockWrapper.getChildAt(0)?.requestFocus()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    inner class AppGridAdapter(private val items: List<AppInfo>) :
        RecyclerView.Adapter<AppGridAdapter.Holder>() {

        inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val icon: ImageView = view.findViewById(R.id.imgAppIcon)
            val label: TextView = view.findViewById(R.id.txtAppLabel)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_app_tile, parent, false)
            return Holder(v)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = items[position]
            holder.icon.setImageDrawable(app.icon)
            holder.label.text = app.label

            holder.itemView.setOnFocusChangeListener { v, hasFocus ->
                animateTileFocus(v, hasFocus)
                if (hasFocus) {
                    binding.txtFocusedAppName.text = app.label
                    binding.txtShelfBadge.text = "GLASS TV • APP LIBRARY"
                    updateAmbientGlow(app.dominantColor)
                }
            }
            holder.itemView.setOnClickListener { launchApp(app) }
            holder.itemView.setOnLongClickListener {
                val pinned = config.pinnedPackages.contains(app.packageName)
                showAppOptionsDialog(app, isPinned = pinned)
                true
            }
        }

        override fun getItemCount(): Int = items.size
    }
}
