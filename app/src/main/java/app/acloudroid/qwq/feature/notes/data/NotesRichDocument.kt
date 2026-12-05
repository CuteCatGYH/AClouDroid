package app.acloudroid.qwq.feature.notes.data

import org.json.JSONArray
import org.json.JSONObject

object NoteParagraphStyles {
    const val BODY = -1
    const val TITLE = 0
    const val HEADING = 1
    const val SUBHEADING = 2
    const val MONOSPACE = 4
    const val BULLET_LIST = 100
    const val DASH_LIST = 101
    const val NUMBER_LIST = 102
    const val CHECKLIST = 103
}

data class NoteSpanModel(
    val text: String = "",
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val strikethrough: Boolean = false,
    val highlight: Int = 0,
    val link: String = "",
    val colorHex: String = "",
    val attachmentId: String = "",
    val attachmentUti: String = "",
)

data class NoteParagraphModel(
    val styleType: Int = NoteParagraphStyles.BODY,
    val alignment: Int = 0,
    val indent: Int = 0,
    val blockquote: Boolean = false,
    val todoUuid: String = "",
    val todoDone: Boolean = false,
    val spans: List<NoteSpanModel> = emptyList(),
)

data class NoteDocumentModel(
    val plainText: String = "",
    val paragraphs: List<NoteParagraphModel> = emptyList(),
)

data class NotePreviewImageModel(
    val url: String = "",
    val size: Long = 0L,
    val checksum: String = "",
    val appearance: Int = 0, // 0 = light, 1 = dark
    val width: Double = 0.0,
    val height: Double = 0.0,
    val scale: Double = 1.0,
) {
    companion object {
        const val APPEARANCE_LIGHT = 0
        const val APPEARANCE_DARK = 1
    }
}

data class NoteTableCellModel(
    val plainText: String = "",
    val paragraphs: List<NoteParagraphModel> = emptyList(),
)

data class NoteTableModel(
    val rowUuids: List<String> = emptyList(),
    val colUuids: List<String> = emptyList(),
    val isRightToLeft: Boolean = false,
    val rows: List<List<NoteTableCellModel>> = emptyList(),
) {
    val rowCount: Int get() = rows.size
    val colCount: Int get() = rows.maxOfOrNull { it.size } ?: 0

    fun withEditedCell(row: Int, col: Int, newText: String): NoteTableModel {
        val mutable = rows.map { r -> r.toMutableList() }.toMutableList()
        if (row !in mutable.indices || col !in 0 until colCount) return this
        while (mutable[row].size <= col) mutable[row].add(NoteTableCellModel())
        val paraLines = newText.replace("\r\n", "\n").split('\n').map { line ->
            NoteParagraphModel(
                styleType = NoteParagraphStyles.BODY,
                spans = if (line.isEmpty()) emptyList() else listOf(NoteSpanModel(text = line)),
            )
        }
        mutable[row][col] = NoteTableCellModel(plainText = newText, paragraphs = paraLines)
        return copy(rows = mutable)
    }

    fun withAddedRow(insertAt: Int = rows.size): NoteTableModel {
        val cols = colCount.coerceAtLeast(1)
        val idx = insertAt.coerceIn(0, rows.size)
        val mutableRows = rows.toMutableList().apply {
            add(idx, List(cols) { NoteTableCellModel() })
        }
        val mutableUuids = rowUuids.toMutableList().apply {
            if (size >= idx) add(idx, "")
        }
        return copy(rowUuids = mutableUuids, rows = mutableRows)
    }

    fun withRemovedRow(rowIndex: Int): NoteTableModel {
        if (rows.size <= 1 || rowIndex !in rows.indices) return this
        val mutableRows = rows.toMutableList().apply { removeAt(rowIndex) }
        val mutableUuids = rowUuids.toMutableList().apply {
            if (rowIndex in indices) removeAt(rowIndex)
        }
        return copy(rowUuids = mutableUuids, rows = mutableRows)
    }

    fun withAddedColumn(insertAt: Int = colCount): NoteTableModel {
        val cols = colCount.coerceAtLeast(1)
        val idx = insertAt.coerceIn(0, cols)
        val mutableRows = rows.map { row ->
            row.toMutableList().apply {
                while (size < cols) add(NoteTableCellModel())
                add(idx, NoteTableCellModel())
            }
        }
        val mutableUuids = colUuids.toMutableList().apply {
            if (size >= idx) add(idx, "")
        }
        return copy(colUuids = mutableUuids, rows = mutableRows)
    }

    fun withRemovedColumn(colIndex: Int): NoteTableModel {
        val cols = colCount
        if (cols <= 1 || colIndex !in 0 until cols) return this
        val mutableRows = rows.map { row ->
            row.toMutableList().apply {
                if (colIndex in indices) removeAt(colIndex)
            }
        }
        val mutableUuids = colUuids.toMutableList().apply {
            if (colIndex in indices) removeAt(colIndex)
        }
        return copy(colUuids = mutableUuids, rows = mutableRows)
    }

    companion object {
        fun empty(rows: Int = 2, cols: Int = 2): NoteTableModel {
            val rCount = rows.coerceAtLeast(1)
            val cCount = cols.coerceAtLeast(1)
            return NoteTableModel(
                rows = List(rCount) { List(cCount) { NoteTableCellModel() } },
            )
        }
    }
}

