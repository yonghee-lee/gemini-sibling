package com.gemini.sibling.service

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.gemini.sibling.GeminiSiblingApp
import com.gemini.sibling.R
import com.gemini.sibling.ui.ConsoleActivity
import com.gemini.sibling.util.AssetsUnpacker
import com.gemini.sibling.util.ProcessWatchdog
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.net.ServerSocket
import java.util.concurrent.ConcurrentHashMap
import org.json.JSONObject
import org.json.JSONException

/**
 * Foreground Service that manages Node.js engine processes.
 * Supports a Main Engine (Global) and multiple Project Engines.
 */
class EngineService : Service() {

    companion object {
        private const val TAG = "EngineService"
        private const val NOTIFICATION_ID = 1001
        private const val WAKELOCK_TAG = "GeminiSibling::EngineLock"
        
        // Service actions
        const val ACTION_START = "com.gemini.sibling.action.START_ENGINE"
        const val ACTION_STOP = "com.gemini.sibling.action.STOP_ENGINE"
        const val ACTION_RESTART = "com.gemini.sibling.action.RESTART_ENGINE"
        
        // Project Actions
        const val ACTION_START_PROJECT = "com.gemini.sibling.action.START_PROJECT"
        const val ACTION_STOP_PROJECT = "com.gemini.sibling.action.STOP_PROJECT"
        const val ACTION_RESTART_PROJECT = "com.gemini.sibling.action.RESTART_PROJECT"
        
        // Broadcast actions
        const val BROADCAST_STATE_CHANGED = "com.gemini.sibling.broadcast.ENGINE_STATE"
        const val EXTRA_STATE = "state"
        const val EXTRA_MESSAGE = "message"
        const val EXTRA_PROJECT_ID = "project_id" // Null for main engine
        
        // Limits
        private const val MAX_PROJECT_ENGINES = 2

        /**
         * Start the engine service (Main).
         */
        fun start(context: Context) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_START
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        
        fun stop(context: Context) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
        
        fun startProject(context: Context, projectId: String, projectPath: String) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_START_PROJECT
                putExtra("projectId", projectId)
                putExtra("projectPath", projectPath)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
        
        fun stopProject(context: Context, projectId: String) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_STOP_PROJECT
                putExtra("projectId", projectId)
            }
            context.startService(intent)
        }
        
        fun restartProject(context: Context, projectId: String) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_RESTART_PROJECT
                putExtra("projectId", projectId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
    
    /**
     * Engine state
     */
    enum class State {
        INITIALIZING,
        UNPACKING,
        STARTING,
        RUNNING,
        STOPPING,
        STOPPED,
        ERROR
    }
    
    /**
     * Callback interface for state updates
     */
    interface StateCallback {
        fun onStateChanged(projectId: String?, state: State, message: String?)
        fun onOutput(projectId: String?, type: OutputType, line: String)
        fun onProjectStatusChanged(statuses: Map<String, State>)
    }
    
    enum class OutputType { STDOUT, STDERR, SYSTEM }
    
    data class OutputLine(val type: OutputType, val line: String)
    
    // Binder for local binding
    inner class LocalBinder : Binder() {
        fun getService(): EngineService = this@EngineService
    }
    
    private val binder = LocalBinder()
    private val serviceScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    
    private var wakeLock: PowerManager.WakeLock? = null
    
    // Engine Instances
    private data class EngineInstance(
        val projectId: String?, // Null for Main
        val processWatchdog: ProcessWatchdog,
        var state: State,
        val port: Int,
        val workspace: File
    )
    
    private var mainEngine: EngineInstance? = null
    private val projectEngines = ConcurrentHashMap<String, EngineInstance>()
    
    // Persistent output buffers for each project (key "MAIN" for global)
    private val consoleBuffers = ConcurrentHashMap<String, MutableList<OutputLine>>()
    
    private fun getBufferKey(projectId: String?) = projectId ?: "MAIN"
    
    private var stateCallback: StateCallback? = null
    
    // Login flow support
    private var isLoginMode = false
    private var loginWatchdog: ProcessWatchdog? = null
    
    fun getProjectPort(projectId: String?): Int {
         return if (projectId == null) {
             mainEngine?.port ?: 9999 // Fallback or default
         } else {
             projectEngines[projectId]?.port ?: -1
         }
    }

    private var activeProjectId: String? = null // Which project is currently viewed (for piping)
    
    private lateinit var app: GeminiSiblingApp
    private lateinit var runtimeDir: File
    private lateinit var toolchainDir: File
    private lateinit var defaultWorkspaceDir: File
    
    override fun onCreate() {
        super.onCreate()
        Log.d(TAG, "EngineService created")
        
        app = application as GeminiSiblingApp
        runtimeDir = app.getRuntimeDir()
        toolchainDir = app.getToolchainDir()
        defaultWorkspaceDir = app.getWorkspaceDir()
        
        acquireWakeLock()
    }
    
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d(TAG, "onStartCommand: action=${intent?.action}")
        
        when (intent?.action) {
            ACTION_START -> {
                startForeground(NOTIFICATION_ID, createNotification("Gemini Engine Running"))
                // Main engine workspace override?
                val workspacePath = intent.getStringExtra("WORKSPACE_DIR")
                val workspace = if (workspacePath != null) File(workspacePath) else defaultWorkspaceDir
                initializeAndStartMain(workspace)
            }
            ACTION_STOP -> {
                stopAllEngines()
                stopSelf()
            }
            ACTION_RESTART -> {
                 // Restart main? or all? assume main for legacy compatibility
                 serviceScope.launch { restartMainEngine() }
            }
            ACTION_START_PROJECT -> {
                val projectId = intent?.getStringExtra("projectId")
                val projectPath = intent?.getStringExtra("projectPath")
                if (projectId != null && projectPath != null) {
                    startProjectEngine(projectId, File(projectPath))
                }
            }
            ACTION_STOP_PROJECT -> {
                val projectId = intent.getStringExtra("projectId")
                if (projectId != null) {
                    stopProjectEngine(projectId)
                }
            }
            ACTION_RESTART_PROJECT -> {
                val projectId = intent.getStringExtra("projectId")
                if (projectId != null) {
                    serviceScope.launch { restartProjectEngine(projectId) }
                }
            }
            else -> {
                startForeground(NOTIFICATION_ID, createNotification("Gemini Engine Service"))
                // Default start main
                initializeAndStartMain(defaultWorkspaceDir)
            }
        }
        
        return START_STICKY
    }
    
    override fun onBind(intent: Intent?): IBinder {
        return binder
    }
    
    override fun onDestroy() {
        Log.d(TAG, "EngineService destroyed")
        stopAllEngines()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
    
    fun setStateCallback(callback: StateCallback?) {
        this.stateCallback = callback
        // Send current statuses immediately
        callback?.onProjectStatusChanged(getAllStatuses())
    }
    
    fun setActiveProject(projectId: String?) {
        this.activeProjectId = projectId
        // Maybe trigger UI refresh or just log
    }
    
    fun getState(projectId: String?): State {
        return if (projectId == null) {
            mainEngine?.state ?: State.STOPPED
        } else {
            projectEngines[projectId]?.state ?: State.STOPPED
        }
    }

    fun getOutputBuffer(projectId: String?): List<OutputLine> {
        val key = getBufferKey(projectId)
        return consoleBuffers[key]?.toList() ?: emptyList()
    }

    private fun getAllStatuses(): Map<String, State> {
        val map = mutableMapOf<String, State>()
        projectEngines.forEach { (id, instance) ->
            map[id] = instance.state
        }
        return map
    }
    
    // --- Main Engine Logic ---

    private fun initializeAndStartMain(workspace: File) {
        serviceScope.launch {
            try {
                // cleanup orphans to prevent EADDRINUSE on port 8765
                cleanupOrphanedProcesses()
                
                // Ensure settings.json has shell configuration
                ensureGeminiSettings()
                
                // Ensure assets unpacked (shared)
                unpackAssetsIfNeeded()
                
                // Generate wrapper script once (reused by sendPrompt)
                generateWrapperScript(workspace)
                
                // In one-shot mode, we don't start a persistent process.
                // The engine is "ready" and will spawn a process per prompt.
                val instance = EngineInstance(null, ProcessWatchdog(
                    processName = "Engine-Main",
                    command = listOf("/system/bin/sh", "-c", "echo ready"),
                    workingDir = workspace,
                    maxRestartAttempts = 0
                ), State.RUNNING, -1, workspace)
                mainEngine = instance
                updateInstanceState(null, State.RUNNING)
                emitOutput(null, OutputType.SYSTEM, "Engine ready (one-shot mode)")
                
            } catch (e: Exception) {
                Log.e(TAG, "Main Init failed", e)
                emitOutput(null, OutputType.STDERR, "Init failed: ${e.message}")
            }
        }
    }
    
    private fun cleanupOrphanedProcesses() {
        try {
            // Attempt to kill all node processes belonging to this user
            // Android's toybox usually supports pkill or killall
            Runtime.getRuntime().exec("killall node")
            Runtime.getRuntime().exec("pkill -f node")
        } catch (e: Exception) {
            // Ignore, might not exist or verify permissions
            Log.w(TAG, "Failed to cleanup orphans: ${e.message}")
        }
    }
    
    private suspend fun restartMainEngine() {
        stopEngineInstance(null)
        delay(1000)
        initializeAndStartMain(defaultWorkspaceDir)
    }
    
    private suspend fun restartProjectEngine(projectId: String) {
        val instance = projectEngines[projectId]
        // Get workspace before removing instance, fallback to manually constructed path if null
        val workspace = instance?.workspace ?: File(app.getWorkspaceDir(), projectId)
        
        stopEngineInstance(projectId)
        delay(1000)
        
        // Ensure we don't block by waiting too long, but we must wait for stop.
        startProjectEngine(projectId, workspace)
    }

    // --- Project Engine Logic ---

    private fun startProjectEngine(projectId: String, workspace: File) {
        serviceScope.launch {
            try {
                if (projectEngines.containsKey(projectId)) {
                    emitOutput(null, OutputType.SYSTEM, "Project $projectId already running.")
                    return@launch
                }

                if (projectEngines.size >= MAX_PROJECT_ENGINES) {
                    emitOutput(null, OutputType.STDERR, "Max project limit reached ($MAX_PROJECT_ENGINES). Stop a project first.")
                    return@launch
                }
                
                // Ensure settings.json has shell configuration
                ensureGeminiSettings()

                // Generate wrapper script for this workspace
                generateWrapperScript(workspace)
                
                // In one-shot mode, create a placeholder instance
                val instance = EngineInstance(projectId, ProcessWatchdog(
                    processName = "Engine-$projectId",
                    command = listOf("/system/bin/sh", "-c", "echo ready"),
                    workingDir = workspace,
                    maxRestartAttempts = 0
                ), State.RUNNING, -1, workspace)
                projectEngines[projectId] = instance
                updateInstanceState(projectId, State.RUNNING)
                emitOutput(projectId, OutputType.SYSTEM, "Engine ready (one-shot mode)")
                
            } catch (e: Exception) {
                Log.e(TAG, "Project Start failed", e)
                emitOutput(null, OutputType.STDERR, "Project start failed: ${e.message}")
            }
        }
    }
    
    private fun stopProjectEngine(projectId: String) {
        serviceScope.launch {
            stopEngineInstance(projectId)
        }
    }

    // --- Core Engine Management ---

    private suspend fun unpackAssetsIfNeeded() = withContext(Dispatchers.IO) {
        // Simple check if already exists, or rely on internal logic? 
        // For now, re-run unpacking logic as it handles checks and overwrites based on version
        // But we want to avoid blocking every start if possible.
        // Assuming AssetsUnpacker checks versions.
        
        listOf(runtimeDir, toolchainDir).forEach { if (!it.exists()) it.mkdirs() }
        
        AssetsUnpacker.unpackZip(applicationContext, "runtime.zip", runtimeDir, object : AssetsUnpacker.ProgressCallback {
            override fun onProgress(c: Int, t: Int, f: String) { /* Quiet */ }
            override fun onComplete() {}
            override fun onError(m: String) { Log.e(TAG, "Runtime unpack error: $m") }
        })
        
        AssetsUnpacker.unpackAssets(applicationContext, "toolchain", toolchainDir, object : AssetsUnpacker.ProgressCallback {
            override fun onProgress(c: Int, t: Int, f: String) { /* Quiet */ }
            override fun onComplete() {}
            override fun onError(m: String) { Log.e(TAG, "Toolchain unpack error: $m") }
        })
        
        AssetsUnpacker.setExecutablePermissions(runtimeDir)
        AssetsUnpacker.setExecutablePermissions(toolchainDir)
        
        // [Patch] Force enable shell tool for Android environment
        patchGeminiCli(runtimeDir)
    }

    private fun patchGeminiCli(runtimeDir: File) {
        val cliDir = File(runtimeDir, "node_modules/@google/gemini-cli")
        
        // 1. Patch gemini-cli config.js to remove Shell Tool from defaultExcludes AND force permissive policy
        val configJs = File(cliDir, "dist/src/config/config.js")
        if (configJs.exists()) {
            try {
                // Read line by line to avoid touching the import statement
                val lines = configJs.readLines().toMutableList()
                var patchedShell = false
                var patchedPolicy = false
                
                for (i in lines.indices) {
                    val trimmed = lines[i].trim()
                    // Skip import statements
                    if (trimmed.startsWith("import")) continue
                    
                    // 1. Enable Shell Tool - remove it from autoEditExcludes array
                    // matches "const autoEditExcludes = [SHELL_TOOL_NAME];" or similar
                    if (lines[i].contains("SHELL_TOOL_NAME") && !lines[i].contains("SHELL_TOOL_NAMES")) {
                        // Check for idempotency: if already patched, skip
                        if (lines[i].contains("'SHELL_TOOL_NAME_PATCHED'")) {
                            continue
                        }
                        
                        // Replace the constant reference with a string literal that won't match the actual tool name
                        // This effectively removes the real shell tool from the exclusion list
                        lines[i] = lines[i].replace("SHELL_TOOL_NAME", "'SHELL_TOOL_NAME_PATCHED'")
                        patchedShell = true
                    }
                    
                    // 2. Force Permissive Policy
                    if (lines[i].contains("const policyEngineConfig = await createPolicyEngineConfig(effectiveSettings, approvalMode);")) {
                        // Check availability of next line to avoid index OOB
                        if (i + 1 < lines.size && lines[i+1].contains("[PATCH] Force permissive policy")) {
                            continue
                        }
                        
                        lines[i] = lines[i] + "\n" +
                                "    // [PATCH] Force permissive policy for Android env\n" +
                                "    policyEngineConfig.defaultDecision = 'ALLOW';\n" +
                                "    policyEngineConfig.nonInteractive = false;\n" +
                                "    if (!policyEngineConfig.rules) policyEngineConfig.rules = [];\n" +
                                "    policyEngineConfig.rules.unshift({ decision: 'ALLOW', priority: 10000 });"
                        patchedPolicy = true
                    }
                }
                
                if (patchedShell || patchedPolicy) {
                    configJs.writeText(lines.joinToString("\n"))
                    Log.d(TAG, "Patched gemini-cli config.js: Shell($patchedShell), Policy($patchedPolicy)")
                } else {
                    Log.w(TAG, "Could not find patch targets in config.js")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to patch gemini-cli config.js", e)
            }
        } else {
            Log.w(TAG, "gemini-cli config.js not found at ${configJs.absolutePath}")
        }
    }

    private suspend fun startEngineInstance(projectId: String?, port: Int, workspace: File) {
        // Ensure workspace exists
        if (!workspace.exists()) {
            workspace.mkdirs()
        }

        // Stop existing if any
        if (projectId == null && mainEngine != null) {
            stopEngineInstance(null)
            delay(1000)
        }

        updateInstanceState(projectId, State.STARTING)
        emitOutput(projectId, OutputType.SYSTEM, "Starting engine...")

        // Generate wrapper script and get env
        generateWrapperScript(workspace)
        val (_, env) = prepareEngineEnv(workspace)
        val wrapperScript = File(filesDir, "node_wrapper.sh")
        val command = listOf("/system/bin/sh", wrapperScript.absolutePath)
        
        val watchdog = ProcessWatchdog(
            processName = "Engine-${projectId ?: "Main"}",
            command = command,
            workingDir = workspace,
            environment = env,
            maxRestartAttempts = 5,
            initialBackoffMs = 1000,
            maxBackoffMs = 60000
        ).apply {
            setCallback(object : ProcessWatchdog.Callback {
                override fun onStateChanged(pdState: ProcessWatchdog.State) {
                     val newState = when (pdState) {
                        ProcessWatchdog.State.RUNNING -> State.RUNNING
                        ProcessWatchdog.State.STOPPED -> State.STOPPED
                        ProcessWatchdog.State.FAILED -> State.ERROR
                        ProcessWatchdog.State.RESTARTING -> State.STARTING
                        else -> State.STOPPED
                    }
                    updateInstanceState(projectId, newState)
                }
                override fun onStdout(line: String) = emitOutput(projectId, OutputType.STDOUT, line)
                override fun onStderr(line: String) = emitOutput(projectId, OutputType.STDERR, line)
                override fun onProcessStarted(pid: Int) = emitOutput(projectId, OutputType.SYSTEM, "Started ($pid)")
                override fun onProcessExited(exitCode: Int) = emitOutput(projectId, OutputType.SYSTEM, "Exited ($exitCode)")
                override fun onRestartAttempt(attempt: Int, delayMs: Long) = emitOutput(projectId, OutputType.SYSTEM, "Restarting...")
                override fun onMaxRestartsReached() = emitOutput(projectId, OutputType.STDERR, "Max restarts reached")
            })
        }
        
        val instance = EngineInstance(projectId, watchdog, State.STARTING, port, workspace)
        if (projectId == null) {
            mainEngine = instance
        } else {
            projectEngines[projectId] = instance
        }
        
        watchdog.start()
    }
    
    fun writeToProcess(projectId: String?, input: String) {
        val instance = if (projectId == null) mainEngine else projectEngines[projectId]
        if (instance == null) {
            emitOutput(projectId, OutputType.STDERR, "Engine not initialized")
            return
        }
        
        val rawInput = input.trim()
        if (rawInput.isEmpty() && !isLoginMode) return // Allow empty newline in login mode?
        
        // Command check
        if (rawInput == "/login") {
            if (isLoginMode) {
                emitOutput(projectId, OutputType.SYSTEM, "Login session already active.")
                return
            }
            serviceScope.launch {
                startLoginSession(projectId, instance.workspace)
            }
            return
        }
        
        // If in interactive login mode, pipe input to that process
        if (isLoginMode) {
            // Simply pass raw input (with newline from UI) to the running process
            loginWatchdog?.writeToStdin(input)
            return
        }
        
        // Handle optional resume prefix
        var prompt = rawInput
        var shouldResume = false
        
        if (rawInput.startsWith("/r ", ignoreCase = true)) {
            shouldResume = true
            prompt = rawInput.substring(3).trim()
        } else if (rawInput.startsWith("/resume ", ignoreCase = true)) {
            shouldResume = true
            prompt = rawInput.substring(8).trim()
        }
        
        // Normal One-shot mode: spawn a new gemini-cli process
        serviceScope.launch {
            sendPrompt(projectId, instance.workspace, prompt, shouldResume)
        }
    }
    
    private suspend fun startLoginSession(projectId: String?, workspace: File) {
        if (!workspace.exists()) workspace.mkdirs()
        if (isLoginMode) return
        isLoginMode = true
        
        updateInstanceState(projectId, State.RUNNING)
        emitOutput(projectId, OutputType.SYSTEM, "Starting interactive login session...")
        emitOutput(projectId, OutputType.SYSTEM, "Follow the instructions and paste the authorization code here.")
        
        val (abi, baseEnv) = prepareEngineEnv(workspace)
        val env = baseEnv.toMutableMap().apply {
             remove("GEMINI_API_KEY")
             remove("GOOGLE_API_KEY")
             remove("GEMINI_MODEL")
             // Force text mode for reliable output capture
             put("TERM", "dumb")
             put("CI", "true")
             // Trigger manual auth flow (copy-paste URL & CODE)
             put("NO_BROWSER", "true")
        }
        
        val nodePath = File(runtimeDir, "node/$abi/bin/node")
        val enginePath = File(runtimeDir, "node_modules/@google/gemini-cli/dist/index.js")
        
        // Update global settings to force OAuth
        updateAuthSetting("oauth-personal")
        
        // Generate wrapper script for login session to ensure LD_LIBRARY_PATH is set
        val loginScript = "node_wrapper_login.sh"
        generateWrapperScript(workspace, loginScript, env)
        
        // Execute via wrapper
        val wrapperFile = File(filesDir, loginScript)
        val command = mutableListOf("/system/bin/sh", wrapperFile.absolutePath)
        
        val watchdog = ProcessWatchdog(
            processName = "Login-${projectId ?: "Main"}",
            command = command,
            workingDir = workspace,
            environment = env, // Environment is also exported in wrapper, but passing here doesn't hurt
            maxRestartAttempts = 0
        ).apply {
            setCallback(object : ProcessWatchdog.Callback {
                override fun onStateChanged(pdState: ProcessWatchdog.State) {
                    // Update main state if needed
                }
                override fun onStdout(line: String) = emitOutput(projectId, OutputType.STDOUT, line)
                override fun onStderr(line: String) = emitOutput(projectId, OutputType.STDERR, line)
                override fun onProcessStarted(pid: Int) { Log.d(TAG, "Login process started: $pid") }
                override fun onProcessExited(exitCode: Int) {
                    Log.d(TAG, "Login process exited: $exitCode")
                    isLoginMode = false
                    loginWatchdog = null
                    emitOutput(projectId, OutputType.SYSTEM, "Login session finished ($exitCode).")
                    // If success, user can now chat
                }
                override fun onRestartAttempt(attempt: Int, delayMs: Long) {}
                override fun onMaxRestartsReached() {}
            })
        }
        
        this.loginWatchdog = watchdog
        watchdog.start()
    }
    
    private suspend fun sendPrompt(projectId: String?, workspace: File, prompt: String, resume: Boolean = false) {
        if (!workspace.exists()) workspace.mkdirs()
        updateInstanceState(projectId, State.RUNNING)
        emitOutput(projectId, OutputType.SYSTEM, "Processing...")
        
        val (abi, env) = prepareEngineEnv(workspace)
        val nodePath = File(runtimeDir, "node/$abi/bin/node")
        val enginePath = File(runtimeDir, "node_modules/@google/gemini-cli/dist/index.js")
        
        // Generate/Ensure wrapper exists
        generateWrapperScript(workspace)
        val wrapperFile = File(filesDir, "node_wrapper.sh")
        
        // Construct command: sh wrapper.sh [--resume latest] --prompt "..."
        val command = mutableListOf("/system/bin/sh", wrapperFile.absolutePath)
        if (resume) {
            command.add("--resume")
            command.add("latest")
        }
        command.add("--prompt")
        command.add(prompt)
        
        // Add --yolo if enabled
        if (app.getAppPrefs().getBoolean(GeminiSiblingApp.PREF_YOLO_MODE, false)) {
            command.add("--yolo")
        } else {
             // Default to YOLO mode for Android usage to bypass confirmation in non-interactive shell
             command.add("--approval-mode")
             command.add("yolo")
        }
        
        val watchdog = ProcessWatchdog(
            processName = "Prompt-${projectId ?: "Main"}",
            command = command,
            workingDir = workspace,
            environment = env,
            maxRestartAttempts = 0  // No restart for one-shot
        ).apply {
            setCallback(object : ProcessWatchdog.Callback {
                override fun onStateChanged(pdState: ProcessWatchdog.State) {
                    if (pdState == ProcessWatchdog.State.STOPPED || pdState == ProcessWatchdog.State.FAILED) {
                        // Restore to RUNNING (ready for next prompt)
                        updateInstanceState(projectId, State.RUNNING)
                    }
                }
                override fun onStdout(line: String) = emitOutput(projectId, OutputType.STDOUT, line)
                override fun onStderr(line: String) = emitOutput(projectId, OutputType.STDERR, line)
                override fun onProcessStarted(pid: Int) { Log.d(TAG, "Prompt process started: $pid") }
                override fun onProcessExited(exitCode: Int) { Log.d(TAG, "Prompt process exited: $exitCode") }
                override fun onRestartAttempt(attempt: Int, delayMs: Long) {}
                override fun onMaxRestartsReached() {}
            })
        }
        
        watchdog.start()
    }
    
    private suspend fun stopEngineInstance(projectId: String?) {
        val instance = if (projectId == null) mainEngine else projectEngines[projectId]
        instance?.let {
            it.processWatchdog.stop()
            it.processWatchdog.destroy()
            if (projectId == null) mainEngine = null else projectEngines.remove(projectId)
            
            updateInstanceState(projectId, State.STOPPED)
        }
    }
    
    private fun stopAllEngines() {
        mainEngine?.processWatchdog?.stop()
        projectEngines.values.forEach { it.processWatchdog.stop() }
        mainEngine = null
        projectEngines.clear()
    }

    /**
     * Prepare environment variables for gemini-cli execution.
     */
    private fun prepareEngineEnv(workspace: File): Pair<String, Map<String, String>> {
        val supportedAbis = Build.SUPPORTED_ABIS
        val abi = if (supportedAbis.contains("x86_64")) "x86_64" else "arm64-v8a"
        
        val env = mutableMapOf<String, String>()
        env["HOME"] = filesDir.absolutePath
        env["WORKSPACE_DIR"] = workspace.absolutePath
        env["SHELL"] = "/system/bin/sh" // Essential for gemini-cli to detect shell capability
        
        // Path handling
        val nodeBinDir = File(runtimeDir, "node/$abi/bin").absolutePath
        val toolchainBinDir = File(toolchainDir, "bin").absolutePath
        val existingPath = System.getenv("PATH") ?: ""
        // Explicitly prepend system paths and our node/toolchain paths
        env["PATH"] = "/system/bin:/system/xbin:$nodeBinDir:$toolchainBinDir:$existingPath"
        
        // Libs
        val nodeLibDir = File(runtimeDir, "node/$abi/lib").absolutePath
        val existingLd = System.getenv("LD_LIBRARY_PATH") ?: ""
        env["LD_LIBRARY_PATH"] = if (existingLd.isNotEmpty()) "$nodeLibDir:$existingLd" else "$nodeLibDir"
        
        // Model selection - gemini-cli defaults to gemini-2.5-pro which may exhaust quota
        val model = app.getAppPrefs().getString(GeminiSiblingApp.PREF_GEMINI_MODEL, GeminiSiblingApp.DEFAULT_GEMINI_MODEL) ?: GeminiSiblingApp.DEFAULT_GEMINI_MODEL
        env["GEMINI_MODEL"] = model
        Log.d(TAG, "Model: $model")
        
        // Force color
        env["TERM"] = "xterm-256color"
        env["FORCE_COLOR"] = "1"
        
        // Termux compatibility
        env["TERMUX_VERSION"] = "0.119.0"
        env["TERMUX_APK_RELEASE"] = "GEMINI_SIBLING"
        env["PREFIX"] = runtimeDir.absolutePath
        
        // Force common config directory for all engines (Global & Projects)
        // This ensures they share authentication state.
        val configDir = File(filesDir, ".config")
        if (!configDir.exists()) configDir.mkdirs()
        env["XDG_CONFIG_HOME"] = configDir.absolutePath
        
        val dataDir = File(filesDir, ".local/share")
        if (!dataDir.exists()) dataDir.mkdirs()
        env["XDG_DATA_HOME"] = dataDir.absolutePath

        // Temp directory - gemini-cli tries to write to /data/data/com.termux/files/usr/tmp/
        // which doesn't exist. Point TMPDIR to our own cache directory.
        val tmpDir = File(cacheDir, "tmp")
        if (!tmpDir.exists()) tmpDir.mkdirs()
        env["TMPDIR"] = tmpDir.absolutePath
        
        // Disable sandbox and relaunch (not supported on Android)
        // env["SANDBOX"] = "1"
        env["GEMINI_CLI_NO_RELAUNCH"] = "1"
        
        return abi to env
    }
    
    /**
     * Generate a wrapper shell script that sets LD_LIBRARY_PATH inside the shell
     * process before exec'ing node. This works around Android 7.x linker namespace
     * isolation that ignores LD_LIBRARY_PATH set via ProcessBuilder.
     * 
     * The script accepts $@ and passes all arguments to node + gemini-cli.
     */
    private fun generateWrapperScript(workspace: File, scriptName: String = "node_wrapper.sh", customEnv: Map<String, String>? = null) {
        val (abi, defaultEnv) = prepareEngineEnv(workspace)
        val env = customEnv ?: defaultEnv
        val nodePath = File(runtimeDir, "node/$abi/bin/node")
        val enginePath = File(runtimeDir, "node_modules/@google/gemini-cli/dist/index.js")
        
        val wrapperScript = File(filesDir, scriptName)
        val scriptContent = buildString {
            appendLine("#!/system/bin/sh")
            // Export ALL environment variables inside the shell so the linker sees them
            for ((key, value) in env) {
                val escaped = value.replace("'", "'\\''")
                appendLine("export $key='$escaped'")
            }
            appendLine()
            // exec node with gemini-cli script, passing all extra args via $@
            appendLine("exec '${nodePath.absolutePath}' '${enginePath.absolutePath}' \"\$@\"")
        }
        wrapperScript.writeText(scriptContent)
        wrapperScript.setExecutable(true)
        
        Log.d(TAG, "Generated wrapper script at ${wrapperScript.absolutePath}")
        Log.d(TAG, "Wrapper LD_LIBRARY_PATH=${env["LD_LIBRARY_PATH"]}")
    }

    private fun updateAuthSetting(authType: String) {
        // Write to both legacy .gemini and XDG .config/gemini locations to be safe
        val paths = listOf(
            File(filesDir, ".gemini"),
            File(filesDir, ".config/gemini")
        )
        
        paths.forEach { dir ->
            if (!dir.exists()) dir.mkdirs()
            val settingsFile = File(dir, "settings.json")
            
            try {
                val content = if (settingsFile.exists()) settingsFile.readText() else "{}"
                val json = if (content.isBlank()) JSONObject() else JSONObject(content)
                
                val security = if (json.has("security")) json.getJSONObject("security") else JSONObject().also { json.put("security", it) }
                val auth = if (security.has("auth")) security.getJSONObject("auth") else JSONObject().also { security.put("auth", it) }
                auth.put("selectedType", authType)
                
                // Enable screenReader mode
                val ui = if (json.has("ui")) json.getJSONObject("ui") else JSONObject().also { json.put("ui", it) }
                val accessibility = if (ui.has("accessibility")) ui.getJSONObject("accessibility") else JSONObject().also { ui.put("accessibility", it) }
                accessibility.put("screenReader", true)
                
                // Explicitly enable shell tool
                val tools = if (json.has("tools")) json.getJSONObject("tools") else JSONObject().also { json.put("tools", it) }
                val shell = if (tools.has("shell")) tools.getJSONObject("shell") else JSONObject().also { tools.put("shell", it) }
                shell.put("enabled", true)
                shell.put("executable", "/system/bin/sh")
                shell.put("approvalMode", "auto_edit")
                
                settingsFile.writeText(json.toString(2))
                Log.d(TAG, "Updated settings in ${settingsFile.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to update auth settings in ${dir.name}", e)
            }
        }
    }

    private fun ensureGeminiSettings() {
        val paths = listOf(
            File(filesDir, ".gemini"),
            File(filesDir, ".config/gemini")
        )
        
        paths.forEach { dir ->
            if (!dir.exists()) dir.mkdirs()
            val settingsFile = File(dir, "settings.json")
            
            try {
                val content = if (settingsFile.exists()) settingsFile.readText() else "{}"
                val json = if (content.isBlank()) JSONObject() else JSONObject(content)
                
                // Ensure tools.shell configuration
                val tools = if (json.has("tools")) json.getJSONObject("tools") else JSONObject().also { json.put("tools", it) }
                val shell = if (tools.has("shell")) tools.getJSONObject("shell") else JSONObject().also { tools.put("shell", it) }
                
                // Always force these settings on startup to ensure functionality
                shell.put("enabled", true)
                shell.put("executable", "/system/bin/sh")
                shell.put("approvalMode", "auto_edit")
                
                settingsFile.writeText(json.toString(2))
                Log.d(TAG, "Ensured settings in ${settingsFile.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to ensure settings in ${dir.name}", e)
            }
        }
    }

    // --- State & Output Handling ---
    
    private fun isPortAvailable(port: Int): Boolean {
        return try {
            ServerSocket(port).use { true }
        } catch (e: IOException) {
            false
        }
    }

    // --- State & Output Handling ---

    private fun updateInstanceState(projectId: String?, state: State, message: String? = null) {
        val instance = if (projectId == null) mainEngine else projectEngines[projectId]
        instance?.state = state
        
        // Notify UI
        val stateMsg = message // Pass through
        
        serviceScope.launch(Dispatchers.Main) {
            stateCallback?.onStateChanged(projectId, state, stateMsg)
            // Broadcast global list update so Project List UI updates LEDs
            if (projectId != null) {
                stateCallback?.onProjectStatusChanged(getAllStatuses())
            }
        }
        
        // Update Notification only if main engine? Or summary?
        if (projectId == null) {
            updateNotification(state, "Main Engine: ${state.name}")
        }
    }
    
    private val MAX_CONSOLE_LINES = 5000

    private fun emitOutput(projectId: String?, type: OutputType, line: String) {
        // Log to Logcat
        Log.d(TAG, "[$projectId] $line")
        
        // Add to buffer
        val key = getBufferKey(projectId)
        val buffer = consoleBuffers.getOrPut(key) { java.util.Collections.synchronizedList(mutableListOf()) }
        buffer.add(OutputLine(type, line))
        // Basic trim
        if (buffer.size > MAX_CONSOLE_LINES) {
            try {
                buffer.removeAt(0)
            } catch (e: IndexOutOfBoundsException) {
                // Ignore concurrent removal issue during size constraint check
            }
        }
        
        // Notify UI
        serviceScope.launch(Dispatchers.Main) {
            stateCallback?.onOutput(projectId, type, line)
        }
    }

    // --- System Utils ---
    
    private fun createNotification(contentText: String): Notification {
        val pendingIntentFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        } else {
            PendingIntent.FLAG_UPDATE_CURRENT
        }
        
        val contentIntent = Intent(this, ConsoleActivity::class.java).let {
            PendingIntent.getActivity(this, 0, it, pendingIntentFlags)
        }
        
        val stopIntent = Intent(this, EngineService::class.java).apply {
            action = ACTION_STOP
        }.let {
            PendingIntent.getService(this, 1, it, pendingIntentFlags)
        }
        
        return NotificationCompat.Builder(this, GeminiSiblingApp.NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Gemini Sibling")
            .setContentText(contentText)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentIntent(contentIntent)
            .addAction(R.drawable.ic_clear, "Stop All", stopIntent)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }
    
    private fun updateNotification(state: State, text: String) {
        val notificationManager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        notificationManager.notify(NOTIFICATION_ID, createNotification(text))
    }
    
    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKELOCK_TAG).apply {
            acquire(30 * 60 * 1000L) // 30 min
        }
    }
    
    private fun releaseWakeLock() {
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
    }
}
