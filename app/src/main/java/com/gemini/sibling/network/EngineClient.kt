package com.gemini.sibling.network

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * Client for communicating with the local Node engine server.
 * Handles HTTP requests with SSE streaming support.
 */
class EngineClient(
    private val host: String = "127.0.0.1",
    private val port: Int = 8765
) {
    companion object {
        private const val TAG = "EngineClient"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
    
    /**
     * SSE Event types
     */
    enum class EventType {
        STDOUT, STDERR, PROGRESS, FILES, RESULT, ERROR, DONE, UNKNOWN
    }
    
    /**
     * SSE Event data class
     */
    data class SSEEvent(
        val type: EventType,
        val data: String,
        val rawEvent: String? = null
    )
    
    /**
     * Run request modes
     */
    enum class Mode(val value: String) {
        CHAT("chat"),
        CODEGEN("codegen"),
        BUILD("build")
    }
    
    /**
     * Request options
     */
    data class RunOptions(
        val yolo: Boolean = false,
        val timeout: Long = 300000, // 5 minutes default
        val additionalOptions: Map<String, Any> = emptyMap()
    )
    
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS) // No timeout for streaming
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
    
    private val baseUrl get() = "http://$host:$port"
    
    /**
     * Check if engine is available.
     */
    suspend fun ping(): Boolean = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/health")
                .get()
                .build()
            
            client.newCall(request).execute().use { response ->
                response.isSuccessful
            }
        } catch (e: Exception) {
            Log.d(TAG, "Ping failed: ${e.message}")
            false
        }
    }
    
    /**
     * Get engine status.
     */
    suspend fun getStatus(): JSONObject? = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/status")
                .get()
                .build()
            
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    response.body?.string()?.let { JSONObject(it) }
                } else null
            }
        } catch (e: Exception) {
            Log.e(TAG, "Status request failed", e)
            null
        }
    }
    
    /**
     * Run a command and receive streaming response.
     * 
     * @param mode The mode (chat, codegen, build)
     * @param prompt The user prompt/command
     * @param workspaceId Workspace identifier
     * @param options Additional options
     * @return Flow of SSE events
     */
    fun run(
        mode: Mode,
        prompt: String,
        workspaceId: String = "default",
        options: RunOptions = RunOptions()
    ): Flow<SSEEvent> = callbackFlow {
        val requestId = UUID.randomUUID().toString()
        
        val requestBody = JSONObject().apply {
            put("id", requestId)
            put("mode", mode.value)
            put("prompt", prompt)
            put("workspaceId", workspaceId)
            put("options", JSONObject().apply {
                put("yolo", options.yolo)
                options.additionalOptions.forEach { (key, value) ->
                    put(key, value)
                }
            })
        }
        
        Log.d(TAG, "Sending run request: $requestBody")
        
        val request = Request.Builder()
            .url("$baseUrl/run")
            .post(requestBody.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "text/event-stream")
            .build()
        
        val call = client.newCall(request)
        
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                Log.e(TAG, "Request failed", e)
                trySend(SSEEvent(EventType.ERROR, e.message ?: "Connection failed"))
                close(e)
            }
            
            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    trySend(SSEEvent(EventType.ERROR, "HTTP ${response.code}: ${response.message}"))
                    close()
                    return
                }
                
                val body = response.body ?: run {
                    trySend(SSEEvent(EventType.ERROR, "Empty response body"))
                    close()
                    return
                }
                
                try {
                    val reader = BufferedReader(body.charStream())
                    var currentEvent: String? = null
                    var currentData = StringBuilder()
                    
                    reader.forEachLine { line ->
                        when {
                            line.startsWith("event:") -> {
                                currentEvent = line.removePrefix("event:").trim()
                            }
                            line.startsWith("data:") -> {
                                currentData.append(line.removePrefix("data:").trim())
                            }
                            line.isEmpty() -> {
                                // End of event
                                if (currentEvent != null || currentData.isNotEmpty()) {
                                    val eventType = parseEventType(currentEvent)
                                    val eventData = currentData.toString()
                                    
                                    Log.d(TAG, "SSE event: $currentEvent -> ${eventData.take(100)}")
                                    trySend(SSEEvent(eventType, eventData, currentEvent))
                                    
                                    currentEvent = null
                                    currentData = StringBuilder()
                                    
                                    // Close on done event
                                    if (eventType == EventType.DONE) {
                                        close()
                                        return@forEachLine
                                    }
                                }
                            }
                        }
                    }
                    
                    close()
                    
                } catch (e: Exception) {
                    Log.e(TAG, "Stream reading error", e)
                    trySend(SSEEvent(EventType.ERROR, e.message ?: "Stream error"))
                    close(e)
                }
            }
        })
        
        awaitClose {
            call.cancel()
        }
    }
    
    /**
     * Send a simple command without streaming (synchronous).
     */
    suspend fun runSimple(
        mode: Mode,
        prompt: String,
        workspaceId: String = "default"
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val requestBody = JSONObject().apply {
                put("id", UUID.randomUUID().toString())
                put("mode", mode.value)
                put("prompt", prompt)
                put("workspaceId", workspaceId)
                put("stream", false)
            }
            
            val request = Request.Builder()
                .url("$baseUrl/run")
                .post(requestBody.toString().toRequestBody(JSON_MEDIA_TYPE))
                .build()
            
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(response.body?.string() ?: "")
                } else {
                    Result.failure(IOException("HTTP ${response.code}: ${response.message}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Create a new workspace.
     */
    suspend fun createWorkspace(workspaceId: String): Result<String> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/workspace/$workspaceId")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    Result.success(response.body?.string() ?: "")
                } else {
                    Result.failure(IOException("HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * List files in a workspace.
     */
    suspend fun listWorkspace(workspaceId: String): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/workspace/$workspaceId")
                .get()
                .build()
            
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val json = JSONObject(response.body?.string() ?: "{}")
                    val files = json.optJSONArray("files")
                    val fileList = mutableListOf<String>()
                    if (files != null) {
                        for (i in 0 until files.length()) {
                            fileList.add(files.getString(i))
                        }
                    }
                    Result.success(fileList)
                } else {
                    Result.failure(IOException("HTTP ${response.code}"))
                }
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Approve a pending action (for non-YOLO mode).
     */
    suspend fun approve(actionId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/approve/$actionId")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            
            client.newCall(request).execute().use { response ->
                Result.success(response.isSuccessful)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Reject a pending action.
     */
    suspend fun reject(actionId: String): Result<Boolean> = withContext(Dispatchers.IO) {
        try {
            val request = Request.Builder()
                .url("$baseUrl/reject/$actionId")
                .post("{}".toRequestBody(JSON_MEDIA_TYPE))
                .build()
            
            client.newCall(request).execute().use { response ->
                Result.success(response.isSuccessful)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    
    /**
     * Parse event type from string.
     */
    private fun parseEventType(event: String?): EventType {
        return when (event?.lowercase()) {
            "stdout" -> EventType.STDOUT
            "stderr" -> EventType.STDERR
            "progress" -> EventType.PROGRESS
            "files" -> EventType.FILES
            "result" -> EventType.RESULT
            "error" -> EventType.ERROR
            "done" -> EventType.DONE
            else -> EventType.UNKNOWN
        }
    }
    
    /**
     * Close the client and release resources.
     */
    fun close() {
        client.dispatcher.executorService.shutdown()
        client.connectionPool.evictAll()
    }
}
