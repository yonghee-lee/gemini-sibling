package com.gemini.sibling.domain

import java.io.File

enum class StorageType {
    INTERNAL,
    EXTERNAL_SD
}

enum class ProjectType {
    ANDROID_APP,
    NODEJS_APP,
    PYTHON_FASTAPI
}

data class Project(
    val id: String,
    val name: String,
    val path: String,
    val storageType: StorageType,
    val projectType: ProjectType,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun getFile(): File = File(path)
}
