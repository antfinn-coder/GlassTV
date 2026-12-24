package com.glasstv.launcher

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.glasstv.launcher.databinding.ActivityCompanionBinding
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class CompanionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionBinding
    private var isIndonesian = false
    private var isScanning = false
    private var radarAnimator: ObjectAnimator? = null

    private var activeTvIp: String = ""
    private var activeTvPort: Int = 5555
    private var activeTvModel: String = ""
    private var activeInstalledSet: Set<String> = emptySet()
    private val packageCheckboxes = mutableListOf<CheckBox>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCompanionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val lastIp = DebloatPresets.loadHistory(this).firstOrNull()?.ipAddress
        if (!lastIp.isNullOrEmpty()) {
            binding.inputTvIp.setText(lastIp)
        }

        binding.btnToggleLang.setOnClickListener {
            isIndonesian = !isIndonesian
            applyLanguage()
            renderHistory()
        }

        binding.btnCleanTv.setOnClickListener { openWizardStep(1) }
        binding.btnWizardBack.setOnClickListener { closeWizardToHome() }
        binding.btnPictureGuide.setOnClickListener { showSevenStepGuide() }
        binding.cardUsbBanner.setOnClickListener { showSevenStepGuide() }
        binding.btnManagePackages.setOnClickListener { showCustomPackageManagerDialog() }
        binding.btnPreviewTvHome.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra("FORCE_TV_MODE", true)
            }
            startActivity(intent)
        }

        binding.btnScanNetwork.setOnClickListener { scanLocalNetwork() }
        binding.btnConnectTv.setOnClickListener {
            val ip = binding.inputTvIp.text.toString().trim()
            val port = binding.inputTvPort.text.toString().trim().toIntOrNull() ?: 5555
            if (ip.isEmpty()) {
                Toast.makeText(
                    this,
                    if (isIndonesian) "Masukkan alamat IP TV terlebih dahulu" else "Please enter TV IP address",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                connectAndInspectTv(ip, port)
            }
        }

        binding.spinnerBrandPreset.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            DebloatPresets.PRESET_NAMES
        )
        binding.spinnerBrandPreset.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (activeInstalledSet.isNotEmpty()) {
                    populatePackageChecklist(position)
                }
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        binding.btnStartCleanWizard.setOnClickListener { executeSelectedCleaning() }
        binding.btnFinishWizard.setOnClickListener { closeWizardToHome() }

        applyLanguage()
        renderHistory()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (binding.wizardContainer.visibility == View.VISIBLE) {
            closeWizardToHome()
        } else {
            super.onBackPressed()
        }
    }

    private fun openWizardStep(step: Int) {
        binding.homeScrollView.visibility = View.GONE
        binding.wizardContainer.visibility = View.VISIBLE
        binding.btnWizardBack.visibility = View.VISIBLE

        binding.stepConnectScroll.visibility = if (step == 1) View.VISIBLE else View.GONE
        binding.stepChooseScroll.visibility = if (step == 2) View.VISIBLE else View.GONE
        binding.stepCleanScroll.visibility = if (step == 3) View.VISIBLE else View.GONE
        binding.stepHomeScroll.visibility = if (step == 4) View.VISIBLE else View.GONE

        val activeBar = Color.parseColor("#06B6D4")
        val inactiveBar = Color.parseColor("#1E2E47")
        val activeTxt = Color.parseColor("#F8FAFC")
        val inactiveTxt = Color.parseColor("#64748B")

        binding.barStep1.setBackgroundColor(if (step >= 1) activeBar else inactiveBar)
        binding.barStep2.setBackgroundColor(if (step >= 2) activeBar else inactiveBar)
        binding.barStep3.setBackgroundColor(if (step >= 3) activeBar else inactiveBar)
        binding.barStep4.setBackgroundColor(if (step >= 4) activeBar else inactiveBar)

        binding.lblStep1.setTextColor(if (step >= 1) activeTxt else inactiveTxt)
        binding.lblStep2.setTextColor(if (step >= 2) activeTxt else inactiveTxt)
        binding.lblStep3.setTextColor(if (step >= 3) activeTxt else inactiveTxt)
        binding.lblStep4.setTextColor(if (step >= 4) activeTxt else inactiveTxt)
    }

    private fun closeWizardToHome() {
        stopRadarPulse()
        binding.wizardContainer.visibility = View.GONE
        binding.btnWizardBack.visibility = View.GONE
        binding.homeScrollView.visibility = View.VISIBLE
        renderHistory()
    }

    private fun startRadarPulse() {
        radarAnimator?.cancel()
        radarAnimator = ObjectAnimator.ofFloat(binding.radarOuterRing, "alpha", 1f, 0.35f, 1f).apply {
            duration = 1100L
            repeatCount = ValueAnimator.INFINITE
            start()
        }
    }

    private fun stopRadarPulse() {
        radarAnimator?.cancel()
        binding.radarOuterRing.alpha = 1f
    }

    private fun getLocalWifiIpv4(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                val addrs = intf.inetAddresses
                for (addr in addrs) {
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            return ip
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }
    
    private fun scanLocalNetwork() {
        if (isScanning) return
        val localIp = getLocalWifiIpv4()
        if (localIp == null) {
            Toast.makeText(
                this,
                if (isIndonesian) "Hubungkan HP ke Wi-Fi terlebih dahulu" else "Please connect your phone to Wi-Fi first",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        val port = binding.inputTvPort.text.toString().trim().toIntOrNull() ?: 5555
        val subnet = localIp.substringBeforeLast(".") + "."
        isScanning = true
        startRadarPulse()

        binding.discoveredTvsContainer.removeAllViews()
        binding.txtScanStatus.visibility = View.VISIBLE
        binding.txtScanStatus.text = if (isIndonesian) {
            "Memindai jaringan $subnet* pada port $port..."
        } else {
            "Scanning $subnet* on port $port..."
        }
        binding.txtScanNetwork.text = if (isIndonesian) "Memindai..." else "Scanning..."

        thread {
            val foundIps = mutableListOf<String>()
            val pool = Executors.newFixedThreadPool(48)

            for (i in 1..254) {
                val candidate = "$subnet$i"
                if (candidate == localIp) continue
                pool.execute {
                    try {
                        Socket().use { s ->
                            s.connect(InetSocketAddress(candidate, port), 350)
                        }
                        synchronized(foundIps) {
                            foundIps.add(candidate)
                        }
                        runOnUiThread {
                            addDiscoveredTvCard(candidate, port)
                        }
                    } catch (_: Exception) {
                    }
                }
            }

            pool.shutdown()
            pool.awaitTermination(8, TimeUnit.SECONDS)

            runOnUiThread {
                isScanning = false
                stopRadarPulse()
                binding.txtScanNetwork.text = if (isIndonesian) "Pindai jaringan" else "Scan the network"
                if (foundIps.isEmpty()) {
                    binding.txtScanStatus.text = if (isIndonesian) {
                        "Tidak ada TV terdeteksi otomatis. Pastikan USB debugging aktif di TV atau masukkan IP secara manual di bawah."
                    } else {
                        "No TV found automatically. Ensure USB debugging is ON or enter TV IP manually below."
                    }
                } else {
                    binding.txtScanStatus.text = if (isIndonesian) {
                        "Ditemukan ${foundIps.size} perangkat TV! Ketuk untuk menghubungkan:"
                    } else {
                        "Found ${foundIps.size} TV device(s)! Tap to connect:"
                    }
                    if (binding.inputTvIp.text.isNullOrBlank()) {
                        binding.inputTvIp.setText(foundIps.first())
                    }
                }
            }
        }
    }

    private fun addDiscoveredTvCard(ip: String, port: Int) {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundResource(R.drawable.bg_frost_info)
            setPadding(36, 28, 36, 28)
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            lp.bottomMargin = 16
            layoutParams = lp
            isClickable = true
            isFocusable = true
        }

        val infoText = TextView(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text = "📺  Android TV • $ip:$port"
            setTextColor(Color.parseColor("#F8FAFC"))
            textSize = 14f
        }

        val actionText = TextView(this).apply {
            text = if (isIndonesian) "Pilih →" else "Connect →"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 13f
        }

        card.addView(infoText)
        card.addView(actionText)
        card.setOnClickListener {
            binding.inputTvIp.setText(ip)
            binding.inputTvPort.setText(port.toString())
            connectAndInspectTv(ip, port)
        }
        binding.discoveredTvsContainer.addView(card)
    }

    private fun connectAndInspectTv(ip: String, port: Int) {
        binding.btnConnectTv.isEnabled = false
        binding.btnConnectTv.text = if (isIndonesian) "Menghubungkan..." else "Connecting..."

        thread {
            try {
                val adb = AdbClient(this)
                val outputs = adb.executeShellCommands(
                    host = ip,
                    commands = listOf(
                        "getprop ro.product.manufacturer",
                        "getprop ro.product.model",
                        "pm list packages"
                    ),
                    port = port
                ) { msg ->
                    runOnUiThread { binding.btnConnectTv.text = msg }
                }

                val mfg = outputs[0].second.replaceFirstChar { it.uppercase() }
                val model = outputs[1].second
                activeTvModel = listOf(mfg, model).filter { it.isNotBlank() }.joinToString(" ")
                    .ifBlank { "Android TV ($ip)" }
                activeTvIp = ip
                activeTvPort = port
                activeInstalledSet = outputs[2].second
                    .lines()
                    .map { it.removePrefix("package:").trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()

                runOnUiThread {
                    binding.btnConnectTv.isEnabled = true
                    binding.btnConnectTv.text = if (isIndonesian) "Hubungkan" else "Connect"
                    binding.txtConnectedTvInfo.text = "Connected: $activeTvModel ($ip:$port)"

                    val hasGlassTv = activeInstalledSet.contains("com.glasstv.launcher")
                    binding.chkCleanHomeWizard.isChecked = hasGlassTv
                    binding.chkCleanHomeWizard.text = if (hasGlassTv) {
                        if (isIndonesian) "Kunci Glass TV sebagai layar utama bersih" else "Lock Glass TV as default Clean Home"
                    } else {
                        if (isIndonesian) "Kunci Glass TV sebagai Home (Instal APK Glass TV di TV dulu)" else "Lock Glass TV as Home (Install Glass TV APK on TV first)"
                    }

                    populatePackageChecklist(binding.spinnerBrandPreset.selectedItemPosition)
                    openWizardStep(2)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.btnConnectTv.isEnabled = true
                    binding.btnConnectTv.text = if (isIndonesian) "Hubungkan" else "Connect"
                    AlertDialog.Builder(this)
                        .setTitle(if (isIndonesian) "Gagal Terhubung" else "Connection Failed")
                        .setMessage("Error: ${e.message}\n\nPastikan USB debugging aktif di TV dan ketuk Allow pada layar TV.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }
    
    private fun populatePackageChecklist(presetIndex: Int) {
        binding.packagesChecklistContainer.removeAllViews()
        packageCheckboxes.clear()

        val targets = DebloatPresets.buildTargetPackages(
            presetIndex = presetIndex,
            installedPackages = activeInstalledSet,
            includeLauncherSwitch = binding.chkCleanHomeWizard.isChecked
        )

        binding.txtDetectedCount.text = if (isIndonesian) {
            "Paket iklan & bawaan terdeteksi (${targets.size}):"
        } else {
            "Detected ad & bloat packages (${targets.size}):"
        }

        if (targets.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = if (isIndonesian) {
                    "Tidak ada paket bloatware baru yang perlu dinonaktifkan."
                } else {
                    "No active ad/bloat packages found for this preset."
                }
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 13f
            }
            binding.packagesChecklistContainer.addView(emptyTv)
            return
        }

        for (pkg in targets) {
            val cb = CheckBox(this).apply {
                text = pkg
                isChecked = true
                setTextColor(Color.parseColor("#E2E8F0"))
                textSize = 13f
            }
            packageCheckboxes.add(cb)
            binding.packagesChecklistContainer.addView(cb)
        }
    }

    private fun executeSelectedCleaning() {
        val selectedPkgs = packageCheckboxes.filter { it.isChecked }.map { it.text.toString() }
        val enableCleanHome = binding.chkCleanHomeWizard.isChecked &&
            activeInstalledSet.contains("com.glasstv.launcher")

        openWizardStep(3)
        binding.cleaningLogText.text = "Connected to $activeTvModel ($activeTvIp:$activeTvPort)\n"

        thread {
            try {
                val cmds = mutableListOf<String>()
                for (pkg in selectedPkgs) {
                    cmds.add("pm disable-user --user 0 $pkg")
                }
                if (enableCleanHome) {
                    cmds.add("cmd package set-home-activity com.glasstv.launcher/.MainActivity")
                    cmds.add("input keyevent KEYCODE_HOME")
                }

                val disabledSuccess = mutableListOf<String>()
                if (cmds.isNotEmpty()) {
                    val results = AdbClient(this).executeShellCommands(
                        host = activeTvIp,
                        commands = cmds,
                        port = activeTvPort
                    ) { cmd ->
                        runOnUiThread {
                            binding.cleaningLogText.append("→ $cmd\n")
                        }
                    }
                    for ((cmd, out) in results) {
                        if (cmd.startsWith("pm disable-user") && out.contains("disabled", ignoreCase = true)) {
                            disabledSuccess.add(cmd.substringAfterLast(" "))
                        }
                    }
                }

                val timestamp = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
                DebloatPresets.saveRecord(
                    this,
                    CleanedTvRecord(
                        id = UUID.randomUUID().toString(),
                        modelName = activeTvModel,
                        ipAddress = activeTvIp,
                        cleanedAt = timestamp,
                        cleanHomeActive = enableCleanHome,
                        disabledPackages = disabledSuccess
                    )
                )

                runOnUiThread {
                    binding.txtDoneSummary.text = if (isIndonesian) {
                        "$activeTvModel berhasil dibersihkan!\n${disabledSuccess.size} paket iklan/bloatware dinonaktifkan."
                    } else {
                        "$activeTvModel has been cleaned!\n${disabledSuccess.size} ad & bloatware packages disabled."
                    }
                    openWizardStep(4)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    binding.cleaningLogText.append("\nERROR: ${e.message}")
                }
            }
        }
    }

    private fun applyLanguage() {
        if (isIndonesian) {
            binding.btnToggleLang.text = "🌐 ID"
            binding.txtHeroTitle.text = "Layar TV jernih,\nbebas iklan"
            binding.txtHeroDesc.text =
                "Pindai Wi-Fi atau masukkan IP TV untuk mematikan iklan bawaan dan bloatware, lalu kunci Glass TV sebagai beranda bersih."
            binding.txtBtnCleanTv.text = "Bersihkan TV"
            binding.txtWarnTitle.text = "Pertama: aktifkan USB debugging di TV"
            binding.txtWarnDesc.text =
                "Cukup sekali (~1 menit): Setelan → Tentang → tekan Build 7 kali → aktifkan USB debugging."
            binding.btnPictureGuide.text = "📖  Panduan pengaturan (7 langkah)"
            binding.txtWarnFootnote.text =
                "Khusus Android TV & Google TV. Samsung (Tizen) dan LG (webOS) tidak didukung."
            binding.txtCleanedTvsHeader.text = "TV yang Dibersihkan"
            binding.txtNoCleanedTvs.text =
                "Belum ada TV yang dibersihkan. Ketuk 'Bersihkan TV' di atas untuk mulai."
            binding.txtToolsTitle.text = "Alat & Diagnostik Glass TV"
            binding.btnManagePackages.text = "⚙️  Kelola Paket Aplikasi TV (ADB)"
            binding.btnPreviewTvHome.text = "🖥️  Pratinjau Layar Utama Glass TV"

            binding.lblStep1.text = "Hubungkan"
            binding.lblStep2.text = "Pilih"
            binding.lblStep3.text = "Bersihkan"
            binding.lblStep4.text = "Beranda"
            binding.txtBannerTitle.text = "Apakah USB debugging sudah aktif?"
            binding.txtBannerDesc.text = "Tanpa ini aplikasi tidak bisa terhubung. Ketuk untuk panduan 7 langkah."
            binding.txtFindTvTitle.text = "Temukan TV"
            binding.txtFindTvSubtitle.text = "HP dan TV di Wi-Fi yang sama, USB debugging aktif."
            binding.txtScanNetwork.text = "Pindai jaringan"
            binding.txtManualIpHeader.text = "Masukkan IP manual"
            binding.btnConnectTv.text = "Hubungkan"
            binding.txtTvIpHelper.text = "IP TV: Setelan → Jaringan → jaringan saat ini."
        } else {
            binding.btnToggleLang.text = "🌐 EN"
            binding.txtHeroTitle.text = "Crystal-clear TV,\nzero ads"
            binding.txtHeroDesc.text =
                "Scan your Wi-Fi or enter your TV IP to switch off factory ads and bloatware, then lock in Glass TV as your clean Home."
            binding.txtBtnCleanTv.text = "Clean a TV"
            binding.txtWarnTitle.text = "First: enable USB debugging on TV"
            binding.txtWarnDesc.text =
                "Required once (~1 minute): Settings → About → press Build 7 times → turn on USB debugging."
            binding.btnPictureGuide.text = "📖  Setup guide (7 steps)"
            binding.txtWarnFootnote.text =
                "For Android TV & Google TV only. Samsung (Tizen) and LG (webOS) are not supported."
            binding.txtCleanedTvsHeader.text = "Cleaned TVs"
            binding.txtNoCleanedTvs.text =
                "No cleaned TVs yet. Tap 'Clean a TV' above to start."
            binding.txtToolsTitle.text = "Glass TV Suite & Diagnostics"
            binding.btnManagePackages.text = "⚙️  Custom Package Manager (ADB)"
            binding.btnPreviewTvHome.text = "🖥️  Preview Glass TV Launcher UI"

            binding.lblStep1.text = "Connect"
            binding.lblStep2.text = "Choose"
            binding.lblStep3.text = "Clean"
            binding.lblStep4.text = "Home"
            binding.txtBannerTitle.text = "Is USB debugging on?"
            binding.txtBannerDesc.text = "Without it the app can't connect. Tap for the 7-step guide."
            binding.txtFindTvTitle.text = "Find the TV"
            binding.txtFindTvSubtitle.text = "Phone and TV on the same Wi-Fi, USB debugging on."
            binding.txtScanNetwork.text = "Scan the network"
            binding.txtManualIpHeader.text = "Enter IP manually"
            binding.btnConnectTv.text = "Connect"
            binding.txtTvIpHelper.text = "TV IP: Settings → Network → current network."
        }
    }
    
    private fun renderHistory() {
        val records = DebloatPresets.loadHistory(this)
        binding.cleanedTvsContainer.removeAllViews()
        binding.txtNoCleanedTvs.visibility = if (records.isEmpty()) View.VISIBLE else View.GONE

        val inflater = LayoutInflater.from(this)
        for (rec in records) {
            val row = inflater.inflate(R.layout.item_cleaned_tv, binding.cleanedTvsContainer, false)
            row.findViewById<TextView>(R.id.txtTvModel).text = rec.modelName
            row.findViewById<TextView>(R.id.txtTvIpDate).text = "${rec.ipAddress} · ${rec.cleanedAt}"
            val homeTag = if (rec.cleanHomeActive) "Clean Home" else "Debloated"
            row.findViewById<TextView>(R.id.txtTvStats).text =
                "${rec.disabledPackages.size} disabled · $homeTag"
            row.findViewById<TextView>(R.id.txtRestoreLabel).text =
                if (isIndonesian) "Pulihkan" else "Restore"

            row.findViewById<View>(R.id.btnRestoreTv).setOnClickListener {
                confirmAndRestore(rec)
            }
            binding.cleanedTvsContainer.addView(row)
        }
    }

    private fun confirmAndRestore(record: CleanedTvRecord) {
        AlertDialog.Builder(this)
            .setTitle("Restore ${record.modelName}?")
            .setMessage(
                if (isIndonesian) {
                    "Mengaktifkan kembali ${record.disabledPackages.size} paket bawaan dan mengembalikan beranda asli TV (${record.ipAddress})."
                } else {
                    "Re-enable ${record.disabledPackages.size} disabled packages and restore the stock TV Home screen on ${record.ipAddress}."
                }
            )
            .setPositiveButton(if (isIndonesian) "Pulihkan" else "Restore") { _, _ ->
                runRestoreTask(record)
            }
            .setNegativeButton(if (isIndonesian) "Batal" else "Cancel", null)
            .show()
    }

    private fun runRestoreTask(record: CleanedTvRecord) {
        val progressDialog = AlertDialog.Builder(this)
            .setTitle("Restoring ${record.modelName}...")
            .setMessage("Re-enabling stock packages via Wi-Fi ADB...")
            .setCancelable(false)
            .show()

        thread {
            try {
                val cmds = mutableListOf<String>()
                for (pkg in record.disabledPackages) {
                    cmds.add("pm enable $pkg")
                }
                cmds.add("pm enable com.google.android.apps.tv.launcherx")
                cmds.add("pm enable com.google.android.tvlauncher")
                cmds.add("cmd package set-home-activity com.google.android.apps.tv.launcherx/.ui.HomeActivity")
                cmds.add("input keyevent KEYCODE_HOME")

                AdbClient(this).executeShellCommands(record.ipAddress, cmds)
                DebloatPresets.removeRecord(this, record.id)

                runOnUiThread {
                    progressDialog.dismiss()
                    renderHistory()
                    Toast.makeText(this, "Restored ${record.modelName}!", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressDialog.dismiss()
                    Toast.makeText(this, "Restore error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showCustomPackageManagerDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 28, 52, 16)
        }
        val ipInput = EditText(this).apply {
            hint = "TV IP Address (e.g. 192.168.0.184)"
            inputType = InputType.TYPE_CLASS_PHONE
            val lastIp = DebloatPresets.loadHistory(this@CompanionActivity).firstOrNull()?.ipAddress
            if (!lastIp.isNullOrEmpty()) setText(lastIp)
        }
        val pkgInput = EditText(this).apply {
            hint = "Package name (e.g. com.tcl.appmarket2)"
        }
        layout.addView(ipInput)
        layout.addView(pkgInput)

        AlertDialog.Builder(this)
            .setTitle("Custom ADB Package Control")
            .setView(layout)
            .setPositiveButton("Disable Package") { _, _ ->
                runSinglePackageCommand(ipInput.text.toString().trim(), pkgInput.text.toString().trim(), disable = true)
            }
            .setNeutralButton("Enable Package") { _, _ ->
                runSinglePackageCommand(ipInput.text.toString().trim(), pkgInput.text.toString().trim(), disable = false)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun runSinglePackageCommand(ip: String, pkg: String, disable: Boolean) {
        if (ip.isEmpty() || pkg.isEmpty()) return
        thread {
            try {
                val cmd = if (disable) "pm disable-user --user 0 $pkg" else "pm enable $pkg"
                val res = AdbClient(this).executeShellCommands(ip, listOf(cmd))
                runOnUiThread {
                    Toast.makeText(this, res.firstOrNull()?.second ?: "Done", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun showSevenStepGuide() {
        val steps = if (isIndonesian) {
            arrayOf(
                "1. Buka Setelan (ikon roda gigi di pojok kanan atas TV).",
                "2. Pilih Preferensi Perangkat (Device Preferences) atau Sistem (System).",
                "3. Buka menu Tentang (About).",
                "4. Gulir ke Build (OS Build), lalu tekan OK 7 kali sampai muncul 'Anda sekarang adalah pengembang'.",
                "5. Tekan Back satu kali lalu masuk ke Opsi Developer (Developer options).",
                "6. Aktifkan sakelar USB debugging (dan Network debugging jika ada).",
                "7. Cek IP Wi-Fi TV di Setelan → Jaringan, lalu tekan 'Scan the network' atau isi manual."
            )
        } else {
            arrayOf(
                "1. Open Settings (gear icon at top right of your TV).",
                "2. Select Device Preferences (or System on newer Google TV).",
                "3. Open About.",
                "4. Scroll to Build and press OK 7 times until 'You are now a developer!' appears.",
                "5. Press Back once and open Developer options.",
                "6. Switch ON USB debugging (and Wireless/Network debugging if shown).",
                "7. Check TV IP under Settings → Network, then tap 'Scan the network' or enter it manually."
            )
        }

        AlertDialog.Builder(this)
            .setTitle(if (isIndonesian) "Panduan 7 Langkah USB Debugging" else "7-Step USB Debugging Guide")
            .setItems(steps, null)
            .setPositiveButton(if (isIndonesian) "Mengerti" else "Got it", null)
            .show()
    }
}
