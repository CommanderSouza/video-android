package local.video.core

import org.junit.Test
import java.nio.ByteBuffer
import kotlin.test.assertEquals
import kotlin.test.assertNull

class FontsTest {
    /** Just enough of a font: one table, with a name for a Mac and one for Windows. */
    private fun font(windows: String, mac: String): ByteArray {
        val texts = mac.toByteArray(Charsets.ISO_8859_1) + windows.toByteArray(Charsets.UTF_16BE)
        val data = ByteBuffer.allocate(28 + 6 + 24 + texts.size)
        data.putInt(0x00010000).putShort(1).put(ByteArray(6))
        data.putInt(0x6E616D65).putInt(0).putInt(28).putInt(30 + texts.size)
        data.putShort(0).putShort(2).putShort(30)
        for (value in listOf(1, 0, 0, 1, mac.length, 0)) data.putShort(value.toShort())
        for (value in listOf(3, 1, 0x409, 1, windows.length * 2, mac.length)) data.putShort(value.toShort())
        return data.put(texts).array()
    }

    @Test fun `finds the name inside`() {
        assertEquals("Atkinson Hyperlegible", Fonts.family(font("Atkinson Hyperlegible", "Other")))
        assertEquals("Only Mac", Fonts.family(font("", "Only Mac")))
    }

    @Test fun `is not fooled by other files`() {
        assertNull(Fonts.family(ByteArray(0)))
        assertNull(Fonts.family("This is a text and no font at all, but long enough to look into.".toByteArray()))
        assertNull(Fonts.family(font("Cut", "Cut").copyOf(40)))
    }
}
