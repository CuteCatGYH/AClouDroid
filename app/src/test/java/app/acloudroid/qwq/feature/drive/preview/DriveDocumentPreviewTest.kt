package app.acloudroid.qwq.feature.drive.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DriveDocumentPreviewTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `resolveDocumentType recognizes Office, PDF, Markdown, and TXT formats`() {
        assertEquals(DriveDocumentType.PDF, resolveDocumentType("pdf"))
        assertEquals(DriveDocumentType.MARKDOWN, resolveDocumentType("MD"))
        assertEquals(DriveDocumentType.TEXT, resolveDocumentType("txt"))
        assertEquals(DriveDocumentType.TEXT, resolveDocumentType("json"))
        assertEquals(DriveDocumentType.DOCX, resolveDocumentType("docx"))
        assertEquals(DriveDocumentType.XLSX, resolveDocumentType("xlsx"))
        assertEquals(DriveDocumentType.PPTX, resolveDocumentType("pptx"))
        assertEquals(DriveDocumentType.LEGACY_DOC, resolveDocumentType("doc"))
        assertEquals(DriveDocumentType.LEGACY_XLS, resolveDocumentType("xls"))
        assertEquals(DriveDocumentType.LEGACY_PPT, resolveDocumentType("ppt"))
        assertEquals(DriveDocumentType.DOCX, resolveDocumentType(null, "报告.docx"))
        assertNull(resolveDocumentType("zip"))
        assertFalse(isPreviewableDocument("iso", "win11.iso"))
        assertTrue(isPreviewableDocument("docx"))
    }

    @Test
    fun `decodeTextSmart handles UTF-8 and GB18030 Chinese text`() {
        val sample = "你好，云端文档预览测试！"
        assertEquals(sample, DriveDocumentHtmlRenderer.decodeTextSmart(sample.toByteArray(Charsets.UTF_8)))
        val gbBytes = sample.toByteArray(Charset.forName("GB18030"))
        assertEquals(sample, DriveDocumentHtmlRenderer.decodeTextSmart(gbBytes))
    }

    @Test
    fun `markdownToHtmlBody renders headings, tables, code blocks, task lists, and escapes HTML`() {
        val md = """
            # 标题一
            
            普通段落包含 **加粗**、`code` 和 <script>alert(1)</script>。
            
            - [x] 已完成
            - [ ] 待完成
            
            | 列A | 列B |
            | --- | --- |
            | 值1 | 值2 |
            
            ```kotlin
            val x = 1 < 2
            ```
        """.trimIndent()

        val html = DriveDocumentHtmlRenderer.markdownToHtmlBody(md)
        assertTrue(html.contains("<h1>标题一</h1>"))
        assertTrue(html.contains("<strong>加粗</strong>"))
        assertTrue(html.contains("<code>code</code>"))
        assertFalse(html.contains("<script>"))
        assertTrue(html.contains("&lt;script&gt;"))
        assertTrue(html.contains("☑"))
        assertTrue(html.contains("☐"))
        assertTrue(html.contains("<th>列A</th>"))
        assertTrue(html.contains("<td>值2</td>"))
        assertTrue(html.contains("val x = 1 &lt; 2"))
    }

    @Test
    fun `renderDocxFile parses paragraphs, bold runs, and tables`() {
        val docx = createZipFile(
            "sample.docx",
            mapOf(
                "word/document.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
                      <w:body>
                        <w:p>
                          <w:pPr><w:pStyle w:val="Heading1"/></w:pPr>
                          <w:r><w:t>项目总结</w:t></w:r>
                        </w:p>
                        <w:p>
                          <w:r><w:rPr><w:b/></w:rPr><w:t>重点内容</w:t></w:r>
                        </w:p>
                        <w:tbl>
                          <w:tr>
                            <w:tc><w:tcPr><w:gridSpan w:val="2"/></w:tcPr><w:p><w:r><w:t>合并单元格</w:t></w:r></w:p></w:tc>
                          </w:tr>
                        </w:tbl>
                      </w:body>
                    </w:document>
                """.trimIndent()
            )
        )

        val rendered = DriveDocumentHtmlRenderer.renderDocxFile(docx, darkTheme = false)
        assertTrue(rendered.html.contains("<h1>项目总结</h1>"))
        assertTrue(rendered.html.contains("<strong>重点内容</strong>"))
        assertTrue(rendered.html.contains("colspan=\"2\""))
        assertTrue(rendered.html.contains("合并单元格"))
    }

    @Test
    fun `renderXlsxFile parses multiple sheets, shared strings, dates, and merged cells`() {
        val xlsx = createZipFile(
            "sample.xlsx",
            mapOf(
                "xl/workbook.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"
                              xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets>
                        <sheet name="预算表" sheetId="1" r:id="rId1"/>
                        <sheet name="明细" sheetId="2" r:id="rId2"/>
                      </sheets>
                    </workbook>
                """.trimIndent(),
                "xl/_rels/workbook.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
                      <Relationship Id="rId2" Target="worksheets/sheet2.xml"/>
                    </Relationships>
                """.trimIndent(),
                "xl/sharedStrings.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <si><t>项目名称</t></si>
                      <si><t>云盘预览</t></si>
                    </sst>
                """.trimIndent(),
                "xl/styles.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <cellXfs count="2">
                        <xf numFmtId="0"/>
                        <xf numFmtId="14"/>
                      </cellXfs>
                    </styleSheet>
                """.trimIndent(),
                "xl/worksheets/sheet1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1">
                          <c r="A1" t="s"><v>0</v></c>
                          <c r="B1" t="s"><v>1</v></c>
                        </row>
                        <row r="2">
                          <c r="A2" s="1"><v>46000</v></c>
                          <c r="B2"><v>128</v></c>
                        </row>
                      </sheetData>
                      <mergeCells count="1"><mergeCell ref="A1:A1"/></mergeCells>
                    </worksheet>
                """.trimIndent(),
                "xl/worksheets/sheet2.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1"><c r="A1" t="inlineStr"><is><t>第二页</t></is></c></row>
                      </sheetData>
                    </worksheet>
                """.trimIndent()
            )
        )

        val rendered = DriveDocumentHtmlRenderer.renderXlsxFile(xlsx, darkTheme = true)
        assertTrue(rendered.html.contains("预算表"))
        assertTrue(rendered.html.contains("明细"))
        assertTrue(rendered.html.contains("项目名称"))
        assertTrue(rendered.html.contains("云盘预览"))
        assertTrue(rendered.html.contains("2025-12-09"))
        assertTrue(rendered.html.contains("第二页"))
    }

    @Test
    fun `renderPptxFile parses slide order, title, and body text`() {
        val pptx = createZipFile(
            "deck.pptx",
            mapOf(
                "ppt/presentation.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:presentation xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                                    xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <p:sldIdLst>
                        <p:sldId id="256" r:id="rId1"/>
                      </p:sldIdLst>
                    </p:presentation>
                """.trimIndent(),
                "ppt/_rels/presentation.xml.rels" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="slides/slide1.xml"/>
                    </Relationships>
                """.trimIndent(),
                "ppt/slides/slide1.xml" to """
                    <?xml version="1.0" encoding="UTF-8"?>
                    <p:sld xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main"
                           xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main">
                      <p:cSld>
                        <p:spTree>
                          <p:sp>
                            <p:nvSpPr><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr>
                            <p:txBody><a:p><a:r><a:t>演示标题</a:t></a:r></a:p></p:txBody>
                          </p:sp>
                          <p:sp>
                            <p:txBody><a:p><a:r><a:t>正文要点 A</a:t></a:r></a:p></p:txBody>
                          </p:sp>
                        </p:spTree>
                      </p:cSld>
                    </p:sld>
                """.trimIndent()
            )
        )

        val rendered = DriveDocumentHtmlRenderer.renderPptxFile(pptx, darkTheme = false)
        assertTrue(rendered.html.contains("第 1 / 1 页"))
        assertTrue(rendered.html.contains("演示标题"))
        assertTrue(rendered.html.contains("正文要点 A"))
    }

    private fun createZipFile(name: String, entries: Map<String, String>): File {
        val file = tempFolder.newFile(name)
        ZipOutputStream(file.outputStream()).use { zos ->
            entries.forEach { (path, content) ->
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return file
    }
}
