package com.stanaudio.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.stanaudio.app.R
import com.stanaudio.app.ui.theme.StanAudioTheme
import com.stanaudio.core.model.ProjectLimits

/** M0 placeholder screen: proves Compose, the native engine and the adaptive layout plumbing work. */
@Composable
fun HomeScreen(
    layout: EditorLayout,
    engineInfo: String,
    onStartTone: () -> Boolean,
    onStopTone: () -> Unit,
) {
    var playing by rememberSaveable { mutableStateOf(false) }
    var failed by rememberSaveable { mutableStateOf(false) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalAlignment = Alignment.Start,
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineLarge)
            Text(stringResource(R.string.milestone), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.max_tracks, ProjectLimits.MAX_TRACKS, ProjectLimits.SAMPLE_RATE),
                style = MaterialTheme.typography.bodyMedium,
            )
            Text("${stringResource(R.string.engine_label)}: $engineInfo", style = MaterialTheme.typography.bodyMedium)
            Text(
                "${stringResource(R.string.layout_label)}: ${stringResource(layout.labelRes())}",
                style = MaterialTheme.typography.bodyMedium,
            )
            Button(onClick = {
                if (playing) {
                    onStopTone()
                    playing = false
                } else {
                    playing = onStartTone()
                    failed = !playing
                }
            }) {
                Text(stringResource(if (playing) R.string.test_tone_stop else R.string.test_tone_start))
            }
            if (failed) {
                Text(stringResource(R.string.test_tone_error), color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

private fun EditorLayout.labelRes(): Int = when (this) {
    EditorLayout.COMPACT -> R.string.layout_compact
    EditorLayout.MEDIUM -> R.string.layout_medium
    EditorLayout.EXPANDED -> R.string.layout_expanded
}

@Preview
@Composable
private fun HomeScreenPreview() {
    StanAudioTheme(darkTheme = true) {
        HomeScreen(EditorLayout.COMPACT, "Oboe 1.11.2 · LAME 3.100", onStartTone = { true }, onStopTone = {})
    }
}
