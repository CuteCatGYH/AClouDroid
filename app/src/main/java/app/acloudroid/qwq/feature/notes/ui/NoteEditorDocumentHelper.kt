package app.acloudroid.qwq.feature.notes.ui

import app.acloudroid.qwq.feature.notes.data.NoteDocumentModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphModel
import app.acloudroid.qwq.feature.notes.data.NoteParagraphStyles
import app.acloudroid.qwq.feature.notes.data.NoteSpanModel
import app.acloudroid.qwq.feature.notes.data.NotesRichDocumentSerializer
import java.util.UUID

enum class InlineFormatKind {
    BOLD,
    ITALIC,
    UNDERLINE,
    STRIKETHROUGH,
    HIGHLIGHT,
}

/**
 * Pure transformation helpers for structured [NoteDocumentModel] block & inline editing.
 * Preserves inline object replacement (`\uFFFC`) spans cleanly when text in a paragraph is edited.
 */
object NoteEditorDocumentHelper {

    fun editableTextOf(paragraph: NoteParagraphModel): String =
        paragraph.spans
            .filter { it.attachmentId.isBlank() }
            .joinToString("") { it.text }

    fun nonEditableAttachmentSpans(paragraph: NoteParagraphModel): List<NoteSpanModel> =
        paragraph.spans.filter { it.attachmentId.isNotBlank() }

    /**
     * Splits paragraph [paragraph] at [splitOffset] inside its editable text when Enter is pressed.
     * Clears or continues list/checklist styles matching Apple Notes behavior.
     */
    fun applyTextChangeAndMaybeSplit(
        doc: NoteDocumentModel,
        paragraphIndex: Int,
        newText: String,
    ): Pair<NoteDocumentModel, Int> {
        val currentParagraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val idx = paragraphIndex.coerceIn(0, currentParagraphs.lastIndex)
        val target = currentParagraphs[idx]

        val nlIdx = newText.indexOf('\n')
        if (nlIdx < 0) {
            currentParagraphs[idx] = updateParagraphTextPreservingSpans(target, newText)
            val nextDoc = currentParagraphs.toDocument()
            return nextDoc to idx
        }

        val before = newText.substring(0, nlIdx)
        val after = newText.substring(nlIdx + 1).replace("\n", "")
        val oldEditable = editableTextOf(target)
        val hasAttachmentSpans = nonEditableAttachmentSpans(target).isNotEmpty()

        // Pressing Enter on an empty bullet/dash/number/checklist item drops the list style (Apple Notes UX).
        if (before.isEmpty() && after.isEmpty() && !hasAttachmentSpans && isListOrChecklist(target.styleType)) {
            currentParagraphs[idx] = target.copy(
                styleType = NoteParagraphStyles.BODY,
                indent = 0,
                todoUuid = "",
                todoDone = false,
            )
            return currentParagraphs.toDocument() to idx
        }

        val updatedCurrent = updateParagraphTextPreservingSpans(target, before)
        val newStyle = when (target.styleType) {
            NoteParagraphStyles.TITLE,
            NoteParagraphStyles.HEADING,
            NoteParagraphStyles.SUBHEADING -> NoteParagraphStyles.BODY
            else -> target.styleType
        }
        val sliced = sliceSpansForRange(
            spans = target.spans.filter { it.attachmentId.isBlank() },
            start = nlIdx.coerceAtMost(oldEditable.length),
            end = oldEditable.length,
        )
        val inheritedStyle = when {
            after.isEmpty() -> emptyList()
            sliced.joinToString("") { it.text } == after -> mergeAdjacentTextSpans(sliced)
            sliced.isNotEmpty() -> listOf(sliced.first().copy(text = after))
            else -> listOf(NoteSpanModel(text = after))
        }

        val nextPara = NoteParagraphModel(
            styleType = newStyle,
            indent = if (newStyle == NoteParagraphStyles.BODY) 0 else target.indent,
            todoUuid = if (newStyle == NoteParagraphStyles.CHECKLIST) newTodoUuid() else "",
            todoDone = false,
            spans = inheritedStyle,
        )
        currentParagraphs[idx] = updatedCurrent
        currentParagraphs.add(idx + 1, nextPara)
        return currentParagraphs.toDocument() to (idx + 1)
    }

