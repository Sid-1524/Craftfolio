package io.github.sid1524.craftfolio

import java.util.Locale

enum class EditorKind(val label: String, val activity: String) {
    PDF("PDF", "io.github.sid1524.craftfolio.pdfcraft.MainActivity"),
    DOCUMENT("Document", "io.github.sid1524.craftfolio.wordcraft.MainActivity"),
    SPREADSHEET("Spreadsheet", "io.github.sid1524.craftfolio.gridcraft.MainActivity"),
    PRESENTATION("Presentation", "io.github.sid1524.craftfolio.PresentationActivity"),
}

/** Filename takes precedence when a provider supplies a generic or incorrect MIME type. */
fun editorFor(name: String?, mime: String?): EditorKind? {
    val extension = name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
    when (extension) {
        "pdf" -> return EditorKind.PDF
        "doc", "docx", "docm", "dotx", "dotm", "odt", "rtf", "txt" -> return EditorKind.DOCUMENT
        "xls", "xlsx", "xlsm", "xltx", "xltm", "xlsb", "ods", "csv", "tsv" -> return EditorKind.SPREADSHEET
        "ppt", "pptx", "pot", "potx", "pps", "ppsx" -> return EditorKind.PRESENTATION
    }
    val type = mime?.substringBefore(';')?.lowercase(Locale.ROOT).orEmpty()
    return when {
        type == "application/pdf" -> EditorKind.PDF
        type in setOf("application/msword", "application/rtf", "text/rtf", "text/plain", "application/vnd.oasis.opendocument.text") || type.startsWith("application/vnd.openxmlformats-officedocument.wordprocessingml.") || type.startsWith("application/vnd.ms-word.") -> EditorKind.DOCUMENT
        type in setOf("application/vnd.ms-excel", "application/vnd.oasis.opendocument.spreadsheet", "text/csv", "text/comma-separated-values", "text/tab-separated-values") || type.startsWith("application/vnd.openxmlformats-officedocument.spreadsheetml.") || type.startsWith("application/vnd.ms-excel.") -> EditorKind.SPREADSHEET
        type == "application/vnd.ms-powerpoint" || type.startsWith("application/vnd.openxmlformats-officedocument.presentationml.") || type.startsWith("application/vnd.ms-powerpoint.") -> EditorKind.PRESENTATION
        else -> null
    }
}
