package com.ram.orais

import android.content.Context
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.material.card.MaterialCardView

class SettingsActivity : AppCompatActivity() {

    private lateinit var captureKeyText: TextView
    private lateinit var lightKeyText: TextView
    private lateinit var switchLongPressRecording: SwitchMaterial
    private lateinit var tvLongPressInfo: TextView

    // Button sensitivity settings
    private lateinit var cardButtonSettings: MaterialCardView
    private lateinit var seekBarDebounce: SeekBar
    private lateinit var tvDebounceValue: TextView
    private lateinit var seekBarLongPressThreshold: SeekBar
    private lateinit var tvLongPressValue: TextView

    // Button pattern configuration
    private lateinit var switchAdvancedMode: SwitchMaterial
    private lateinit var cardAdvancedSettings: MaterialCardView
    private lateinit var etCapturePattern: EditText
    private lateinit var etLightPattern: EditText
    private lateinit var btnResetPatterns: Button
    private lateinit var tvPatternHelp: TextView

    // Button detection test
    private lateinit var cardTestMode: MaterialCardView
    private lateinit var switchTestMode: SwitchMaterial
    private lateinit var tvTestOutput: TextView
    private lateinit var btnClearTestLog: Button

    private var listeningForCapture = false
    private var listeningForLight = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        initializeViews()
        loadSettings()
        setupListeners()
    }

    private fun initializeViews() {
        // Existing views
        captureKeyText = findViewById(R.id.capture_key_text)
        lightKeyText = findViewById(R.id.light_key_text)
        switchLongPressRecording = findViewById(R.id.switchLongPressRecording)
        tvLongPressInfo = findViewById(R.id.tvLongPressInfo)

        // Button sensitivity views
        cardButtonSettings = findViewById(R.id.cardButtonSettings)
        seekBarDebounce = findViewById(R.id.seekBarDebounce)
        tvDebounceValue = findViewById(R.id.tvDebounceValue)
        seekBarLongPressThreshold = findViewById(R.id.seekBarLongPressThreshold)
        tvLongPressValue = findViewById(R.id.tvLongPressValue)

        // Advanced pattern views
        switchAdvancedMode = findViewById(R.id.switchAdvancedMode)
        cardAdvancedSettings = findViewById(R.id.cardAdvancedSettings)
        etCapturePattern = findViewById(R.id.etCapturePattern)
        etLightPattern = findViewById(R.id.etLightPattern)
        btnResetPatterns = findViewById(R.id.btnResetPatterns)
        tvPatternHelp = findViewById(R.id.tvPatternHelp)

        // Test mode views
        cardTestMode = findViewById(R.id.cardTestMode)
        switchTestMode = findViewById(R.id.switchTestMode)
        tvTestOutput = findViewById(R.id.tvTestOutput)
        btnClearTestLog = findViewById(R.id.btnClearTestLog)
    }

    private fun loadSettings() {
        val sharedPrefs = getSharedPreferences("OraiPrefs", Context.MODE_PRIVATE)

        // Load key mappings
        val captureKeyCode = sharedPrefs.getInt("capture_key", KeyEvent.KEYCODE_VOLUME_UP)
        val lightKeyCode = sharedPrefs.getInt("light_key", KeyEvent.KEYCODE_VOLUME_DOWN)
        captureKeyText.text = KeyEvent.keyCodeToString(captureKeyCode)
        lightKeyText.text = KeyEvent.keyCodeToString(lightKeyCode)

        // Load long press setting
        val enableLongPress = sharedPrefs.getBoolean("enable_long_press_recording", false)
        switchLongPressRecording.isChecked = enableLongPress
        updateLongPressInfo()

        // Load button sensitivity
        val debounceMs = sharedPrefs.getInt("button_debounce_ms", 500)
        seekBarDebounce.progress = debounceMs
        tvDebounceValue.text = "${debounceMs}ms"

        val longPressMs = sharedPrefs.getInt("long_press_threshold_ms", 800)
        seekBarLongPressThreshold.progress = longPressMs
        tvLongPressValue.text = "${longPressMs}ms"

        // Load advanced mode
        val advancedMode = sharedPrefs.getBoolean("advanced_mode", false)
        switchAdvancedMode.isChecked = advancedMode
        cardAdvancedSettings.visibility = if (advancedMode) View.VISIBLE else View.GONE

        // Load patterns
        val capturePattern = sharedPrefs.getString("capture_pattern", "") ?: ""
        val lightPattern = sharedPrefs.getString("light_pattern", "") ?: ""
        etCapturePattern.setText(capturePattern)
        etLightPattern.setText(lightPattern)

        // Load test mode
        val testMode = sharedPrefs.getBoolean("test_mode", false)
        switchTestMode.isChecked = testMode
    }

    private fun setupListeners() {
        val sharedPrefs = getSharedPreferences("OraiPrefs", Context.MODE_PRIVATE)

        // Key mapping buttons
        findViewById<Button>(R.id.set_capture_key_button).setOnClickListener {
            listeningForCapture = true
            listeningForLight = false
            Toast.makeText(this, "Press the key for capture", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.set_light_key_button).setOnClickListener {
            listeningForLight = true
            listeningForCapture = false
            Toast.makeText(this, "Press the key for light", Toast.LENGTH_SHORT).show()
        }

        // Long press recording switch
        switchLongPressRecording.setOnCheckedChangeListener { _, isChecked ->
            sharedPrefs.edit().putBoolean("enable_long_press_recording", isChecked).apply()
            updateLongPressInfo()

            val message = if (isChecked) {
                "Long press recording enabled"
            } else {
                "Long press recording disabled"
            }
            Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        }

        // Debounce slider
        seekBarDebounce.max = 2000 // 0-2000ms
        seekBarDebounce.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvDebounceValue.text = "${progress}ms"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekBar?.let {
                    sharedPrefs.edit().putInt("button_debounce_ms", it.progress).apply()
                    Toast.makeText(this@SettingsActivity, "Debounce set to ${it.progress}ms", Toast.LENGTH_SHORT).show()
                }
            }
        })

        // Long press threshold slider
        seekBarLongPressThreshold.max = 3000 // 0-3000ms
        seekBarLongPressThreshold.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvLongPressValue.text = "${progress}ms"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekBar?.let {
                    sharedPrefs.edit().putInt("long_press_threshold_ms", it.progress).apply()
                    Toast.makeText(this@SettingsActivity, "Long press threshold set to ${it.progress}ms", Toast.LENGTH_SHORT).show()
                }
            }
        })

        // Advanced mode switch
        switchAdvancedMode.setOnCheckedChangeListener { _, isChecked ->
            sharedPrefs.edit().putBoolean("advanced_mode", isChecked).apply()
            cardAdvancedSettings.visibility = if (isChecked) View.VISIBLE else View.GONE

            if (isChecked) {
                Toast.makeText(this, "⚠️ Advanced mode enabled. Use with caution!", Toast.LENGTH_LONG).show()
            }
        }

        // Pattern text watchers
        etCapturePattern.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                sharedPrefs.edit().putString("capture_pattern", s.toString()).apply()
            }
        })

        etLightPattern.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                sharedPrefs.edit().putString("light_pattern", s.toString()).apply()
            }
        })

        // Reset patterns button
        btnResetPatterns.setOnClickListener {
            etCapturePattern.setText("")
            etLightPattern.setText("")
            sharedPrefs.edit()
                .putString("capture_pattern", "")
                .putString("light_pattern", "")
                .apply()
            Toast.makeText(this, "Patterns reset to defaults", Toast.LENGTH_SHORT).show()
        }

        // Test mode switch
        switchTestMode.setOnCheckedChangeListener { _, isChecked ->
            sharedPrefs.edit().putBoolean("test_mode", isChecked).apply()

            if (isChecked) {
                Toast.makeText(this, "🔬 Test mode enabled. Button data will be logged.", Toast.LENGTH_LONG).show()
                tvTestOutput.text = "Test mode active. Press camera buttons to see data...\n"
            } else {
                Toast.makeText(this, "Test mode disabled", Toast.LENGTH_SHORT).show()
            }
        }

        // Clear test log button
        btnClearTestLog.setOnClickListener {
            tvTestOutput.text = "Test log cleared.\n"
            Toast.makeText(this, "Test log cleared", Toast.LENGTH_SHORT).show()
        }

        // Help text for patterns
        tvPatternHelp.text = """
            Pattern Format: Hex bytes separated by spaces
            Examples:
            • "01" - First byte equals 0x01
            • "01 00" - First byte 0x01, second 0x00
            • "00 XX" - First byte 0x00, second any value
            
            Leave empty to use automatic detection.
        """.trimIndent()
    }

    private fun updateLongPressInfo() {
        if (switchLongPressRecording.isChecked) {
            tvLongPressInfo.text = """
                📸 Short press = Take photo
                🎥 Long press (hold) = Record video
                ⏹️ Release = Stop recording
            """.trimIndent()
        } else {
            tvLongPressInfo.text = """
                📸 Press = Take photo only
                
                Enable long press to record video by holding the capture button
            """.trimIndent()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (listeningForCapture) {
            val sharedPrefs = getSharedPreferences("OraiPrefs", Context.MODE_PRIVATE)
            val lightKeyCode = sharedPrefs.getInt("light_key", KeyEvent.KEYCODE_VOLUME_DOWN)

            if (keyCode == lightKeyCode) {
                Toast.makeText(this, "Cannot use the same key for both functions!", Toast.LENGTH_LONG).show()
                listeningForCapture = false
                return true
            }

            sharedPrefs.edit().putInt("capture_key", keyCode).apply()
            captureKeyText.text = KeyEvent.keyCodeToString(keyCode)
            listeningForCapture = false
            Toast.makeText(this, "Capture key set to ${KeyEvent.keyCodeToString(keyCode)}", Toast.LENGTH_SHORT).show()
            return true
        }

        if (listeningForLight) {
            val sharedPrefs = getSharedPreferences("OraiPrefs", Context.MODE_PRIVATE)
            val captureKeyCode = sharedPrefs.getInt("capture_key", KeyEvent.KEYCODE_VOLUME_UP)

            if (keyCode == captureKeyCode) {
                Toast.makeText(this, "Cannot use the same key for both functions!", Toast.LENGTH_LONG).show()
                listeningForLight = false
                return true
            }

            sharedPrefs.edit().putInt("light_key", keyCode).apply()
            lightKeyText.text = KeyEvent.keyCodeToString(keyCode)
            listeningForLight = false
            Toast.makeText(this, "Light key set to ${KeyEvent.keyCodeToString(keyCode)}", Toast.LENGTH_SHORT).show()
            return true
        }

        return super.onKeyDown(keyCode, event)
    }

    companion object {
        // Helper function to parse hex pattern string
        fun parsePattern(pattern: String): ByteArray? {
            if (pattern.isBlank()) return null

            try {
                val bytes = pattern.trim().split(" ").mapNotNull { hex ->
                    if (hex.equals("XX", ignoreCase = true)) {
                        null // Wildcard - any value
                    } else {
                        hex.toIntOrNull(16)?.toByte()
                    }
                }
                return bytes.toByteArray()
            } catch (e: Exception) {
                return null
            }
        }

        // Helper function to match pattern with wildcards
        fun matchesPattern(data: ByteArray, pattern: String): Boolean {
            val patternBytes = parsePattern(pattern) ?: return false
            if (data.size < patternBytes.size) return false

            val patternParts = pattern.trim().split(" ")
            for (i in patternParts.indices) {
                if (patternParts[i].equals("XX", ignoreCase = true)) {
                    continue // Wildcard matches anything
                }
                if (i >= data.size || data[i] != patternBytes[i]) {
                    return false
                }
            }
            return true
        }
    }
}