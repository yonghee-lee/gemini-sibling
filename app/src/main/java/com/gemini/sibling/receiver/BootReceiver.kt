package com.gemini.sibling.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.gemini.sibling.GeminiSiblingApp
import com.gemini.sibling.service.EngineService

/**
 * Receiver for BOOT_COMPLETED broadcast.
 * Starts the engine service automatically if auto-start is enabled.
 */
class BootReceiver : BroadcastReceiver() {
    
    companion object {
        private const val TAG = "BootReceiver"
    }
    
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            Log.d(TAG, "Boot completed received")
            
            val app = context.applicationContext as? GeminiSiblingApp
            if (app?.isAutoStartEnabled() == true) {
                Log.d(TAG, "Auto-start enabled, starting engine service")
                EngineService.start(context)
            } else {
                Log.d(TAG, "Auto-start disabled, not starting engine")
            }
        }
    }
}
