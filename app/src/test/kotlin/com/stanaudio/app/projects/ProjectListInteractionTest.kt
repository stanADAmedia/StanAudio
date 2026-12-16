package com.stanaudio.app.projects

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.AnnotatedString
import com.stanaudio.app.ui.theme.StanAudioTheme
import com.stanaudio.core.model.ProjectStore
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
/**
 * Taps through the project list. Text is entered with the SetText semantics action, which does not
 * need the (emulated) keyboard. No screen-size qualifiers here: with them, opening the dialog never
 * becomes idle under Robolectric.
 */
class ProjectListInteractionTest {

    @get:Rule val compose = createComposeRule()

    private val calls = mutableListOf<String>()
    private val actions = object : ProjectListActions {
        override fun open(projectId: String) { calls += "open $projectId" }
        override fun create(name: String) { calls += "create $name" }
        override fun rename(projectId: String, name: String) { calls += "rename $projectId $name" }
        override fun duplicate(projectId: String) { calls += "duplicate $projectId" }
        override fun delete(projectId: String) { calls += "delete $projectId" }
    }

    private val projects = listOf(
        ProjectStore.Summary("a", "Demo song", "2026-12-16T09:30:00Z", 44_100L * 125, 4, 5),
        ProjectStore.Summary("c", "Ringtone", "2026-12-01T12:00:00Z", 44_100L * 30, 1, 3),
    )

    private fun androidx.compose.ui.test.SemanticsNodeInteraction.setText(text: String) {
        performSemanticsAction(SemanticsActions.SetText) { action -> check(action(AnnotatedString(text))) }
    }

    private fun show() {
        compose.setContent { StanAudioTheme(darkTheme = false) { ProjectListScreen(projects, { "Project 4" }, actions) } }
    }

    @Test
    fun openCreateRenameDuplicateDelete() {
        show()

        compose.onNodeWithText("Demo song").performClick()

        compose.onNodeWithText("New project", useUnmergedTree = true).performClick()
        compose.onNode(hasSetTextAction() and hasText("Project 4")).setText("My mix")
        compose.onNodeWithText("Create").performClick()

        compose.onNodeWithContentDescription("More actions for Ringtone").performClick()
        compose.onNodeWithText("Rename").performClick()
        compose.onNode(hasSetTextAction() and hasText("Ringtone")).setText("Ringtone v2")
        compose.onNodeWithText("Save").performClick()

        compose.onNodeWithContentDescription("More actions for Ringtone").performClick()
        compose.onNodeWithText("Duplicate").performClick()

        compose.onNodeWithContentDescription("More actions for Ringtone").performClick()
        compose.onNodeWithText("Delete").performClick()
        compose.onNodeWithText("Delete project?").assertExists()
        compose.onNodeWithText("Delete").performClick() // confirm in the dialog

        assertEquals(listOf("open a", "create My mix", "rename c Ringtone v2", "duplicate c", "delete c"), calls)
    }
}
