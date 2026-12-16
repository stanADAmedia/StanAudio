package com.stanaudio.app.projects

import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.github.takahirom.roborazzi.captureRoboImage
import com.stanaudio.app.ui.theme.StanAudioTheme
import com.stanaudio.core.model.ProjectStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ProjectListScreenTest {

    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = object : ProjectListActions {
        override fun open(projectId: String) { calls += "open $projectId" }
        override fun create(name: String) { calls += "create $name" }
        override fun rename(projectId: String, name: String) { calls += "rename $projectId $name" }
        override fun duplicate(projectId: String) { calls += "duplicate $projectId" }
        override fun delete(projectId: String) { calls += "delete $projectId" }
    }

    internal val projects = listOf(
        ProjectStore.Summary("a", "Demo song", "2026-12-16T09:30:00Z", 44_100L * 125, 4, 5),
        ProjectStore.Summary("b", "Podcast episode 12", "2026-12-15T18:05:00Z", 44_100L * 1_830, 2, 1),
        ProjectStore.Summary("c", "Ringtone", "2026-12-01T12:00:00Z", 44_100L * 30, 1, 3),
    )

    private fun show(list: List<ProjectStore.Summary>? = projects) {
        compose.setContent { StanAudioTheme(darkTheme = false) { ProjectListScreen(list, { "Project 4" }, actions) } }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun phoneScreenshot() {
        show()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/projects_compact.png")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun tabletScreenshot() {
        show()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/projects_expanded.png")
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi")
    fun emptyState() {
        show(emptyList())
        compose.onNodeWithText("No projects yet. Create one to start.").assertExists()
    }
}
