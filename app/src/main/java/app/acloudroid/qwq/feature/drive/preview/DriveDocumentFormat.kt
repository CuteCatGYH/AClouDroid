package app.acloudroid.qwq.feature.drive.preview

enum class DriveDocumentType(val badgeLabel: String) {
    PDF("PDF"),
    MARKDOWN("Markdown"),
    TEXT("TXT"),
    DOCX("Word"),
    XLSX("Excel"),
    PPTX("PPT"),
    LEGACY_DOC("Word (旧版)"),
    LEGACY_XLS("Excel (旧版)"),
    LEGACY_PPT("PPT (旧版)")
}

private val MARKDOWN_EXTENSIONS = setOf("md", "markdown", "mkd", "mdown")

private val TEXT_EXTENSIONS = setOf(
    "txt", "log", "json", "xml", "csv", "tsv", "yaml", "yml",
    "ini", "conf", "cfg", "properties", "toml",
    "kt", "kts", "java", "py", "js", "ts", "tsx", "jsx",
    "html", "htm", "css", "scss", "c", "cpp", "cc", "h", "hpp",
    "go", "rs", "sh", "bash", "zsh", "sql", "gradle", "swift", "rb", "php"
)

fun resolveDocumentType(extension: String?, fileName: String = ""): DriveDocumentType? {
    val ext = extension?.lowercase()?.trim()?.removePrefix(".")
        ?.takeIf { it.isNotBlank() }
        ?: fileName.substringAfterLast('.', "").lowercase().trim()
    return when (ext) {
        "pdf" -> DriveDocumentType.PDF
        in MARKDOWN_EXTENSIONS -> DriveDocumentType.MARKDOWN
        in TEXT_EXTENSIONS -> DriveDocumentType.TEXT
        "docx" -> DriveDocumentType.DOCX
        "xlsx" -> DriveDocumentType.XLSX
        "pptx" -> DriveDocumentType.PPTX
        "doc" -> DriveDocumentType.LEGACY_DOC
        "xls" -> DriveDocumentType.LEGACY_XLS
        "ppt" -> DriveDocumentType.LEGACY_PPT
        else -> null
    }
}

fun isPreviewableDocument(extension: String?, fileName: String = ""): Boolean =
    resolveDocumentType(extension, fileName) != null
