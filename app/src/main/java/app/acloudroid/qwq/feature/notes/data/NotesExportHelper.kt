package app.acloudroid.qwq.feature.notes.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.BackgroundColorSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/**
 * Converts a CloudKit Note + rich CRDT document + local attachment metadata/cache into
 * Markdown (`.md`) or formatted multi-page PDF (`.pdf`) files for sharing.
 */
object NotesExportHelper {

    const val EXPORT_DIR_NAME = "notes_export"

    fun sanitizeExportFileName(rawTitle: String, fallback: String = "iCloud_Note"): String {
        val cleaned = rawTitle.trim()
            .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]+"), "_")
            .trim('.', ' ', '_')
        return cleaned.ifBlank { fallback }.take(64)
    }

    fun exportToMarkdownFile(
        context: Context,
        note: NoteEntity,
        document: NoteDocumentModel,
        attachmentsById: Map<String, NoteAttachmentEntity>,
        mediaById: Map<String, NoteMediaEntity>,
        inlineById: Map<String, NoteInlineAttachmentEntity>,
    ): File {
        val dir = prepareExportDir(context)
        val baseName = sanitizeExportFileName(note.title)
        val outFile = File(dir, "$baseName.md")
        val markdown = buildMarkdown(
            note = note,
            document = document,
            attachmentsById = attachmentsById,
            mediaById = mediaById,
            inlineById = inlineById,
        )
        outFile.writeText(markdown, Charsets.UTF_8)
        return outFile
    }

    fun buildMarkdown(
        note: NoteEntity,
        document: NoteDocumentModel,
        attachmentsById: Map<String, NoteAttachmentEntity>,
        mediaById: Map<String, NoteMediaEntity>,
        inlineById: Map<String, NoteInlineAttachmentEntity>,
    ): String {
        val paragraphs = document.paragraphs
        if (paragraphs.isEmpty()) {
            return buildString {
                if (note.title.isNotBlank()) {
                    append("# ").append(note.title.trim())
                }
                val plain = note.plainText.trim()
                if (plain.isNotBlank() && plain != note.title.trim()) {
                    if (isNotEmpty()) append("\n\n")
                    append(plain)
                }
            }.ifBlank { note.snippet }
        }

        val lines = mutableListOf<String>()
        val numberCounters = mutableMapOf<Int, Int>()
        var inMonospaceFence = false

        fun closeMonospaceIfOpen() {
            if (inMonospaceFence) {
                lines.add("```")
                inMonospaceFence = false
            }
        }

        paragraphs.forEachIndexed { idx, para ->
            if (para.styleType == NoteParagraphStyles.NUMBER_LIST) {
                val nextNum = (numberCounters[para.indent] ?: 0) + 1
                numberCounters[para.indent] = nextNum
                numberCounters.keys.filter { it > para.indent }.forEach { numberCounters.remove(it) }
            } else {
                numberCounters.clear()
            }

            if (para.styleType == NoteParagraphStyles.MONOSPACE) {
                val codeText = renderParagraphInlineMarkdown(para, inlineById, preservePlainCode = true)
                if (!inMonospaceFence) {
                    lines.add("```")
                    inMonospaceFence = true
                }
                lines.add(codeText)
                return@forEachIndexed
            } else {
                closeMonospaceIfOpen()
            }

            val attachmentSpans = para.spans.filter { it.attachmentId.isNotBlank() && it.attachmentId !in inlineById }
            val textMd = renderParagraphInlineMarkdown(para, inlineById, preservePlainCode = false)

            if (textMd.isNotBlank()) {
                val indentStr = "  ".repeat(para.indent.coerceIn(0, 6))
                val formattedLine = when (para.styleType) {
                    NoteParagraphStyles.TITLE -> "# $textMd"
                    NoteParagraphStyles.HEADING -> "## $textMd"
                    NoteParagraphStyles.SUBHEADING -> "### $textMd"
                    NoteParagraphStyles.CHECKLIST -> {
                        val mark = if (para.todoDone) "x" else " "
                        "$indentStr- [$mark] $textMd"
                    }
                    NoteParagraphStyles.BULLET_LIST, NoteParagraphStyles.DASH_LIST -> "$indentStr- $textMd"
                    NoteParagraphStyles.NUMBER_LIST -> {
                        val n = numberCounters[para.indent] ?: 1
                        "$indentStr$n. $textMd"
                    }
                    else -> textMd
                }
                lines.add(if (para.blockquote) "> $formattedLine" else formattedLine)
            } else if (attachmentSpans.isEmpty() && idx > 0) {
                lines.add("")
            }

            for (sp in attachmentSpans) {
                val att = attachmentsById[sp.attachmentId] ?: continue
                renderAttachmentMarkdown(att, mediaById, lines)
            }
        }

        closeMonospaceIfOpen()
        return lines.joinToString("\n").replace(Regex("\n{3,}"), "\n\n").trim() + "\n"
    }

    private fun renderParagraphInlineMarkdown(
        para: NoteParagraphModel,
        inlineById: Map<String, NoteInlineAttachmentEntity>,
        preservePlainCode: Boolean,
    ): String {
        val sb = StringBuilder()
        for (span in para.spans) {
            if (span.attachmentId.isNotBlank()) {
                val inline = inlineById[span.attachmentId]
                if (inline != null) {
                    val tag = inline.altText.ifBlank {
                        val token = inline.tokenContentIdentifier.trimStart('#')
                        if (token.isNotBlank()) "#$token" else ""
                    }
                    if (tag.isNotBlank()) sb.append(tag)
                }
                continue
            }
            val raw = span.text
            if (raw.isEmpty()) continue
            if (preservePlainCode || para.styleType == NoteParagraphStyles.TITLE ||
                para.styleType == NoteParagraphStyles.HEADING || para.styleType == NoteParagraphStyles.SUBHEADING
            ) {
                if (span.link.isNotBlank() && span.link != raw) {
                    sb.append("[").append(raw).append("](").append(span.link).append(")")
                } else {
                    sb.append(raw)
                }
                continue
            }

            val leadingWs = raw.takeWhile { it == ' ' || it == '\t' || it == '\n' || it == '\r' }
            val trailingWs = raw.takeLastWhile { it == ' ' || it == '\t' || it == '\n' || it == '\r' }
            val core = raw.trim(' ', '\t', '\n', '\r')
            if (core.isEmpty()) {
                sb.append(raw)
                continue
            }

            val styledCore = core.split('\n').joinToString("\n") { segment ->
                val segTrim = segment.trim(' ', '\t')
                if (segTrim.isEmpty()) {
                    segment
                } else {
                    val segLead = segment.takeWhile { it == ' ' || it == '\t' }
                    val segTrail = segment.takeLastWhile { it == ' ' || it == '\t' }
                    var wrapped = if (span.link.isNotBlank() && span.link != segTrim) {
                        "[$segTrim](${span.link})"
                    } else {
                        segTrim
                    }
                    if (span.bold && span.italic) {
                        wrapped = "***$wrapped***"
                    } else if (span.bold) {
                        wrapped = "**$wrapped**"
                    } else if (span.italic) {
                        wrapped = "*$wrapped*"
                    }
                    if (span.strikethrough) {
                        wrapped = "~~$wrapped~~"
                    }
                    if (span.underline) {
                        wrapped = "<u>$wrapped</u>"
                    }
                    if (span.highlight > 0) {
                        wrapped = "==$wrapped=="
                    }
                    "$segLead$wrapped$segTrail"
                }
            }
            sb.append(leadingWs).append(styledCore).append(trailingWs)
        }
        return sb.toString().trimEnd()
    }

    private fun renderAttachmentMarkdown(
        att: NoteAttachmentEntity,
        mediaById: Map<String, NoteMediaEntity>,
        lines: MutableList<String>,
    ) {
        val uti = att.uti.lowercase(Locale.ROOT)
        when {
            uti == "com.apple.notes.table" -> {
                val tbl = NotesJsonParser.parseTableJson(att.tableJson)
                if (tbl != null && tbl.rows.isNotEmpty()) {
                    lines.add("")
                    val cols = tbl.colCount.coerceAtLeast(1)
                    tbl.rows.forEachIndexed { rowIdx, row ->
                        val cells = (0 until cols).map { c ->
                            row.getOrNull(c)?.plainText.orEmpty()
                                .trim()
                                .replace("|", "\\|")
                                .replace("\n", "<br>")
                        }
                        lines.add("| " + cells.joinToString(" | ") + " |")
                        if (rowIdx == 0) {
                            lines.add("| " + List(cols) { "---" }.joinToString(" | ") + " |")
                        }
                    }
                    lines.add("")
                } else {
                    val previewLines = NotesJsonParser.parseTablePreviewLinesJson(att.tablePreviewLinesJson)
                    if (previewLines.isNotEmpty()) {
                        previewLines.forEach { lines.add("> $it") }
                    } else {
                        lines.add("> [表格]")
                    }
                }
            }
            uti == "com.apple.paper" || uti.contains("drawing") -> {
                val hw = att.handwritingSummary.trim()
                if (hw.isNotBlank()) {
                    lines.add("> [手绘 / 涂鸦] $hw")
                } else {
                    lines.add("> [手绘 / 涂鸦]")
                }
            }
            uti.contains("audio") || uti.contains("m4a") -> {
                val name = att.title.ifBlank { "语音备忘" }
                val dur = formatDuration(att.durationSec)
                lines.add(if (dur.isNotBlank()) "> [音频: $name ($dur)]" else "> [音频: $name]")
            }
            uti.startsWith("public.heic") || uti.startsWith("public.jpeg") ||
                uti.startsWith("public.png") || uti.startsWith("public.webp") ||
                uti == "public.image" -> {
                val media = att.mediaId.takeIf { it.isNotBlank() }?.let { mediaById[it] }
                val label = att.title.ifBlank { media?.filename.orEmpty() }.ifBlank { "图片" }
                val target = media?.filename?.takeIf { it.isNotBlank() } ?: label
                lines.add("![$label]($target)")
                if (att.ocrSummary.isNotBlank()) {
                    lines.add("> 识别文字：${att.ocrSummary.trim()}")
                }
            }
            else -> {
                val name = att.title.ifBlank { att.fallbackTitle.ifBlank { "附件" } }
                lines.add("> [附件: $name]")
            }
        }
    }

    fun exportToPdfFile(
        context: Context,
        note: NoteEntity,
        document: NoteDocumentModel,
        attachmentsById: Map<String, NoteAttachmentEntity>,
        attachments: List<NoteAttachmentEntity>,
        mediaById: Map<String, NoteMediaEntity>,
        inlineById: Map<String, NoteInlineAttachmentEntity>,
        resolveImageFile: (attachment: NoteAttachmentEntity, media: NoteMediaEntity?) -> File?,
    ): File {
        val dir = prepareExportDir(context)
        val baseName = sanitizeExportFileName(note.title)
        val outFile = File(dir, "$baseName.pdf")

        val pageW = 595
        val pageH = 842
        val marginH = 46f
        val marginTop = 48f
        val marginBottom = 46f
        val contentW = pageW - marginH * 2f

        val pdf = PdfDocument()
        var pageIndex = 1
        var currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageIndex).create())
        var canvas: Canvas = currentPage.canvas
        var y = marginTop

        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(120, 125, 134)
            textSize = 9.5f
        }
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(155, 160, 170)
            textSize = 8.5f
            textAlign = Paint.Align.CENTER
        }
        val quoteBarPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(214, 158, 46)
        }
        val monoBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(244, 245, 247)
        }
        val cardBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(247, 248, 250)
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(210, 214, 222)
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
        }
        val tableHeaderBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(241, 243, 246)
        }
        val checkStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(138, 143, 153)
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
        }
        val checkFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(214, 158, 46)
            style = Paint.Style.FILL
        }
        val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

        fun drawFooter(c: Canvas, num: Int) {
            c.drawText("- $num -", pageW / 2f, pageH - 22f, footerPaint)
        }

        fun nextPage() {
            drawFooter(canvas, pageIndex)
            pdf.finishPage(currentPage)
            pageIndex += 1
            currentPage = pdf.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageIndex).create())
            canvas = currentPage.canvas
            y = marginTop
        }

        fun ensureSpace(heightNeeded: Float) {
            val available = (pageH - marginBottom) - y
            if (heightNeeded > available && y > marginTop + 1f) {
                nextPage()
            }
        }

        try {
            if (note.modTime > 0L) {
                val dateLabel = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                    .format(Date(note.modTime))
                canvas.drawText(dateLabel, marginH, y + 9f, metaPaint)
                y += 22f
            }

            val paragraphs = document.paragraphs.ifEmpty {
                listOfNotNull(
                    note.title.takeIf { it.isNotBlank() }?.let {
                        NoteParagraphModel(
                            styleType = NoteParagraphStyles.TITLE,
                            spans = listOf(NoteSpanModel(text = it)),
                        )
                    },
                    note.plainText.takeIf { it.isNotBlank() && it != note.title }?.let {
                        NoteParagraphModel(
                            styleType = NoteParagraphStyles.BODY,
                            spans = listOf(NoteSpanModel(text = it)),
                        )
                    },
                )
            }

            val numberCounters = mutableMapOf<Int, Int>()

            for (para in paragraphs) {
                if (para.styleType == NoteParagraphStyles.NUMBER_LIST) {
                    val nextNum = (numberCounters[para.indent] ?: 0) + 1
                    numberCounters[para.indent] = nextNum
                    numberCounters.keys.filter { it > para.indent }.forEach { numberCounters.remove(it) }
                } else {
                    numberCounters.clear()
                }

                val attachmentSpans = para.spans.filter { it.attachmentId.isNotBlank() && it.attachmentId !in inlineById }
                val hasTextContent = para.spans.any {
                    it.text.isNotEmpty() || (it.attachmentId.isNotBlank() && it.attachmentId in inlineById)
                }

                if (hasTextContent) {
                    val isTitle = para.styleType == NoteParagraphStyles.TITLE
                    val isHeading = para.styleType == NoteParagraphStyles.HEADING
                    val isSubheading = para.styleType == NoteParagraphStyles.SUBHEADING
                    val isMono = para.styleType == NoteParagraphStyles.MONOSPACE

                    val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = if (para.styleType == NoteParagraphStyles.CHECKLIST && para.todoDone) {
                            Color.rgb(135, 140, 150)
                        } else {
                            Color.rgb(30, 32, 36)
                        }
                        textSize = when {
                            isTitle -> 19.5f
                            isHeading -> 15f
                            isSubheading -> 13f
                            isMono -> 10f
                            else -> 11f
                        }
                        typeface = when {
                            isMono -> Typeface.MONOSPACE
                            isTitle || isHeading || isSubheading -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                            else -> Typeface.DEFAULT
                        }
                    }

                    val indentPx = para.indent.coerceIn(0, 6) * 16f
                    val quoteExtra = if (para.blockquote) 12f else 0f
                    val prefixExtra = when (para.styleType) {
                        NoteParagraphStyles.CHECKLIST -> 16f
                        NoteParagraphStyles.BULLET_LIST, NoteParagraphStyles.DASH_LIST -> 14f
                        NoteParagraphStyles.NUMBER_LIST -> 20f
                        else -> 0f
                    }
                    val textLeft = marginH + indentPx + quoteExtra + prefixExtra
                    val textW = (pageW - marginH - textLeft).toInt().coerceAtLeast(100)

                    val styled = buildPdfSpannedText(para, inlineById, tp)
                    if (styled.isNotEmpty()) {
                        val layout = StaticLayout.Builder
                            .obtain(styled, 0, styled.length, tp, textW)
                            .setLineSpacing(2.5f, 1.08f)
                            .build()
                        val blockH = layout.height.toFloat() + if (isMono) 8f else 4f
                        ensureSpace(blockH.coerceAtMost(pageH - marginTop - marginBottom))

                        if (isMono) {
                            canvas.drawRoundRect(
                                marginH + indentPx,
                                y,
                                pageW - marginH,
                                y + layout.height + 8f,
                                4f,
                                4f,
                                monoBgPaint,
                            )
                        }
                        if (para.blockquote) {
                            canvas.drawRoundRect(
                                marginH + indentPx,
                                y + 1f,
                                marginH + indentPx + 2.5f,
                                y + layout.height + (if (isMono) 6f else 0f),
                                1.5f,
                                1.5f,
                                quoteBarPaint,
                            )
                        }

                        val markerX = marginH + indentPx + quoteExtra
                        val firstBaselineY = y + (if (isMono) 4f else 0f) + layout.getLineBaseline(0)
                        when (para.styleType) {
                            NoteParagraphStyles.CHECKLIST -> {
                                val boxSize = 9.5f
                                val boxTop = firstBaselineY - boxSize + 1.5f
                                val rect = RectF(markerX, boxTop, markerX + boxSize, boxTop + boxSize)
                                if (para.todoDone) {
                                    canvas.drawRoundRect(rect, 2f, 2f, checkFillPaint)
                                    val path = Path().apply {
                                        moveTo(rect.left + 2.2f, rect.centerY() + 0.3f)
                                        lineTo(rect.left + 4.1f, rect.bottom - 2.3f)
                                        lineTo(rect.right - 2.0f, rect.top + 2.4f)
                                    }
                                    canvas.drawPath(path, tickPaint)
                                } else {
                                    canvas.drawRoundRect(rect, 2f, 2f, checkStrokePaint)
                                }
                            }
                            NoteParagraphStyles.BULLET_LIST -> {
                                canvas.drawText("•", markerX + 2f, firstBaselineY, tp)
                            }
                            NoteParagraphStyles.DASH_LIST -> {
                                canvas.drawText("–", markerX + 2f, firstBaselineY, tp)
                            }
                            NoteParagraphStyles.NUMBER_LIST -> {
                                val n = numberCounters[para.indent] ?: 1
                                canvas.drawText("$n.", markerX, firstBaselineY, tp)
                            }
                        }

                        canvas.save()
                        canvas.translate(textLeft, y + if (isMono) 4f else 0f)
                        layout.draw(canvas)
                        canvas.restore()
                        y += layout.height + when {
                            isTitle -> 10f
                            isHeading -> 8f
                            isSubheading -> 6f
                            isMono -> 10f
                            else -> 5f
                        }
                    }
                } else if (attachmentSpans.isEmpty()) {
                    y += 10f
                    if (y > pageH - marginBottom) nextPage()
                }

                for (sp in attachmentSpans) {
                    val att = attachmentsById[sp.attachmentId] ?: continue
                    val uti = att.uti.lowercase(Locale.ROOT)
                    when {
                        uti == "com.apple.notes.table" -> {
                            val tbl = NotesJsonParser.parseTableJson(att.tableJson)
                            if (tbl != null && tbl.rows.isNotEmpty()) {
                                val cols = tbl.colCount.coerceAtLeast(1)
                                val colW = contentW / cols
                                val cellPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                                    color = Color.rgb(34, 36, 40)
                                    textSize = 9.5f
                                }
                                val headerPaint = TextPaint(cellPaint).apply {
                                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                                }
                                tbl.rows.forEachIndexed { rowIdx, row ->
                                    val usePaint = if (rowIdx == 0) headerPaint else cellPaint
                                    val cellLayouts = (0 until cols).map { c ->
                                        val txt = row.getOrNull(c)?.plainText.orEmpty().trim()
                                        StaticLayout.Builder
                                            .obtain(txt, 0, txt.length, usePaint, (colW - 10f).toInt().coerceAtLeast(24))
                                            .setLineSpacing(1.5f, 1.05f)
                                            .build()
                                    }
                                    val rowH = (cellLayouts.maxOfOrNull { it.height } ?: 14).toFloat() + 10f
                                    ensureSpace(rowH)
                                    for (c in 0 until cols) {
                                        val cx = marginH + c * colW
                                        if (rowIdx == 0) {
                                            canvas.drawRect(cx, y, cx + colW, y + rowH, tableHeaderBgPaint)
                                        }
                                        canvas.drawRect(cx, y, cx + colW, y + rowH, borderPaint)
                                        canvas.save()
                                        canvas.translate(cx + 5f, y + 5f)
                                        cellLayouts[c].draw(canvas)
                                        canvas.restore()
                                    }
                                    y += rowH
                                }
                                y += 10f
                            }
                        }
                        uti == "com.apple.paper" || uti.contains("drawing") ||
                            uti.startsWith("public.heic") || uti.startsWith("public.jpeg") ||
                            uti.startsWith("public.png") || uti.startsWith("public.webp") ||
                            uti == "public.image" -> {
                            val media = att.mediaId.takeIf { it.isNotBlank() }?.let { mediaById[it] }
                            val imgFile = resolveImageFile(att, media)
                            val drawn = if (imgFile != null && imgFile.exists() && imgFile.length() > 0L) {
                                drawBitmapAttachment(
                                    file = imgFile,
                                    orientation = att.orientation,
                                    maxWidth = contentW,
                                    maxPageHeight = (pageH - marginTop - marginBottom) * 0.78f,
                                    ensureSpace = ::ensureSpace,
                                    drawOnCanvas = { bmp, w, h ->
                                        canvas.save()
                                        val clipPath = Path().apply {
                                            addRoundRect(marginH, y, marginH + w, y + h, 6f, 6f, Path.Direction.CW)
                                        }
                                        canvas.clipPath(clipPath)
                                        canvas.drawBitmap(bmp, null, RectF(marginH, y, marginH + w, y + h), null)
                                        canvas.restore()
                                        canvas.drawRoundRect(marginH, y, marginH + w, y + h, 6f, 6f, borderPaint)
                                        y += h + 8f
                                    },
                                )
                            } else {
                                false
                            }
                            if (!drawn) {
                                val fallbackName = if (uti == "com.apple.paper" || uti.contains("drawing")) {
                                    att.handwritingSummary.ifBlank { "手绘 / 涂鸦" }
                                } else {
                                    att.title.ifBlank { media?.filename.orEmpty() }.ifBlank { "图片附件" }
                                }
                                drawAttachmentCard(canvas, marginH, y, contentW, fallbackName, metaPaint, cardBgPaint, borderPaint, ::ensureSpace) { h ->
                                    y += h + 8f
                                }
                            }
                            if (att.ocrSummary.isNotBlank()) {
                                val ocr = "识别文字：${att.ocrSummary.trim()}"
                                val l = StaticLayout.Builder.obtain(ocr, 0, ocr.length, metaPaint, contentW.toInt()).build()
                                ensureSpace(l.height + 6f)
                                canvas.save()
                                canvas.translate(marginH, y)
                                l.draw(canvas)
                                canvas.restore()
                                y += l.height + 6f
                            }
                        }
                        uti.contains("audio") || uti.contains("m4a") -> {
                            val title = att.title.ifBlank { "语音备忘" }
                            val dur = formatDuration(att.durationSec)
                            val label = if (dur.isNotBlank()) "音频：$title ($dur)" else "音频：$title"
                            drawAttachmentCard(canvas, marginH, y, contentW, label, metaPaint, cardBgPaint, borderPaint, ::ensureSpace) { h ->
                                y += h + 8f
                            }
                        }
                        else -> {
                            val title = att.title.ifBlank { att.fallbackTitle.ifBlank { "附件" } }
                            drawAttachmentCard(canvas, marginH, y, contentW, "附件：$title", metaPaint, cardBgPaint, borderPaint, ::ensureSpace) { h ->
                                y += h + 8f
                            }
                        }
                    }
                }
            }

            drawFooter(canvas, pageIndex)
            pdf.finishPage(currentPage)
            FileOutputStream(outFile).use { fos ->
                pdf.writeTo(fos)
            }
        } finally {
            pdf.close()
        }
        return outFile
    }

    private fun buildPdfSpannedText(
        para: NoteParagraphModel,
        inlineById: Map<String, NoteInlineAttachmentEntity>,
        basePaint: TextPaint,
    ): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        val accentHighlight = Color.argb(105, 255, 214, 79)
        val linkColor = Color.rgb(181, 119, 0)
        for (span in para.spans) {
            if (span.attachmentId.isNotBlank()) {
                val inline = inlineById[span.attachmentId]
                if (inline != null) {
                    val tag = inline.altText.ifBlank {
                        val token = inline.tokenContentIdentifier.trimStart('#')
                        if (token.isNotBlank()) "#$token" else ""
                    }
                    if (tag.isNotBlank()) {
                        val start = sb.length
                        sb.append(tag)
                        sb.setSpan(ForegroundColorSpan(linkColor), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        sb.setSpan(StyleSpan(Typeface.BOLD), start, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                }
                continue
            }
            if (span.text.isEmpty()) continue
            val start = sb.length
            sb.append(span.text)
            val end = sb.length
            when {
                span.bold && span.italic -> sb.setSpan(StyleSpan(Typeface.BOLD_ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                span.bold -> sb.setSpan(StyleSpan(Typeface.BOLD), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                span.italic -> sb.setSpan(StyleSpan(Typeface.ITALIC), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            if (span.underline) sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (span.strikethrough) sb.setSpan(StrikethroughSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (span.highlight > 0) sb.setSpan(BackgroundColorSpan(accentHighlight), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (span.link.isNotBlank()) {
                sb.setSpan(ForegroundColorSpan(linkColor), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(UnderlineSpan(), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return sb
    }

    private fun drawAttachmentCard(
        canvas: Canvas,
        left: Float,
        top: Float,
        width: Float,
        label: String,
        paint: TextPaint,
        bgPaint: Paint,
        borderPaint: Paint,
        ensureSpace: (Float) -> Unit,
        advanceY: (Float) -> Unit,
    ) {
        val textPaint = TextPaint(paint).apply {
            color = Color.rgb(55, 60, 70)
            textSize = 10f
        }
        val h = 30f
        ensureSpace(h)
        canvas.drawRoundRect(left, top, left + width, top + h, 6f, 6f, bgPaint)
        canvas.drawRoundRect(left, top, left + width, top + h, 6f, 6f, borderPaint)
        canvas.drawText(label, left + 12f, top + 19f, textPaint)
        advanceY(h)
    }

    private fun drawBitmapAttachment(
        file: File,
        orientation: Int,
        maxWidth: Float,
        maxPageHeight: Float,
        ensureSpace: (Float) -> Unit,
        drawOnCanvas: (Bitmap, Float, Float) -> Unit,
    ): Boolean {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
        if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return false

        var sampleSize = 1
        while (boundsOpts.outWidth / sampleSize > 1400 || boundsOpts.outHeight / sampleSize > 1400) {
            sampleSize *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val rawBmp = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return false
        val exifOrientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val effectiveOrientation = if (exifOrientation > ExifInterface.ORIENTATION_NORMAL) {
            exifOrientation
        } else {
            orientation
        }
        val bmp = applyExifLikeOrientation(rawBmp, effectiveOrientation)
        try {
            val aspect = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
            var drawW = maxWidth
            var drawH = drawW / aspect
            if (drawH > maxPageHeight) {
                drawH = maxPageHeight
                drawW = drawH * aspect
            }
            ensureSpace(drawH)
            drawOnCanvas(bmp, drawW, drawH)
            return true
        } finally {
            if (bmp != rawBmp) rawBmp.recycle()
            bmp.recycle()
        }
    }

    private fun applyExifLikeOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return src
        }
        return runCatching {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        }.getOrDefault(src)
    }

    private fun formatDuration(durationSec: Double): String {
        val totalSec = durationSec.toInt()
        if (totalSec <= 0) return ""
        val min = totalSec / 60
        val sec = totalSec % 60
        return String.format(Locale.US, "%d:%02d", min, sec)
    }

    private fun prepareExportDir(context: Context): File {
        val dir = File(context.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
        val cutoff = System.currentTimeMillis() - 12L * 60L * 60L * 1000L
        dir.listFiles()?.forEach { f ->
            if (f.lastModified() < cutoff) runCatching { f.delete() }
        }
        return dir
    }
}
