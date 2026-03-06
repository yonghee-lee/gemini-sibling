package com.gemini.sibling.util

import android.util.Log
import kotlinx.coroutines.*
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Process manager with watchdog functionality.
 * Handles process lifecycle, automatic restart with exponential backoff,
 * and output streaming.
 */
class ProcessWatchdog(
    private val processName: String,
    private val command: List<String>,
    private val workingDir: File? = null,
    private val environment: Map<String, String> = emptyMap(),
    private val maxRestartAttempts: Int = 10,
    private val initialBackoffMs: Long = 1000,
    private val maxBackoffMs: Long = 60000,
    private val backoffMultiplier: Double = 2.0
) {
    companion object {
        private const val TAG = "ProcessWatchdog"
    }
    
    /**
     * Process state
     */
    enum class State {
        STOPPED,
        STARTING,
        RUNNING,
        RESTARTING,
        FAILED,
        STOPPING
    }
    
    /**
     * Callbacks for process events
     */
    interface Callback {
        fun onStateChanged(state: State)
        fun onStdout(line: String)
        fun onStderr(line: String)
        fun onProcessStarted(pid: Int)
        fun onProcessExited(exitCode: Int)
        fun onRestartAttempt(attempt: Int, delayMs: Long)
        fun onMaxRestartsReached()
    }
    
    private var process: Process? = null
    private var watchdogJob: Job? = null
    private var stdoutJob: Job? = null
    private var stderrJob: Job? = null
    
    private val isRunning = AtomicBoolean(false)
    private val shouldStop = AtomicBoolean(false)
    private val restartCount = AtomicInteger(0)
    
    private var callback: Callback? = null
    private var currentState = State.STOPPED
    
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    /**
     * Set callback for process events.
     */
    fun setCallback(callback: Callback) {
        this.callback = callback
    }
    
    /**
     * Start the process with watchdog.
     */
    fun start() {
        if (isRunning.get()) {
            Log.w(TAG, "[$processName] Already running")
            return
        }
        
        shouldStop.set(false)
        restartCount.set(0)
        startProcess()
    }
    
    /**
     * Stop the process and watchdog.
     */
    fun stop() {
        Log.d(TAG, "[$processName] Stop requested")
        shouldStop.set(true)
        updateState(State.STOPPING)
        
        watchdogJob?.cancel()
        stopStreamReaders()
        
        process?.let { proc ->
            try {
                proc.destroy()
                // Force destroy if still alive after timeout
                scope.launch {
                    delay(3000)
                    if (proc.isAlive) {
                        proc.destroyForcibly()
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "[$processName] Error stopping process", e)
            }
        }
        
        process = null
        isRunning.set(false)
        updateState(State.STOPPED)
    }
    
    /**
     * Check if process is currently running.
     */
    fun isRunning(): Boolean = isRunning.get() && process?.isAlive == true
    
    /**
     * Get current state.
     */
    fun getState(): State = currentState
    
    /**
     * Get current restart count.
     */
    fun getRestartCount(): Int = restartCount.get()
    
    /**
     * Write input to process stdin.
     */
    fun writeToStdin(input: String) {
        process?.let { proc ->
            scope.launch(Dispatchers.IO) {
                try {
                    val writer = proc.outputStream.bufferedWriter()
                    writer.write(input)
                    writer.flush()
                } catch (e: Exception) {
                    Log.e(TAG, "[$processName] Failed to write to stdin", e)
                }
            }
        }
    }

    /**
     * Internal: Start the process.
     */
    private fun startProcess() {
        updateState(State.STARTING)
        
        scope.launch {
            try {
                val processBuilder = ProcessBuilder(command).apply {
                    workingDir?.let { directory(it) }
                    
                    // Set up environment
                    environment().apply {
                        putAll(this@ProcessWatchdog.environment)
                    }
                    
                    // Don't redirect error stream - we want separate handling
                    redirectErrorStream(false)
                }
                
                Log.d(TAG, "[$processName] Starting process: ${command.joinToString(" ")}")
                Log.d(TAG, "[$processName] LD_LIBRARY_PATH=${processBuilder.environment()["LD_LIBRARY_PATH"]}")
                Log.d(TAG, "[$processName] PATH=${processBuilder.environment()["PATH"]}")
                
                process = processBuilder.start()
                isRunning.set(true)
                
                val pid = getProcessId(process!!)
                Log.d(TAG, "[$processName] Process started with PID: $pid")
                
                updateState(State.RUNNING)
                callback?.onProcessStarted(pid)
                
                // Start output readers
                startStreamReaders()
                
                // Start watchdog
                startWatchdog()
                
            } catch (e: Exception) {
                Log.e(TAG, "[$processName] Failed to start process", e)
                isRunning.set(false)
                updateState(State.FAILED)
                handleProcessExit(-1)
            }
        }
    }
    
    /**
     * Start reading stdout and stderr.
     */
    private fun startStreamReaders() {
        val proc = process ?: return
        
        stdoutJob = scope.launch {
            try {
                InputStreamReader(proc.inputStream).use { reader ->
                    val buffer = CharArray(1024)
                    var read: Int
                    while (reader.read(buffer).also { read = it } != -1) {
                        if (read > 0) {
                            callback?.onStdout(String(buffer, 0, read))
                        }
                    }
                }
            } catch (e: Exception) {
                if (!shouldStop.get()) {
                    Log.e(TAG, "[$processName] stdout reader error", e)
                }
            }
        }
        
        stderrJob = scope.launch {
            try {
                InputStreamReader(proc.errorStream).use { reader ->
                    val buffer = CharArray(1024)
                    var read: Int
                    while (reader.read(buffer).also { read = it } != -1) {
                        if (read > 0) {
                            callback?.onStderr(String(buffer, 0, read))
                        }
                    }
                }
            } catch (e: Exception) {
                if (!shouldStop.get()) {
                    Log.e(TAG, "[$processName] stderr reader error", e)
                }
            }
        }
    }
    
    /**
     * Stop stream readers.
     */
    private fun stopStreamReaders() {
        stdoutJob?.cancel()
        stderrJob?.cancel()
    }
    
    /**
     * Start watchdog coroutine.
     */
    private fun startWatchdog() {
        watchdogJob = scope.launch {
            try {
                val proc = process ?: return@launch
                val exitCode = withContext(Dispatchers.IO) {
                    proc.waitFor()
                }
                
                Log.d(TAG, "[$processName] Process exited with code: $exitCode")
                handleProcessExit(exitCode)
                
            } catch (e: CancellationException) {
                Log.d(TAG, "[$processName] Watchdog cancelled")
            } catch (e: Exception) {
                Log.e(TAG, "[$processName] Watchdog error", e)
                handleProcessExit(-1)
            }
        }
    }
    
    /**
     * Handle process exit - restart if needed.
     */
    private fun handleProcessExit(exitCode: Int) {
        isRunning.set(false)
        stopStreamReaders()
        callback?.onProcessExited(exitCode)
        
        if (shouldStop.get()) {
            updateState(State.STOPPED)
            return
        }
        
        // Normal exit (code 0) - don't restart
        if (exitCode == 0) {
            Log.d(TAG, "[$processName] Process exited normally")
            updateState(State.STOPPED)
            return
        }
        
        // Configuration error exit codes - don't restart (would just fail again)
        // Exit code 41: Missing API key / auth configuration
        // Exit code 42: No stdin input provided (non-interactive mode, no prompt)
        val nonRestartableExitCodes = setOf(41, 42)
        if (exitCode in nonRestartableExitCodes) {
            Log.w(TAG, "[$processName] Process exited with config error (code $exitCode), not restarting")
            updateState(State.FAILED)
            return
        }
        
        // Abnormal exit - attempt restart
        val attempts = restartCount.incrementAndGet()
        
        if (attempts > maxRestartAttempts) {
            Log.e(TAG, "[$processName] Max restart attempts reached")
            updateState(State.FAILED)
            callback?.onMaxRestartsReached()
            return
        }
        
        // Calculate backoff delay with exponential increase
        val delay = calculateBackoff(attempts)
        Log.d(TAG, "[$processName] Scheduling restart in ${delay}ms (attempt $attempts)")
        
        updateState(State.RESTARTING)
        callback?.onRestartAttempt(attempts, delay)
        
        scope.launch {
            delay(delay)
            if (!shouldStop.get()) {
                startProcess()
            }
        }
    }
    
    /**
     * Calculate exponential backoff delay.
     */
    private fun calculateBackoff(attempt: Int): Long {
        val delay = (initialBackoffMs * Math.pow(backoffMultiplier, (attempt - 1).toDouble())).toLong()
        return minOf(delay, maxBackoffMs)
    }
    
    /**
     * Update state and notify callback.
     */
    private fun updateState(newState: State) {
        currentState = newState
        callback?.onStateChanged(newState)
    }
    
    /**
     * Get process ID (best effort on older Android).
     */
    private fun getProcessId(process: Process): Int {
        return try {
            // Try reflection for older Android versions
            val pidField = process.javaClass.getDeclaredField("pid")
            pidField.isAccessible = true
            pidField.getInt(process)
        } catch (e: Exception) {
            // Fallback
            try {
                process.toString().substringAfter("pid=").substringBefore(",").toInt()
            } catch (e2: Exception) {
                -1
            }
        }
    }
    
    /**
     * Cleanup resources.
     */
    fun destroy() {
        stop()
        scope.cancel()
    }
}