    /**
     * Handles Backspace pressed while paragraph [paragraphIndex] is empty:
     * outdents or removes list style first, otherwise merges/deletes paragraph if [paragraphIndex] > 0.
     */
    fun handleBackspaceOnEmptyParagraph(
        doc: NoteDocumentModel,
        paragraphIndex: Int,
    ): Pair<NoteDocumentModel, Int> {
        val currentParagraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        if (paragraphIndex !in currentParagraphs.indices) return doc to 0
        val p = currentParagraphs[paragraphIndex]
        if (editableTextOf(p).isNotEmpty()) return doc to paragraphIndex

        if (p.indent > 0) {
            currentParagraphs[paragraphIndex] = p.copy(indent = p.indent - 1)
            return currentParagraphs.toDocument() to paragraphIndex
        }
        if (isListOrChecklist(p.styleType) || p.blockquote) {
            currentParagraphs[paragraphIndex] = p.copy(
                styleType = NoteParagraphStyles.BODY,
                blockquote = false,
                todoUuid = "",
                todoDone = false,
            )
            return currentParagraphs.toDocument() to paragraphIndex
        }
        if (currentParagraphs.size <= 1 || paragraphIndex == 0) {
            return doc to 0
        }
        val attachments = nonEditableAttachmentSpans(p)
        if (attachments.isNotEmpty()) {
            val prev = currentParagraphs[paragraphIndex - 1]
            currentParagraphs[paragraphIndex - 1] = prev.copy(spans = prev.spans + attachments)
        }
        currentParagraphs.removeAt(paragraphIndex)
        return currentParagraphs.toDocument() to (paragraphIndex - 1)
    }

