package com.stanaudio.app.ui

import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass

/** Editor layouts from TRD 7.2, chosen by window width rather than device type. */
enum class EditorLayout { COMPACT, MEDIUM, EXPANDED }

fun editorLayoutFor(widthClass: WindowWidthSizeClass): EditorLayout = when (widthClass) {
    WindowWidthSizeClass.Expanded -> EditorLayout.EXPANDED
    WindowWidthSizeClass.Medium -> EditorLayout.MEDIUM
    else -> EditorLayout.COMPACT
}
