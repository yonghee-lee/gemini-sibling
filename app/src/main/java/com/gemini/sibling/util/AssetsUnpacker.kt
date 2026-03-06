package com.gemini.sibling.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.FileOutputStream
import java.util.zip.ZipInputStream

/**
 * Utility class for unpacking assets to internal storage.
 * Handles extraction of Node runtime and toolchain binaries.
 */
object AssetsUnpacker {
    
    private const val TAG = "AssetsUnpacker"
    
    // Marker file to track if assets have been unpacked
    private const val UNPACK_MARKER = ".unpacked"
    private const val VERSION_FILE = ".version"
    
    // Current version - increment when assets change
    private const val ASSETS_VERSION = "2.1.0"
    
    /**
     * Unpack result status
     */
    sealed class UnpackResult {
        object Success : UnpackResult()
        object AlreadyUnpacked : UnpackResult()
        data class Error(val message: String, val exception: Exception? = null) : UnpackResult()
    }
    
    /**
     * Callback interface for progress updates
     */
    interface ProgressCallback {
        fun onProgress(current: Int, total: Int, currentFile: String)
        fun onComplete()
        fun onError(message: String)
    }
    
    /**
     * Check if assets need to be unpacked.
     */
    fun needsUnpack(targetDir: File): Boolean {
        val versionFile = File(targetDir, VERSION_FILE)
        if (!versionFile.exists()) return true
        
        return try {
            val currentVersion = versionFile.readText().trim()
            currentVersion != ASSETS_VERSION
        } catch (e: Exception) {
            true
        }
    }
    
