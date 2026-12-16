package com.stanaudio.app.projects

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.ui.ConfirmDialog
import com.stanaudio.app.ui.NameDialog
import com.stanaudio.app.ui.TransportIcons
import com.stanaudio.app.ui.theme.Stan
import com.stanaudio.app.ui.formatTime
import com.stanaudio.core.model.ProjectStore
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

interface ProjectListActions {
    fun open(projectId: String)
    fun create(name: String)
    fun rename(projectId: String, name: String)
    fun duplicate(projectId: String)
    fun delete(projectId: String)
}

private sealed interface ListDialog {
    data object Create : ListDialog
    data class Rename(val id: String, val name: String) : ListDialog
    data class Delete(val id: String, val name: String) : ListDialog
}

/** Start screen (FR-P1, FR-P2, FR-P3): projects as cards, newest first; the grid adapts to the width. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProjectListScreen(projects: List<ProjectStore.Summary>?, newProjectName: () -> String, actions: ProjectListActions) {
    var dialog by rememberSaveable(stateSaver = DialogSaver) { mutableStateOf<ListDialog?>(null) }
    val colors = Stan.colors
    Scaffold(
        containerColor = colors.canvas,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.canvas),
                title = { Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineMedium) },
            )
        },
        floatingActionButton = {
            // The amber pill: the single primary action of the screen.
            ExtendedFloatingActionButton(
                onClick = { dialog = ListDialog.Create },
                icon = { Icon(TransportIcons.Plus, null) },
                text = { Text(stringResource(R.string.action_new_project), style = MaterialTheme.typography.labelLarge) },
                shape = CircleShape,
                containerColor = colors.action,
                contentColor = colors.onAction,
                elevation = FloatingActionButtonDefaults.elevation(0.dp, 0.dp, 0.dp, 0.dp),
            )
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when {
                projects == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                projects.isEmpty() -> Text(
                    stringResource(R.string.no_projects),
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 280.dp),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(projects, key = { _, it -> it.id }) { index, summary ->
                        ProjectCard(
                            summary,
                            tint = colors.trackTints[index % colors.trackTints.size],
                            onOpen = { actions.open(summary.id) },
                            onRename = { dialog = ListDialog.Rename(summary.id, summary.name) },
                            onDuplicate = { actions.duplicate(summary.id) },
                            onDelete = { dialog = ListDialog.Delete(summary.id, summary.name) },
                        )
                    }
                }
            }
        }
    }
    when (val d = dialog) {
        ListDialog.Create -> NameDialog(
            stringResource(R.string.action_new_project), newProjectName(), stringResource(R.string.action_create),
            onConfirm = { actions.create(it); dialog = null }, onDismiss = { dialog = null },
        )
        is ListDialog.Rename -> NameDialog(
            stringResource(R.string.action_rename), d.name, stringResource(R.string.action_save),
            onConfirm = { actions.rename(d.id, it); dialog = null }, onDismiss = { dialog = null },
        )
        is ListDialog.Delete -> ConfirmDialog(
            stringResource(R.string.delete_project_title), stringResource(R.string.delete_project_message, d.name),
            stringResource(R.string.action_delete),
            onConfirm = { actions.delete(d.id); dialog = null }, onDismiss = { dialog = null },
        )
        null -> Unit
    }
}

@Composable
private fun ProjectCard(
    summary: ProjectStore.Summary,
    tint: Color,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by rememberSaveable { mutableStateOf(false) }
    val colors = Stan.colors
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onOpen),
        colors = CardDefaults.cardColors(containerColor = colors.card),
        elevation = CardDefaults.cardElevation(0.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            SunArt(tint, Modifier.size(56.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(summary.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    stringResource(R.string.project_changed, formatDate(summary.updatedAt)),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
                Text(
                    formatTime(summary.lengthFrames).substringBeforeLast('.') + " · " +
                        pluralStringResource(R.plurals.tracks, summary.trackCount, summary.trackCount) + " · " +
                        pluralStringResource(R.plurals.clips, summary.clipCount, summary.clipCount),
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = colors.muted,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(TransportIcons.More, stringResource(R.string.more_actions, summary.name)) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }, containerColor = colors.card, shadowElevation = 0.dp, border = BorderStroke(1.dp, colors.hairline)) {
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_rename)) }, onClick = { menu = false; onRename() })
                    DropdownMenuItem(text = { Text(stringResource(R.string.action_duplicate)) }, onClick = { menu = false; onDuplicate() })
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                        onClick = { menu = false; onDelete() },
                    )
                }
            }
        }
    }
}

/** The design's signature "sun": a lime half circle rising in a muted square (audio artwork). */
@Composable
private fun SunArt(tint: Color, modifier: Modifier) {
    val lime = Stan.colors.audio
    Canvas(modifier) {
        drawRoundRect(tint, cornerRadius = CornerRadius(4.dp.toPx()))
        val r = size.width * 0.36f
        drawArc(lime, 180f, 180f, useCenter = true, topLeft = Offset(size.width / 2 - r, size.height * 0.56f - r), size = Size(2 * r, 2 * r))
    }
}

private fun formatDate(iso: String): String = runCatching {
    DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
        .withZone(ZoneId.systemDefault())
        .format(Instant.parse(iso))
}.getOrDefault("—")

private val DialogSaver = androidx.compose.runtime.saveable.Saver<ListDialog?, List<String>>(
    save = { d ->
        when (d) {
            ListDialog.Create -> listOf("create")
            is ListDialog.Rename -> listOf("rename", d.id, d.name)
            is ListDialog.Delete -> listOf("delete", d.id, d.name)
            null -> listOf("none")
        }
    },
    restore = { l ->
        when (l[0]) {
            "create" -> ListDialog.Create
            "rename" -> ListDialog.Rename(l[1], l[2])
            "delete" -> ListDialog.Delete(l[1], l[2])
            else -> null
        }
    },
)
