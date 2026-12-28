package local.video.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NamesTest {
    @Test fun `releases become titles`() {
        assertEquals("Some Show S01E02", Names.title("Some.Show.S01E02.1080p.WEB.x264-GRP.mkv"))
        assertEquals("Some Show S01E02 The Long Way", Names.title("Some.Show.S01E02.The.Long.Way.720p.HDTV.mkv"))
        assertEquals("A Film (2019)", Names.title("A Film (2019) [1080p] [BluRay].mp4"))
        assertEquals("A Film 2019", Names.title("A.Film.2019.2160p.UHD.HDR.mkv"))
        assertEquals("2001 A Space Film 1968", Names.title("2001.A.Space.Film.1968.1080p.mkv"))
        assertEquals("Show - 03", Names.title("[Group] Show - 03 [ABCD1234].mkv"))
    }

    @Test fun `other names stay`() {
        assertEquals("Birthday at the beach", Names.title("Birthday at the beach.mp4"))
        assertEquals("VID_20261224_183000", Names.title("VID_20261224_183000.mp4"))
        assertEquals("Talk v1.2", Names.title("Talk v1.2.mp4"))
        assertEquals("1917", Names.title("1917.mkv"))
        assertEquals("no ending", Names.title("no ending"))
        assertEquals("1080p", Names.title("1080p.mp4"))
    }

    @Test fun episodes() {
        assertEquals(1 to 2, Names.episode("Show.S01E02.mkv"))
        assertEquals(3 to 10, Names.episode("show_3x10.avi"))
        assertNull(Names.episode("1920x1080 test.mp4"))
    }

    @Test fun series() {
        assertTrue(Names.sameSeries("Show.S01E02.The.Way.mkv", "Show.S01E03.Another.Title.mkv"))
        assertTrue(Names.sameSeries("[G] Show - 09 [AAAA].mkv", "[G] Show - 10 [AAAA].mkv"))
        assertTrue(Names.sameSeries("Lesson 1.mp4", "Lesson 2.mp4"))
        assertFalse(Names.sameSeries("Show.S01E02.mkv", "Other.S01E03.mkv"))
        assertFalse(Names.sameSeries("VID_20261224_183000.mp4", "VID_20261225_101010.mp4"))
        assertFalse(Names.sameSeries("PXL_20261224_183000123.mp4", "PXL_20261224_183010123.mp4"))
        assertFalse(Names.sameSeries("cat.mp4", "dog.mp4"))
    }

    @Test fun order() {
        assertEquals(listOf("a 1", "A 2", "a 10", "b"), listOf("b", "a 10", "A 2", "a 1").sortedWith(NaturalOrder))
        assertEquals(0, NaturalOrder.compare("e007", "E7"))
    }

    @Test fun search() {
        val videos = listOf(Video("/m/Férias/praia.mp4", "praia.mp4", "/m/Férias"), Video("/m/ferias na serra.mp4", "ferias na serra.mp4", "/m"))
        assertEquals(listOf("ferias na serra.mp4", "praia.mp4"), Library.search(videos, "férias").map { it.name })
        assertEquals(listOf("praia.mp4"), Library.search(videos, "ferias PRAIA").map { it.name })
        assertEquals(emptyList(), Library.search(videos, " "))
    }

    @Test fun times() {
        assertEquals("2:03", Times.clock(123_999))
        assertEquals("1:02:03", Times.clock(3_723_000))
        assertEquals("0:02:03", Times.clock(123_000, hours = true))
        assertEquals("-0:10", Times.jump(-10_000))
        assertEquals(3_723_000, Times.parse("1:02:03"))
        assertEquals(75_000, Times.parse("75"))
        assertNull(Times.parse("1:75"))
        assertNull(Times.parse("a"))
        assertEquals("1×", Times.speed(1.0))
        assertEquals("1.25×", Times.speed(1.25))
        assertEquals("0.5×", Times.speed(0.5))
        assertEquals("1080p", Times.resolution(1920, 800))
        assertEquals("1080p", Times.resolution(1080, 1920))
        assertEquals("4K", Times.resolution(3840, 2160))
        assertEquals("480p", Times.resolution(640, 480))
    }
}
