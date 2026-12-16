package com.stanaudio.app.importing

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.stanaudio.core.model.Asset
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.engine.importing.AudioImporter
import com.stanaudio.engine.importing.ContentHasher
import com.stanaudio.engine.importing.ImportError
import com.stanaudio.engine.importing.ImportException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Queue of file imports into the current project (TRD 4.3).
 * Files are converted one at a time in the background; editing is not blocked.
 */
class ImportManager(
    private val context: Context,
    private val store: ProjectStore,
    scope: CoroutineScope,
    private val currentProject: () -> Project?,
    private val updateProject: suspend (transform: (Project) -> Project) -> Unit,
) {
    enum class Phase { QUEUED, READING, CONVERTING, FAILED }

    data class ImportJob(
        val id: String,
        val displayName: String,
        val phase: Phase,
        /** 0..1 while converting, null when indeterminate. */
        val progress: Float? = null,
        val error: ImportError? = null,
    )

    /** Imports started together are placed one after another from the cursor (FR-I6). */
    private class Batch(val trackId: String, var nextStartFrame: Long)

    private class Request(val id: String, val uri: Uri, val displayName: String, val batch: Batch)

    private val _jobs = MutableStateFlow<List<ImportJob>>(emptyList())
    val jobs: StateFlow<List<ImportJob>> = _jobs.asStateFlow()

    private val queue = Channel<Request>(Channel.UNLIMITED)
    private val running = mutableMapOf<String, Job>()
    private val importer = AudioImporter(context)

    init {
        scope.launch {
            for (request in queue) process(request)
        }
    }

    fun enqueue(uris: List<Uri>, trackId: String, startFrame: Long) {
        if (uris.isEmpty()) return
        val batch = Batch(trackId, startFrame)
        for (uri in uris) {
            val request = Request(UUID.randomUUID().toString(), uri, displayName(uri), batch)
            _jobs.update { it + ImportJob(request.id, request.displayName, Phase.QUEUED) }
            queue.trySend(request)
        }
    }

    /** Cancels everything (the project is being closed). */
    fun cancelAll() {
        synchronized(running) { running.values.forEach { it.cancel() } }
        _jobs.value = emptyList()
    }

    /** Cancels a queued or running import, or dismisses a failed one. */
    fun cancel(jobId: String) {
        synchronized(running) { running[jobId] }?.cancel()
        _jobs.update { jobs -> jobs.filterNot { it.id == jobId } }
    }

    private suspend fun process(request: Request) {
        if (_jobs.value.none { it.id == request.id }) return // cancelled while queued
        coroutineScope {
            val job = launch(Dispatchers.IO) { runImport(request) }
            synchronized(running) { running[request.id] = job }
            job.join()
            synchronized(running) { running.remove(request.id) }
        }
    }

    private suspend fun runImport(request: Request) {
        val project = currentProject() ?: return
        try {
            setJob(request.id) { it.copy(phase = Phase.READING, progress = null) }
            val hash = context.contentResolver.openInputStream(request.uri)?.use { ContentHasher.sha256(it) }
                ?: throw ImportException(ImportError.IO)

            val existing = ProjectEditor.findAssetByHash(project, hash)
            val asset = existing ?: convert(project.id, request, hash)
            updateProject { p ->
                val withAsset = if (ProjectEditor.findAssetByHash(p, hash) == null) ProjectEditor.addAsset(p, asset) else p
                val assetId = ProjectEditor.findAssetByHash(withAsset, hash)!!.id
                val trackId = withAsset.tracks.firstOrNull { it.id == request.batch.trackId }?.id
                    ?: withAsset.tracks.first().id
                ProjectEditor.addClip(withAsset, trackId, UUID.randomUUID().toString(), assetId, request.batch.nextStartFrame)
            }
            request.batch.nextStartFrame += asset.lengthFrames
            _jobs.update { jobs -> jobs.filterNot { it.id == request.id } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ImportException) {
            setJob(request.id) { it.copy(phase = Phase.FAILED, error = e.error, progress = null) }
        } catch (e: Exception) {
            setJob(request.id) { it.copy(phase = Phase.FAILED, error = ImportError.IO, progress = null) }
        }
    }

    private suspend fun convert(projectId: String, request: Request, hash: String): Asset {
        val assetId = UUID.randomUUID().toString()
        val wav = store.assetWav(projectId, assetId)
        val peaks = store.assetPeaks(projectId, assetId)
        wav.parentFile?.mkdirs()
        setJob(request.id) { it.copy(phase = Phase.CONVERTING, progress = 0f) }
        var lastReported = -1
        val result = importer.import(request.uri, wav, peaks) { fraction ->
            val percent = (fraction * 100).toInt()
            if (percent != lastReported) {
                lastReported = percent
                setJob(request.id) { it.copy(progress = fraction) }
            }
        }
        return Asset(
            id = assetId,
            originalName = request.displayName,
            contentHash = hash,
            lengthFrames = result.frames,
            file = "assets/${wav.name}",
        )
    }

    private fun setJob(id: String, transform: (ImportJob) -> ImportJob) {
        _jobs.update { jobs -> jobs.map { if (it.id == id) transform(it) else it } }
    }

    private fun displayName(uri: Uri): String {
        val fromProvider = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        return fromProvider ?: uri.lastPathSegment?.substringAfterLast('/') ?: uri.toString()
    }
}
