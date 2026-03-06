package com.gemini.sibling.ui

import android.util.Log
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.IBinder
import android.provider.Settings
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.gemini.sibling.GeminiSiblingApp
import com.gemini.sibling.R
import com.gemini.sibling.data.ProjectRepository
import com.gemini.sibling.databinding.ActivityConsoleBinding
import com.gemini.sibling.domain.Project
import com.gemini.sibling.domain.ProjectType
import com.gemini.sibling.domain.StorageType
import com.gemini.sibling.network.EngineClient
import com.gemini.sibling.service.EngineService
import com.gemini.sibling.util.ProjectScaffolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.*

/**
 * Main console activity.
 * Supports:
 * 1. Global Chat (Main Engine)
 * 2. Project List (Multi-process status view)
 * 3. Project Detail (File Tree + Project Engine Chat)
 */
class ConsoleActivity : AppCompatActivity() {
    
    companion object {
        private const val TAG = "ConsoleActivity"
        private const val MAX_CONSOLE_LINES = 5000
        private const val PERMISSION_REQUEST_CODE = 2001
    }
    
    private lateinit var binding: ActivityConsoleBinding
    private lateinit var app: GeminiSiblingApp
    
    private var engineService: EngineService? = null
    private var serviceBound = false
    
    private lateinit var engineClient: EngineClient
    
    private val consoleBuffer = SpannableStringBuilder()
    private val dateFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    
    // Project Management
    private lateinit var projectRepository: ProjectRepository
    private lateinit var projectAdapter: ProjectAdapter
    
    // File Tree
    private lateinit var fileTreeAdapter: FileTreeAdapter
    
    // State
    private var currentProjectId: String? = null // Null = Main Mode
    
    // Colors
    private var colorStdout = 0
    private var colorStderr = 0
    private var colorSystem = 0
    private var colorInfo = 0
    
    // --- Service Connection ---
    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as EngineService.LocalBinder
            engineService = binder.getService()
            serviceBound = true
            
            // Set up state callback
            engineService?.setStateCallback(object : EngineService.StateCallback {
                override fun onStateChanged(projectId: String?, state: EngineService.State, message: String?) {
                    // Update global status if Main
                    if (projectId == null) {
                        runOnUiThread { updateGlobalStatus(state, message) }
                    }
                }
                
                override fun onOutput(projectId: String?, type: EngineService.OutputType, line: String) {
                    // Route output:
                    // If currentProjectId matches source projectId (null==null or match), show it.
                    if (currentProjectId == projectId) {
                        runOnUiThread {
                            when (type) {
                                EngineService.OutputType.STDOUT -> appendConsole(line, colorStdout)
                                EngineService.OutputType.STDERR -> appendConsole(line, colorStderr)
                                EngineService.OutputType.SYSTEM -> appendConsole("[SYS] $line", colorSystem)
                            }
                        }
                    }
                }
                
                override fun onProjectStatusChanged(statuses: Map<String, EngineService.State>) {
                     runOnUiThread {
                         projectAdapter.updateStatuses(statuses)
                     }
                }
            })
            
