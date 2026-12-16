package com.stanaudio.app.export

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import com.stanaudio.app.playback.PlaybackMapper
import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.ProjectEditor
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.engine.export.ExportResult
import com.stanaudio.engine.export.Exporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume

/** What to export and where (null destination = Music/StanAudio). */
data class ExportRequest(
    val projectId: String,
    val settings: ExportSettings,
    val destination: Uri? = null,
)

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val projectName: String, val fraction: Float) : ExportState
    data class Done(
        val uri: Uri,
        val fileName: String,
        /** "Music/StanAudio" or null when the user picked the place. */
        val folder: String?,
        val mimeType: String,
        val limited: Boolean,
    ) : ExportState
    data class Failed(val reason: Reason) : ExportState {
        enum class Reason { EMPTY, NO_PERMISSION, IO }
    }
}

/**
 * Runs exports (TRD 4.6) and publishes their state. One export at a time; the foreground
 * ExportService drives it so it keeps going while the app is in the background (FR-X7).
 */
object ExportCenter {

    const val FOLDER = "StanAudio"

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state.asStateFlow()

    fun dismiss() {
        if (_state.value !is ExportState.Running) _state.value = ExportState.Idle
    }

    /** Renders into a temp file, then moves it to the destination. Cancellation leaves no file behind. */
    suspend fun run(context: Context, request: ExportRequest): ExportState {
        val store = ProjectStore(File(context.filesDir, "projects"))
        val project = withContext(Dispatchers.IO) { store.load(request.projectId) }
        val settings = request.settings
        val fileName = ExportSpec.fileName(project.name, settings)
        val mime = ExportSpec.mimeType(settings)
        _state.value = ExportState.Running(project.name, 0f)

        if (ProjectEditor.lengthFrames(project) == 0L) return finish(ExportState.Failed(ExportState.Failed.Reason.EMPTY))
        if (request.destination == null && Build.VERSION.SDK_INT < Build.VERSION_CODES.Q &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        ) {
            return finish(ExportState.Failed(ExportState.Failed.Reason.NO_PERMISSION))
        }

        val temp = File(File(context.cacheDir, "export").apply { mkdirs() }, "render.${ExportSpec.extension(settings)}")
        try {
            val result = Exporter.export(
                tracks = PlaybackMapper.layout(project, store),
                trackParams = PlaybackMapper.trackParams(project),
                masterGainDb = project.masterGainDb.toFloat(),
                options = ExportSpec.options(settings, project.name),
                out = temp,
            ) { fraction -> _state.value = ExportState.Running(project.name, fraction * 0.97f) }
            when (result.status) {
                ExportResult.Status.OK -> Unit
                ExportResult.Status.EMPTY -> return finish(ExportState.Failed(ExportState.Failed.Reason.EMPTY))
                else -> return finish(ExportState.Failed(ExportState.Failed.Reason.IO))
            }
            val (uri, folder) = withContext(Dispatchers.IO) { publish(context, temp, fileName, mime, request.destination) }
            return finish(ExportState.Done(uri, fileName, folder, mime, result.limited))
        } catch (e: CancellationException) {
            _state.value = ExportState.Idle
            throw e
        } catch (e: IOException) {
            return finish(ExportState.Failed(ExportState.Failed.Reason.IO))
        } catch (e: SecurityException) {
            return finish(ExportState.Failed(ExportState.Failed.Reason.NO_PERMISSION))
        } finally {
            temp.delete()
        }
    }

    private fun finish(state: ExportState): ExportState {
        _state.value = state
        return state
    }

    /** Copies the rendered file to its destination (FR-X6). Returns its uri and folder label. */
    private suspend fun publish(context: Context, file: File, fileName: String, mime: String, destination: Uri?): Pair<Uri, String?> {
        val resolver = context.contentResolver
        if (destination != null) {
            resolver.openOutputStream(destination, "wt")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("cannot write $destination")
            return destination to null
        }
        val folder = "${Environment.DIRECTORY_MUSIC}/$FOLDER"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, folder)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val uri = resolver.insert(collection, values) ?: throw IOException("MediaStore insert failed")
            try {
                resolver.openOutputStream(uri, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                    ?: throw IOException("cannot write $uri")
                resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            } catch (e: Exception) {
                resolver.delete(uri, null, null)
                throw e
            }
            return uri to folder
        }
        // Android 8–9: the public Music folder, then let the media scanner index the file.
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), FOLDER)
        if (!dir.isDirectory && !dir.mkdirs()) throw IOException("cannot create $dir")
        val target = uniqueFile(dir, fileName)
        file.copyTo(target, overwrite = false)
        val uri = suspendCancellableCoroutine { cont ->
            MediaScannerConnection.scanFile(context, arrayOf(target.absolutePath), arrayOf(mime)) { _, uri ->
                cont.resume(uri ?: Uri.fromFile(target))
            }
        }
        return uri to folder
    }

    /** "name.mp3", "name (1).mp3", … */
    private fun uniqueFile(dir: File, fileName: String): File {
        val base = fileName.substringBeforeLast('.')
        val ext = fileName.substringAfterLast('.')
        var candidate = File(dir, fileName)
        var n = 1
        while (candidate.exists()) candidate = File(dir, "$base (${n++}).$ext")
        return candidate
    }
}
