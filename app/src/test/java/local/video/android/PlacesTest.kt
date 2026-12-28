package local.video.android

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import local.video.core.Place
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.InetSocketAddress
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A WebDAV server on this computer. The keystore that keeps passwords exists only on a phone, so these places have none. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlacesTest {
    private class Answer(val status: Int, val text: String, val headers: Map<String, String> = emptyMap())

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val answers = mutableMapOf<String, Answer>()
    private val asked = mutableListOf<String>()
    private lateinit var server: HttpServer
    private val address get() = "http://127.0.0.1:${server.address.port}/dav/"
    private val place get() = Place(1, "Here", address)

    @Before
    fun start() {
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { call ->
                asked += "${call.requestMethod} ${call.requestURI.path} ${call.requestHeaders.getFirst("Depth")}"
                val answer = answers["${call.requestMethod} ${call.requestURI.path}"] ?: Answer(404, "")
                answer.headers.forEach(call.responseHeaders::add)
                val bytes = answer.text.toByteArray()
                call.sendResponseHeaders(answer.status, if (bytes.isEmpty()) -1 else bytes.size.toLong())
                if (bytes.isNotEmpty()) call.responseBody.write(bytes)
                call.close()
            }
            start()
        }
    }

    @After
    fun stop() = server.stop(0)

    private fun entry(path: String, folder: Boolean = false, size: Int = 0) = "<d:response><d:href>$path</d:href><d:propstat><d:prop><d:resourcetype>${if (folder) "<d:collection/>" else ""}</d:resourcetype>" +
        "<d:getcontentlength>$size</d:getcontentlength></d:prop><d:status>HTTP/1.1 200 OK</d:status></d:propstat></d:response>"

    private fun list(vararg entries: String) = Answer(207, """<?xml version="1.0"?><d:multistatus xmlns:d="DAV:">${entries.joinToString("")}</d:multistatus>""")

    @Test
    fun `lists folders, videos and their subtitles`() = runBlocking {
        answers["PROPFIND /dav/"] = list(entry("/dav/", folder = true), entry("/dav/Series/", folder = true), entry("/dav/.hidden/", folder = true), entry("/dav/A%20film.mkv", size = 7), entry("/dav/A%20film.pt-BR.srt"), entry("/dav/notes.txt"))
        val listing = Places.list(context, place, address)
        assertEquals("PROPFIND /dav/ 1", asked.single())
        assertEquals(listOf("Series" to "${address}Series/"), listing.folders)
        assertEquals("A film.mkv" to 7L, listing.videos.single().let { it.name to it.size })
        assertEquals(setOf("A film.pt-BR.srt"), Places.subtitles(context, listOf(place), listing.videos.single()).keys)
    }

    @Test
    fun `says what went wrong`() = runBlocking {
        answers["PROPFIND /dav/"] = Answer(401, "")
        assertEquals(401, assertFailsWith<HttpException> { Places.list(context, place, address) }.status)
        answers["PROPFIND /dav/"] = Answer(200, "<html>Hello</html>")
        assertFailsWith<IOException> { Places.list(context, place, address) }
        // Nobody follows a server elsewhere with a password
        answers["PROPFIND /dav/"] = Answer(301, "", mapOf("Location" to "${address}other/"))
        assertEquals(301, assertFailsWith<HttpException> { Places.list(context, place, address) }.status)
        assertTrue(asked.none { "other" in it })
    }

    @Test
    fun `fetches subtitles and lists`() = runBlocking {
        answers["GET /dav/a.srt"] = Answer(200, "1\n")
        assertEquals("1\n", Places.fetch(context, emptyList(), "a.srt", "${address}a.srt")?.readText())
        assertNull(Places.fetch(context, emptyList(), "b.srt", "${address}b.srt"))
        answers["GET /dav/tv.m3u"] = Answer(200, "#EXTM3U\n#EXTINF:-1,One\nhttps://example.org/1\n#EXTINF:-1,Two\nsub/2.mp4\n")
        assertEquals(listOf("https://example.org/1" to "One", "${address}sub/2.mp4" to "Two"), Places.playlist(context, emptyList(), "${address}tv.m3u")?.map { it.id to it.name })
        answers["GET /dav/live.m3u8"] = Answer(200, "#EXTM3U\n#EXT-X-TARGETDURATION:4\n#EXTINF:4,\n1.ts\n")
        assertNull(Places.playlist(context, emptyList(), "${address}live.m3u8"), "One stream in pieces is not a list")
    }

    @Test
    fun `a password goes to nobody else`() {
        val cloud = Place(1, "Cloud", "https://cloud.example.org/dav/", "ana", "secret")
        val deeper = Place(2, "Films", "https://cloud.example.org/dav/films/", "ben", "secret")
        fun owner(address: String) = Places.owner(listOf(cloud, deeper), address)?.id
        assertEquals(1, owner("https://cloud.example.org/dav/a.mkv"))
        assertEquals(2, owner("https://cloud.example.org/dav/films/a.mkv"))
        assertNull(owner("https://cloud.example.org.evil.test/dav/a.mkv"))
        assertNull(owner("https://cloud.example.org@evil.test/dav/a.mkv"))
        assertNull(owner("http://cloud.example.org/dav/a.mkv"))
        assertNull(owner("https://cloud.example.org/other/a.mkv"))
        assertNull(owner("/storage/a.mkv"))
        assertNull(Places.owner(listOf(Place(3, "Trap", "https://cloud.example.org", "ana", "secret")), "https://cloud.example.org@evil.test/a.mkv"))
    }
}