object NotesRichDocumentSerializer {

    fun parseParagraphList(paraArr: JSONArray?): List<NoteParagraphModel> {
        if (paraArr == null) return emptyList()
        val paragraphs = ArrayList<NoteParagraphModel>(paraArr.length())
        for (i in 0 until paraArr.length()) {
            val pObj = paraArr.optJSONObject(i) ?: continue
            val spansArr = pObj.optJSONArray("spans") ?: JSONArray()
            val spans = ArrayList<NoteSpanModel>(spansArr.length())
            for (j in 0 until spansArr.length()) {
                val sObj = spansArr.optJSONObject(j) ?: continue
                spans.add(
                    NoteSpanModel(
                        text = sObj.optString("text", ""),
                        bold = sObj.optBoolean("bold", false),
                        italic = sObj.optBoolean("italic", false),
                        underline = sObj.optBoolean("underline", false),
                        strikethrough = sObj.optBoolean("strikethrough", false),
                        highlight = sObj.optInt("highlight", 0),
                        link = sObj.optString("link", ""),
                        colorHex = sObj.optString("colorHex", ""),
                        attachmentId = sObj.optString("attachmentId", ""),
                        attachmentUti = sObj.optString("attachmentUti", ""),
                    )
                )
            }
            paragraphs.add(
                NoteParagraphModel(
                    styleType = pObj.optInt("styleType", NoteParagraphStyles.BODY),
                    alignment = pObj.optInt("alignment", 0),
                    indent = pObj.optInt("indent", 0),
                    blockquote = pObj.optBoolean("blockquote", false),
                    todoUuid = pObj.optString("todoUuid", ""),
                    todoDone = pObj.optBoolean("todoDone", false),
                    spans = spans,
                )
            )
        }
        return paragraphs
    }

    fun tableToJsonObject(table: NoteTableModel): JSONObject {
        val rowsArr = JSONArray()
        for (row in table.rows) {
            val rowArr = JSONArray()
            for (cell in row) {
                rowArr.put(
                    JSONObject().apply {
                        put("plainText", cell.plainText)
                        if (cell.paragraphs.isNotEmpty()) {
                            put("paragraphs", paragraphsToJsonArray(cell.paragraphs))
                        }
                    }
                )
            }
            rowsArr.put(rowArr)
        }
        return JSONObject().apply {
            if (table.rowUuids.isNotEmpty()) put("rowUuids", JSONArray(table.rowUuids))
            if (table.colUuids.isNotEmpty()) put("colUuids", JSONArray(table.colUuids))
            if (table.isRightToLeft) put("isRightToLeft", true)
            put("rows", rowsArr)
        }
    }

    fun paragraphsToJsonArray(paragraphs: List<NoteParagraphModel>): JSONArray {
        val paraArr = JSONArray()
        for (p in paragraphs) {
            val spansArr = JSONArray()
            for (s in p.spans) {
                spansArr.put(
                    JSONObject().apply {
                        if (s.text.isNotEmpty()) put("text", s.text)
                        if (s.bold) put("bold", true)
                        if (s.italic) put("italic", true)
                        if (s.underline) put("underline", true)
                        if (s.strikethrough) put("strikethrough", true)
                        if (s.highlight != 0) put("highlight", s.highlight)
                        if (s.link.isNotEmpty()) put("link", s.link)
                        if (s.colorHex.isNotEmpty()) put("colorHex", s.colorHex)
                        if (s.attachmentId.isNotEmpty()) put("attachmentId", s.attachmentId)
                        if (s.attachmentUti.isNotEmpty()) put("attachmentUti", s.attachmentUti)
                    }
                )
            }
            paraArr.put(
                JSONObject().apply {
                    put("styleType", p.styleType)
                    if (p.alignment != 0) put("alignment", p.alignment)
                    if (p.indent != 0) put("indent", p.indent)
                    if (p.blockquote) put("blockquote", true)
                    if (p.todoUuid.isNotEmpty()) put("todoUuid", p.todoUuid)
                    if (p.todoDone) put("todoDone", true)
                    put("spans", spansArr)
                }
            )
        }
        return paraArr
    }

    fun toJsonObject(doc: NoteDocumentModel): JSONObject {
        return JSONObject().apply {
            put("plainText", buildPlainText(doc))
            put("paragraphs", paragraphsToJsonArray(doc.paragraphs))
        }
    }

    fun toJsonString(doc: NoteDocumentModel): String = toJsonObject(doc).toString()

    fun buildPlainText(doc: NoteDocumentModel): String =
        doc.paragraphs.joinToString("\n") { p ->
            p.spans.joinToString("") { s -> s.text }
        }.trimEnd('\n')

    fun deriveTitleAndSnippet(doc: NoteDocumentModel): Pair<String, String> {
        val lines = doc.paragraphs.map { p ->
            p.spans.joinToString("") { it.text }.trim()
        }.filter { it.isNotEmpty() }
        val title = lines.firstOrNull().orEmpty().take(120)
        val snippet = lines.drop(1).firstOrNull().orEmpty().take(120)
        return title to snippet
    }
}
