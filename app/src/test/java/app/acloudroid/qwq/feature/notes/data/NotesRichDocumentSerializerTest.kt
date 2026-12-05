package app.acloudroid.qwq.feature.notes.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotesRichDocumentSerializerTest {

    @Test
    fun serializer_roundTripsParagraphsAndSpansThroughParser() {
        val doc = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.TITLE,
                    spans = listOf(NoteSpanModel(text = "周报计划", bold = true)),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.CHECKLIST,
                    indent = 1,
                    todoUuid = "11223344",
                    todoDone = true,
                    spans = listOf(
                        NoteSpanModel(text = "完成 N2 开发", highlight = 1),
                        NoteSpanModel(
                            text = "\uFFFC",
                            attachmentId = "inline-tag-1",
                            attachmentUti = "com.apple.notes.inlinetextattachment.hashtag",
                        ),
                    ),
                ),
                NoteParagraphModel(
                    styleType = NoteParagraphStyles.BODY,
                    blockquote = true,
                    spans = listOf(NoteSpanModel(text = "参考文档", link = "https://example.com")),
                ),
            ),
        )

        val encoded = NotesRichDocumentSerializer.toJsonString(doc)
        val decoded = NotesJsonParser.parseDocumentJson(encoded)

        assertEquals(3, decoded.paragraphs.size)
        assertEquals(NoteParagraphStyles.TITLE, decoded.paragraphs[0].styleType)
        assertTrue(decoded.paragraphs[0].spans[0].bold)

        assertEquals(NoteParagraphStyles.CHECKLIST, decoded.paragraphs[1].styleType)
        assertEquals(1, decoded.paragraphs[1].indent)
        assertEquals("11223344", decoded.paragraphs[1].todoUuid)
        assertTrue(decoded.paragraphs[1].todoDone)
        assertEquals(1, decoded.paragraphs[1].spans[0].highlight)
        assertEquals("inline-tag-1", decoded.paragraphs[1].spans[1].attachmentId)

        assertTrue(decoded.paragraphs[2].blockquote)
        assertEquals("https://example.com", decoded.paragraphs[2].spans[0].link)
    }

    @Test
    fun deriveTitleAndSnippet_skipsBlankLinesAndCapsLength() {
        val doc = NoteDocumentModel(
            paragraphs = listOf(
                NoteParagraphModel(spans = listOf(NoteSpanModel(text = "   "))),
                NoteParagraphModel(styleType = NoteParagraphStyles.TITLE, spans = listOf(NoteSpanModel(text = "A".repeat(150)))),
                NoteParagraphModel(styleType = NoteParagraphStyles.BODY, spans = listOf(NoteSpanModel(text = "  第二行内容  "))),
            ),
        )
        val (title, snippet) = NotesRichDocumentSerializer.deriveTitleAndSnippet(doc)
        assertEquals(120, title.length)
        assertEquals("第二行内容", snippet)
    }
}
