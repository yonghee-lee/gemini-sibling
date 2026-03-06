package com.gemini.sibling.service

import android.util.Log
import org.json.JSONObject
import java.io.*
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.Executors

/**
 * Simulated engine server for testing when Node.js binary is not available.
 * Implements a minimal HTTP server that mimics the Node engine's API.
 */
class SimulatedEngineServer(
    private val port: Int,
    private val workspaceDir: File,
    private val toolchainDir: File
) {
    companion object {
        private const val TAG = "SimulatedEngine"
    }
    
    private var serverSocket: ServerSocket? = null
    private var isRunning = false
    private val executor = Executors.newCachedThreadPool()
    private var outputCallback: ((type: String, message: String) -> Unit)? = null
    
    fun setOutputCallback(callback: (type: String, message: String) -> Unit) {
        this.outputCallback = callback
    }
    
    fun start() {
        if (isRunning) return
        
        serverSocket = ServerSocket(port)
        isRunning = true
        
        Log.d(TAG, "Server starting on port $port")
        outputCallback?.invoke("system", "Simulated server listening on 127.0.0.1:$port")
        
        while (isRunning) {
            try {
                val socket = serverSocket?.accept() ?: break
                executor.submit { handleConnection(socket) }
            } catch (e: Exception) {
                if (isRunning) {
                    Log.e(TAG, "Accept error", e)
                }
            }
        }
    }
    
    fun stop() {
        isRunning = false
        serverSocket?.close()
        executor.shutdown()
    }
    
    private fun handleConnection(socket: Socket) {
        try {
            socket.use { sock ->
                val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
                val writer = BufferedOutputStream(sock.getOutputStream())
                
                // Parse HTTP request
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                
                val method = parts[0]
                val path = parts[1]
                
                // Read headers
                val headers = mutableMapOf<String, String>()
                var line: String?
                var contentLength = 0
                
                while (reader.readLine().also { line = it } != null && line!!.isNotEmpty()) {
                    val colonIndex = line!!.indexOf(":")
                    if (colonIndex > 0) {
                        val key = line!!.substring(0, colonIndex).trim().lowercase()
                        val value = line!!.substring(colonIndex + 1).trim()
                        headers[key] = value
                        
                        if (key == "content-length") {
                            contentLength = value.toIntOrNull() ?: 0
                        }
                    }
                }
                
                // Read body
                val body = if (contentLength > 0) {
                    val chars = CharArray(contentLength)
                    reader.read(chars, 0, contentLength)
                    String(chars)
                } else ""
                
                Log.d(TAG, "$method $path - body length: ${body.length}")
                
                // Route request
                val response = when {
                    path == "/health" || path == "/ping" -> handleHealth()
                    path == "/run" && method == "POST" -> handleRun(body, writer)
                    path == "/status" -> handleStatus()
                    path.startsWith("/workspace") -> handleWorkspace(path, method, body)
                    else -> createResponse(404, """{"error": "Not found"}""")
                }
                
                // Send response if not streaming
                if (response != null) {
                    writer.write(response.toByteArray())
                    writer.flush()
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Connection handling error", e)
        }
    }
    
    private fun handleHealth(): String {
        return createResponse(200, """{"status": "ok", "version": "simulated-1.0.0"}""")
    }
    
    private fun handleStatus(): String {
        val json = JSONObject().apply {
            put("status", "running")
            put("mode", "simulated")
            put("port", port)
            put("workspaceDir", workspaceDir.absolutePath)
            put("toolchainDir", toolchainDir.absolutePath)
        }
        return createResponse(200, json.toString())
    }
    
    private fun handleRun(body: String, writer: BufferedOutputStream): String? {
        try {
            val request = JSONObject(body)
            val mode = request.optString("mode", "chat")
            val prompt = request.optString("prompt", "")
            val workspaceId = request.optString("workspaceId", "default")
            
            outputCallback?.invoke("system", "Received $mode request: $prompt")
            
            // Send SSE headers
            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: text/event-stream\r\n")
                append("Cache-Control: no-cache\r\n")
                append("Connection: keep-alive\r\n")
                append("Access-Control-Allow-Origin: *\r\n")
                append("\r\n")
            }
            writer.write(headers.toByteArray())
            writer.flush()
            
            // Simulate streaming response
            when (mode) {
                "chat" -> simulateChatResponse(prompt, writer)
                "codegen" -> simulateCodegenResponse(prompt, workspaceId, writer)
                "build" -> simulateBuildResponse(workspaceId, writer)
                else -> {
                    sendSSE(writer, "error", """{"error": "Unknown mode: $mode"}""")
                }
            }
            
            // Send done event
            sendSSE(writer, "done", """{"status": "complete"}""")
            
            return null // Response already sent
            
        } catch (e: Exception) {
            Log.e(TAG, "Run handler error", e)
            return createResponse(500, """{"error": "${e.message}"}""")
        }
    }
    
    private fun simulateChatResponse(prompt: String, writer: BufferedOutputStream) {
        val response = "This is a simulated response to: \"$prompt\"\n\n" +
                "The actual Gemini CLI is not available in this simulated mode. " +
                "To enable full functionality:\n" +
                "1. Place the Node.js binary in assets/runtime/node/<abi>/bin/node\n" +
                "2. Place the engine.js in assets/runtime/engine/engine.js\n" +
                "3. Include the Gemini CLI in assets/runtime/gemini-cli/\n\n" +
                "The APK Forge toolchain requires:\n" +
                "- aapt2 binary for resource compilation\n" +
                "- d8.jar for dexing\n" +
                "- android.jar (API 25) for compilation\n" +
                "- apksigner.jar for signing"
        
        // Stream response word by word
        response.split(" ").forEach { word ->
            sendSSE(writer, "stdout", word + " ")
            Thread.sleep(50) // Simulate typing delay
        }
    }
    
    private fun simulateCodegenResponse(prompt: String, workspaceId: String, writer: BufferedOutputStream) {
        val wsDir = File(workspaceDir, workspaceId)
        wsDir.mkdirs()
        
        sendSSE(writer, "stdout", "Generating code for workspace: $workspaceId\n")
        Thread.sleep(200)
        
        // Create a sample Java file
        val srcDir = File(wsDir, "src/com/example/generated")
        srcDir.mkdirs()
        
        val javaFile = File(srcDir, "MainActivity.java")
        val javaContent = """
            |package com.example.generated;
            |
            |import android.app.Activity;
            |import android.os.Bundle;
            |import android.widget.TextView;
            |
            |public class MainActivity extends Activity {
            |    @Override
            |    protected void onCreate(Bundle savedInstanceState) {
            |        super.onCreate(savedInstanceState);
            |        
            |        TextView textView = new TextView(this);
            |        textView.setText("Generated by Gemini Sibling!");
            |        setContentView(textView);
            |    }
            |}
        """.trimMargin()
        
        javaFile.writeText(javaContent)
        sendSSE(writer, "stdout", "Created: ${javaFile.name}\n")
        Thread.sleep(100)
        
        // Create AndroidManifest.xml
        val manifestFile = File(wsDir, "AndroidManifest.xml")
        val manifestContent = """
            |<?xml version="1.0" encoding="utf-8"?>
            |<manifest xmlns:android="http://schemas.android.com/apk/res/android"
            |    package="com.example.generated">
            |    <application
            |        android:label="Generated App"
            |        android:theme="@android:style/Theme.Light">
            |        <activity
            |            android:name=".MainActivity"
            |            android:exported="true">
            |            <intent-filter>
            |                <action android:name="android.intent.action.MAIN" />
            |                <category android:name="android.intent.category.LAUNCHER" />
            |            </intent-filter>
            |        </activity>
            |    </application>
            |</manifest>
        """.trimMargin()
        
        manifestFile.writeText(manifestContent)
        sendSSE(writer, "stdout", "Created: AndroidManifest.xml\n")
        
        val files = listOf(javaFile.absolutePath, manifestFile.absolutePath)
        sendSSE(writer, "files", JSONObject().put("generated", files).toString())
    }
    
    private fun simulateBuildResponse(workspaceId: String, writer: BufferedOutputStream) {
        val steps = listOf(
            "Preparing workspace..." to 10,
            "Compiling resources (aapt2 compile)..." to 20,
            "Linking resources (aapt2 link)..." to 30,
            "Generating R.java..." to 40,
            "Compiling Java sources (javac)..." to 50,
            "Creating DEX (d8)..." to 70,
            "Packaging APK..." to 80,
            "Aligning APK (zipalign)..." to 90,
            "Signing APK (apksigner)..." to 95,
            "Build complete!" to 100
        )
        
        steps.forEach { (step, progress) ->
            sendSSE(writer, "progress", """{"step": "$step", "progress": $progress}""")
            sendSSE(writer, "stdout", "$step\n")
            Thread.sleep(500) // Simulate work
        }
        
        val apkPath = File(workspaceDir, "$workspaceId/build/app-signed.apk").absolutePath
        sendSSE(writer, "result", """{"apkPath": "$apkPath", "success": true}""")
    }
    
    private fun handleWorkspace(path: String, method: String, body: String): String {
        val workspaceId = path.removePrefix("/workspace/").split("/").firstOrNull() ?: "default"
        val wsDir = File(workspaceDir, workspaceId)
        
        return when (method) {
            "GET" -> {
                if (!wsDir.exists()) {
                    createResponse(404, """{"error": "Workspace not found"}""")
                } else {
                    val files = wsDir.walkTopDown()
                        .filter { it.isFile }
                        .map { it.relativeTo(wsDir).path }
                        .toList()
                    
                    createResponse(200, JSONObject().put("files", files).toString())
                }
            }
            "POST" -> {
                wsDir.mkdirs()
                createResponse(200, """{"created": true, "path": "${wsDir.absolutePath}"}""")
            }
            "DELETE" -> {
                wsDir.deleteRecursively()
                createResponse(200, """{"deleted": true}""")
            }
            else -> createResponse(405, """{"error": "Method not allowed"}""")
        }
    }
    
    private fun sendSSE(writer: BufferedOutputStream, event: String, data: String) {
        try {
            val message = "event: $event\ndata: $data\n\n"
            writer.write(message.toByteArray())
            writer.flush()
        } catch (e: Exception) {
            Log.e(TAG, "SSE send error", e)
        }
    }
    
    private fun createResponse(status: Int, body: String): String {
        val statusText = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            405 -> "Method Not Allowed"
            500 -> "Internal Server Error"
            else -> "Unknown"
        }
        
        return buildString {
            append("HTTP/1.1 $status $statusText\r\n")
            append("Content-Type: application/json\r\n")
            append("Content-Length: ${body.length}\r\n")
            append("Access-Control-Allow-Origin: *\r\n")
            append("Connection: close\r\n")
            append("\r\n")
            append(body)
        }
    }
}
