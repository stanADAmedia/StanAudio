package com.stanaudio.app

import android.Manifest
import android.app.Application
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import com.stanaudio.app.export.ExportCenter
import com.stanaudio.app.export.ExportRequest
import com.stanaudio.app.export.ExportState
import com.stanaudio.core.model.Asset
import com.stanaudio.core.model.Clip
import com.stanaudio.core.model.ExportFormat
import com.stanaudio.core.model.ExportSettings
import com.stanaudio.core.model.Project
import com.stanaudio.core.model.ProjectStore
import com.stanaudio.core.model.Track
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin

/** Export to Music/StanAudio through MediaStore (API 29+) or the public folder (API 26–28). */
@RunWith(AndroidJUnit4::class)
class ExportCenterTest {

    @get:Rule
    val storage: GrantPermissionRule = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        GrantPermissionRule.grant(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    } else {
        GrantPermissionRule.grant()
    }

    private val app: Application = ApplicationProvider.getApplicationContext()
    private val store = ProjectStore(File(app.filesDir, "projects"))
    private val created = mutableListOf<android.net.Uri>()

    @Before
    fun setUp() {
        File(app.filesDir, "projects").deleteRecursively()
        // A 0.5 s, 440 Hz stereo asset written directly in the project format.
        val frames = 22_050
        val data = ByteBuffer.allocate(44 + frames * 4).order(ByteOrder.LITTLE_ENDIAN)
        data.put("RIFF".toByteArray()).putInt(36 + frames * 4).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(44_100).putInt(44_100 * 4).putShort(4).putShort(16)
            .put("data".toByteArray()).putInt(frames * 4)
        for (i in 0 until frames) {
            val v = (12_000 * sin(2 * Math.PI * 440 * i / 44_100)).toInt().toShort()
            data.putShort(v).putShort(v)
        }
        val project = Project(
            id = "exp", name = "Экспорт тест", createdAt = "", updatedAt = "",
            assets = listOf(Asset("a", "a.wav", "h", frames.toLong(), "assets/a.wav")),
            tracks = listOf(Track("t", "T", clips = listOf(Clip("c", "a", 0, lengthFrames = frames.toLong())))),
        )
        store.save(project)
        store.assetWav("exp", "a").writeBytes(data.array())
    }

    @After
    fun tearDown() {
        for (uri in created) {
            try {
                app.contentResolver.delete(uri, null, null)
            } catch (_: Exception) {
                // best effort clean-up
            }
        }
        ExportCenter.dismiss()
    }

    private fun export(settings: ExportSettings): ExportState.Done {
        val state = runBlocking { ExportCenter.run(app, ExportRequest("exp", settings)) }
        assertTrue("state $state", state is ExportState.Done)
        val done = state as ExportState.Done
        created += done.uri
        assertEquals("Music/StanAudio", done.folder)
        return done
    }

    private fun read(done: ExportState.Done): ByteArray =
        app.contentResolver.openInputStream(done.uri)!!.use { it.readBytes() }

    @Test
    fun mp3GoesToMusicStanAudio() {
        val done = export(ExportSettings())
        assertTrue(done.fileName, done.fileName.startsWith("Экспорт тест") && done.fileName.endsWith(".mp3"))
        val bytes = read(done)
        assertTrue(bytes.size > 5_000)
        assertEquals("ID3", String(bytes, 0, 3))
        assertEquals(ExportState.Done::class, ExportCenter.state.value::class)
    }

    @Test
    fun wavGoesToMusicStanAudio() {
        val done = export(ExportSettings(format = ExportFormat.WAV))
        val bytes = read(done)
        assertEquals("RIFF", String(bytes, 0, 4))
        assertEquals(44 + 22_050 * 4, bytes.size)
    }

    @Test
    fun emptyProjectFails() {
        store.save(store.load("exp").copy(tracks = listOf(Track("t", "T"))))
        val state = runBlocking { ExportCenter.run(app, ExportRequest("exp", ExportSettings())) }
        assertEquals(ExportState.Failed(ExportState.Failed.Reason.EMPTY), state)
    }
}
