package com.gemini.sibling

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Log

/**
 * Main Application class for Gemini Sibling.
 * Handles app-wide initialization and notification channel creation.
 */
class GeminiSiblingApp : Application() {

    companion object {
        const val TAG = "GeminiSibling"
        const val NOTIFICATION_CHANNEL_ID = "engine_service_channel"
        
        // Preferences
        const val PREFS_NAME = "gemini_sibling_prefs"
        const val PREF_AUTO_START = "auto_start"
        const val PREF_YOLO_MODE = "yolo_mode"
        const val PREF_ENGINE_PORT = "engine_port"
        const val PREF_LOG_LEVEL = "log_level"
        const val PREF_GEMINI_API_KEY = "gemini_api_key"
        const val PREF_GEMINI_MODEL = "gemini_model"
        
        // Default values
        const val DEFAULT_ENGINE_PORT = 8765
        const val DEFAULT_YOLO_MODE = false
        const val DEFAULT_AUTO_START = false
        const val DEFAULT_LOG_LEVEL = 1 // INFO
        const val DEFAULT_GEMINI_MODEL = "gemini-3-flash-preview"
        
        private var instance: GeminiSiblingApp? = null
        
        fun getInstance(): GeminiSiblingApp {
            return instance ?: throw IllegalStateException("Application not initialized")
        }
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        
        Log.d(TAG, "GeminiSiblingApp initialized")
        createNotificationChannel()
    }

    /**
     * Creates notification channel for Android O+.
     * On API 25, this is a no-op but included for future compatibility.
     */
    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            
            val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            notificationManager.createNotificationChannel(channel)
        }
    }

    /**
     * Get the files directory for runtime components.
     */
    fun getRuntimeDir(): java.io.File {
        return java.io.File(filesDir, "runtime")
    }

    /**
     * Get the files directory for toolchain components.
     */
    fun getToolchainDir(): java.io.File {
        return java.io.File(filesDir, "toolchain")
    }

    /**
     * Get the workspace directory for generated projects.
     */
    fun getWorkspaceDir(): java.io.File {
        return java.io.File(filesDir, "workspace")
    }

    /**
     * Get shared preferences for app settings.
     */
    fun getAppPrefs() = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Check if YOLO mode is enabled.
     */
    fun isYoloModeEnabled(): Boolean {
        return getAppPrefs().getBoolean(PREF_YOLO_MODE, DEFAULT_YOLO_MODE)
    }

    /**
     * Get configured engine port.
     */
    fun getEnginePort(): Int {
        return getAppPrefs().getInt(PREF_ENGINE_PORT, DEFAULT_ENGINE_PORT)
    }

    /**
     * Check if auto-start is enabled.
     */
    fun isAutoStartEnabled(): Boolean {
        return getAppPrefs().getBoolean(PREF_AUTO_START, DEFAULT_AUTO_START)
    }
}