    fun setParagraphStyle(
        doc: NoteDocumentModel,
        paragraphIndex: Int,
        styleType: Int,
    ): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val idx = paragraphIndex.coerceIn(0, paragraphs.lastIndex)
        val p = paragraphs[idx]
        val nextStyle = if (p.styleType == styleType && isListOrChecklist(styleType)) {
            NoteParagraphStyles.BODY
        } else {
            styleType
        }
        paragraphs[idx] = p.copy(
            styleType = nextStyle,
            todoUuid = when {
                nextStyle == NoteParagraphStyles.CHECKLIST -> p.todoUuid.ifBlank { newTodoUuid() }
                else -> ""
            },
            todoDone = if (nextStyle == NoteParagraphStyles.CHECKLIST) p.todoDone else false,
        )
        return paragraphs.toDocument()
    }

    fun toggleBlockquote(doc: NoteDocumentModel, paragraphIndex: Int): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val idx = paragraphIndex.coerceIn(0, paragraphs.lastIndex)
        val p = paragraphs[idx]
        paragraphs[idx] = p.copy(blockquote = !p.blockquote)
        return paragraphs.toDocument()
    }

    fun adjustIndent(doc: NoteDocumentModel, paragraphIndex: Int, delta: Int): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val idx = paragraphIndex.coerceIn(0, paragraphs.lastIndex)
        val p = paragraphs[idx]
        paragraphs[idx] = p.copy(indent = (p.indent + delta).coerceIn(0, 6))
        return paragraphs.toDocument()
    }

    fun toggleTodoDone(doc: NoteDocumentModel, paragraphIndex: Int): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val idx = paragraphIndex.coerceIn(0, paragraphs.lastIndex)
        val p = paragraphs[idx]
        paragraphs[idx] = p.copy(
            styleType = NoteParagraphStyles.CHECKLIST,
            todoUuid = p.todoUuid.ifBlank { newTodoUuid() },
            todoDone = !p.todoDone,
        )
        return paragraphs.toDocument()
    }

    fun toggleInlineFormat(
        doc: NoteDocumentModel,
        paragraphIndex: Int,
        selectionStart: Int,
        selectionEnd: Int,
        kind: InlineFormatKind,
    ): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val idx = paragraphIndex.coerceIn(0, paragraphs.lastIndex)
        val p = paragraphs[idx]
        val text = editableTextOf(p)
        val attachments = nonEditableAttachmentSpans(p)
        if (text.isEmpty()) return doc

        val rawStart = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val rawEnd = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val (targetStart, targetEnd) = if (rawStart == rawEnd) 0 to text.length else rawStart to rawEnd

        val existingTextSpans = normalizeTextSpans(p.spans.filter { it.attachmentId.isBlank() }, text)
        val selectedRuns = sliceSpansForRange(existingTextSpans, targetStart, targetEnd)
        val enable = !selectedRuns.all { spanMatchesKind(it, kind) }

        val updatedTextSpans = buildList {
            if (targetStart > 0) {
                addAll(sliceSpansForRange(existingTextSpans, 0, targetStart))
            }
            for (run in selectedRuns) {
                add(applyKindToSpan(run, kind, enable))
            }
            if (targetEnd < text.length) {
                addAll(sliceSpansForRange(existingTextSpans, targetEnd, text.length))
            }
        }
        paragraphs[idx] = p.copy(spans = mergeAdjacentTextSpans(updatedTextSpans) + attachments)
        return paragraphs.toDocument()
    }

    fun activeFormatsAt(
        paragraph: NoteParagraphModel,
        selectionStart: Int,
        selectionEnd: Int,
    ): Set<InlineFormatKind> {
        val text = editableTextOf(paragraph)
        if (text.isEmpty()) return emptySet()
        val spans = normalizeTextSpans(paragraph.spans.filter { it.attachmentId.isBlank() }, text)
        val s = minOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val e = maxOf(selectionStart, selectionEnd).coerceIn(0, text.length)
        val targetRuns = if (s < e) {
            sliceSpansForRange(spans, s, e)
        } else {
            val probeStart = (s - 1).coerceAtLeast(0)
            sliceSpansForRange(spans, probeStart, (probeStart + 1).coerceAtMost(text.length))
        }
        if (targetRuns.isEmpty()) return emptySet()
        return InlineFormatKind.entries.filter { kind ->
            targetRuns.all { spanMatchesKind(it, kind) }
        }.toSet()
    }

    fun appendAttachmentSpan(
        doc: NoteDocumentModel,
        attachmentId: String,
        attachmentUti: String,
        inlineAtParagraphIndex: Int? = null,
    ): Pair<NoteDocumentModel, Int> {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val span = NoteSpanModel(
            text = "\uFFFC",
            attachmentId = attachmentId,
            attachmentUti = attachmentUti,
        )
        if (inlineAtParagraphIndex != null && inlineAtParagraphIndex in paragraphs.indices) {
            val p = paragraphs[inlineAtParagraphIndex]
            val trailingChar = editableTextOf(p).lastOrNull()
            val separator = if (attachmentUti.contains("hashtag", ignoreCase = true) &&
                trailingChar != null && !trailingChar.isWhitespace()
            ) {
                listOf(NoteSpanModel(text = " "))
            } else {
                emptyList()
            }
            paragraphs[inlineAtParagraphIndex] = p.copy(spans = p.spans + separator + span)
            return paragraphs.toDocument() to inlineAtParagraphIndex
        }
        paragraphs.add(NoteParagraphModel(styleType = NoteParagraphStyles.BODY, spans = listOf(span)))
        paragraphs.add(NoteParagraphModel(styleType = NoteParagraphStyles.BODY))
        return paragraphs.toDocument() to paragraphs.lastIndex
    }

    fun removeInlineOrAttachmentSpan(
        doc: NoteDocumentModel,
        paragraphIndex: Int,
        attachmentId: String,
    ): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        if (paragraphIndex !in paragraphs.indices) return doc
        val p = paragraphs[paragraphIndex]
        val filtered = p.spans.filterNot { it.attachmentId == attachmentId }
        if (filtered.isEmpty() && paragraphs.size > 1) {
            paragraphs.removeAt(paragraphIndex)
        } else {
            paragraphs[paragraphIndex] = p.copy(spans = filtered)
        }
        return paragraphs.toDocument()
    }

    /**
     * Moves a single paragraph/attachment block from [fromIndex] to [toInsertionGap] (`0..paragraphs.size`).
     * Passing `toInsertionGap == fromIndex` or `toInsertionGap == fromIndex + 1` is a no-op.
     */
    fun moveBlock(
        doc: NoteDocumentModel,
        fromIndex: Int,
        toInsertionGap: Int,
    ): NoteDocumentModel = moveBlocks(doc, setOf(fromIndex), toInsertionGap)

    /**
     * Moves one or more selected paragraph/attachment blocks cleanly to [toInsertionGap] (`0..paragraphs.size`),
     * preserving their relative order.
     */
    fun moveBlocks(
        doc: NoteDocumentModel,
        selectedIndices: Set<Int>,
        toInsertionGap: Int,
    ): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs
        val clean = selectedIndices.filter { it in paragraphs.indices }.sorted()
        if (clean.isEmpty()) return doc
        val clampedGap = toInsertionGap.coerceIn(0, paragraphs.size)
        val countBeforeGap = clean.count { it < clampedGap }
        val insertIndex = (clampedGap - countBeforeGap).coerceIn(0, paragraphs.size - clean.size)

        val selectedSet = clean.toSet()
        val moved = clean.map { paragraphs[it] }
        val remaining = paragraphs.filterIndexed { i, _ -> i !in selectedSet }.toMutableList()
        remaining.addAll(insertIndex, moved)
        if (remaining == paragraphs) return doc
        return remaining.toDocument()
    }

    fun removeParagraphIndices(
        doc: NoteDocumentModel,
        indices: Set<Int>,
    ): NoteDocumentModel {
        val paragraphs = ensureEditableDocument(doc).paragraphs
        val remaining = paragraphs.filterIndexed { i, _ -> i !in indices }
        return if (remaining.isEmpty()) {
            listOf(NoteParagraphModel(styleType = NoteParagraphStyles.TITLE)).toDocument()
        } else {
            remaining.toDocument()
        }
    }

    fun insertTableParagraph(
        doc: NoteDocumentModel,
        attachmentId: String,
        afterParagraphIndex: Int? = null,
    ): Pair<NoteDocumentModel, Int> {
        val paragraphs = ensureEditableDocument(doc).paragraphs.toMutableList()
        val tablePara = NoteParagraphModel(
            styleType = NoteParagraphStyles.BODY,
            spans = listOf(
                NoteSpanModel(
                    text = "\uFFFC",
                    attachmentId = attachmentId,
                    attachmentUti = "com.apple.notes.table",
                )
            ),
        )
        val insertAt = if (afterParagraphIndex != null) {
            (afterParagraphIndex + 1).coerceIn(0, paragraphs.size)
        } else {
            paragraphs.size
        }
        paragraphs.add(insertAt, tablePara)
        if (insertAt == paragraphs.lastIndex) {
            paragraphs.add(NoteParagraphModel(styleType = NoteParagraphStyles.BODY))
        }
        return paragraphs.toDocument() to insertAt
    }

    fun ensureEditableDocument(doc: NoteDocumentModel): NoteDocumentModel {
        if (doc.paragraphs.isNotEmpty()) return doc
        val lines = doc.plainText.split('\n')
        val paragraphs = if (lines.isEmpty() || (lines.size == 1 && lines[0].isEmpty())) {
            listOf(NoteParagraphModel(styleType = NoteParagraphStyles.TITLE))
        } else {
            lines.mapIndexed { index, line ->
                NoteParagraphModel(
                    styleType = if (index == 0) NoteParagraphStyles.TITLE else NoteParagraphStyles.BODY,
                    spans = if (line.isEmpty()) emptyList() else listOf(NoteSpanModel(text = line)),
                )
            }
        }
        return doc.copy(paragraphs = paragraphs)
    }

    fun ensureTrailingTextParagraph(doc: NoteDocumentModel): Pair<NoteDocumentModel, Int> {
        val base = ensureEditableDocument(doc)
        val last = base.paragraphs.last()
        val lastOnlyAttachments = editableTextOf(last).isEmpty() && nonEditableAttachmentSpans(last).isNotEmpty()
        return if (lastOnlyAttachments) {
            val updated = base.paragraphs + NoteParagraphModel(styleType = NoteParagraphStyles.BODY)
            updated.toDocument() to updated.lastIndex
        } else {
            base to base.paragraphs.lastIndex
        }
    }

    fun updateParagraphTextPreservingSpans(
        paragraph: NoteParagraphModel,
        newText: String,
    ): NoteParagraphModel {
        val oldText = editableTextOf(paragraph)
        val attachments = nonEditableAttachmentSpans(paragraph)
        if (oldText == newText) return paragraph
        if (newText.isEmpty()) {
            return paragraph.copy(spans = attachments)
        }

        val oldSpans = normalizeTextSpans(paragraph.spans.filter { it.attachmentId.isBlank() }, oldText)
        if (oldSpans.isEmpty()) {
            return paragraph.copy(spans = listOf(NoteSpanModel(text = newText)) + attachments)
        }

        // Common prefix/suffix diff preserves inline formatting outside the edited substring.
        var prefixLen = 0
        val minLen = minOf(oldText.length, newText.length)
        while (prefixLen < minLen && oldText[prefixLen] == newText[prefixLen]) {
            prefixLen++
        }
        var oldEnd = oldText.length
        var newEnd = newText.length
        while (oldEnd > prefixLen && newEnd > prefixLen && oldText[oldEnd - 1] == newText[newEnd - 1]) {
            oldEnd--
            newEnd--
        }

        val prefixSpans = sliceSpansForRange(oldSpans, 0, prefixLen)
        val suffixSpans = sliceSpansForRange(oldSpans, oldEnd, oldText.length)
        val insertedText = newText.substring(prefixLen, newEnd)

        val rebuiltTextSpans = buildList {
            addAll(prefixSpans)
            if (insertedText.isNotEmpty()) {
                val styleDonor = when {
                    prefixSpans.isNotEmpty() -> prefixSpans.last()
                    prefixLen < oldText.length -> sliceSpansForRange(oldSpans, prefixLen, prefixLen + 1).firstOrNull()
                    suffixSpans.isNotEmpty() -> suffixSpans.first()
                    else -> null
                }
                add(
                    (styleDonor ?: NoteSpanModel()).copy(
                        text = insertedText,
                        attachmentId = "",
                        attachmentUti = "",
                    )
                )
            }
            addAll(suffixSpans)
        }
        return paragraph.copy(spans = mergeAdjacentTextSpans(rebuiltTextSpans) + attachments)
    }

    private fun isListOrChecklist(styleType: Int): Boolean =
        styleType == NoteParagraphStyles.CHECKLIST ||
            styleType == NoteParagraphStyles.BULLET_LIST ||
            styleType == NoteParagraphStyles.DASH_LIST ||
            styleType == NoteParagraphStyles.NUMBER_LIST

    private fun normalizeTextSpans(spans: List<NoteSpanModel>, text: String): List<NoteSpanModel> {
        if (spans.isEmpty()) {
            return if (text.isEmpty()) emptyList() else listOf(NoteSpanModel(text = text))
        }
        return spans.filter { it.text.isNotEmpty() }
    }

    private fun sliceSpansForRange(
        spans: List<NoteSpanModel>,
        start: Int,
        end: Int,
    ): List<NoteSpanModel> {
        if (start >= end || spans.isEmpty()) return emptyList()
        val result = mutableListOf<NoteSpanModel>()
        var cursor = 0
        for (span in spans) {
            val spanLen = span.text.length
            val spanStart = cursor
            val spanEnd = cursor + spanLen
            cursor = spanEnd
            if (spanEnd <= start) continue
            if (spanStart >= end) break
            val localStart = (start - spanStart).coerceIn(0, spanLen)
            val localEnd = (end - spanStart).coerceIn(0, spanLen)
            if (localStart < localEnd) {
                result.add(span.copy(text = span.text.substring(localStart, localEnd)))
            }
        }
        return result
    }

    private fun mergeAdjacentTextSpans(spans: List<NoteSpanModel>): List<NoteSpanModel> {
        val out = mutableListOf<NoteSpanModel>()
        for (span in spans) {
            if (span.text.isEmpty()) continue
            val last = out.lastOrNull()
            if (last != null &&
                last.bold == span.bold &&
                last.italic == span.italic &&
                last.underline == span.underline &&
                last.strikethrough == span.strikethrough &&
                last.highlight == span.highlight &&
                last.link == span.link &&
                last.colorHex == span.colorHex &&
                last.attachmentId == span.attachmentId &&
                last.attachmentUti == span.attachmentUti
            ) {
                out[out.lastIndex] = last.copy(text = last.text + span.text)
            } else {
                out.add(span)
            }
        }
        return out
    }

    private fun spanMatchesKind(span: NoteSpanModel, kind: InlineFormatKind): Boolean = when (kind) {
        InlineFormatKind.BOLD -> span.bold
        InlineFormatKind.ITALIC -> span.italic
        InlineFormatKind.UNDERLINE -> span.underline
        InlineFormatKind.STRIKETHROUGH -> span.strikethrough
        InlineFormatKind.HIGHLIGHT -> span.highlight > 0
    }

    private fun applyKindToSpan(span: NoteSpanModel, kind: InlineFormatKind, enabled: Boolean): NoteSpanModel =
        when (kind) {
            InlineFormatKind.BOLD -> span.copy(bold = enabled)
            InlineFormatKind.ITALIC -> span.copy(italic = enabled)
            InlineFormatKind.UNDERLINE -> span.copy(underline = enabled)
            InlineFormatKind.STRIKETHROUGH -> span.copy(strikethrough = enabled)
            InlineFormatKind.HIGHLIGHT -> span.copy(highlight = if (enabled) 1 else 0)
        }

    private fun List<NoteParagraphModel>.toDocument(): NoteDocumentModel {
        val doc = NoteDocumentModel(paragraphs = this)
        return doc.copy(plainText = NotesRichDocumentSerializer.buildPlainText(doc))
    }

    private fun newTodoUuid(): String = UUID.randomUUID().toString().uppercase()
}
