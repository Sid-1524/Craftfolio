package io.github.sid1524.craftfolio.pdfcraft

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanCameraSizingTest {
    @Test fun keepsCommonTwelveMegapixelSize() {
        assertEquals(4032 to 3024, chooseScanPhotoSize(listOf(1920 to 1080, 3264 to 2448, 4032 to 3024)))
    }

    @Test fun boundsLargeImagesAndFallsBackWhenNecessary() {
        assertEquals(4000 to 3000, chooseScanPhotoSize(listOf(8000 to 6000, 4000 to 3000, 1920 to 1080)))
        assertEquals(6000 to 4000, chooseScanPhotoSize(listOf(8000 to 6000, 6000 to 4000)))
        assertNull(chooseScanPhotoSize(listOf(0 to 100)))
    }

    @Test fun previewAspectTracksSensorAndDisplayRotation() {
        assertEquals(.75f, displayedPreviewAspect(4000, 3000, 90, 0), .0001f)
        assertEquals(4f / 3f, displayedPreviewAspect(4000, 3000, 90, 90), .0001f)
        assertEquals(4f / 3f, displayedPreviewAspect(4000, 3000, 0, 0), .0001f)
    }
}
