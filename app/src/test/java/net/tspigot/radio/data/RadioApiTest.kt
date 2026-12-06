package net.tspigot.radio.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RadioApiTest {

    @Test
    fun buildImageUrl_encodesValidNamesAndRejectsTraversal() {
        assertEquals(
            "https://radio.tspigot.net/images/trees.png",
            buildImageUrl("trees.png")?.toString()
        )
        assertEquals(
            "https://radio.tspigot.net/images/folder/my%20pic%3F.png",
            buildImageUrl("folder/my pic?.png")?.toString()
        )

        assertNull(buildImageUrl(""))
        assertNull(buildImageUrl("   "))
        assertNull(buildImageUrl("../secret.png"))
        assertNull(buildImageUrl("a/../b.png"))
        assertNull(buildImageUrl("/leading.png"))
        assertNull(buildImageUrl("./dot.png"))
    }

    @Test
    fun calculateInSampleSize_boundsLargeDimensionsToPowerOfTwo() {
        assertEquals(1, calculateInSampleSize(1920, 1080, 2048))
        assertEquals(2, calculateInSampleSize(3840, 2160, 2048))
        assertEquals(4, calculateInSampleSize(6000, 4000, 2048))
        assertEquals(1, calculateInSampleSize(0, 0, 2048))
    }
}
