package app.acloudroid.qwq.feature.notes.ui

import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel

/**
 * Bounded per-note undo/redo history for rich text editing, formatting, attachments, and
 * checklist toggles.
 *
 * Continuous single-paragraph text edits (including active CJK/IME preedit compositions)
 * coalesce onto the preceding snapshot so Undo reverts an entire typed word or burst cleanly,
 * whereas paragraph splits/merges, deletions vs insertions, formatting toggles, and attachments
 * push discrete undo entries.
 */
internal class NoteDocumentHistory(
    private val maxUndoDepth: Int = DEFAULT_MAX_DEPTH,
    private val coalesceWindowMs: Long = DEFAULT_COALESCE_WINDOW_MS,
) {
    private val undoStack = ArrayDeque<NoteDocumentModel>()
    private val redoStack = ArrayDeque<NoteDocumentModel>()

    var noteId: String? = null
        private set

    var current: NoteDocumentModel? = null
        private set

    private var lastEditAtMs: Long = 0L
    private var lastEditParagraphIndex: Int = -1
    private var lastEditWasInsert: Boolean? = null
    private var lastEditWasComposing: Boolean = false

    val canUndo: Boolean
        get() = undoStack.isNotEmpty()

    val canRedo: Boolean
        get() = redoStack.isNotEmpty()

    fun reset(noteId: String?, initialDocument: NoteDocumentModel?) {
        this.noteId = noteId
        current = initialDocument
        undoStack.clear()
        redoStack.clear()
        resetCoalesceState()
    }

    fun clear() = reset(null, null)

    fun recordChange(
        nextDocument: NoteDocumentModel,
        nowMs: Long = System.currentTimeMillis(),
        allowCoalesce: Boolean = true,
        isComposing: Boolean = false,
    ): Boolean {
        val active = current
        if (active == null) {
            current = nextDocument
            redoStack.clear()
            resetCoalesceState()
            return false
        }
        if (nextDocument == active) return false

        val textDelta = analyzeSingleParagraphTextEdit(active, nextDocument)
        val withinBurstWindow = (nowMs - lastEditAtMs) in 0L..coalesceWindowMs
        val sameParagraph = textDelta != null && textDelta.paragraphIndex == lastEditParagraphIndex
        val sameDirection = textDelta != null && lastEditWasInsert == textDelta.isInsert

        val canCoalesce = allowCoalesce &&
            undoStack.isNotEmpty() &&
            sameParagraph &&
            (isComposing || lastEditWasComposing || (withinBurstWindow && sameDirection))

        if (!canCoalesce) {
            undoStack.addLast(active)
            while (undoStack.size > maxUndoDepth) {
                undoStack.removeFirst()
            }
        }

        current = nextDocument
        redoStack.clear()

        if (textDelta != null) {
            lastEditAtMs = nowMs
            lastEditParagraphIndex = textDelta.paragraphIndex
            lastEditWasInsert = textDelta.isInsert
            lastEditWasComposing = isComposing
        } else {
            resetCoalesceState()
        }
        return true
    }

    fun undo(): NoteDocumentModel? {
        val previous = undoStack.removeLastOrNull() ?: return null
        current?.let { redoStack.addLast(it) }
        current = previous
        resetCoalesceState()
        return previous
    }

    fun redo(): NoteDocumentModel? {
        val next = redoStack.removeLastOrNull() ?: return null
        current?.let { undoStack.addLast(it) }
        current = next
        resetCoalesceState()
        return next
    }

    private fun resetCoalesceState() {
        lastEditAtMs = 0L
        lastEditParagraphIndex = -1
        lastEditWasInsert = null
        lastEditWasComposing = false
    }

    private data class SingleParagraphTextDelta(
        val paragraphIndex: Int,
        val isInsert: Boolean,
    )

    private fun analyzeSingleParagraphTextEdit(
        oldDoc: NoteDocumentModel,
        newDoc: NoteDocumentModel,
    ): SingleParagraphTextDelta? {
        if (oldDoc.paragraphs.size != newDoc.paragraphs.size) return null
        var changedIndex = -1
        for (i in oldDoc.paragraphs.indices) {
            if (oldDoc.paragraphs[i] != newDoc.paragraphs[i]) {
                if (changedIndex != -1) return null
                changedIndex = i
            }
        }
        if (changedIndex == -1) return null
        val oldP = oldDoc.paragraphs[changedIndex]
        val newP = newDoc.paragraphs[changedIndex]
        if (!hasEquivalentNonTextStructure(oldP, newP)) return null
        val oldText = editablePlainText(oldP)
        val newText = editablePlainText(newP)
        if (oldText == newText) return null
        return SingleParagraphTextDelta(
            paragraphIndex = changedIndex,
            isInsert = newText.length >= oldText.length,
        )
    }

    private fun hasEquivalentNonTextStructure(
        a: NoteParagraphModel,
        b: NoteParagraphModel,
    ): Boolean {
        if (a.styleType != b.styleType ||
            a.indent != b.indent ||
            a.blockquote != b.blockquote ||
            a.todoDone != b.todoDone
        ) {
            return false
        }
        val aAttachments = a.spans.filter { it.attachmentId.isNotBlank() }
        val bAttachments = b.spans.filter { it.attachmentId.isNotBlank() }
        if (aAttachments != bAttachments) return false

        val aFormatSpans = a.spans.filter { it.attachmentId.isBlank() }
        val bFormatSpans = b.spans.filter { it.attachmentId.isBlank() }
        if (aFormatSpans.size != bFormatSpans.size) return false
        return aFormatSpans.indices.all { idx ->
            val sa = aFormatSpans[idx]
            val sb = bFormatSpans[idx]
            sa.bold == sb.bold &&
                sa.italic == sb.italic &&
                sa.underline == sb.underline &&
                sa.strikethrough == sb.strikethrough &&
                sa.highlight == sb.highlight
        }
    }

    private fun editablePlainText(p: NoteParagraphModel): String = buildString {
        p.spans.forEach { sp ->
            if (sp.attachmentId.isBlank()) append(sp.text)
        }
    }

    companion object {
        const val DEFAULT_MAX_DEPTH = 100
        const val DEFAULT_COALESCE_WINDOW_MS = 900L
    }
}
