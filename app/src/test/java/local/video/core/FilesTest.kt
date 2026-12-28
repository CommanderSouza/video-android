package local.video.core

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilesTest {
    @Test fun subtitles() {
        val names = listOf("Film.srt", "Film.pt-BR.srt", "Film 2.srt", "Filmed.srt", "other.srt", "Film.mkv", "Film.en.ass", "film.idx", "film.sub")
        assertEquals(listOf("film.idx", "Film.srt", "Film 2.srt", "Film.en.ass", "Film.pt-BR.srt").sorted(), Subtitles.of("Film.mkv", names).sorted())
        assertEquals("film.idx", Subtitles.of("Film.mkv", names).first())
        assertEquals(listOf("Show S01E02 (en).srt"), Subtitles.of("Show.S01E02.1080p.mkv", listOf("Show S01E02 (en).srt", "Show S01E03 (en).srt")))
        assertEquals("pt-BR", Subtitles.label("Film.mkv", "Film.pt-BR.srt"))
        assertEquals("pt-BR", Subtitles.language("pt-BR.forced"))
        assertEquals("en", Subtitles.language("sdh.en"))
        assertEquals("", Subtitles.language("sdh"))
        assertEquals("", Subtitles.language(""))
    }

    private val tracks = listOf(
        Track(1, Kind.Sound, "", "jpn"), Track(2, Kind.Sound, "", "eng"),
        Track(1, Kind.Subtitle, "Signs", "por"), Track(2, Kind.Subtitle, "Full", "por"), Track(3, Kind.Subtitle, "", "eng"),
    )

    @Test fun `the next episode keeps the languages`() {
        assertEquals(1, Tracks.like(tracks, Kind.Sound, Choice(4, "ja"))!!.id)
        assertEquals(2, Tracks.like(tracks, Kind.Subtitle, Choice(9, "pt-BR", "Dialogue"))!!.id)
        assertEquals(1, Tracks.like(tracks, Kind.Subtitle, Choice(9, "pt", "Signs & Songs"))!!.id)
        assertNull(Tracks.like(tracks, Kind.Subtitle, Choice(1, "de")))
        assertNull(Tracks.same(tracks, Kind.Sound, Choice(2, "jpn")))
        assertEquals(2, Tracks.same(tracks, Kind.Sound, Choice(2, "en"))!!.id)
    }

    @Test fun languages() {
        assertEquals("Portuguese", Tracks.languageName("por", Locale.ENGLISH))
        assertEquals("Portuguese (Brazil)", Tracks.languageName("pob", Locale.ENGLISH))
        assertEquals("Francês", Tracks.languageName("fre", Locale.forLanguageTag("pt-BR")))
        assertEquals("", Tracks.languageName("und", Locale.ENGLISH))
        assertEquals("pt-BR,en", languages(" pt-BR, en "))
    }

    @Test fun chapters() {
        val chapters = listOf(Chapter("Opening", 60_000), Chapter("Part A", 150_000), Chapter("End Credits", 1_300_000))
        assertNull(Chapters.skip(chapters, 0, 1_400_000))
        assertEquals(150_000, Chapters.skip(chapters, 70_000, 1_400_000))
        assertNull(Chapters.skip(chapters, 200_000, 1_400_000))
        assertEquals(1_400_000, Chapters.skip(chapters, 1_310_000, 1_400_000))
        assertNull(Chapters.skip(listOf(Chapter("Intro", 0)), 5, 5_000_000))
    }

    @Test fun mpv() {
        assertEquals("start=%4%12.5,force-media-title=%5%a,é", Mpv.options(mapOf("start" to "12.5", "force-media-title" to "a,é")).replace("%4%a,é", "%5%a,é"))
        assertEquals("%4%a,é", Mpv.options(mapOf("x" to "a,é")).removePrefix("x="))
        assertEquals("A: b\\,c,D: e", Mpv.list(listOf("A: b,c", "D: e")))
        assertEquals("12.5", Mpv.seconds(12_500))
        assertEquals("0", Mpv.seconds(0))
        assertEquals("100", Mpv.seconds(100_000))
        assertEquals("#80FF0000", Mpv.color(0x80FF0000))
        assertEquals("Anime4K_Clamp_Highlights.glsl", Mpv.anime4k("A", "S").first())
        assertEquals(emptyList(), Mpv.anime4k("", "S"))
    }

    @Test fun m3u() {
        val text = "\uFEFF#EXTM3U\n#EXTINF:-1 tvg-id=\"a\",Channel One\nhttps://x/one.m3u8\n\nsub dir/two.mp4\n/root/three.mp4?x=1"
        assertEquals(
            listOf(M3u.Entry("Channel One", "https://x/one.m3u8"), M3u.Entry("two.mp4", "https://host/lists/sub%20dir/two.mp4"), M3u.Entry("three.mp4", "https://host/root/three.mp4?x=1")),
            M3u.parse(text, "https://host/lists/a.m3u"),
        )
        assertEquals("/sdcard/Movies/a.mp4", M3u.parse("a.mp4", "/sdcard/Movies/x.m3u").single().address)
        assertTrue(M3u.isStream("#EXTM3U\n#EXT-X-VERSION:3"))
        assertFalse(M3u.isStream(text))
    }

    @Test fun dav() {
        val xml = """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:" xmlns:oc="http://owncloud.org/ns">
            <d:response><d:href>/dav/Videos/</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
            <d:response><d:href>/dav/Videos/A%20film%20%2B%201.mkv</d:href><d:propstat><d:prop><d:resourcetype/><d:getcontentlength>12</d:getcontentlength><d:getlastmodified>Thu, 24 Dec 2026 10:00:00 GMT</d:getlastmodified></d:prop></d:propstat></d:response>
            <d:response><d:href>/dav/Videos/Shows</d:href><d:propstat><d:prop><d:resourcetype><d:collection/></d:resourcetype></d:prop></d:propstat></d:response>
            <d:response><d:href>https://evil.example/dav/x.mkv</d:href><d:propstat><d:prop><d:resourcetype/></d:prop></d:propstat></d:response>
            </d:multistatus>"""
        val entries = Dav.parse(xml, "https://cloud.example/dav/Videos/")
        assertEquals(listOf("Shows", "A film + 1.mkv"), entries.map { it.name })
        assertEquals("https://cloud.example/dav/Videos/Shows/", entries[0].address)
        assertEquals("https://cloud.example/dav/Videos/A%20film%20%2B%201.mkv", entries[1].address)
        assertEquals(12, entries[1].size)
        assertTrue(entries[1].modified > 0)
        assertFailsWith<org.xml.sax.SAXException> { Dav.parse("<html><p>Login", "https://x/") }
    }

    @Test fun addresses() {
        assertEquals("https://cloud.example/dav/", Dav.address(" cloud.example/dav "))
        assertEquals("http://192.168.0.2:8080/", Dav.address("dav://192.168.0.2:8080"))
        assertNull(Dav.address("ftp://x"))
        assertNull(Dav.address("https://user:secret@x/"))
        assertNull(Dav.address(""))
    }
}
