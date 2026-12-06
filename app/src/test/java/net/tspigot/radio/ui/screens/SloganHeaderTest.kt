package net.tspigot.radio.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SloganHeaderTest {

    @Test
    fun splitTextAtOffset_softWrapTrimsTrailingHorizontalSpace() {
        val (top, bottom) = splitTextAtOffset("Hello world", 6)
        assertEquals("Hello", top)
        assertEquals("world", bottom)
    }

    @Test
    fun splitTextAtOffset_explicitNewlineDropsSingleBreakWithoutExtraBlankLine() {
        val (top, bottom) = splitTextAtOffset("Line 1\nLine 2", 7)
        assertEquals("Line 1", top)
        assertEquals("Line 2", bottom)
    }

    @Test
    fun splitTextAtOffset_crlfDropsSingleBreak() {
        val (top, bottom) = splitTextAtOffset("Line 1\r\nLine 2", 8)
        assertEquals("Line 1", top)
        assertEquals("Line 2", bottom)
    }

    @Test
    fun splitTextAtOffset_preservesIntentionalBlankLineBeforeSplit() {
        val (top, bottom) = splitTextAtOffset("Line 1\n\nLine 3", 8)
        assertEquals("Line 1\n", top)
        assertEquals("Line 3", bottom)
    }

    @Test
    fun splitTextAtOffset_preservesIntentionalBlankLineAfterSplit() {
        val (top, bottom) = splitTextAtOffset("Line 1\n\nLine 3", 7)
        assertEquals("Line 1", top)
        assertEquals("\nLine 3", bottom)
    }

    @Test
    fun splitTextAtOffset_trimsTrailingSpacesBeforeNewline() {
        val (top, bottom) = splitTextAtOffset("Line 1  \nLine 2", 9)
        assertEquals("Line 1", top)
        assertEquals("Line 2", bottom)
    }

    @Test
    fun splitTextAtOffset_clampsOutOfBoundsOffsets() {
        assertEquals("" to "abc", splitTextAtOffset("abc", -5))
        assertEquals("abc" to "", splitTextAtOffset("abc", 99))
    }
}
