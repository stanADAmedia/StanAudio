package com.stanaudio.app.ui

import androidx.compose.material3.windowsizeclass.WindowWidthSizeClass
import org.junit.Assert.assertEquals
import org.junit.Test

class EditorLayoutTest {
    @Test
    fun widthClassMapsToLayout() {
        assertEquals(EditorLayout.COMPACT, editorLayoutFor(WindowWidthSizeClass.Compact))
        assertEquals(EditorLayout.MEDIUM, editorLayoutFor(WindowWidthSizeClass.Medium))
        assertEquals(EditorLayout.EXPANDED, editorLayoutFor(WindowWidthSizeClass.Expanded))
    }
}
