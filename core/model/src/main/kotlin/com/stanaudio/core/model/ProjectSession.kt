package com.stanaudio.core.model

/**
 * An open project with its undo/redo history (FR-P5: at least 50 steps; we keep [limit]).
 *
 * Edits that carry the same [coalesce key][edit] within [coalesceWindowMs] form one undo step,
 * so dragging a fader produces one step, not hundreds.
 * Not thread-safe: use from one thread/coroutine.
 */
class ProjectSession(initial: Project, private val limit: Int = 100, private val coalesceWindowMs: Long = 1_500) {

    var project: Project = initial
        private set

    private val undoStack = ArrayDeque<Project>()
    private val redoStack = ArrayDeque<Project>()
    private var lastKey: String? = null
    private var lastEditAt = Long.MIN_VALUE

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size

    /**
     * Applies [transform]. Returns the new project, or null if nothing changed.
     * @param coalesceKey e.g. "trackGain:<id>" for continuous controls; null for discrete edits
     * @param nowMs time of the edit, for coalescing
     */
    fun edit(coalesceKey: String? = null, nowMs: Long = System.currentTimeMillis(), transform: (Project) -> Project): Project? {
        val before = project
        val after = transform(before)
        if (after == before) return null
        val merge = coalesceKey != null && coalesceKey == lastKey && nowMs - lastEditAt <= coalesceWindowMs && undoStack.isNotEmpty()
        if (!merge) {
            undoStack.addLast(before)
            while (undoStack.size > limit) undoStack.removeFirst()
        }
        redoStack.clear()
        lastKey = coalesceKey
        lastEditAt = nowMs
        project = after
        return after
    }

    /** Changes the project without recording history (e.g. timestamps, asset clean-up). */
    fun replaceSilently(transform: (Project) -> Project): Project {
        project = transform(project)
        return project
    }

    fun undo(): Project? {
        val previous = undoStack.removeLastOrNull() ?: return null
        redoStack.addLast(project)
        project = previous
        lastKey = null
        return project
    }

    fun redo(): Project? {
        val next = redoStack.removeLastOrNull() ?: return null
        undoStack.addLast(project)
        project = next
        lastKey = null
        return project
    }
}
