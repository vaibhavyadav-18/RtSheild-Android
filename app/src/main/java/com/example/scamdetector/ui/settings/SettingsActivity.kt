package com.example.scamdetector.ui.settings

import android.os.Bundle
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.scamdetector.R
import com.example.scamdetector.RtShieldApp
import com.example.scamdetector.data.repository.ScanRepository
import com.example.scamdetector.detection.ml.ModelVersionManager
import com.example.scamdetector.ui.privacy.PrivacyActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Settings screen for RtShield.
 * Allows configuration of detection sensitivity, alert preferences, and data management.
 */
class SettingsActivity : AppCompatActivity() {

    private val prefs by lazy { RtShieldApp.getInstance().preferences }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        setupToolbar()
        setupSensitivity()
        setupDetectionMode()
        setupAlerts()
        setupData()
        setupModelInfo()
        setupAbout()
    }

    private fun setupToolbar() {
        findViewById<ImageView>(R.id.btnBack).setOnClickListener { finish() }
    }

    private fun setupSensitivity() {
        val seekBar = findViewById<SeekBar>(R.id.seekSensitivity)
        val tvSensValue = findViewById<TextView>(R.id.tvSensitivityValue)

        val labels = arrayOf("Low", "Normal", "High", "Aggressive")
        seekBar.max = 3
        seekBar.progress = prefs.sensitivityLevel
        tvSensValue.text = labels[prefs.sensitivityLevel]

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvSensValue.text = labels[progress]
                prefs.sensitivityLevel = progress
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun setupDetectionMode() {
        val rgMode = findViewById<RadioGroup>(R.id.rgDetectionMode)
        val rbCallOnly = findViewById<RadioButton>(R.id.rbCallOnly)
        val rbAlwaysOn = findViewById<RadioButton>(R.id.rbAlwaysOn)

        if (prefs.detectionMode == "call_only") rbCallOnly.isChecked = true
        else rbAlwaysOn.isChecked = true

        rgMode.setOnCheckedChangeListener { _, checkedId ->
            prefs.detectionMode = if (checkedId == R.id.rbCallOnly) "call_only" else "always_on"
        }
    }

    private fun setupAlerts() {
        val switchSound = findViewById<Switch>(R.id.switchSound)
        val switchVibration = findViewById<Switch>(R.id.switchVibration)
        val seekAutoDismiss = findViewById<SeekBar>(R.id.seekAutoDismiss)
        val tvAutoDismiss = findViewById<TextView>(R.id.tvAutoDismissValue)

        switchSound.isChecked = prefs.soundEnabled
        switchSound.setOnCheckedChangeListener { _, checked -> prefs.soundEnabled = checked }

        switchVibration.isChecked = prefs.vibrationEnabled
        switchVibration.setOnCheckedChangeListener { _, checked -> prefs.vibrationEnabled = checked }

        val dismissOptions = intArrayOf(10, 15, 30, 0)
        val dismissLabels = arrayOf("10s", "15s", "30s", "Never")
        val currentIdx = dismissOptions.indexOf(prefs.autoDismissSeconds).coerceAtLeast(0)
        seekAutoDismiss.max = 3
        seekAutoDismiss.progress = currentIdx
        tvAutoDismiss.text = dismissLabels[currentIdx]

        seekAutoDismiss.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                tvAutoDismiss.text = dismissLabels[progress]
                prefs.autoDismissSeconds = dismissOptions[progress]
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })
    }

    private fun setupData() {
        findViewById<Button>(R.id.btnClearHistory).setOnClickListener {
            AlertDialog.Builder(this)
                .setTitle("Clear History")
                .setMessage("Delete all scan records? This cannot be undone.")
                .setPositiveButton("Clear") { _, _ ->
                    val repo = ScanRepository(RtShieldApp.getInstance().database.scanHistoryDao())
                    CoroutineScope(Dispatchers.IO).launch {
                        repo.clearHistory()
                    }
                    Toast.makeText(this, "History cleared", Toast.LENGTH_SHORT).show()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
    }

    private fun setupModelInfo() {
        val mvm = ModelVersionManager(this)
        findViewById<TextView>(R.id.tvModelInfo).text =
            "${mvm.modelInfo.modelName} v${mvm.modelInfo.version}\n" +
            "Input length: ${mvm.modelInfo.inputLength} tokens\n" +
            mvm.modelInfo.description
    }

    private fun setupAbout() {
        try {
            val pInfo = packageManager.getPackageInfo(packageName, 0)
            findViewById<TextView>(R.id.tvAppVersion).text = "v${pInfo.versionName}"
        } catch (_: Exception) {}

        findViewById<TextView>(R.id.tvPrivacyPolicy).setOnClickListener {
            startActivity(android.content.Intent(this, PrivacyActivity::class.java))
        }
    }
}
