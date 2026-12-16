package com.stanaudio.core.model

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * Stores projects on disk (TRD 6.1):
 * ```
 * <root>/<projectId>/project.json
 * <root>/<projectId>/assets/<assetId>.wav | .peaks
 * ```
 * `project.json` is written atomically (temp file + rename), so a crash never leaves a half-written file.
 */
class ProjectStore(private val root: File) {

    data class Summary(val id: String, val name: String, val updatedAt: String)

    fun projectDir(projectId: String) = File(root, projectId)
    fun assetsDir(projectId: String) = File(projectDir(projectId), ASSETS_DIR)
    fun assetWav(projectId: String, assetId: String) = File(assetsDir(projectId), "$assetId.wav")
    fun assetPeaks(projectId: String, assetId: String) = File(assetsDir(projectId), "$assetId.peaks")
    private fun projectFile(projectId: String) = File(projectDir(projectId), PROJECT_FILE)

    fun save(project: Project) {
        val dir = projectDir(project.id)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        assetsDir(project.id).mkdirs()
        val target = projectFile(project.id)
        val temp = File(dir, "$PROJECT_FILE.tmp")
        temp.writeText(ProjectJson.encode(project))
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    fun load(projectId: String): Project = ProjectJson.decode(projectFile(projectId).readText())

    fun list(): List<Summary> =
        (root.listFiles() ?: emptyArray())
            .filter { File(it, PROJECT_FILE).isFile }
            .mapNotNull { dir -> runCatching { load(dir.name) }.getOrNull() }
            .map { Summary(it.id, it.name, it.updatedAt) }
            .sortedByDescending { it.updatedAt }

    fun mostRecent(): Project? = list().firstOrNull()?.let { load(it.id) }

    fun delete(projectId: String) {
        projectDir(projectId).deleteRecursively()
    }

    /** Deletes asset files that the project no longer references. */
    fun collectGarbage(project: Project) {
        val keep = project.assets.map { it.id }.toSet()
        assetsDir(project.id).listFiles()?.forEach { file ->
            if (file.nameWithoutExtension !in keep) file.delete()
        }
    }

    private companion object {
        const val PROJECT_FILE = "project.json"
        const val ASSETS_DIR = "assets"
    }
}
