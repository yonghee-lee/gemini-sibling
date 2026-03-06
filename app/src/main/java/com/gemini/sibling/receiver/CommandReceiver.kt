package com.gemini.sibling.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.gemini.sibling.GeminiSiblingApp
import com.gemini.sibling.network.EngineClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Receiver for external app commands.
 * Allows other apps to send commands to the Gemini engine.
 * 
 * Usage:
 * Intent intent = new Intent("com.gemini.sibling.ACTION_RUN_COMMAND");
 * intent.putExtra("command", "your command here");
 * intent.putExtra("mode", "chat"); // chat, codegen, or build
 * sendBroadcast(intent);
 */
class CommandReceiver : BroadcastReceiver() {
    
    companion object {
        private const val TAG = "CommandReceiver"
        const val ACTION_RUN_COMMAND = "com.gemini.sibling.ACTION_RUN_COMMAND"
        const val EXTRA_COMMAND = "command"
        const val EXTRA_MODE = "mode"
        const val EXTRA_WORKSPACE_ID = "workspaceId"
    }
    
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_RUN_COMMAND) return
        
        val command = intent.getStringExtra(EXTRA_COMMAND)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: "chat"
        val workspaceId = intent.getStringExtra(EXTRA_WORKSPACE_ID) ?: "default"
        
        if (command.isNullOrBlank()) {
            Log.w(TAG, "Received command intent with empty command")
            return
        }
        
        Log.d(TAG, "Received command: $command (mode: $mode)")
        
        val app = context.applicationContext as? GeminiSiblingApp ?: return
        val engineClient = EngineClient(port = app.getEnginePort())
        
        // Execute command asynchronously
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val engineMode = when (mode.lowercase()) {
                    "codegen" -> EngineClient.Mode.CODEGEN
                    "build" -> EngineClient.Mode.BUILD
                    else -> EngineClient.Mode.CHAT
                }
                
                val result = engineClient.runSimple(engineMode, command, workspaceId)
                
                result.onSuccess { response ->
                    Log.d(TAG, "Command executed successfully: ${response.take(100)}")
                    // Optionally broadcast result back
                    broadcastResult(context, true, response)
                }
                
                result.onFailure { error ->
                    Log.e(TAG, "Command execution failed", error)
                    broadcastResult(context, false, error.message ?: "Unknown error")
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "Error executing command", e)
                broadcastResult(context, false, e.message ?: "Unknown error")
            } finally {
                engineClient.close()
            }
        }
    }
    
    private fun broadcastResult(context: Context, success: Boolean, message: String) {
        val resultIntent = Intent("com.gemini.sibling.COMMAND_RESULT").apply {
            putExtra("success", success)
            putExtra("message", message)
        }
        context.sendBroadcast(resultIntent)
    }
}
