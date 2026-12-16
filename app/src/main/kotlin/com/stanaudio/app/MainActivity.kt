package com.stanaudio.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.windowsizeclass.ExperimentalMaterial3WindowSizeClassApi
import androidx.compose.material3.windowsizeclass.calculateWindowSizeClass
import com.stanaudio.app.ui.HomeScreen
import com.stanaudio.app.ui.editorLayoutFor
import com.stanaudio.app.ui.theme.StanAudioTheme
import com.stanaudio.engine.NativeEngine

class MainActivity : ComponentActivity() {

    @OptIn(ExperimentalMaterial3WindowSizeClassApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val engineInfo = NativeEngine.versionInfo
        setContent {
            val windowSize = calculateWindowSizeClass(this)
            StanAudioTheme {
                HomeScreen(
                    layout = editorLayoutFor(windowSize.widthSizeClass),
                    engineInfo = engineInfo,
                    onStartTone = NativeEngine::startTestTone,
                    onStopTone = NativeEngine::stop,
                )
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) NativeEngine.stop()
    }
}
