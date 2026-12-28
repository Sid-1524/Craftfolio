package io.github.sid1524.craftfolio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileRoutingTest {
    @Test fun routesByExtensionWhenProviderTypeIsGenericOrIncorrect() {
        assertEquals(EditorKind.PDF, editorFor("report.PDF", "application/octet-stream"))
        assertEquals(EditorKind.SPREADSHEET, editorFor("data.csv", "text/plain"))
        assertEquals(EditorKind.DOCUMENT, editorFor("letter.docx", "application/zip"))
        assertEquals(EditorKind.PRESENTATION, editorFor("slides.pptx", "application/octet-stream"))
    }
    @Test fun routesByMimeWhenNoUsefulNameExists() {
        assertEquals(EditorKind.PDF, editorFor(null, "application/pdf"))
        assertEquals(EditorKind.PRESENTATION, editorFor("presentation", "application/vnd.ms-powerpoint"))
        assertNull(editorFor("unknown.bin", "application/octet-stream"))
    }
}