            // Initial Sync
            updateGlobalStatus(engineService?.getState(null) ?: EngineService.State.STOPPED)
            syncOutputBuffer()
        }
        
        override fun onServiceDisconnected(name: ComponentName?) {
            engineService?.setStateCallback(null)
            engineService = null
            serviceBound = false
            updateGlobalStatus(EngineService.State.STOPPED)
        }
    }
    
    // --- Lifecycle ---
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        binding = ActivityConsoleBinding.inflate(layoutInflater)
        setContentView(binding.root)
        
        app = application as GeminiSiblingApp
        projectRepository = ProjectRepository(this)
        
        // Request Permissions
        checkPermissions()
        
        // Start Global Engine
        EngineService.start(this)
        
        // Engine Client (Default Port initially, updated dynamically)
        engineClient = EngineClient(port = app.getEnginePort())
        
        initColors()
        setupUI()
        setupProjectList()
        setupFileTree()
        
        // Welcome message
        appendConsole("Global Context (Main Engine)", colorInfo)
        
        // Handle initial intent
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent?.let { handleIntent(it) }
    }
    
    // --- Setup ---

    private fun initColors() {
        colorStdout = ContextCompat.getColor(this, R.color.console_text_stdout)
        colorStderr = ContextCompat.getColor(this, R.color.console_text_stderr)
        colorSystem = ContextCompat.getColor(this, R.color.console_text_system)
        colorInfo = ContextCompat.getColor(this, R.color.console_text_info)
    }

    private fun setupUI() {
        binding.btnSend.setOnClickListener { sendCommand() }
        binding.btnClear.setOnClickListener { clearConsole() }
        binding.btnSettingsContainer.setOnClickListener { startActivity(Intent(this, SettingsActivity::class.java)) }

        // Sidebar Navigation
        binding.btnDirectChat.setOnClickListener { switchToGlobalChat() }
        binding.btnProjects.setOnClickListener { showProjectsMode() }
        
        binding.fabNewProject.setOnClickListener { showNewProjectDialog() }

        // Sidebar Collapse
        var isExpanded = true
        binding.btnCollapse.setOnClickListener {
            isExpanded = !isExpanded
            val params = binding.sidebarContainer.layoutParams
            if (isExpanded) {
                params.width = (240 * resources.displayMetrics.density).toInt()
                binding.headerTitle.visibility = View.VISIBLE
                binding.chatLabel.visibility = View.VISIBLE
                binding.projectsLabel.visibility = View.VISIBLE
                binding.settingsLabel.visibility = View.VISIBLE
                binding.statusText.visibility = View.VISIBLE
                binding.btnCollapse.rotation = 0f
                binding.headerIcon.visibility = View.VISIBLE
            } else {
                params.width = (80 * resources.displayMetrics.density).toInt()
                binding.headerTitle.visibility = View.GONE
                binding.chatLabel.visibility = View.GONE
                binding.projectsLabel.visibility = View.GONE
                binding.settingsLabel.visibility = View.GONE
                binding.statusText.visibility = View.GONE
                binding.btnCollapse.rotation = 180f
                binding.headerIcon.visibility = View.GONE
            }
            binding.sidebarContainer.layoutParams = params
        }
        
        binding.commandInput.setOnKeyListener { _, keyCode, event ->
            if (keyCode == android.view.KeyEvent.KEYCODE_ENTER && event.action == android.view.KeyEvent.ACTION_DOWN) {
                if (!event.isShiftPressed) { sendCommand(); return@setOnKeyListener true }
            }
            false
        }
        
        binding.commandInput.requestFocus()
    }

    private fun setupProjectList() {
        binding.rvProjects.layoutManager = LinearLayoutManager(this)
        projectAdapter = ProjectAdapter(emptyList()) { project ->
            openProject(project)
        }
        binding.rvProjects.adapter = projectAdapter
    }
    
    private fun setupFileTree() {
        binding.btnFileTreeRefresh.setOnClickListener {
            // Animation
            it.animate().rotationBy(360f).setDuration(500).start()
            fileTreeAdapter.reload()
        }

        binding.rvFileTree.layoutManager = LinearLayoutManager(this)
        fileTreeAdapter = FileTreeAdapter(null) { file ->
            showFilePreview(file)
        }
        binding.rvFileTree.adapter = fileTreeAdapter
    }
    
    private fun showFilePreview(file: File) {
        // Simple file size check
        if (file.length() > 1024 * 1024) { // > 1MB
            Toast.makeText(this, "File too large to preview (>1MB)", Toast.LENGTH_SHORT).show()
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_file_viewer, null)
        val tvFileName: TextView = dialogView.findViewById(R.id.tvFileName)
        val tvLineNumbers: TextView = dialogView.findViewById(R.id.tvLineNumbers)
        val tvContent: TextView = dialogView.findViewById(R.id.tvFileContent)
        val btnClose: View = dialogView.findViewById(R.id.btnClose)

        tvFileName.text = file.name

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        btnClose.setOnClickListener { dialog.dismiss() }

        // Async load content
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                val text = file.readText()
                val lineCount = text.lines().size
                val lineNumbers = (1..lineCount).joinToString("\n")
                
                // Highlight
                val highlighted = SyntaxHighlighter.highlight(text, file.name)
                
                launch(Dispatchers.Main) {
                    tvContent.text = highlighted
                    tvLineNumbers.text = lineNumbers
                }
            } catch (e: Exception) {
                launch(Dispatchers.Main) {
                    tvContent.text = "Error reading file: ${e.message}"
                }
            }
        }
        
        dialog.show()
        // Resize dialog to be larger
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.9).toInt(), (resources.displayMetrics.heightPixels * 0.8).toInt())
    }

    // --- Navigation Logic ---

    private fun switchToGlobalChat() {
        showConsoleMode()
        syncOutputBuffer()
        appendConsole("Switched to Global Chat.", colorInfo)
    }

    private fun showConsoleMode() {
        currentProjectId = null // Main engine
        binding.llConsoleContainer.visibility = View.VISIBLE
        binding.flProjectsContainer.visibility = View.GONE
        binding.headerTitle.text = "Direct Chat"
        binding.fileTreeContainer.visibility = View.GONE
        binding.vSeparator.visibility = View.GONE
        binding.btnProjectRestart.visibility = View.GONE
        
        engineService?.setActiveProject(null)
    }

    private fun showProjectsMode() {
        binding.llConsoleContainer.visibility = View.GONE
        binding.flProjectsContainer.visibility = View.VISIBLE
        binding.headerTitle.text = "Projects"
        binding.btnProjectRestart.visibility = View.GONE
        
        // Refresh project list if needed
    }
    
    private fun openProject(project: Project) {
        currentProjectId = project.id
        engineService?.setActiveProject(project.id)
        
        binding.headerTitle.text = "Project: ${project.name}"
        binding.llConsoleContainer.visibility = View.VISIBLE
        binding.flProjectsContainer.visibility = View.GONE
        binding.btnProjectRestart.visibility = View.VISIBLE
        
        // Show File Tree
        binding.fileTreeContainer.visibility = View.VISIBLE
        binding.vSeparator.visibility = View.VISIBLE
        
        // Load File Tree
        fileTreeAdapter.updateRoot(File(project.path))
        
        syncOutputBuffer()
        appendConsole("Opened Project: ${project.name}", colorInfo)
        
        // Auto-start engine if not running
        val state = engineService?.getState(project.id)
        if (state == EngineService.State.STOPPED || state == null) {
            appendConsole("Starting project engine...", colorSystem)
            EngineService.startProject(this, project.id, project.path)
        } else {
            appendConsole("Attached to running project engine.", colorInfo)
        }
    }

    private fun handleIntent(intent: Intent) {
        // Deep link handling logic if needed
        // For now, standard flow
    }

    // --- Project Logic ---

    private fun loadProjects() {
        val projects = projectRepository.getProjects()
        projectAdapter.update(projects)
        
        if (projects.isEmpty()) {
            binding.tvEmptyProjects.visibility = View.VISIBLE
            binding.rvProjects.visibility = View.GONE
        } else {
            binding.tvEmptyProjects.visibility = View.GONE
            binding.rvProjects.visibility = View.VISIBLE
        }
    }
    
    private fun showNewProjectDialog() {
        // ... (Same as before, simplified for brevity) ...
        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_new_project, null)
        val nameInput: EditText = dialogView.findViewById(R.id.dialogProjectName)
        val typeGroup: RadioGroup = dialogView.findViewById(R.id.dialogProjectTypeGroup)
        val storageGroup: RadioGroup = dialogView.findViewById(R.id.dialogStorageGroup)

        AlertDialog.Builder(this)
            .setTitle("New Project")
            .setView(dialogView)
            .setPositiveButton("Create") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isNotEmpty()) {
                    val type = when (typeGroup.checkedRadioButtonId) {
                        R.id.radioTypeAndroid -> ProjectType.ANDROID_APP
                        R.id.radioTypeNode -> ProjectType.NODEJS_APP
                        R.id.radioTypePythonFastApi -> ProjectType.PYTHON_FASTAPI
                        else -> ProjectType.ANDROID_APP
                    }
                    val isExternal = storageGroup.checkedRadioButtonId == R.id.radioStorageExternal
                    createProject(name, type, if (isExternal) StorageType.EXTERNAL_SD else StorageType.INTERNAL)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
    
    private fun createProject(name: String, type: ProjectType, storageType: StorageType) {
        // ... (Same implementation) ...
         try {
            val baseDir = if (storageType == StorageType.EXTERNAL_SD) Environment.getExternalStorageDirectory() else filesDir
            val projectPath = File(baseDir, "leda/projects/$name").absolutePath
            
            if (File(projectPath).exists()) {
                Toast.makeText(this, "Exists!", Toast.LENGTH_SHORT).show()
                return
            }

            val project = Project(
                id = UUID.randomUUID().toString(),
                name = name,
                path = projectPath,
                storageType = storageType,
                projectType = type
            )

            ProjectScaffolder.scaffold(this, project)
            projectRepository.saveProject(project)
            
            loadProjects()
            openProject(project) // Auto open

        } catch (e: Exception) {
            Toast.makeText(this, "Error: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    // --- Command & Console ---

    private fun sendCommand() {
        val command = binding.commandInput.text?.toString()?.trim() ?: return
        if (command.isEmpty()) return
        binding.commandInput.text?.clear()
        
        // Manual UI clear command
        if (command.equals("/clear", ignoreCase = true)) {
            clearConsole()
            return
        }

        val timestamp = dateFormat.format(Date())
        // Echo to console
        appendConsole("[$timestamp] > $command\n", colorInfo)
        
        if (engineService == null || !serviceBound) {
            appendConsole("Error: Service not bound.", colorStderr)
            return
        }
        
        // Send to Process Stdin
        engineService?.writeToProcess(currentProjectId, command + "\n")
    }

    private fun clearConsole() {
        consoleBuffer.clear()
        binding.consoleOutput.text = ""
        appendConsole("Console buffer flushed.\n", colorSystem)
    }
    
    private fun syncOutputBuffer() {
        if (!serviceBound) return
        val buffer = engineService?.getOutputBuffer(currentProjectId) ?: return
        
        consoleBuffer.clear()
        binding.consoleOutput.text = ""
        
        buffer.forEach {
            when (it.type) {
                EngineService.OutputType.STDOUT -> appendConsole(it.line, colorStdout)
                EngineService.OutputType.STDERR -> appendConsole(it.line, colorStderr)
                EngineService.OutputType.SYSTEM -> appendConsole("[SYS] ${it.line}", colorSystem)
            }
        }
    }
    
    private fun appendConsole(text: String, color: Int) {
        val spannable = SpannableStringBuilder(text)
        spannable.setSpan(ForegroundColorSpan(color), 0, spannable.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        consoleBuffer.append(spannable)
        
        // Trim logic: Keep only the last MAX_CONSOLE_LINES
        val lines = consoleBuffer.split("\n")
        if (lines.size > MAX_CONSOLE_LINES) {
            val linesToRemove = lines.size - MAX_CONSOLE_LINES
            var charsToRemove = 0
            for (i in 0 until linesToRemove) {
                charsToRemove += lines[i].length + 1 // +1 for the newline
            }
            if (charsToRemove > 0 && charsToRemove <= consoleBuffer.length) {
                consoleBuffer.delete(0, charsToRemove)
            }
        }
        
        binding.consoleOutput.text = consoleBuffer
        binding.consoleScrollView.post { binding.consoleScrollView.fullScroll(View.FOCUS_DOWN) }
    }
    
    private fun updateGlobalStatus(state: EngineService.State, message: String? = null) {
        // Update Bottom Bar
        val (text, colorRes) = when (state) {
            EngineService.State.RUNNING -> "Running" to R.color.status_running
            else -> state.name to R.color.status_stopped
        }
        binding.statusText.text = text
        binding.statusIndicator.setBackgroundColor(ContextCompat.getColor(this, colorRes))
    }

    // --- Permissions ---

    private fun checkPermissions() {
        val permissions = mutableListOf(
            android.Manifest.permission.READ_EXTERNAL_STORAGE,
            android.Manifest.permission.WRITE_EXTERNAL_STORAGE
        )

        val missingPermissions = permissions.filter {
            ContextCompat.checkSelfPermission(this, it) != android.content.pm.PackageManager.PERMISSION_GRANTED
        }

        if (missingPermissions.isNotEmpty()) {
            androidx.core.app.ActivityCompat.requestPermissions(
                this,
                missingPermissions.toTypedArray(),
                PERMISSION_REQUEST_CODE
            )
        }

        // Special handling for Android 11+ MANAGE_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager()) {
                showManageStorageDialog()
            }
        }
    }

    private fun showManageStorageDialog() {
        AlertDialog.Builder(this)
            .setTitle("All Files Access Required")
            .setMessage("Leda needs 'All Files Access' to manage projects on external storage. Please enable it in the next screen.")
            .setPositiveButton("Settings") { _, _ ->
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION)
                    intent.addCategory("android.intent.category.DEFAULT")
                    intent.data = Uri.parse(String.format("package:%s", packageName))
                    startActivity(intent)
                } catch (e: Exception) {
                    val intent = Intent()
                    intent.action = Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION
                    startActivity(intent)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == PERMISSION_REQUEST_CODE) {
            if (grantResults.isNotEmpty() && grantResults.all { it == android.content.pm.PackageManager.PERMISSION_GRANTED }) {
                Toast.makeText(this, "Permissions Granted", Toast.LENGTH_SHORT).show()
                loadProjects()
            } else {
                Toast.makeText(this, "Permissions required for storage access", Toast.LENGTH_LONG).show()
            }
        }
    }
    
    // --- Lifecycle Plumbing ---
    override fun onStart() { 
        super.onStart()
        loadProjects()
        bindService(Intent(this, EngineService::class.java), serviceConnection, Context.BIND_AUTO_CREATE) 
    }
    override fun onStop() { super.onStop(); if (serviceBound) unbindService(serviceConnection); serviceBound = false }
    
    // --- Adapter ---
    class ProjectAdapter(
        private var projects: List<Project>,
        private val onClick: (Project) -> Unit
    ) : RecyclerView.Adapter<ProjectAdapter.ProjectViewHolder>() {
        
        private val statuses = mutableMapOf<String, EngineService.State>()

        class ProjectViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val name: TextView = view.findViewById(R.id.projectName)
            val path: TextView = view.findViewById(R.id.projectPath)
            val led: ImageView = view.findViewById(R.id.ivStatusLed)
            // ...
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ProjectViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_project, parent, false)
            return ProjectViewHolder(view)
        }

        override fun onBindViewHolder(holder: ProjectViewHolder, position: Int) {
            val project = projects[position]
            holder.name.text = project.name
            holder.path.text = project.path
            
            // LED Status
            val state = statuses[project.id] ?: EngineService.State.STOPPED
            val color = if (state == EngineService.State.RUNNING) Color.GREEN else Color.GRAY
            holder.led.setColorFilter(color)
            
            holder.itemView.setOnClickListener { onClick(project) }
        }

        override fun getItemCount() = projects.size

        fun update(newProjects: List<Project>) {
            projects = newProjects
            notifyDataSetChanged()
        }
        
        fun updateStatuses(newStatuses: Map<String, EngineService.State>) {
            statuses.clear()
            statuses.putAll(newStatuses)
            notifyDataSetChanged()
        }
    }
}
