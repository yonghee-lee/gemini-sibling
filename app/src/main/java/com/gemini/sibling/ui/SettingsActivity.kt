package com.gemini.sibling.ui

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.gemini.sibling.GeminiSiblingApp
import com.gemini.sibling.databinding.ActivitySettingsBinding
import com.gemini.sibling.service.EngineService

/**
 * Settings activity for configuring the Gemini engine.
 */
class SettingsActivity : AppCompatActivity() {
    
    private lateinit var binding: ActivitySettingsBinding
    private lateinit var app: GeminiSiblingApp
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        app = application as GeminiSiblingApp
        
        loadSettings()
        setupListeners()
    }
    
    override fun onPause() {
        super.onPause()
        saveSettings()
    }
    
    private fun loadSettings() {
        val prefs = app.getAppPrefs()
        
        binding.switchAutoStart.isChecked = prefs.getBoolean(
            GeminiSiblingApp.PREF_AUTO_START, 
            GeminiSiblingApp.DEFAULT_AUTO_START
        )
        
        binding.switchYoloMode.isChecked = prefs.getBoolean(
            GeminiSiblingApp.PREF_YOLO_MODE, 
            GeminiSiblingApp.DEFAULT_YOLO_MODE
        )
        
        binding.editEnginePort.setText(
            prefs.getInt(GeminiSiblingApp.PREF_ENGINE_PORT, GeminiSiblingApp.DEFAULT_ENGINE_PORT).toString()
        )
        
        binding.spinnerLogLevel.setSelection(
            prefs.getInt(GeminiSiblingApp.PREF_LOG_LEVEL, GeminiSiblingApp.DEFAULT_LOG_LEVEL)
        )
    }
    
    private fun saveSettings() {
        val prefs = app.getAppPrefs().edit()
        
        prefs.putBoolean(GeminiSiblingApp.PREF_AUTO_START, binding.switchAutoStart.isChecked)
        prefs.putBoolean(GeminiSiblingApp.PREF_YOLO_MODE, binding.switchYoloMode.isChecked)
        
        val port = binding.editEnginePort.text.toString().toIntOrNull() ?: GeminiSiblingApp.DEFAULT_ENGINE_PORT
        prefs.putInt(GeminiSiblingApp.PREF_ENGINE_PORT, port)
        
        prefs.putInt(GeminiSiblingApp.PREF_LOG_LEVEL, binding.spinnerLogLevel.selectedItemPosition)
        
        prefs.apply()
    }
    
    private fun setupListeners() {
        binding.btnStartEngine.setOnClickListener {
            saveSettings()
            EngineService.start(this)
            Toast.makeText(this, "Engine start requested", Toast.LENGTH_SHORT).show()
        }
        
        binding.btnStopEngine.setOnClickListener {
            saveSettings()
            EngineService.stop(this)
            Toast.makeText(this, "Engine stop requested", Toast.LENGTH_SHORT).show()
        }
        
        // Warn about YOLO mode
        binding.switchYoloMode.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                Toast.makeText(
                    this, 
                    "⚠️ YOLO mode enabled - actions will execute without confirmation!", 
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
