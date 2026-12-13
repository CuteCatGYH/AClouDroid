package app.acloudroid.qwq.feature.drive.preview

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Result of rendering a local Office / Markdown / TXT document into self-contained HTML.
 */
data class RenderedDocumentHtml(
    val html: String,
    val warningNote: String? = null,
    val rawText: String? = null
)

/**
 * Pure-JVM local renderer for Office (DOCX / XLSX / PPTX + legacy DOC / PPT), Markdown, and
 * plain text / code / CSV files. Runs strictly offline on the cached preview file so user files
 * never leave the device.
 */
object DriveDocumentHtmlRenderer {

    private const val MAX_TEXT_BYTES = 2 * 1024 * 1024 // 2 MB
    private const val MAX_EMBEDDED_IMAGE_BYTES = 2 * 1024 * 1024 // 2 MB per image
    private const val MAX_TOTAL_IMAGE_BYTES = 12 * 1024 * 1024 // 12 MB total embedded images
    private const val MAX_XLSX_ROWS_PER_SHEET = 600
    private const val MAX_XLSX_COLS_PER_SHEET = 48

    fun renderFile(
        file: File,
        type: DriveDocumentType,
        darkTheme: Boolean,
        markdownAsRaw: Boolean = false
    ): RenderedDocumentHtml {
        return when (type) {
            DriveDocumentType.MARKDOWN -> renderMarkdownFile(file, darkTheme, markdownAsRaw)
            DriveDocumentType.TEXT -> renderTextFile(file, darkTheme)
            DriveDocumentType.DOCX -> renderDocxFile(file, darkTheme)
            DriveDocumentType.XLSX -> renderXlsxFile(file, darkTheme)
            DriveDocumentType.PPTX -> renderPptxFile(file, darkTheme)
            DriveDocumentType.LEGACY_DOC -> renderLegacyDocFile(file, darkTheme)
            DriveDocumentType.LEGACY_PPT -> renderLegacyPptFile(file, darkTheme)
            DriveDocumentType.LEGACY_XLS -> renderLegacyUnsupportedNotice(
                title = "旧版 Excel (.xls) 格式",
                message = "旧版二进制 .xls 格式结构较复杂，建议点击右上角「用其他应用打开」查看完整表格。",
                darkTheme = darkTheme
            )
            DriveDocumentType.PDF -> renderLegacyUnsupportedNotice(
                title = "PDF 文档",
                message = "PDF 使用原生渲染器预览。",
                darkTheme = darkTheme
            )
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Charset detection & plain text / CSV / Markdown
    // ---------------------------------------------------------------------------------------------

    internal fun decodeTextSmart(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        // UTF-8 BOM
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        // UTF-16LE BOM
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        // UTF-16BE BOM
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        // Strict UTF-8 check first
        try {
            val decoder = Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (_: Exception) {
            // Fall back to GB18030 (superset of GBK/GB2312) for legacy Windows Chinese text files
            val gb = runCatching { Charset.forName("GB18030") }.getOrNull() ?: Charsets.UTF_8
            return String(bytes, gb)
        }
    }

    private fun readBoundedText(file: File): Pair<String, Boolean> {
        val len = file.length()
        val truncated = len > MAX_TEXT_BYTES
        val toRead = len.coerceAtMost(MAX_TEXT_BYTES.toLong()).toInt()
        val buf = ByteArray(toRead)
        file.inputStream().use { input ->
            var offset = 0
            while (offset < toRead) {
                val n = input.read(buf, offset, toRead - offset)
                if (n <= 0) break
                offset += n
            }
            val actual = if (offset == toRead) buf else buf.copyOf(offset)
            return decodeTextSmart(actual) to truncated
        }
    }

    private fun renderTextFile(file: File, darkTheme: Boolean): RenderedDocumentHtml {
        val (text, truncated) = readBoundedText(file)
        val ext = file.extension.lowercase()
        val body = if (ext == "csv" || ext == "tsv") {
            renderDelimitedTableBody(text, if (ext == "tsv") '\t' else ',')
        } else {
            "<pre class=\"plain-text\">${escapeHtml(text)}</pre>"
        }
        val warning = if (truncated) "文件超过 2 MB，仅预览前 2 MB 内容" else null
        return RenderedDocumentHtml(
            html = wrapHtmlDocument(body, darkTheme, extraCss = ""),
            warningNote = warning,
            rawText = text
        )
    }

    private fun renderDelimitedTableBody(text: String, delimiter: Char): String {
        val lines = text.lineSequence().take(MAX_XLSX_ROWS_PER_SHEET + 1).toList()
        if (lines.isEmpty()) return "<p class=\"muted\">空文件</p>"
        val sb = StringBuilder("<div class=\"table-wrap\"><table class=\"sheet-table\">")
        lines.forEachIndexed { rowIdx, line ->
            val cells = parseCsvLine(line, delimiter)
            val tag = if (rowIdx == 0) "th" else "td"
            sb.append("<tr>")
            cells.take(MAX_XLSX_COLS_PER_SHEET).forEach { cell ->
                sb.append("<$tag>${escapeHtml(cell)}</$tag>")
            }
            sb.append("</tr>")
        }
        sb.append("</table></div>")
        return sb.toString()
    }

    private fun parseCsvLine(line: String, delimiter: Char): List<String> {
        val result = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    result.add(cur.toString())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
            i++
        }
        result.add(cur.toString())
        return result
    }

    private fun renderMarkdownFile(
        file: File,
        darkTheme: Boolean,
        asRaw: Boolean
    ): RenderedDocumentHtml {
        val (text, truncated) = readBoundedText(file)
        val body = if (asRaw) {
            "<pre class=\"plain-text\">${escapeHtml(text)}</pre>"
        } else {
            "<article class=\"markdown-body\">${markdownToHtmlBody(text)}</article>"
        }
        val warning = if (truncated) "文件超过 2 MB，仅预览前 2 MB 内容" else null
        return RenderedDocumentHtml(
            html = wrapHtmlDocument(body, darkTheme, extraCss = ""),
            warningNote = warning,
            rawText = text
        )
    }

    internal fun markdownToHtmlBody(markdown: String): String {
        val lines = markdown.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val sb = StringBuilder()
        var i = 0
        var inCodeBlock = false
        val codeBuffer = StringBuilder()
        var inUl = false
        var inOl = false

        fun closeLists() {
            if (inUl) {
                sb.append("</ul>\n")
                inUl = false
            }
            if (inOl) {
                sb.append("</ol>\n")
                inOl = false
            }
        }

        while (i < lines.size) {
            val rawLine = lines[i]
            val trimmed = rawLine.trim()

            // Fenced code blocks
            if (trimmed.startsWith("```")) {
                closeLists()
                if (!inCodeBlock) {
                    inCodeBlock = true
                    codeBuffer.setLength(0)
                } else {
                    sb.append("<pre><code>").append(escapeHtml(codeBuffer.toString())).append("</code></pre>\n")
                    inCodeBlock = false
                }
                i++
                continue
            }
            if (inCodeBlock) {
                if (codeBuffer.isNotEmpty()) codeBuffer.append('\n')
                codeBuffer.append(rawLine)
                i++
                continue
            }

            if (trimmed.isEmpty()) {
                closeLists()
                i++
                continue
            }

            // Horizontal rule
            if (Regex("^([-*_])(?:\\s*\\1){2,}\\s*$").matches(trimmed)) {
                closeLists()
                sb.append("<hr/>\n")
                i++
                continue
            }

            // ATX Headings
            val headingMatch = Regex("^(#{1,6})\\s+(.+?)\\s*#*$").find(trimmed)
            if (headingMatch != null) {
                closeLists()
                val level = headingMatch.groupValues[1].length
                sb.append("<h$level>").append(formatMarkdownInline(headingMatch.groupValues[2])).append("</h$level>\n")
                i++
                continue
            }

            // GFM Table
            if (trimmed.contains("|") && i + 1 < lines.size && isMarkdownTableSeparator(lines[i + 1])) {
                closeLists()
                val headers = splitMarkdownTableRow(trimmed)
                sb.append("<div class=\"table-wrap\"><table><thead><tr>")
                headers.forEach { sb.append("<th>").append(formatMarkdownInline(it)).append("</th>") }
                sb.append("</tr></thead><tbody>")
                i += 2
                while (i < lines.size && lines[i].trim().contains("|") && lines[i].trim().isNotEmpty()) {
                    val cols = splitMarkdownTableRow(lines[i].trim())
                    sb.append("<tr>")
                    for (c in 0 until maxOf(headers.size, cols.size)) {
                        sb.append("<td>").append(formatMarkdownInline(cols.getOrElse(c) { "" })).append("</td>")
                    }
                    sb.append("</tr>")
                    i++
                }
                sb.append("</tbody></table></div>\n")
                continue
            }

            // Blockquote
            if (trimmed.startsWith(">")) {
                closeLists()
                val quoteLines = mutableListOf<String>()
                while (i < lines.size && lines[i].trim().startsWith(">")) {
                    quoteLines.add(lines[i].trim().removePrefix(">").trimStart())
                    i++
                }
                sb.append("<blockquote>").append(quoteLines.joinToString("<br/>") { formatMarkdownInline(it) }).append("</blockquote>\n")
                continue
            }

            // Unordered / task list
            val ulMatch = Regex("^[-*+]\\s+(.+)$").find(trimmed)
            if (ulMatch != null) {
                if (inOl) {
                    sb.append("</ol>\n")
                    inOl = false
                }
                if (!inUl) {
                    sb.append("<ul>\n")
                    inUl = true
                }
                val itemText = ulMatch.groupValues[1]
                val renderedItem = when {
                    itemText.startsWith("[x] ", ignoreCase = true) ->
                        "<span class=\"task checked\">☑</span> " + formatMarkdownInline(itemText.substring(4))
                    itemText.startsWith("[ ] ") ->
                        "<span class=\"task\">☐</span> " + formatMarkdownInline(itemText.substring(4))
                    else -> formatMarkdownInline(itemText)
                }
                sb.append("<li>").append(renderedItem).append("</li>\n")
                i++
                continue
            }

            // Ordered list
            val olMatch = Regex("^\\d+\\.\\s+(.+)$").find(trimmed)
            if (olMatch != null) {
                if (inUl) {
                    sb.append("</ul>\n")
                    inUl = false
                }
                if (!inOl) {
                    sb.append("<ol>\n")
                    inOl = true
                }
                sb.append("<li>").append(formatMarkdownInline(olMatch.groupValues[1])).append("</li>\n")
                i++
                continue
            }

            // Paragraph
            closeLists()
            val para = mutableListOf(trimmed)
            i++
            while (i < lines.size) {
                val next = lines[i].trim()
                if (next.isEmpty() || next.startsWith("#") || next.startsWith("```") ||
                    next.startsWith(">") || Regex("^[-*+]\\s+").containsMatchIn(next) ||
                    Regex("^\\d+\\.\\s+").containsMatchIn(next)
                ) break
                para.add(next)
                i++
            }
            sb.append("<p>").append(para.joinToString("<br/>") { formatMarkdownInline(it) }).append("</p>\n")
        }

        if (inCodeBlock) {
            sb.append("<pre><code>").append(escapeHtml(codeBuffer.toString())).append("</code></pre>\n")
        }
        closeLists()
        return sb.toString()
    }

    private fun isMarkdownTableSeparator(line: String): Boolean {
        val t = line.trim()
        return t.contains("-") && Regex("^\\|?\\s*:?-+:?\\s*(\\|\\s*:?-+:?\\s*)*\\|?$").matches(t)
    }

    private fun splitMarkdownTableRow(row: String): List<String> {
        return row.trim().removePrefix("|").removeSuffix("|").split("|").map { it.trim() }
    }

    private fun formatMarkdownInline(text: String): String {
        var s = escapeHtml(text)
        // Inline code first (protect with placeholders)
        val codeSlots = mutableListOf<String>()
        s = Regex("`([^`]+)`").replace(s) { m ->
            val idx = codeSlots.size
            codeSlots.add("<code>${m.groupValues[1]}</code>")
            "\u0000CODE$idx\u0000"
        }
        // Images (text alt fallback for offline safety unless data URI)
        s = Regex("!\\[([^\\]]*)]\\(([^)]+)\\)").replace(s) { m ->
            val alt = m.groupValues[1].ifBlank { "图片" }
            val url = m.groupValues[2].trim()
            if (url.startsWith("data:image/")) {
                "<img src=\"$url\" alt=\"$alt\"/>"
            } else {
                "<span class=\"muted\">[图片: $alt]</span>"
            }
        }
        // Links
        s = Regex("\\[([^\\]]+)]\\((https?://[^)\\s]+)\\)").replace(s) { m ->
            "<a href=\"${m.groupValues[2]}\">${m.groupValues[1]}</a>"
        }
        // Bold + Italic
        s = Regex("\\*\\*\\*(.+?)\\*\\*\\*").replace(s, "<strong><em>$1</em></strong>")
        // Bold
        s = Regex("\\*\\*(.+?)\\*\\*").replace(s, "<strong>$1</strong>")
        s = Regex("__(.+?)__").replace(s, "<strong>$1</strong>")
        // Strikethrough
        s = Regex("~~(.+?)~~").replace(s, "<del>$1</del>")
        // Italic
        s = Regex("(?<!\\*)\\*([^*]+)\\*(?!\\*)").replace(s, "<em>$1</em>")
        // Restore inline code
        codeSlots.forEachIndexed { idx, html ->
            s = s.replace("\u0000CODE$idx\u0000", html)
        }
        return s
    }

    // ---------------------------------------------------------------------------------------------
    // DOCX (Word OOXML) Renderer
    // ---------------------------------------------------------------------------------------------

    internal fun renderDocxFile(file: File, darkTheme: Boolean): RenderedDocumentHtml {
        return runCatching {
            ZipFile(file).use { zip ->
                val docEntry = zip.getEntry("word/document.xml")
                    ?: return renderLegacyUnsupportedNotice(
                        title = "无法解析 Word 文档",
                        message = "未找到 word/document.xml，文件可能已加密或损坏，建议用其他应用打开。",
                        darkTheme = darkTheme
                    )
                val rels = parseRelationships(zip, "word/_rels/document.xml.rels")
                val doc = parseXml(zip.getInputStream(docEntry).readBytes())
                val bodyNode = findFirstChildLocal(doc.documentElement, "body") ?: doc.documentElement

                var totalImageBytes = 0
                val sb = StringBuilder("<article class=\"doc-paper\">")
                for (child in childElements(bodyNode)) {
                    when (localName(child)) {
                        "p" -> sb.append(renderDocxParagraph(child, zip, rels) { added ->
                            totalImageBytes += added
                            totalImageBytes <= MAX_TOTAL_IMAGE_BYTES
                        })
                        "tbl" -> sb.append(renderDocxTable(child, zip, rels) { added ->
                            totalImageBytes += added
                            totalImageBytes <= MAX_TOTAL_IMAGE_BYTES
                        })
                    }
                }
                sb.append("</article>")
                RenderedDocumentHtml(html = wrapHtmlDocument(sb.toString(), darkTheme, extraCss = ""))
            }
        }.getOrElse { e ->
            renderLegacyUnsupportedNotice(
                title = "Word 文档解析失败",
                message = "该文档可能受密码保护或使用了特殊格式（${e.message ?: "未知错误"}），请点击右上角用其他应用打开。",
                darkTheme = darkTheme
            )
        }
    }

    private fun renderDocxParagraph(
        p: Element,
        zip: ZipFile,
        rels: Map<String, String>,
        allowImageBytes: (Int) -> Boolean
    ): String {
        val pPr = findFirstChildLocal(p, "pPr")
        val pStyle = pPr?.let { findFirstChildLocal(it, "pStyle") }?.let { attrLocal(it, "val") }.orEmpty()
        val align = pPr?.let { findFirstChildLocal(it, "jc") }?.let { attrLocal(it, "val") }.orEmpty()
        val isList = pPr?.let { findFirstChildLocal(it, "numPr") } != null
        val ilvl = pPr?.let { findFirstChildLocal(it, "numPr") }
            ?.let { findFirstChildLocal(it, "ilvl") }
            ?.let { attrLocal(it, "val")?.toIntOrNull() } ?: 0

        val content = StringBuilder()
        for (child in childElements(p)) {
            when (localName(child)) {
                "r" -> content.append(renderDocxRun(child, zip, rels, allowImageBytes))
                "hyperlink" -> {
                    val rid = attrLocal(child, "id")
                    val href = rid?.let { rels[it] }
                    val inner = childElements(child)
                        .filter { localName(it) == "r" }
                        .joinToString("") { renderDocxRun(it, zip, rels, allowImageBytes) }
                    if (!href.isNullOrBlank() && (href.startsWith("http://") || href.startsWith("https://"))) {
                        content.append("<a href=\"${escapeHtml(href)}\">$inner</a>")
                    } else {
                        content.append(inner)
                    }
                }
            }
        }

        if (content.isEmpty()) {
            return "<p class=\"empty-para\">&nbsp;</p>\n"
        }

        val cssAlign = when (align.lowercase()) {
            "center" -> "text-align:center;"
            "right", "end" -> "text-align:right;"
            "both", "distribute" -> "text-align:justify;"
            else -> ""
        }

        val lowerStyle = pStyle.lowercase()
        val tag = when {
            lowerStyle == "title" -> "h1"
            lowerStyle == "subtitle" -> "h2"
            lowerStyle.startsWith("heading") || Regex("^[1-6]$").matches(lowerStyle) -> {
                val lvl = Regex("(\\d)").find(lowerStyle)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(1, 6) ?: 2
                "h$lvl"
            }
            else -> "p"
        }

        val listStyle = if (isList) {
            val padPx = 18 + ilvl * 18
            "padding-left:${padPx}px;position:relative;"
        } else ""
        val bulletPrefix = if (isList) "<span class=\"doc-bullet\">•</span> " else ""

        val styleAttr = if (cssAlign.isNotEmpty() || listStyle.isNotEmpty()) {
            " style=\"$cssAlign$listStyle\""
        } else ""

        return "<$tag$styleAttr>$bulletPrefix$content</$tag>\n"
    }

    private fun renderDocxRun(
        r: Element,
        zip: ZipFile,
        rels: Map<String, String>,
        allowImageBytes: (Int) -> Boolean
    ): String {
        val rPr = findFirstChildLocal(r, "rPr")
        val bold = isWordToggleOn(rPr, "b")
        val italic = isWordToggleOn(rPr, "i")
        val underline = rPr?.let { findFirstChildLocal(it, "u") }?.let {
            val v = attrLocal(it, "val")
            v == null || !v.equals("none", ignoreCase = true)
        } ?: false
        val strike = isWordToggleOn(rPr, "strike")
        val color = rPr?.let { findFirstChildLocal(it, "color") }?.let { attrLocal(it, "val") }
            ?.takeIf { it.matches(Regex("^[0-9A-Fa-f]{6}$")) && !it.equals("000000", true) && !it.equals("auto", true) }
        val szHalfPts = rPr?.let { findFirstChildLocal(it, "sz") }?.let { attrLocal(it, "val")?.toIntOrNull() }

        val sb = StringBuilder()
        for (child in childElements(r)) {
            when (localName(child)) {
                "t" -> sb.append(escapeHtml(child.textContent.orEmpty()))
                "tab" -> sb.append("&emsp;")
                "br" -> {
                    val brType = attrLocal(child, "type")
                    if (brType.equals("page", ignoreCase = true)) {
                        sb.append("<hr class=\"page-break\"/>")
                    } else {
                        sb.append("<br/>")
                    }
                }
                "drawing", "pict" -> {
                    val embedIds = findEmbeddedRelIds(child)
                    for (rid in embedIds) {
                        val target = rels[rid] ?: continue
                        val dataUri = readZipImageDataUri(zip, resolveZipPath("word", target), allowImageBytes)
                        if (dataUri != null) {
                            sb.append("<div class=\"doc-img-wrap\"><img src=\"$dataUri\"/></div>")
                        }
                    }
                }
            }
        }

        if (sb.isEmpty()) return ""
        var out = sb.toString()
        if (bold) out = "<strong>$out</strong>"
        if (italic) out = "<em>$out</em>"
        if (underline) out = "<u>$out</u>"
        if (strike) out = "<del>$out</del>"

        val inlineStyles = mutableListOf<String>()
        if (color != null) inlineStyles.add("color:#$color;")
        if (szHalfPts != null && szHalfPts in 12..96) {
            val pt = szHalfPts / 2f
            if (pt < 9.5f || pt > 13.5f) {
                inlineStyles.add("font-size:${String.format(Locale.US, "%.1f", pt)}pt;")
            }
        }
        return if (inlineStyles.isNotEmpty()) {
            "<span style=\"${inlineStyles.joinToString("")}\">$out</span>"
        } else {
            out
        }
    }

    private fun renderDocxTable(
        tbl: Element,
        zip: ZipFile,
        rels: Map<String, String>,
        allowImageBytes: (Int) -> Boolean
    ): String {
        val sb = StringBuilder("<div class=\"table-wrap\"><table>")
        for (tr in childElements(tbl).filter { localName(it) == "tr" }) {
            sb.append("<tr>")
            for (tc in childElements(tr).filter { localName(it) == "tc" }) {
                val tcPr = findFirstChildLocal(tc, "tcPr")
                val gridSpan = tcPr?.let { findFirstChildLocal(it, "gridSpan") }
                    ?.let { attrLocal(it, "val")?.toIntOrNull() } ?: 1
                val shdFill = tcPr?.let { findFirstChildLocal(it, "shd") }
                    ?.let { attrLocal(it, "fill") }
                    ?.takeIf { it.matches(Regex("^[0-9A-Fa-f]{6}$")) && !it.equals("FFFFFF", true) && !it.equals("auto", true) }
                val spanAttr = if (gridSpan > 1) " colspan=\"$gridSpan\"" else ""
                val bgAttr = if (shdFill != null) " style=\"background:#$shdFill;color:#111;\"" else ""
                sb.append("<td$spanAttr$bgAttr>")
                for (cellChild in childElements(tc)) {
                    when (localName(cellChild)) {
                        "p" -> sb.append(renderDocxParagraph(cellChild, zip, rels, allowImageBytes))
                        "tbl" -> sb.append(renderDocxTable(cellChild, zip, rels, allowImageBytes))
                    }
                }
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table></div>\n")
        return sb.toString()
    }

    // ---------------------------------------------------------------------------------------------
    // XLSX (Excel OOXML) Renderer
    // ---------------------------------------------------------------------------------------------

    internal fun renderXlsxFile(file: File, darkTheme: Boolean): RenderedDocumentHtml {
        return runCatching {
            ZipFile(file).use { zip ->
                val wbEntry = zip.getEntry("xl/workbook.xml")
                    ?: return renderLegacyUnsupportedNotice(
                        title = "无法解析 Excel 表格",
                        message = "未找到 xl/workbook.xml，文件可能已加密或损坏，建议用其他应用打开。",
                        darkTheme = darkTheme
                    )
                val rels = parseRelationships(zip, "xl/_rels/workbook.xml.rels")
                val sharedStrings = parseXlsxSharedStrings(zip)
                val dateStyleIndices = parseXlsxDateStyles(zip)
                val wbDoc = parseXml(zip.getInputStream(wbEntry).readBytes())

                val sheetsEl = findFirstChildLocal(wbDoc.documentElement, "sheets")
                val sheets = sheetsEl?.let { childElements(it).filter { c -> localName(c) == "sheet" } }.orEmpty()
                if (sheets.isEmpty()) {
                    return renderLegacyUnsupportedNotice("空工作簿", "未检测到工作表。", darkTheme)
                }

                var anyTruncated = false
                val tabsHtml = StringBuilder("<div class=\"sheet-tabs\" role=\"tablist\">")
                val panelsHtml = StringBuilder()

                sheets.forEachIndexed { idx, sheetEl ->
                    val sheetName = attrLocal(sheetEl, "name").orEmpty().ifBlank { "Sheet${idx + 1}" }
                    val rid = attrLocal(sheetEl, "id").orEmpty()
                    val target = rels[rid] ?: "worksheets/sheet${idx + 1}.xml"
                    val sheetPath = resolveZipPath("xl", target)

                    val activeClass = if (idx == 0) " active" else ""
                    tabsHtml.append(
                        "<button class=\"sheet-tab$activeClass\" onclick=\"showSheet($idx, this)\">${escapeHtml(sheetName)}</button>"
                    )

                    val (tableHtml, truncated) = renderXlsxSheet(zip, sheetPath, sharedStrings, dateStyleIndices)
                    if (truncated) anyTruncated = true
                    val hiddenStyle = if (idx == 0) "" else " style=\"display:none;\""
                    panelsHtml.append("<div class=\"sheet-panel\" id=\"sheet-$idx\"$hiddenStyle>$tableHtml</div>")
                }
                tabsHtml.append("</div>")

                val script = """
                    <script>
                    function showSheet(idx, btn) {
                        var panels = document.querySelectorAll('.sheet-panel');
                        for (var i = 0; i < panels.length; i++) panels[i].style.display = (i === idx) ? 'block' : 'none';
                        var tabs = document.querySelectorAll('.sheet-tab');
                        for (var j = 0; j < tabs.length; j++) tabs[j].classList.remove('active');
                        if (btn) btn.classList.add('active');
                    }
                    </script>
                """.trimIndent()

                val warning = if (anyTruncated) {
                    "单个工作表超过 $MAX_XLSX_ROWS_PER_SHEET 行或 $MAX_XLSX_COLS_PER_SHEET 列，已截断预览"
                } else null

                RenderedDocumentHtml(
                    html = wrapHtmlDocument(tabsHtml.toString() + panelsHtml.toString() + script, darkTheme, extraCss = ""),
                    warningNote = warning
                )
            }
        }.getOrElse { e ->
            renderLegacyUnsupportedNotice(
                title = "Excel 表格解析失败",
                message = "该文件可能受密码保护或格式异常（${e.message ?: "未知错误"}），请点击右上角用其他应用打开。",
                darkTheme = darkTheme
            )
        }
    }

    private fun parseXlsxSharedStrings(zip: ZipFile): List<String> {
        val entry = zip.getEntry("xl/sharedStrings.xml") ?: return emptyList()
        return runCatching {
            val doc = parseXml(zip.getInputStream(entry).readBytes())
            childElements(doc.documentElement)
                .filter { localName(it) == "si" }
                .map { si -> collectTextDeep(si, "t") }
        }.getOrDefault(emptyList())
    }

    private fun parseXlsxDateStyles(zip: ZipFile): Set<Int> {
        val entry = zip.getEntry("xl/styles.xml") ?: return emptySet()
        return runCatching {
            val doc = parseXml(zip.getInputStream(entry).readBytes())
            val customDateFmtIds = mutableSetOf<Int>()
            findFirstChildLocal(doc.documentElement, "numFmts")?.let { fmts ->
                for (nf in childElements(fmts).filter { localName(it) == "numFmt" }) {
                    val id = attrLocal(nf, "numFmtId")?.toIntOrNull() ?: continue
                    val code = attrLocal(nf, "formatCode").orEmpty().lowercase()
                    if ((code.contains("yy") || code.contains("mm") || code.contains("dd")) && !code.contains("general")) {
                        customDateFmtIds.add(id)
                    }
                }
            }
            val builtInDateIds = (14..22).toSet() + setOf(45, 46, 47)
            val result = mutableSetOf<Int>()
            findFirstChildLocal(doc.documentElement, "cellXfs")?.let { xfs ->
                childElements(xfs).filter { localName(it) == "xf" }.forEachIndexed { idx, xf ->
                    val fmtId = attrLocal(xf, "numFmtId")?.toIntOrNull() ?: -1
                    if (fmtId in builtInDateIds || fmtId in customDateFmtIds) {
                        result.add(idx)
                    }
                }
            }
            result
        }.getOrDefault(emptySet())
    }

    private data class MergeSpan(val rowSpan: Int, val colSpan: Int)

    private fun renderXlsxSheet(
        zip: ZipFile,
        sheetPath: String,
        sharedStrings: List<String>,
        dateStyleIndices: Set<Int>
    ): Pair<String, Boolean> {
        val entry = zip.getEntry(sheetPath) ?: return "<p class=\"muted\">工作表为空</p>" to false
        val doc = parseXml(zip.getInputStream(entry).readBytes())

        // Parse merged cell ranges
        val mergeOrigins = mutableMapOf<Pair<Int, Int>, MergeSpan>()
        val mergeCovered = mutableSetOf<Pair<Int, Int>>()
        findFirstChildLocal(doc.documentElement, "mergeCells")?.let { mc ->
            for (cell in childElements(mc).filter { localName(it) == "mergeCell" }) {
                val ref = attrLocal(cell, "ref") ?: continue
                val parts = ref.split(":")
                if (parts.size != 2) continue
                val start = parseCellRef(parts[0]) ?: continue
                val end = parseCellRef(parts[1]) ?: continue
                val rSpan = (end.first - start.first + 1).coerceAtLeast(1)
                val cSpan = (end.second - start.second + 1).coerceAtLeast(1)
                mergeOrigins[start] = MergeSpan(rSpan, cSpan)
                for (r in start.first..end.first) {
                    for (c in start.second..end.second) {
                        if (r != start.first || c != start.second) {
                            mergeCovered.add(r to c)
                        }
                    }
                }
            }
        }

        val sheetData = findFirstChildLocal(doc.documentElement, "sheetData")
            ?: return "<p class=\"muted\">工作表无数据</p>" to false

        val rowsMap = LinkedHashMap<Int, MutableMap<Int, String>>()
        var maxRow = 0
        var maxCol = 0
        var truncated = false

        for (rowEl in childElements(sheetData).filter { localName(it) == "row" }) {
            val rowNum = attrLocal(rowEl, "r")?.toIntOrNull() ?: (maxRow + 1)
            if (rowNum > MAX_XLSX_ROWS_PER_SHEET) {
                truncated = true
                continue
            }
            val cols = rowsMap.getOrPut(rowNum) { mutableMapOf() }
            var fallbackCol = 1
            for (cEl in childElements(rowEl).filter { localName(it) == "c" }) {
                val ref = attrLocal(cEl, "r")
                val colNum = ref?.let { parseCellRef(it)?.second } ?: fallbackCol
                fallbackCol = colNum + 1
                if (colNum > MAX_XLSX_COLS_PER_SHEET) {
                    truncated = true
                    continue
                }
                val cellVal = extractXlsxCellValue(cEl, sharedStrings, dateStyleIndices)
                if (cellVal.isNotEmpty()) {
                    cols[colNum] = cellVal
                    if (rowNum > maxRow) maxRow = rowNum
                    if (colNum > maxCol) maxCol = colNum
                }
            }
        }

        if (maxRow == 0 || maxCol == 0) {
            return "<p class=\"muted\">当前工作表无内容</p>" to truncated
        }

        val sb = StringBuilder("<div class=\"table-wrap\"><table class=\"sheet-table\"><thead><tr><th class=\"row-num\"></th>")
        for (c in 1..maxCol) {
            sb.append("<th>").append(columnIndexToLetters(c)).append("</th>")
        }
        sb.append("</tr></thead><tbody>")

        for (r in 1..maxRow) {
            val rowCols = rowsMap[r]
            sb.append("<tr><td class=\"row-num\">$r</td>")
            for (c in 1..maxCol) {
                if ((r to c) in mergeCovered) continue
                val span = mergeOrigins[r to c]
                val attrs = buildString {
                    if (span != null && span.rowSpan > 1) append(" rowspan=\"${span.rowSpan}\"")
                    if (span != null && span.colSpan > 1) append(" colspan=\"${span.colSpan}\"")
                }
                val text = rowCols?.get(c).orEmpty()
                sb.append("<td$attrs>").append(escapeHtml(text).replace("\n", "<br/>")).append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</tbody></table></div>")
        return sb.toString() to truncated
    }

    private fun extractXlsxCellValue(
        cEl: Element,
        sharedStrings: List<String>,
        dateStyleIndices: Set<Int>
    ): String {
        val type = attrLocal(cEl, "t").orEmpty()
        val styleIdx = attrLocal(cEl, "s")?.toIntOrNull()
        return when (type) {
            "s" -> {
                val idx = findFirstChildLocal(cEl, "v")?.textContent?.trim()?.toIntOrNull() ?: return ""
                sharedStrings.getOrElse(idx) { "" }
            }
            "inlineStr" -> findFirstChildLocal(cEl, "is")?.let { collectTextDeep(it, "t") }.orEmpty()
            "b" -> if (findFirstChildLocal(cEl, "v")?.textContent?.trim() == "1") "TRUE" else "FALSE"
            "str", "e" -> findFirstChildLocal(cEl, "v")?.textContent.orEmpty()
            else -> {
                val raw = findFirstChildLocal(cEl, "v")?.textContent?.trim().orEmpty()
                if (raw.isEmpty()) return ""
                val num = raw.toDoubleOrNull()
                if (num != null && styleIdx != null && styleIdx in dateStyleIndices && num > 0 && num < 2958466) {
                    formatExcelSerialDate(num)
                } else if (num != null && num == num.toLong().toDouble() && !raw.contains("E", ignoreCase = true)) {
                    num.toLong().toString()
                } else {
                    raw
                }
            }
        }
    }

    private fun formatExcelSerialDate(serial: Double): String {
        val days = serial.toInt()
        val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(1899, Calendar.DECEMBER, 30, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
            add(Calendar.DAY_OF_YEAR, days)
        }
        val frac = serial - days
        val fmt = if (frac > 0.0001) {
            val sec = (frac * 86400.0).toInt()
            cal.add(Calendar.SECOND, sec)
            SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
        } else {
            SimpleDateFormat("yyyy-MM-dd", Locale.US)
        }
        fmt.timeZone = TimeZone.getTimeZone("UTC")
        return fmt.format(cal.time)
    }

    private fun parseCellRef(ref: String): Pair<Int, Int>? {
        val match = Regex("^([A-Za-z]+)(\\d+)$").find(ref.trim()) ?: return null
        val letters = match.groupValues[1].uppercase()
        val row = match.groupValues[2].toIntOrNull() ?: return null
        var col = 0
        for (ch in letters) {
            col = col * 26 + (ch - 'A' + 1)
        }
        return row to col
    }

    private fun columnIndexToLetters(col: Int): String {
        var n = col
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append(('A'.code + rem).toChar())
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    // ---------------------------------------------------------------------------------------------
    // PPTX (PowerPoint OOXML) Renderer
    // ---------------------------------------------------------------------------------------------

    internal fun renderPptxFile(file: File, darkTheme: Boolean): RenderedDocumentHtml {
        return runCatching {
            ZipFile(file).use { zip ->
                val presEntry = zip.getEntry("ppt/presentation.xml")
                    ?: return renderLegacyUnsupportedNotice(
                        title = "无法解析演示文稿",
                        message = "未找到 ppt/presentation.xml，文件可能已加密或损坏，建议用其他应用打开。",
                        darkTheme = darkTheme
                    )
                val presRels = parseRelationships(zip, "ppt/_rels/presentation.xml.rels")
                val presDoc = parseXml(zip.getInputStream(presEntry).readBytes())

                val slidePaths = mutableListOf<String>()
                findFirstChildLocal(presDoc.documentElement, "sldIdLst")?.let { listEl ->
                    for (sldId in childElements(listEl).filter { localName(it) == "sldId" }) {
                        val rid = attrLocal(sldId, "id") ?: continue
                        val target = presRels[rid] ?: continue
                        slidePaths.add(resolveZipPath("ppt", target))
                    }
                }
                if (slidePaths.isEmpty()) {
                    // Fallback: enumerate ppt/slides/slideN.xml numerically
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val name = entries.nextElement().name
                        if (Regex("^ppt/slides/slide\\d+\\.xml$").matches(name)) {
                            slidePaths.add(name)
                        }
                    }
                    slidePaths.sortBy { Regex("slide(\\d+)\\.xml$").find(it)?.groupValues?.get(1)?.toIntOrNull() ?: 0 }
                }

                if (slidePaths.isEmpty()) {
                    return renderLegacyUnsupportedNotice("空演示文稿", "未找到幻灯片页面。", darkTheme)
                }

                var totalImageBytes = 0
                val sb = StringBuilder("<div class=\"ppt-deck\">")
                slidePaths.forEachIndexed { idx, slidePath ->
                    val slideEntry = zip.getEntry(slidePath) ?: return@forEachIndexed
                    val slideFileName = slidePath.substringAfterLast('/')
                    val slideRels = parseRelationships(zip, "ppt/slides/_rels/$slideFileName.rels")
                    val slideDoc = parseXml(zip.getInputStream(slideEntry).readBytes())

                    sb.append("<section class=\"ppt-slide\">")
                    sb.append("<div class=\"ppt-slide-badge\">第 ${idx + 1} / ${slidePaths.size} 页</div>")

                    val blocks = StringBuilder()
                    val spTree = findFirstDescendantLocal(slideDoc.documentElement, "spTree") ?: slideDoc.documentElement
                    renderPptxContainer(spTree, zip, slideRels, blocks) { added ->
                        totalImageBytes += added
                        totalImageBytes <= MAX_TOTAL_IMAGE_BYTES
                    }

                    if (blocks.isEmpty()) {
                        sb.append("<p class=\"muted\">（该页无文字或图片内容）</p>")
                    } else {
                        sb.append(blocks)
                    }

                    // Speaker notes if present
                    val notesTarget = slideRels.values.firstOrNull { it.contains("notesSlides/") }
                    if (notesTarget != null) {
                        val notesPath = resolveZipPath("ppt/slides", notesTarget)
                        zip.getEntry(notesPath)?.let { ne ->
                            val notesDoc = parseXml(zip.getInputStream(ne).readBytes())
                            val notesText = collectTextDeep(notesDoc.documentElement, "t").trim()
                            if (notesText.isNotBlank() && !notesText.all { it.isDigit() }) {
                                sb.append("<details class=\"ppt-notes\"><summary>演讲者备注</summary><p>")
                                    .append(escapeHtml(notesText))
                                    .append("</p></details>")
                            }
                        }
                    }
                    sb.append("</section>\n")
                }
                sb.append("</div>")

                RenderedDocumentHtml(html = wrapHtmlDocument(sb.toString(), darkTheme, extraCss = ""))
            }
        }.getOrElse { e ->
            renderLegacyUnsupportedNotice(
                title = "演示文稿解析失败",
                message = "该文件可能受密码保护或格式异常（${e.message ?: "未知错误"}），请点击右上角用其他应用打开。",
                darkTheme = darkTheme
            )
        }
    }

    private fun renderPptxContainer(
        container: Element,
        zip: ZipFile,
        rels: Map<String, String>,
        out: StringBuilder,
        allowImageBytes: (Int) -> Boolean
    ) {
        for (child in childElements(container)) {
            when (localName(child)) {
                "sp" -> {
                    val isTitle = findFirstDescendantLocal(child, "ph")?.let {
                        val t = attrLocal(it, "type").orEmpty().lowercase()
                        t == "title" || t == "ctrtitle" || t == "subtitle"
                    } ?: false
                    val txBody = findFirstChildLocal(child, "txBody") ?: continue
                    val paras = childElements(txBody).filter { localName(it) == "p" }
                    for (p in paras) {
                        val text = collectTextDeep(p, "t").trim()
                        if (text.isEmpty()) continue
                        val lvl = findFirstChildLocal(p, "pPr")?.let { attrLocal(it, "lvl")?.toIntOrNull() } ?: 0
                        if (isTitle) {
                            out.append("<h2 class=\"ppt-title\">").append(escapeHtml(text)).append("</h2>")
                        } else {
                            val pad = lvl * 18
                            out.append("<p class=\"ppt-para\" style=\"padding-left:${pad}px;\">")
                                .append(escapeHtml(text))
                                .append("</p>")
                        }
                    }
                }
                "pic" -> {
                    for (rid in findEmbeddedRelIds(child)) {
                        val target = rels[rid] ?: continue
                        val dataUri = readZipImageDataUri(zip, resolveZipPath("ppt/slides", target), allowImageBytes)
                        if (dataUri != null) {
                            out.append("<div class=\"ppt-img-wrap\"><img src=\"$dataUri\"/></div>")
                        }
                    }
                }
                "graphicFrame" -> {
                    findFirstDescendantLocal(child, "tbl")?.let { tbl ->
                        out.append("<div class=\"table-wrap\"><table>")
                        for (tr in childElements(tbl).filter { localName(it) == "tr" }) {
                            out.append("<tr>")
                            for (tc in childElements(tr).filter { localName(it) == "tc" }) {
                                val cellText = collectTextDeep(tc, "t").trim()
                                out.append("<td>").append(escapeHtml(cellText)).append("</td>")
                            }
                            out.append("</tr>")
                        }
                        out.append("</table></div>")
                    }
                }
                "grpSp" -> renderPptxContainer(child, zip, rels, out, allowImageBytes)
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Legacy Binary Office (.doc / .ppt) Lightweight OLE2 Text Extractor
    // ---------------------------------------------------------------------------------------------

    private fun renderLegacyDocFile(file: File, darkTheme: Boolean): RenderedDocumentHtml {
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null || bytes.size < 512) {
            return renderLegacyUnsupportedNotice("无法读取文档", "文件为空或读取失败。", darkTheme)
        }
        // Some files named .doc are actually DOCX (ZIP) or RTF/HTML!
        if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return renderDocxFile(file, darkTheme)
        }
        val extracted = runCatching { extractLegacyDocText(bytes) }.getOrNull()
        if (extracted.isNullOrBlank()) {
            return renderLegacyUnsupportedNotice(
                title = "旧版 Word (.doc) 预览受限",
                message = "该 .doc 文件可能使用了加密或特殊排版格式，建议点击右上角「用其他应用打开」查看完整内容。",
                darkTheme = darkTheme
            )
        }
        val paras = extracted.split('\n').joinToString("\n") { line ->
            if (line.isBlank()) "<p class=\"empty-para\">&nbsp;</p>" else "<p>${escapeHtml(line)}</p>"
        }
        return RenderedDocumentHtml(
            html = wrapHtmlDocument("<article class=\"doc-paper\">$paras</article>", darkTheme, extraCss = ""),
            warningNote = "旧版 .doc 以纯文本模式预览，完整排版可用外部应用打开",
            rawText = extracted
        )
    }

    private fun renderLegacyPptFile(file: File, darkTheme: Boolean): RenderedDocumentHtml {
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null || bytes.size < 512) {
            return renderLegacyUnsupportedNotice("无法读取演示文稿", "文件为空或读取失败。", darkTheme)
        }
        if (bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()) {
            return renderPptxFile(file, darkTheme)
        }
        val slides = runCatching { extractLegacyPptTextBlocks(bytes) }.getOrNull().orEmpty()
        if (slides.isEmpty()) {
            return renderLegacyUnsupportedNotice(
                title = "旧版 PowerPoint (.ppt) 预览受限",
                message = "未提取到可读文本内容，建议点击右上角「用其他应用打开」查看完整幻灯片。",
                darkTheme = darkTheme
            )
        }
        val body = buildString {
            append("<div class=\"ppt-deck\"><section class=\"ppt-slide\">")
            append("<div class=\"ppt-slide-badge\">旧版 .ppt 文本提取</div>")
            slides.forEach { block ->
                append("<p class=\"ppt-para\">").append(escapeHtml(block).replace("\n", "<br/>")).append("</p>")
            }
            append("</section></div>")
        }
        return RenderedDocumentHtml(
            html = wrapHtmlDocument(body, darkTheme, extraCss = ""),
            warningNote = "旧版 .ppt 以文本模式预览，完整排版可用外部应用打开"
        )
    }

    /**
     * Minimal OLE2 Compound Binary File (CFBF) reader + MS-DOC piece table (`Clx` / `Pcd`) decoder
     * supporting both Unicode (UTF-16LE) and compressed ANSI (CP1252) pieces.
     */
    internal fun extractLegacyDocText(fileBytes: ByteArray): String? {
        val ole = Ole2Reader.parse(fileBytes) ?: return null
        val wordDoc = ole.readStream("WordDocument") ?: return null
        if (wordDoc.size < 0x1A6) return null
        val bb = ByteBuffer.wrap(wordDoc).order(ByteOrder.LITTLE_ENDIAN)
        val flags = bb.getShort(0x000A).toInt() and 0xFFFF
        val isEncrypted = (flags and 0x0100) != 0
        if (isEncrypted) return null
        val tableStreamName = if ((flags and 0x0200) != 0) "1Table" else "0Table"
        val tableStream = ole.readStream(tableStreamName) ?: return null

        val fcClx = bb.getInt(0x01A2)
        val lcbClx = bb.getInt(0x01A6)
        if (fcClx < 0 || lcbClx <= 0 || fcClx + lcbClx > tableStream.size) return null

        val clx = ByteBuffer.wrap(tableStream, fcClx, lcbClx).order(ByteOrder.LITTLE_ENDIAN)
        var pos = fcClx
        val clxEnd = fcClx + lcbClx
        // Skip optional Prc entries (clxt == 0x01)
        while (pos < clxEnd && tableStream[pos] == 0x01.toByte()) {
            if (pos + 3 > clxEnd) break
            val cbGrpprl = ByteBuffer.wrap(tableStream, pos + 1, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt() and 0xFFFF
            pos += 3 + cbGrpprl
        }
        if (pos + 5 > clxEnd || tableStream[pos] != 0x02.toByte()) return null
        val lcbPcdt = ByteBuffer.wrap(tableStream, pos + 1, 4).order(ByteOrder.LITTLE_ENDIAN).int
        pos += 5
        if (lcbPcdt <= 4 || pos + lcbPcdt > clxEnd) return null

        val pieceCount = (lcbPcdt - 4) / 12
        if (pieceCount <= 0) return null

        val cpArrayStart = pos
        val pcdArrayStart = pos + (pieceCount + 1) * 4
        val sb = StringBuilder()

        for (i in 0 until pieceCount) {
            val cpStart = ByteBuffer.wrap(tableStream, cpArrayStart + i * 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val cpEnd = ByteBuffer.wrap(tableStream, cpArrayStart + (i + 1) * 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val charCount = cpEnd - cpStart
            if (charCount <= 0) continue

            val pcdOffset = pcdArrayStart + i * 8
            if (pcdOffset + 8 > clxEnd) break
            val fcCompressed = ByteBuffer.wrap(tableStream, pcdOffset + 2, 4).order(ByteOrder.LITTLE_ENDIAN).int
            val isCompressed = (fcCompressed and 0x40000000) != 0
            val fcRaw = fcCompressed and 0x3FFFFFFF

            if (isCompressed) {
                val byteOffset = fcRaw / 2
                if (byteOffset < 0 || byteOffset + charCount > wordDoc.size) continue
                sb.append(String(wordDoc, byteOffset, charCount, Charsets.ISO_8859_1))
            } else {
                val byteLen = charCount * 2
                if (fcRaw < 0 || fcRaw + byteLen > wordDoc.size) continue
                sb.append(String(wordDoc, fcRaw, byteLen, Charsets.UTF_16LE))
            }
        }

        // Clean MS-DOC control characters (0x0D paragraph, 0x07 table cell, 0x0B soft break, 0x13..0x15 field codes)
        val cleaned = StringBuilder()
        var inFieldCode = false
        for (ch in sb) {
            when (ch.code) {
                0x13 -> inFieldCode = true
                0x14 -> inFieldCode = false
                0x15 -> inFieldCode = false
                0x0D, 0x0B, 0x0C -> if (!inFieldCode) cleaned.append('\n')
                0x07 -> if (!inFieldCode) cleaned.append('\t')
                0x09 -> if (!inFieldCode) cleaned.append('\t')
                else -> if (!inFieldCode && ch.code >= 0x20) cleaned.append(ch)
            }
        }
        return cleaned.toString().trim().takeIf { it.isNotEmpty() }
    }

    private fun extractLegacyPptTextBlocks(fileBytes: ByteArray): List<String> {
        val ole = Ole2Reader.parse(fileBytes) ?: return emptyList()
        val stream = ole.readStream("PowerPoint Document") ?: return emptyList()
        val blocks = mutableListOf<String>()
        var pos = 0
        while (pos + 8 <= stream.size) {
            val bb = ByteBuffer.wrap(stream, pos, 8).order(ByteOrder.LITTLE_ENDIAN)
            val verInst = bb.short.toInt() and 0xFFFF
            val recType = bb.short.toInt() and 0xFFFF
            val recLen = bb.int
            val ver = verInst and 0x0F
            if (ver == 0x0F) {
                // Container record: descend into children
                pos += 8
                continue
            }
            if (recLen < 0 || pos + 8 + recLen > stream.size) break
            when (recType) {
                0x0FA0 -> { // TextCharsAtom (UTF-16LE)
                    val s = String(stream, pos + 8, recLen, Charsets.UTF_16LE).replace('\r', '\n').trim()
                    if (s.isNotBlank()) blocks.add(s)
                }
                0x0FA8 -> { // TextBytesAtom (Latin-1)
                    val s = String(stream, pos + 8, recLen, Charsets.ISO_8859_1).replace('\r', '\n').trim()
                    if (s.isNotBlank()) blocks.add(s)
                }
            }
            pos += 8 + recLen
        }
        return blocks
    }

    private class Ole2Reader private constructor(
        private val data: ByteArray,
        private val sectorSize: Int,
        private val miniSectorSize: Int,
        private val miniStreamCutoff: Int,
        private val fat: IntArray,
        private val miniFat: IntArray,
        private val miniStream: ByteArray,
        private val entries: Map<String, DirEntry>
    ) {
        private data class DirEntry(val name: String, val startSector: Int, val size: Int)

        fun readStream(name: String): ByteArray? {
            val entry = entries[name] ?: return null
            if (entry.size <= 0 || entry.startSector < 0) return ByteArray(0)
            return if (entry.size < miniStreamCutoff && miniStream.isNotEmpty()) {
                readChain(miniStream, miniFat, entry.startSector, miniSectorSize, entry.size, isMini = true)
            } else {
                readChain(data, fat, entry.startSector, sectorSize, entry.size, isMini = false)
            }
        }

        companion object {
            private const val ENDOFCHAIN = -2
            private const val FREESECT = -1

            fun parse(data: ByteArray): Ole2Reader? {
                if (data.size < 512) return null
                // OLE2 magic: D0 CF 11 E0 A1 B1 1A E1
                val magic = byteArrayOf(0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(), 0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte())
                for (i in magic.indices) if (data[i] != magic[i]) return null

                val hdr = ByteBuffer.wrap(data, 0, 512).order(ByteOrder.LITTLE_ENDIAN)
                val sectorShift = hdr.getShort(0x1E).toInt() and 0xFFFF
                val miniShift = hdr.getShort(0x20).toInt() and 0xFFFF
                if (sectorShift !in 9..12 || miniShift !in 4..sectorShift) return null
                val sectorSize = 1 shl sectorShift
                val miniSectorSize = 1 shl miniShift

                val firstDirSector = hdr.getInt(0x30)
                val miniCutoff = hdr.getInt(0x38).coerceAtLeast(0)
                val firstMiniFatSector = hdr.getInt(0x3C)
                val numMiniFatSectors = hdr.getInt(0x40)
                val firstDifatSector = hdr.getInt(0x44)
                val numDifatSectors = hdr.getInt(0x48)

                // Collect FAT sector IDs from header DIFAT (109 entries) + DIFAT chain
                val fatSectors = mutableListOf<Int>()
                for (i in 0 until 109) {
                    val s = hdr.getInt(0x4C + i * 4)
                    if (s >= 0) fatSectors.add(s)
                }
                var difatSec = firstDifatSector
                var difatCount = 0
                val intsPerSector = sectorSize / 4
                while (difatSec >= 0 && difatCount < numDifatSectors && difatCount < 1024) {
                    val off = (difatSec + 1) * sectorSize
                    if (off + sectorSize > data.size) break
                    val sb = ByteBuffer.wrap(data, off, sectorSize).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in 0 until intsPerSector - 1) {
                        val s = sb.getInt(i * 4)
                        if (s >= 0) fatSectors.add(s)
                    }
                    difatSec = sb.getInt((intsPerSector - 1) * 4)
                    difatCount++
                }

                // Build FAT
                val fatList = IntArray(fatSectors.size * intsPerSector) { FREESECT }
                fatSectors.forEachIndexed { idx, sec ->
                    val off = (sec + 1) * sectorSize
                    if (off >= 0 && off + sectorSize <= data.size) {
                        val sb = ByteBuffer.wrap(data, off, sectorSize).order(ByteOrder.LITTLE_ENDIAN)
                        for (i in 0 until intsPerSector) {
                            fatList[idx * intsPerSector + i] = sb.getInt(i * 4)
                        }
                    }
                }

                // Read Directory stream
                val dirBytes = readChain(data, fatList, firstDirSector, sectorSize, -1, isMini = false)
                val entries = mutableMapOf<String, DirEntry>()
                var rootStart = -1
                var rootSize = 0
                var dOff = 0
                while (dOff + 128 <= dirBytes.size) {
                    val db = ByteBuffer.wrap(dirBytes, dOff, 128).order(ByteOrder.LITTLE_ENDIAN)
                    val nameLen = (db.getShort(0x40).toInt() and 0xFFFF).coerceIn(0, 64)
                    val objType = dirBytes[dOff + 0x42].toInt() and 0xFF
                    val startSec = db.getInt(0x74)
                    val size = db.getInt(0x78)
                    if (nameLen >= 2 && (objType == 2 || objType == 5)) {
                        val name = String(dirBytes, dOff, nameLen - 2, Charsets.UTF_16LE)
                        if (objType == 5) {
                            rootStart = startSec
                            rootSize = size
                        } else {
                            entries[name] = DirEntry(name, startSec, size)
                        }
                    }
                    dOff += 128
                }

                // Read MiniFAT & MiniStream
                val miniFatBytes = if (firstMiniFatSector >= 0 && numMiniFatSectors > 0) {
                    readChain(data, fatList, firstMiniFatSector, sectorSize, numMiniFatSectors * sectorSize, isMini = false)
                } else ByteArray(0)
                val miniFat = IntArray(miniFatBytes.size / 4)
                if (miniFat.isNotEmpty()) {
                    val mb = ByteBuffer.wrap(miniFatBytes).order(ByteOrder.LITTLE_ENDIAN)
                    for (i in miniFat.indices) miniFat[i] = mb.getInt(i * 4)
                }
                val miniStream = if (rootStart >= 0 && rootSize > 0) {
                    readChain(data, fatList, rootStart, sectorSize, rootSize, isMini = false)
                } else ByteArray(0)

                return Ole2Reader(data, sectorSize, miniSectorSize, miniCutoff, fatList, miniFat, miniStream, entries)
            }

            private fun readChain(
                source: ByteArray,
                table: IntArray,
                startSector: Int,
                secSize: Int,
                expectedSize: Int,
                isMini: Boolean
            ): ByteArray {
                val out = java.io.ByteArrayOutputStream()
                var cur = startSector
                val visited = HashSet<Int>()
                while (cur >= 0 && cur != ENDOFCHAIN && visited.add(cur)) {
                    val off = if (isMini) cur * secSize else (cur + 1) * secSize
                    if (off < 0 || off >= source.size) break
                    val len = minOf(secSize, source.size - off)
                    out.write(source, off, len)
                    if (expectedSize >= 0 && out.size() >= expectedSize) break
                    if (cur >= table.size) break
                    cur = table[cur]
                }
                val bytes = out.toByteArray()
                return if (expectedSize >= 0 && bytes.size > expectedSize) bytes.copyOf(expectedSize) else bytes
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Shared XML / ZIP / HTML helpers
    // ---------------------------------------------------------------------------------------------

    private fun renderLegacyUnsupportedNotice(
        title: String,
        message: String,
        darkTheme: Boolean
    ): RenderedDocumentHtml {
        val body = """
            <div class="notice-card">
                <h2>${escapeHtml(title)}</h2>
                <p>${escapeHtml(message)}</p>
            </div>
        """.trimIndent()
        return RenderedDocumentHtml(html = wrapHtmlDocument(body, darkTheme, extraCss = ""))
    }

    private fun parseXml(bytes: ByteArray): org.w3c.dom.Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        return factory.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
    }

    private fun parseRelationships(zip: ZipFile, relsPath: String): Map<String, String> {
        val entry = zip.getEntry(relsPath) ?: return emptyMap()
        return runCatching {
            val doc = parseXml(zip.getInputStream(entry).readBytes())
            val map = mutableMapOf<String, String>()
            for (rel in childElements(doc.documentElement).filter { localName(it) == "Relationship" }) {
                val id = attrLocal(rel, "Id") ?: continue
                val target = attrLocal(rel, "Target") ?: continue
                map[id] = target
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun resolveZipPath(baseDir: String, target: String): String {
        val clean = target.trim()
        if (clean.startsWith("/")) return clean.removePrefix("/")
        val parts = (if (baseDir.isBlank()) mutableListOf() else baseDir.split('/').toMutableList())
        for (seg in clean.split('/')) {
            when (seg) {
                "", "." -> Unit
                ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(seg)
            }
        }
        return parts.joinToString("/")
    }

    private fun readZipImageDataUri(
        zip: ZipFile,
        entryPath: String,
        allowImageBytes: (Int) -> Boolean
    ): String? {
        val entry = zip.getEntry(entryPath) ?: return null
        val size = entry.size
        if (size > MAX_EMBEDDED_IMAGE_BYTES) return null
        val mime = when (entryPath.substringAfterLast('.', "").lowercase()) {
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "bmp" -> "image/bmp"
            "svg" -> "image/svg+xml"
            else -> return null
        }
        val bytes = runCatching { zip.getInputStream(entry).readBytes() }.getOrNull() ?: return null
        if (bytes.isEmpty() || bytes.size > MAX_EMBEDDED_IMAGE_BYTES) return null
        if (!allowImageBytes(bytes.size)) return null
        val b64 = Base64.getEncoder().encodeToString(bytes)
        return "data:$mime;base64,$b64"
    }

    private fun findEmbeddedRelIds(node: Element): List<String> {
        val ids = mutableListOf<String>()
        fun walk(el: Element) {
            val ln = localName(el)
            if (ln == "blip") {
                attrLocal(el, "embed")?.let { ids.add(it) }
            } else if (ln == "imagedata") {
                attrLocal(el, "id")?.let { ids.add(it) }
            }
            for (c in childElements(el)) walk(c)
        }
        walk(node)
        return ids
    }

    private fun isWordToggleOn(rPr: Element?, localTag: String): Boolean {
        val el = rPr?.let { findFirstChildLocal(it, localTag) } ?: return false
        val v = attrLocal(el, "val")
        return v == null || (!v.equals("0", true) && !v.equals("false", true))
    }

    private fun localName(node: Node): String =
        node.localName ?: node.nodeName.substringAfter(':')

    private fun childElements(node: Node): List<Element> {
        val list = mutableListOf<Element>()
        val children = node.childNodes
        for (i in 0 until children.length) {
            val item = children.item(i)
            if (item is Element) list.add(item)
        }
        return list
    }

    private fun findFirstChildLocal(node: Node, name: String): Element? {
        val children = node.childNodes
        for (i in 0 until children.length) {
            val item = children.item(i)
            if (item is Element && localName(item) == name) return item
        }
        return null
    }

    private fun findFirstDescendantLocal(root: Element, name: String): Element? {
        for (c in childElements(root)) {
            if (localName(c) == name) return c
            findFirstDescendantLocal(c, name)?.let { return it }
        }
        return null
    }

    private fun attrLocal(el: Element, name: String): String? {
        val attrs = el.attributes
        for (i in 0 until attrs.length) {
            val a = attrs.item(i)
            if (localName(a) == name) return a.nodeValue
        }
        return null
    }

    private fun collectTextDeep(node: Node, targetLocalName: String): String {
        val sb = StringBuilder()
        fun walk(n: Node) {
            if (n is Element && localName(n) == targetLocalName) {
                sb.append(n.textContent.orEmpty())
                return
            }
            val children = n.childNodes
            for (i in 0 until children.length) walk(children.item(i))
        }
        walk(node)
        return sb.toString()
    }

    internal fun escapeHtml(input: String): String {
        val sb = StringBuilder(input.length + 16)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&#39;")
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun wrapHtmlDocument(body: String, darkTheme: Boolean, extraCss: String): String {
        val bg = if (darkTheme) "#141416" else "#F4F5F7"
        val cardBg = if (darkTheme) "#1E1F22" else "#FFFFFF"
        val fg = if (darkTheme) "#EAECEF" else "#1D2129"
        val muted = if (darkTheme) "#9AA0A6" else "#6B7280"
        val border = if (darkTheme) "#32353B" else "#E2E6EC"
        val codeBg = if (darkTheme) "#272A30" else "#F2F4F8"
        val accent = if (darkTheme) "#8AB4F8" else "#2563EB"
        val headerBg = if (darkTheme) "#25282E" else "#EEF2F7"

        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta charset="utf-8"/>
            <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=yes"/>
            <style>
            * { box-sizing: border-box; }
            html, body {
                margin: 0; padding: 0;
                background: $bg; color: $fg;
                font-family: -apple-system, BlinkMacSystemFont, "Noto Sans SC", "Roboto", sans-serif;
                font-size: 15px; line-height: 1.65;
                -webkit-text-size-adjust: 100%;
                word-break: break-word;
            }
            .doc-paper, .markdown-body {
                max-width: 860px; margin: 12px auto; padding: 20px 18px 40px;
                background: $cardBg; border-radius: 12px;
                box-shadow: 0 1px 4px rgba(0,0,0,0.08);
            }
            .plain-text {
                margin: 0; padding: 16px;
                font-family: ui-monospace, "JetBrains Mono", Menlo, Consolas, monospace;
                font-size: 13.5px; line-height: 1.55;
                white-space: pre-wrap; word-break: break-all;
                background: $cardBg; min-height: 100vh;
            }
            h1, h2, h3, h4, h5, h6 { margin: 1.1em 0 0.5em; line-height: 1.35; }
            h1 { font-size: 1.55em; border-bottom: 1px solid $border; padding-bottom: 0.3em; }
            h2 { font-size: 1.3em; }
            h3 { font-size: 1.12em; }
            p { margin: 0.55em 0; }
            p.empty-para { margin: 0.25em 0; line-height: 0.9; }
            a { color: $accent; text-decoration: none; }
            ul, ol { padding-left: 1.5em; margin: 0.5em 0; }
            li { margin: 0.25em 0; }
            blockquote {
                margin: 0.8em 0; padding: 8px 14px;
                border-left: 3.5px solid $accent; background: $codeBg;
                border-radius: 0 8px 8px 0; color: $muted;
            }
            pre {
                background: $codeBg; padding: 12px 14px; border-radius: 8px;
                overflow-x: auto; font-size: 13px; line-height: 1.5;
            }
            code {
                font-family: ui-monospace, Menlo, Consolas, monospace;
                background: $codeBg; padding: 2px 5px; border-radius: 4px; font-size: 0.9em;
            }
            pre code { background: transparent; padding: 0; }
            hr { border: 0; border-top: 1px solid $border; margin: 1.2em 0; }
            hr.page-break { border-top: 2px dashed $border; margin: 1.8em 0; }
            img { max-width: 100%; height: auto; border-radius: 6px; display: block; margin: 8px auto; }
            .doc-bullet { color: $muted; font-weight: bold; }
            .muted { color: $muted; font-size: 0.92em; }
            .task { font-weight: 600; margin-right: 4px; }
            .task.checked { color: #22C55E; }
            .table-wrap { overflow-x: auto; margin: 10px 0; -webkit-overflow-scrolling: touch; }
            table { border-collapse: collapse; width: 100%; font-size: 13.5px; }
            th, td { border: 1px solid $border; padding: 7px 10px; text-align: left; vertical-align: top; }
            th { background: $headerBg; font-weight: 600; }
            .sheet-tabs {
                position: sticky; top: 0; z-index: 10;
                display: flex; gap: 6px; padding: 8px 12px;
                background: $bg; border-bottom: 1px solid $border;
                overflow-x: auto; -webkit-overflow-scrolling: touch;
            }
            .sheet-tab {
                flex: 0 0 auto; border: 1px solid $border; border-radius: 16px;
                padding: 5px 14px; font-size: 13px; background: $cardBg; color: $fg;
                cursor: pointer;
            }
            .sheet-tab.active { background: $accent; color: #FFFFFF; border-color: $accent; font-weight: 600; }
            .sheet-panel { padding: 8px; }
            .sheet-table { width: max-content; min-width: 100%; background: $cardBg; }
            .sheet-table td.row-num, .sheet-table th.row-num {
                background: $headerBg; color: $muted; text-align: center;
                min-width: 36px; font-size: 12px; position: sticky; left: 0;
            }
            .ppt-deck { max-width: 900px; margin: 0 auto; padding: 12px; display: flex; flex-direction: column; gap: 14px; }
            .ppt-slide {
                background: $cardBg; border-radius: 12px; padding: 18px 20px;
                border: 1px solid $border; box-shadow: 0 2px 8px rgba(0,0,0,0.06);
                min-height: 200px;
            }
            .ppt-slide-badge {
                display: inline-block; font-size: 11.5px; font-weight: 600;
                color: $accent; background: $codeBg; padding: 2px 9px;
                border-radius: 999px; margin-bottom: 10px;
            }
            .ppt-title { margin-top: 2px; font-size: 1.28em; }
            .ppt-para { margin: 6px 0; }
            .ppt-notes { margin-top: 12px; padding-top: 8px; border-top: 1px dashed $border; color: $muted; font-size: 13px; }
            .notice-card {
                max-width: 520px; margin: 48px auto; padding: 24px;
                background: $cardBg; border-radius: 14px; text-align: center;
                border: 1px solid $border;
            }
            $extraCss
            </style>
            </head>
            <body>
            $body
            </body>
            </html>
        """.trimIndent()
    }
}
