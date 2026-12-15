package com.example.explorerpro.fs

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/** The size arithmetic of "Resize / convert pictures". (Decoding and saving need a phone.) */
class ImageToolsTest {

    @Test
    fun theLongestSideIsLimitedAndTheShapeIsKept() {
        assertEquals(1280 to 960, ImageTools.targetSize(4000, 3000, 1280))
        assertEquals(960 to 1280, ImageTools.targetSize(3000, 4000, 1280))
        assertEquals(100 to 1, ImageTools.targetSize(10000, 1, 100))
    }

    @Test
    fun aPictureIsNeverEnlargedAndZeroMeansKeepTheSize() {
        assertEquals(800 to 600, ImageTools.targetSize(800, 600, 1280))
        assertEquals(4000 to 3000, ImageTools.targetSize(4000, 3000, 0))
    }

    @Test
    fun decodingShrinksByPowersOfTwoWhileStayingAtLeastAsBigAsTheTarget() {
        assertEquals(2, ImageTools.sampleSize(4000, 3000, 1280, 960))
        assertEquals(1, ImageTools.sampleSize(4000, 3000, 4000, 3000))
        assertEquals(8, ImageTools.sampleSize(8000, 6000, 800, 600))
        assertEquals(1, ImageTools.sampleSize(100, 100, 400, 400))
    }

    @Test
    fun theCopyGetsAClearName() {
        assertEquals("photo_1280.webp", ImageTools.outputName(File("/x/photo.JPG"), 1280, ImageTools.Format.WEBP))
        assertEquals("a_copy.jpg", ImageTools.outputName(File("/x/a.png"), 0, ImageTools.Format.JPEG))
        assertEquals("image_800.png", ImageTools.outputName(File("/x/.jpg"), 800, ImageTools.Format.PNG))
    }
}
