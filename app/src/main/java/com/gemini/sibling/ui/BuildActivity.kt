package com.gemini.sibling.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.gemini.sibling.GeminiSiblingApp
import com.gemini.sibling.R
import com.gemini.sibling.databinding.ActivityBuildBinding
import com.gemini.sibling.network.EngineClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/**
 * Build activity that shows APK build progress and handles installation.
 */
class BuildActivity : AppCompatActivity() {
    
    companion object {
        private const val TAG = "BuildActivity"
        private const val REQUEST_INSTALL = 1001
    }
    
    private lateinit var binding: ActivityBuildBinding
    private lateinit var app: GeminiSiblingApp
    private lateinit var engineClient: EngineClient
    
    private val logBuffer = SpannableStringBuilder()
    private var builtApkPath: String? = null
    private var isBuildInProgress = false
    
    // Colors
    private val colorStdout = Color.parseColor("#4EC9B0")
    private val colorStderr = Color.parseColor("#F14C4C")
    private val colorInfo = Color.parseColor("#569CD6")
    private val colorSuccess = Color.parseColor("#4CAF50")
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        binding = ActivityBuildBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        app = application as GeminiSiblingApp
        engineClient = EngineClient(port = app.getEnginePort())
        
        setupUI()
        
        // Start build automatically
        startBuild()
    }
    
    override fun onDestroy() {
        super.onDestroy()
        engineClient.close()
    }
    
    private fun setupUI() {
        binding.btnCancel.setOnClickListener {
            if (isBuildInProgress) {
                showCancelConfirmation()
            } else {
                finish()
            }
        }
        
        binding.btnInstall.setOnClickListener {
            builtApkPath?.let { path ->
                installApk(path)
            }
        }
        
        binding.btnInstall.isEnabled = false
    }
    
    private fun startBuild() {
        isBuildInProgress = true
        binding.btnCancel.text = getString(R.string.btn_cancel)
        binding.btnInstall.isEnabled = false
        binding.buildProgress.progress = 0
        
        appendLog("Starting APK build...", colorInfo)
        appendLog("Workspace: ${app.getWorkspaceDir().absolutePath}", colorInfo)
        appendLog("", colorInfo)
        
        lifecycleScope.launch(Dispatchers.Main) {
            engineClient.run(
                mode = EngineClient.Mode.BUILD,
                prompt = "",
                workspaceId = "default"
            )
            .catch { e ->
                appendLog("Build error: ${e.message}", colorStderr)
                onBuildFailed(e.message ?: "Unknown error")
            }
            .collect { event ->
                when (event.type) {
                    EngineClient.EventType.STDOUT -> {
                        appendLog(event.data, colorStdout)
                    }
                    EngineClient.EventType.STDERR -> {
                        appendLog(event.data, colorStderr)
                    }
                    EngineClient.EventType.PROGRESS -> {
                        handleProgress(event.data)
                    }
                    EngineClient.EventType.RESULT -> {
                        handleResult(event.data)
                    }
                    EngineClient.EventType.ERROR -> {
                        appendLog("Error: ${event.data}", colorStderr)
                        onBuildFailed(event.data)
                    }
                    EngineClient.EventType.DONE -> {
                        if (builtApkPath == null) {
                            appendLog("Build completed but no APK path received.", colorStderr)
                        }
                        isBuildInProgress = false
                        binding.btnCancel.text = "Close"
                    }
                    else -> {
                        appendLog(event.data, colorInfo)
                    }
                }
            }
        }
    }
    
    private fun handleProgress(data: String) {
        try {
            val json = JSONObject(data)
            val step = json.optString("step", "")
            val progress = json.optInt("progress", 0)
            
            binding.buildProgress.progress = progress
            binding.buildStatus.text = step
            
            appendLog("[$progress%] $step", colorInfo)
            
        } catch (e: Exception) {
            appendLog(data, colorInfo)
        }
    }
    
    private fun handleResult(data: String) {
        try {
            val json = JSONObject(data)
            val success = json.optBoolean("success", false)
            val apkPath = json.optString("apkPath", "")
            
            if (success && apkPath.isNotEmpty()) {
                builtApkPath = apkPath
                onBuildSuccess(apkPath)
            } else {
                val error = json.optString("error", "Unknown error")
                onBuildFailed(error)
            }
            
        } catch (e: Exception) {
            appendLog("Failed to parse result: ${e.message}", colorStderr)
        }
    }
    
    private fun onBuildSuccess(apkPath: String) {
        isBuildInProgress = false
        
        binding.buildProgress.progress = 100
        binding.buildStatus.text = getString(R.string.build_status_complete)
        binding.btnCancel.text = "Close"
        binding.btnInstall.isEnabled = true
        
        appendLog("", colorSuccess)
        appendLog("═══════════════════════════════════", colorSuccess)
        appendLog("  BUILD SUCCESSFUL!", colorSuccess)
        appendLog("═══════════════════════════════════", colorSuccess)
        appendLog("", colorSuccess)
        appendLog("APK: $apkPath", colorSuccess)
        appendLog("", colorInfo)
        appendLog("Click 'Install APK' to install.", colorInfo)
        
        // Show install dialog
        showInstallDialog()
    }
    
    private fun onBuildFailed(error: String) {
        isBuildInProgress = false
        
        binding.buildProgress.progress = 0
        binding.buildStatus.text = getString(R.string.build_status_failed)
        binding.btnCancel.text = "Close"
        
        appendLog("", colorStderr)
        appendLog("═══════════════════════════════════", colorStderr)
        appendLog("  BUILD FAILED", colorStderr)
        appendLog("═══════════════════════════════════", colorStderr)
        appendLog("", colorStderr)
        appendLog("Error: $error", colorStderr)
    }
    
    private fun showInstallDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_install_title)
            .setMessage(R.string.dialog_install_message)
            .setPositiveButton(R.string.btn_yes) { _, _ ->
                builtApkPath?.let { installApk(it) }
            }
            .setNegativeButton(R.string.btn_no, null)
            .show()
    }
    
    private fun installApk(apkPath: String) {
        appendLog("", colorInfo)
        appendLog("Initiating APK installation...", colorInfo)
        
        try {
            val apkFile = File(apkPath)
            
            if (!apkFile.exists()) {
                appendLog("APK file not found: $apkPath", colorStderr)
                Toast.makeText(this, "APK file not found", Toast.LENGTH_SHORT).show()
                return
            }
            
            val apkUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                FileProvider.getUriForFile(
                    this,
                    "${packageName}.fileprovider",
                    apkFile
                )
            } else {
                Uri.fromFile(apkFile)
            }
            
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
            }
            
            appendLog("Launching PackageInstaller...", colorInfo)
            startActivityForResult(intent, REQUEST_INSTALL)
            
        } catch (e: Exception) {
            appendLog("Installation failed: ${e.message}", colorStderr)
            Toast.makeText(this, "Failed to start installation: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        
        if (requestCode == REQUEST_INSTALL) {
            when (resultCode) {
                RESULT_OK -> {
                    appendLog("Installation completed!", colorSuccess)
                    showLaunchDialog()
                }
                RESULT_CANCELED -> {
                    appendLog("Installation cancelled by user.", colorInfo)
                }
                else -> {
                    appendLog("Installation result: $resultCode", colorInfo)
                }
            }
        }
    }
    
    private fun showLaunchDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_launch_title)
            .setMessage(R.string.dialog_launch_message)
            .setPositiveButton(R.string.btn_launch) { _, _ ->
                launchInstalledApp()
            }
            .setNegativeButton(R.string.btn_no, null)
            .show()
    }
    
    private fun launchInstalledApp() {
        // Try to launch the installed app
        // This assumes a standard package name - in real use, we'd parse the manifest
        val packageName = "com.example.generated"
        
        try {
            val intent = packageManager.getLaunchIntentForPackage(packageName)
            if (intent != null) {
                appendLog("Launching $packageName...", colorInfo)
                startActivity(intent)
            } else {
                appendLog("Could not find launch intent for $packageName", colorStderr)
            }
        } catch (e: Exception) {
            appendLog("Failed to launch app: ${e.message}", colorStderr)
        }
    }
    
    private fun showCancelConfirmation() {
        AlertDialog.Builder(this)
            .setTitle("Cancel Build?")
            .setMessage("Build is in progress. Are you sure you want to cancel?")
            .setPositiveButton("Yes") { _, _ ->
                // Cancel would need to signal the engine to stop
                appendLog("Build cancelled by user.", colorStderr)
                isBuildInProgress = false
                finish()
            }
            .setNegativeButton("No", null)
            .show()
    }
    
    private fun appendLog(text: String, color: Int) {
        val spannable = SpannableStringBuilder("$text\n")
        spannable.setSpan(
            ForegroundColorSpan(color),
            0,
            spannable.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        
        logBuffer.append(spannable)
        binding.buildLog.text = logBuffer
        
        // Auto-scroll
        binding.buildLogScrollView.post {
            binding.buildLogScrollView.fullScroll(View.FOCUS_DOWN)
        }
    }
}