    /**
     * Unpack a directory of assets to target location.
     * 
     * @param context Application context
     * @param assetPath Path within assets folder (e.g., "runtime" or "toolchain")
     * @param targetDir Target directory in internal storage
     * @param callback Optional progress callback
     * @return UnpackResult indicating success or failure
     */
    suspend fun unpackAssets(
        context: Context,
        assetPath: String,
        targetDir: File,
        callback: ProgressCallback? = null
    ): UnpackResult = withContext(Dispatchers.IO) {
        try {
            // Check if already unpacked with current version
            if (!needsUnpack(targetDir)) {
                Log.d(TAG, "Assets already unpacked: $assetPath")
                return@withContext UnpackResult.AlreadyUnpacked
            }
            
            Log.d(TAG, "Starting unpack: $assetPath -> ${targetDir.absolutePath}")
            
            // Clean up legacy toolchain directory if it exists to avoid confusion
            val legacyDir = File(context.filesDir, "toolchain")
            if (legacyDir.exists()) {
                legacyDir.deleteRecursively()
                Log.d(TAG, "Deleted legacy toolchain directory")
            }
            
            // Create target directory
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                return@withContext UnpackResult.Error("Failed to create directory: ${targetDir.absolutePath}")
            }
            
            // Get list of all files to unpack
            val assetManager = context.assets
            val files = collectAssetFiles(context, assetPath)
            
            if (files.isEmpty()) {
                Log.w(TAG, "No files found in asset path: $assetPath")
                // Create version marker even if empty (placeholder mode)
                writeVersionMarker(targetDir)
                return@withContext UnpackResult.Success
            }
            
            Log.d(TAG, "Found ${files.size} files to unpack")
            
            // Unpack each file
            files.forEachIndexed { index, assetFile ->
                val relativePath = assetFile.removePrefix("$assetPath/")
                val targetFile = File(targetDir, relativePath)
                
                callback?.onProgress(index + 1, files.size, relativePath)
                
                // Create parent directories
                targetFile.parentFile?.let { parent ->
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IOException("Failed to create directory: ${parent.absolutePath}")
                    }
                }
                
                // Copy file
                assetManager.open(assetFile).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        input.copyTo(output)
                    }
                }
                
                // Make binaries executable
                if (isBinaryFile(relativePath)) {
                    targetFile.setExecutable(true, false)
                    Log.d(TAG, "Set executable: $relativePath")
                }
            }
            
            // Write version marker
            writeVersionMarker(targetDir)
            
            callback?.onComplete()
            Log.d(TAG, "Unpack complete: $assetPath")
            
            UnpackResult.Success
            
        } catch (e: Exception) {
            Log.e(TAG, "Unpack failed: ${e.message}", e)
            callback?.onError(e.message ?: "Unknown error")
            UnpackResult.Error(e.message ?: "Unknown error", e)
        }
    }
    
    /**
     * Unpack a ZIP file from assets.
     */
    suspend fun unpackZip(
        context: Context,
        assetPath: String,
        targetDir: File,
        callback: ProgressCallback? = null
    ): UnpackResult = withContext(Dispatchers.IO) {
        try {
            if (!needsUnpack(targetDir)) {
                return@withContext UnpackResult.AlreadyUnpacked
            }
            
            if (!targetDir.exists() && !targetDir.mkdirs()) {
                return@withContext UnpackResult.Error("Failed to create directory")
            }
            
            context.assets.open(assetPath).buffered().use { inputStream ->
                ZipInputStream(inputStream).use { zipStream ->
                    var entry = zipStream.nextEntry
                    var count = 0
                    val buffer = ByteArray(8192)
                    
                    while (entry != null) {
                        val targetFile = File(targetDir, entry.name)
                        
                        // Prevent Zip Slip vulnerability
                        if (!targetFile.canonicalPath.startsWith(targetDir.canonicalPath)) {
                            throw SecurityException("Zip Slip vulnerability detected: ${entry.name}")
                        }
                        
                        if (entry.isDirectory) {
                            targetFile.mkdirs()
                        } else {
                            targetFile.parentFile?.mkdirs()
                            FileOutputStream(targetFile).buffered().use { output ->
                                var len: Int
                                while (zipStream.read(buffer).also { len = it } > 0) {
                                    output.write(buffer, 0, len)
                                }
                            }
                            
                            if (isBinaryFile(entry.name)) {
                                targetFile.setExecutable(true, false)
                            }
                        }
                        
                        count++
                        if (count % 100 == 0) {
                             callback?.onProgress(count, -1, entry.name)
                        }
                        zipStream.closeEntry()
                        entry = zipStream.nextEntry
                    }
                }
            }
            
            writeVersionMarker(targetDir)
            callback?.onComplete()
            
            UnpackResult.Success
            
        } catch (e: Exception) {
            Log.e(TAG, "Unpack ZIP failed: ${e.message}", e)
            callback?.onError(e.message ?: "Unknown error")
            UnpackResult.Error(e.message ?: "Unknown error", e)
        }
    }
    
    /**
     * Recursively collect all files in an asset directory.
     */
    private fun collectAssetFiles(context: Context, path: String): List<String> {
        val result = mutableListOf<String>()
        val assetManager = context.assets
        
        try {
            val files = assetManager.list(path) ?: return result
            
            for (file in files) {
                val fullPath = "$path/$file"
                val subFiles = assetManager.list(fullPath)
                
                if (subFiles.isNullOrEmpty()) {
                    // It's a file
                    result.add(fullPath)
                } else {
                    // It's a directory, recurse
                    result.addAll(collectAssetFiles(context, fullPath))
                }
            }
        } catch (e: IOException) {
            Log.e(TAG, "Error listing assets: $path", e)
        }
        
        return result
    }
    
    /**
     * Check if a file should be marked as executable.
     */
    private fun isBinaryFile(path: String): Boolean {
        val lowerPath = path.lowercase()
        
        // Explicit binary directories
        if (lowerPath.contains("/bin/") || lowerPath.endsWith("/bin") || lowerPath.contains("/lib/")) {
            // Exceptions: .jar, .properties, .conf, .txt in bin/lib dirs are NOT binaries (unless they are scripts)
            if (lowerPath.endsWith(".jar") || lowerPath.endsWith(".properties") || lowerPath.endsWith(".conf") || lowerPath.endsWith(".txt")) {
                return false
            }
            return true
        }
        
        // Specific binary names
        val binaryNames = listOf("node", "aapt2", "zipalign", "d8", "javac", "java", "apksigner", "gradle", "jar", "keytool")
        val fileName = path.substringAfterLast("/")
        if (binaryNames.any { fileName == it || fileName.startsWith("$it.") }) {
            return true
        }
        
        // Shell scripts and Shared Libraries
        if (lowerPath.endsWith(".sh") || lowerPath.endsWith(".so") || lowerPath.contains(".so.")) {
            return true
        }
        
        return false
    }
    
    /**
     * Write version marker file.
     */
    private fun writeVersionMarker(targetDir: File) {
        try {
            File(targetDir, VERSION_FILE).writeText(ASSETS_VERSION)
            File(targetDir, UNPACK_MARKER).createNewFile()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to write version marker", e)
        }
    }
    
    /**
     * Set executable permissions on all binaries in a directory.
     */
    suspend fun setExecutablePermissions(dir: File): Boolean = withContext(Dispatchers.IO) {
        try {
            if (!dir.exists()) return@withContext false
            
            dir.walkTopDown().forEach { file ->
                if (file.isFile && isBinaryFile(file.path)) {
                    file.setExecutable(true, false)
                    Log.d(TAG, "chmod +x: ${file.name}")
                }
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to set permissions", e)
            false
        }
    }
    
    /**
     * Clean up unpacked files (for re-extraction).
     */
    suspend fun cleanUnpackedFiles(targetDir: File): Boolean = withContext(Dispatchers.IO) {
        try {
            if (targetDir.exists()) {
                targetDir.deleteRecursively()
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to clean files", e)
            false
        }
    }
}
