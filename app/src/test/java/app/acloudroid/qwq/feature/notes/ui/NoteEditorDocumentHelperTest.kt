package app.acloudroid.qwq.feature.notes.ui

import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteSpanModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteEditorDocumentHelperTest {

    @Test
    fun applyTextChangeAndMaybeSplit_preservesSpansAndContinuesChecklist() {
        val initial = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.CHECKLIST,
                    todoUuid = "UUID-1",
                    todoDone = false,
                    spans = listOf(
                        NoteSpanModel(text = "Buy "),
                        NoteSpanModel(text = "Milk", bold = true),
                    ),
                )
            )
        )

        // Mid-word edit preserves bold on "Milk"
        val (editedDoc, focusAfterEdit) = NoteEditorDocumentHelper.applyTextChangeAndMaybeSplit(
            doc = initial,
            paragraphIndex = 0,
            newText = "Buy Oat Milk",
        )
        assertEquals(0, focusAfterEdit)
        assertEquals("Buy Oat Milk", NoteEditorDocumentHelper.editableTextOf(editedDoc.paragraphs[0]))
        assertTrue(editedDoc.paragraphs[0].spans.last().bold)

        // Pressing Enter splits into second checklist item with fresh UUID while preserving "Milk" bold span
        val (splitDoc, focusAfterSplit) = NoteEditorDocumentHelper.applyTextChangeAndMaybeSplit(
            doc = editedDoc,
            paragraphIndex = 0,
            newText = "Buy Oat\n Milk",
        )
        assertEquals(2, splitDoc.paragraphs.size)
        assertEquals(1, focusAfterSplit)
        assertEquals(NoteParagraphStyles.CHECKLIST, splitDoc.paragraphs[1].styleType)
        assertTrue(splitDoc.paragraphs[1].todoUuid.isNotBlank())
        assertFalse(splitDoc.paragraphs[1].todoUuid == "UUID-1")
        assertEquals(" Milk", NoteEditorDocumentHelper.editableTextOf(splitDoc.paragraphs[1]))
        assertTrue(splitDoc.paragraphs[1].spans.last().bold)

        // Pressing Enter on empty checklist drops back to BODY
        val withEmptyChecklist = splitDoc.copy(
            paragraphs = splitDoc.paragraphs + NoteParagraphModel(
                styleType = NoteParagraphStyles.CHECKLIST,
                todoUuid = "UUID-2",
            )
        )
        val (droppedDoc, dropFocus) = NoteEditorDocumentHelper.applyTextChangeAndMaybeSplit(
            doc = withEmptyChecklist,
            paragraphIndex = 2,
            newText = "\n",
        )
        assertEquals(2, dropFocus)
        assertEquals(NoteParagraphStyles.BODY, droppedDoc.paragraphs[2].styleType)
        assertEquals("", droppedDoc.paragraphs[2].todoUuid)
    }

    @Test
    fun toggleInlineFormat_slicesSubrangeWithoutCorruptingAttachments() {
        val initial = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    spans = listOf(
                        NoteSpanModel(text = "Hello World"),
                        NoteSpanModel(
                            text = "\uFFFC",
                            attachmentId = "inline-1",
                            attachmentUti = "com.apple.notes.inlinetextattachment.hashtag",
                        ),
                    ),
                )
            )
        )

        val bolded = NoteEditorDocumentHelper.toggleInlineFormat(
            doc = initial,
            paragraphIndex = 0,
            selectionStart = 6,
            selectionEnd = 11,
            kind = InlineFormatKind.BOLD,
        )
        val spans = bolded.paragraphs[0].spans
        assertEquals("Hello ", spans[0].text)
        assertFalse(spans[0].bold)
        assertEquals("World", spans[1].text)
        assertTrue(spans[1].bold)
        assertEquals("inline-1", spans[2].attachmentId)

        val activeAtWorld = NoteEditorDocumentHelper.activeFormatsAt(bolded.paragraphs[0], 6, 11)
        assertTrue(InlineFormatKind.BOLD in activeAtWorld)
    }

    @Test
    fun handleBackspaceOnEmptyParagraph_outdentsThenDeletes() {
        val doc = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(styleType = NoteParagraphStyles.TITLE, spans = listOf(NoteSpanModel("Title"))),
                NoteParagraphModel(styleType = NoteParagraphStyles.BODY, indent = 1),
            )
        )
        val (outdented, idx1) = NoteEditorDocumentHelper.handleBackspaceOnEmptyParagraph(doc, 1)
        assertEquals(1, idx1)
        assertEquals(0, outdented.paragraphs[1].indent)

        val (deleted, idx2) = NoteEditorDocumentHelper.handleBackspaceOnEmptyParagraph(outdented, 1)
        assertEquals(1, deleted.paragraphs.size)
        assertEquals(0, idx2)
    }

    @Test
    fun moveBlock_reordersSingleAndSkipsNoOpGaps() {
        val doc = NoteDocumentModel(
            paragraphs = listOf("A", "B", "C", "D").mapIndexed { idx, txt ->
                NoteParagraphModel(
                    styleType = if (idx == 0) NoteParagraphStyles.TITLE else NoteParagraphStyles.BODY,
                    spans = listOf(NoteSpanModel(txt)),
                )
            }
        )

        // Move index 2 ("C") before index 1 ("B") -> A, C, B, D
        val movedUp = NoteEditorDocumentHelper.moveBlock(doc, fromIndex = 2, toInsertionGap = 1)
        assertEquals(listOf("A", "C", "B", "D"), movedUp.paragraphs.map { NoteEditorDocumentHelper.editableTextOf(it) })

        // Gap == index or index + 1 is a no-op
        assertEquals(doc, NoteEditorDocumentHelper.moveBlock(doc, fromIndex = 1, toInsertionGap = 1))
        assertEquals(doc, NoteEditorDocumentHelper.moveBlock(doc, fromIndex = 1, toInsertionGap = 2))

        // Move index 1 ("B") to end (gap == 4) -> A, C, D, B
        val movedEnd = NoteEditorDocumentHelper.moveBlock(doc, fromIndex = 1, toInsertionGap = 4)
        assertEquals(listOf("A", "C", "D", "B"), movedEnd.paragraphs.map { NoteEditorDocumentHelper.editableTextOf(it) })
    }

    @Test
    fun moveBlocks_preservesOrderForDiscontiguousSelection() {
        val doc = NoteDocumentModel(
            paragraphs = listOf("T", "B1", "B2", "B3", "B4").map {
                NoteParagraphModel(spans = listOf(NoteSpanModel(it)))
            }
        )
        // Select indices 1 ("B1") and 3 ("B3") and drag to end (gap = 5)
        val moved = NoteEditorDocumentHelper.moveBlocks(doc, selectedIndices = setOf(1, 3), toInsertionGap = 5)
        assertEquals(listOf("T", "B2", "B4", "B1", "B3"), moved.paragraphs.map { NoteEditorDocumentHelper.editableTextOf(it) })
    }

    @Test
    fun removeParagraphIndices_andInsertTableParagraph_behaveSafely() {
        val doc = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(styleType = NoteParagraphStyles.TITLE, spans = listOf(NoteSpanModel("Title"))),
                NoteParagraphModel(spans = listOf(NoteSpanModel("Body"))),
            )
        )
        val (withTable, tableIdx) = NoteEditorDocumentHelper.insertTableParagraph(doc, attachmentId = "TBL-1", afterParagraphIndex = 0)
        assertEquals(1, tableIdx)
        assertEquals("TBL-1", withTable.paragraphs[1].spans.first().attachmentId)
        assertEquals("com.apple.notes.table", withTable.paragraphs[1].spans.first().attachmentUti)

        val wiped = NoteEditorDocumentHelper.removeParagraphIndices(withTable, setOf(0, 1, 2))
        assertEquals(1, wiped.paragraphs.size)
        assertEquals(NoteParagraphStyles.TITLE, wiped.paragraphs[0].styleType)
    }
}
