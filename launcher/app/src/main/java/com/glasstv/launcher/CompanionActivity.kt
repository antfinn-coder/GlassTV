package com.glasstv.launcher

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.glasstv.launcher.databinding.ActivityCompanionBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.concurrent.thread

class CompanionActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCompanionBinding
    private var isIndonesian = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCompanionBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnToggleLang.setOnClickListener {
            isIndonesian = !isIndonesian
            applyLanguage()
            renderHistory()
        }

        binding.btnCleanTv.setOnClickListener { showCleanTvDialog() }
        binding.btnPictureGuide.setOnClickListener { showSevenStepGuide() }
        binding.btnManagePackages.setOnClickListener { showCustomPackageManagerDialog() }
        binding.btnPreviewTvHome.setOnClickListener {
            val intent = Intent(this, MainActivity::class.java).apply {
                putExtra("FORCE_TV_MODE", true)
            }
            startActivity(intent)
        }

        applyLanguage()
        renderHistory()
    }

    private fun applyLanguage() {
        if (isIndonesian) {
            binding.btnToggleLang.text = "🌐 ID"
            binding.txtHeroTitle.text = "Bebas iklan\ndi layar TV"
            binding.txtHeroDesc.text =
                "Hubungkan ke TV lewat Wi-Fi, matikan iklan bawaan dan aplikasi sampah, lalu aktifkan beranda bersih. Ingin kembali seperti semula? Tekan Restore."
            binding.txtBtnCleanTv.text = "Bersihkan TV"
            binding.txtWarnTitle.text = "Pertama: aktifkan mode pengembang di TV"
            binding.txtWarnDesc.text =
                "Aplikasi tidak bisa menjangkau TV tanpa ini. Cukup sekali sekitar 1 menit: Setelan → Tentang → tekan Build 7 kali → aktifkan USB debugging."
            binding.btnPictureGuide.text = "📖  Panduan gambar (7 langkah)"
            binding.txtWarnFootnote.text =
                "Khusus Android TV / Google TV. Samsung (Tizen) dan LG (webOS) tidak didukung."
            binding.txtCleanedTvsHeader.text = "TV yang Dibersihkan"
            binding.txtNoCleanedTvs.text =
                "Belum ada TV yang dibersihkan. Ketuk 'Bersihkan TV' di atas untuk mulai."
            binding.txtToolsTitle.text = "Alat & Pengaturan Glass TV"
            binding.btnManagePackages.text = "⚙️  Kelola Paket Aplikasi TV (ADB)"
            binding.btnPreviewTvHome.text = "🖥️  Pratinjau Layar Utama Glass TV"
        } else {
            binding.btnToggleLang.text = "🌐 EN"
            binding.txtHeroTitle.text = "No more\nTV ads"
            binding.txtHeroDesc.text =
                "Connect to the TV over Wi-Fi, switch off the maker's ads and junk apps, then give it a clean Home. Want it back? Press Restore."
            binding.txtBtnCleanTv.text = "Clean a TV"
            binding.txtWarnTitle.text = "First: turn on developer mode on the TV"
            binding.txtWarnDesc.text =
                "The app can't reach the TV without this. One time, about a minute: Settings → About → press Build 7 times → turn on USB debugging."
            binding.btnPictureGuide.text = "📖  Picture guide (7 steps)"
            binding.txtWarnFootnote.text =
                "Android TV / Google TV only. Samsung (Tizen) and LG (webOS) are not supported."
            binding.txtCleanedTvsHeader.text = "Cleaned TVs"
            binding.txtNoCleanedTvs.text =
                "No cleaned TVs yet. Tap 'Clean a TV' above to start."
            binding.txtToolsTitle.text = "Glass TV Suite & Tools"
            binding.btnManagePackages.text = "⚙️  Custom Package Manager (ADB)"
            binding.btnPreviewTvHome.text = "🖥️  Preview Glass TV Launcher UI"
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

    private fun showCleanTvDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(52, 32, 52, 16)
        }

        val ipInput = EditText(this).apply {
            hint = "TV IP Address (e.g. 192.168.0.184)"
            inputType = InputType.TYPE_CLASS_PHONE
            val lastIp = DebloatPresets.loadHistory(this@CompanionActivity).firstOrNull()?.ipAddress
            if (!lastIp.isNullOrEmpty()) setText(lastIp)
        }
        layout.addView(ipInput)

        val presetSpinner = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@CompanionActivity,
                android.R.layout.simple_spinner_dropdown_item,
                DebloatPresets.PRESET_NAMES
            )
        }
        layout.addView(presetSpinner)

        val chkCleanHome = CheckBox(this).apply {
            text = if (isIndonesian) {
                "Aktifkan Glass TV sebagai layar utama bersih"
            } else {
                "Set Glass TV as Clean Home launcher"
            }
            isChecked = true
        }
        layout.addView(chkCleanHome)

        AlertDialog.Builder(this)
            .setTitle(if (isIndonesian) "Hubungkan & Bersihkan TV" else "Connect & Clean a TV")
            .setMessage(
                if (isIndonesian) {
                    "Pastikan HP dan TV terhubung ke Wi-Fi yang sama, lalu ketuk Allow pada layar TV saat muncul izin debugging."
                } else {
                    "Make sure Phone and TV are on the same Wi-Fi, then tap Allow on the TV debugging popup."
                }
            )
            .setView(layout)
            .setPositiveButton(if (isIndonesian) "Mulai Bersihkan" else "Start Cleaning") { _, _ ->
                val ip = ipInput.text.toString().trim()
                if (ip.isEmpty()) {
                    Toast.makeText(this, "Please enter TV IP address", Toast.LENGTH_SHORT).show()
                } else {
                    runDebloatTask(ip, presetSpinner.selectedItemPosition, chkCleanHome.isChecked)
                }
            }
            .setNegativeButton(if (isIndonesian) "Batal" else "Cancel", null)
            .show()
    }

    private fun runDebloatTask(ip: String, presetIndex: Int, enableCleanHome: Boolean) {
        val statusText = TextView(this).apply {
            setPadding(52, 36, 52, 36)
            text = "Connecting to $ip:5555..."
            textSize = 14f
        }
        val progressDialog = AlertDialog.Builder(this)
            .setTitle(if (isIndonesian) "Membersihkan TV..." else "Cleaning TV...")
            .setView(statusText)
            .setCancelable(false)
            .show()

        thread {
            try {
                val adb = AdbClient(this)
                val infoOutputs = adb.executeShellCommands(
                    ip,
                    listOf(
                        "getprop ro.product.manufacturer",
                        "getprop ro.product.model",
                        "pm list packages"
                    )
                ) { msg ->
                    runOnUiThread { statusText.text = msg }
                }

                val mfg = infoOutputs[0].second.replaceFirstChar { it.uppercase() }
                val model = infoOutputs[1].second
                val fullModelName = listOf(mfg, model).filter { it.isNotBlank() }.joinToString(" ")
                    .ifBlank { "Android TV ($ip)" }

                val installedSet = infoOutputs[2].second
                    .lines()
                    .map { it.removePrefix("package:").trim() }
                    .filter { it.isNotEmpty() }
                    .toSet()

                val hasGlassTv = installedSet.contains("com.glasstv.launcher")
                val effectiveCleanHome = enableCleanHome && hasGlassTv

                val targets = DebloatPresets.buildTargetPackages(
                    presetIndex = presetIndex,
                    installedPackages = installedSet,
                    includeLauncherSwitch = effectiveCleanHome
                )

                val cmds = mutableListOf<String>()
                for (pkg in targets) {
                    cmds.add("pm disable-user --user 0 $pkg")
                }
                if (effectiveCleanHome) {
                    cmds.add("cmd package set-home-activity com.glasstv.launcher/.MainActivity")
                    cmds.add("input keyevent KEYCODE_HOME")
                }

                val disabledSuccess = mutableListOf<String>()
                if (cmds.isNotEmpty()) {
                    val execResults = adb.executeShellCommands(ip, cmds) { step ->
                        runOnUiThread { statusText.text = "Running: $step" }
                    }
                    for ((cmd, out) in execResults) {
                        if (cmd.startsWith("pm disable-user") && out.contains("disabled", ignoreCase = true)) {
                            disabledSuccess.add(cmd.substringAfterLast(" "))
                        }
                    }
                }

                val timestamp = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
                val record = CleanedTvRecord(
                    id = UUID.randomUUID().toString(),
                    modelName = fullModelName,
                    ipAddress = ip,
                    cleanedAt = timestamp,
                    cleanHomeActive = effectiveCleanHome,
                    disabledPackages = disabledSuccess
                )
                DebloatPresets.saveRecord(this, record)

                runOnUiThread {
                    progressDialog.dismiss()
                    renderHistory()
                    val note = if (enableCleanHome && !hasGlassTv) {
                        "\n(Note: Install Glass TV APK on the TV first to activate Clean Home.)"
                    } else {
                        ""
                    }
                    AlertDialog.Builder(this)
                        .setTitle(if (isIndonesian) "TV Berhasil Dibersihkan!" else "TV Cleaned Successfully!")
                        .setMessage(
                            "Device: $fullModelName\nDisabled packages: ${disabledSuccess.size}$note"
                        )
                        .setPositiveButton("OK", null)
                        .show()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    progressDialog.dismiss()
                    AlertDialog.Builder(this)
                        .setTitle(if (isIndonesian) "Gagal Terhubung ke TV" else "Connection Failed")
                        .setMessage(
                            "Error: ${e.message}\n\nMake sure USB Debugging is enabled on the TV and both devices are on the same Wi-Fi."
                        )
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }

    private fun confirmAndRestore(record: CleanedTvRecord) {
        AlertDialog.Builder(this)
            .setTitle("Restore ${record.modelName}?")
            .setMessage(
                if (isIndonesian) {
                    "Mengaktifkan kembali ${record.disabledPackages.size} paket bawaan dan mengembalikan layar utama asli TV (${record.ipAddress})."
                } else {
                    "This will re-enable ${record.disabledPackages.size} disabled packages and restore the stock TV Home screen on ${record.ipAddress}."
                }
            )
            .setPositiveButton(if (isIndonesian) "Pulihkan Sekarang" else "Restore Now") { _, _ ->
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
                val adb = AdbClient(this)
                val cmds = mutableListOf<String>()
                for (pkg in record.disabledPackages) {
                    cmds.add("pm enable $pkg")
                }
                cmds.add("pm enable com.google.android.apps.tv.launcherx")
                cmds.add("pm enable com.google.android.tvlauncher")
                cmds.add("cmd package set-home-activity com.google.android.apps.tv.launcherx/.ui.HomeActivity")
                cmds.add("input keyevent KEYCODE_HOME")

                adb.executeShellCommands(record.ipAddress, cmds)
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
                "Langkah 1: Nyalakan TV dan buka menu Setelan (ikon roda gigi di pojok kanan atas).",
                "Langkah 2: Pilih Preferensi Perangkat (Device Preferences) atau Sistem (System).",
                "Langkah 3: Buka menu Tentang (About).",
                "Langkah 4: Gulir ke bawah ke bagian Build (OS Build), lalu tekan tombol OK di remote sebanyak 7 kali sampai muncul tulisan 'Anda sekarang adalah pengembang'.",
                "Langkah 5: Tekan Back satu kali, lalu masuk ke menu Opsi Developer (Developer options).",
                "Langkah 6: Aktifkan sakelar USB debugging (dan Network debugging jika ada).",
                "Langkah 7: Cek alamat IP Wi-Fi TV di Setelan → Jaringan, masukkan IP tersebut ke Glass TV di HP, lalu tekan Allow pada pop-up di layar TV."
            )
        } else {
            arrayOf(
                "Step 1: Turn on your TV and open Settings (gear icon at the top right).",
                "Step 2: Select Device Preferences (or System on newer Google TV).",
                "Step 3: Open About.",
                "Step 4: Scroll down to Build, then press OK on your remote 7 times until 'You are now a developer!' appears.",
                "Step 5: Press Back once and open Developer options.",
                "Step 6: Switch ON USB debugging (and Wireless/Network debugging if shown).",
                "Step 7: Check your TV's Wi-Fi IP under Settings → Network, enter it in Glass TV on your phone, and tap Allow on the TV popup."
            )
        }

        AlertDialog.Builder(this)
            .setTitle(if (isIndonesian) "Panduan 7 Langkah Mode Pengembang" else "7-Step Developer Mode Guide")
            .setItems(steps, null)
            .setPositiveButton(if (isIndonesian) "Mengerti" else "Got it", null)
            .show()
    }
}
