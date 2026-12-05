package app.acloudroid.qwq.feature.notes.ui

import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteSpanModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteDocumentHistoryTest {

    private fun docOf(vararg lines: String): NoteDocumentModel = NoteDocumentModel(
        plainText = lines.joinToString("\n"),
        paragraphs = lines.map { line ->
            NoteParagraphModel(
                styleType = NoteParagraphStyles.BODY,
                spans = listOf(NoteSpanModel(text = line)),
            )
        },
    )

    @Test
    fun `continuous typing bursts coalesce while pause splits undo steps`() {
        val history = NoteDocumentHistory(coalesceWindowMs = 900L)
        val base = docOf("Hello")
        history.reset("note-1", base)
        assertFalse(history.canUndo)
        assertFalse(history.canRedo)

        assertTrue(history.recordChange(docOf("Hello "), nowMs = 1_000L))
        assertTrue(history.recordChange(docOf("Hello w"), nowMs = 1_200L))
        assertTrue(history.recordChange(docOf("Hello wo"), nowMs = 1_450L))

        // Pause beyond coalesce window starts a distinct undo chunk
        assertTrue(history.recordChange(docOf("Hello world"), nowMs = 3_000L))
        assertTrue(history.canUndo)

        assertEquals(docOf("Hello wo"), history.undo())
        assertEquals(docOf("Hello"), history.undo())
        assertNull(history.undo())

        assertTrue(history.canRedo)
        assertEquals(docOf("Hello wo"), history.redo())
        assertEquals(docOf("Hello world"), history.redo())
        assertNull(history.redo())
    }

    @Test
    fun `ime pinyin composition coalesces intermediate syllables into final committed word`() {
        val history = NoteDocumentHistory(coalesceWindowMs = 500L)
        val base = docOf("笔记")
        history.reset("note-1", base)

        // Composing exceeds 500ms window and shrinks character count on candidate commit
        assertTrue(history.recordChange(docOf("笔记c"), nowMs = 1_000L, isComposing = true))
        assertTrue(history.recordChange(docOf("笔记ceshi"), nowMs = 2_500L, isComposing = true))
        assertTrue(history.recordChange(docOf("笔记测试"), nowMs = 3_200L, isComposing = false))

        assertEquals(docOf("笔记"), history.undo())
        assertEquals(docOf("笔记测试"), history.redo())
    }

    @Test
    fun `formatting changes and new edits truncate redo branch`() {
        val history = NoteDocumentHistory()
        val base = docOf("Title")
        val styled = NoteDocumentModel(
            plainText = "Title",
            paragraphs = listOf(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.TITLE,
                    spans = listOf(NoteSpanModel(text = "Title", bold = true)),
                )
            ),
        )
        history.reset("note-1", base)
        assertTrue(history.recordChange(styled, nowMs = 1_000L))
        assertEquals(base, history.undo())
        assertTrue(history.canRedo)

        // A new edit clears the old redo stack
        val alt = docOf("Title 2")
        assertTrue(history.recordChange(alt, nowMs = 1_500L))
        assertFalse(history.canRedo)
        assertEquals(base, history.undo())
        assertEquals(alt, history.redo())
    }
}
