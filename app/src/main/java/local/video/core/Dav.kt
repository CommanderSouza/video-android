package local.video.core

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import java.net.URI
import java.net.URLDecoder
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory

/** What a WebDAV server says is in a folder. */
object Dav {
    const val QUESTION = """<?xml version="1.0" encoding="utf-8"?><propfind xmlns="DAV:"><prop><resourcetype/><getcontentlength/><getlastmodified/><displayname/></prop></propfind>"""

    data class Entry(val address: String, val name: String, val folder: Boolean, val size: Long = 0, val modified: Long = 0)

    /** The entries of the folder at [address], without the folder itself. Throws a SAXException for what is no such answer. */
    fun parse(xml: String, address: String): List<Entry> {
        val base = URI(address)
        val entries = mutableListOf<Entry>()
        val factory = SAXParserFactory.newInstance().apply { isNamespaceAware = true }
        factory.newSAXParser().parse(InputSource(StringReader(xml)), object : DefaultHandler() {
            private val text = StringBuilder()
            private var href = ""
            private var folder = false
            private var size = 0L
            private var modified = 0L

            // Nothing from outside belongs into an answer
            override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))

            override fun startElement(uri: String, name: String, qName: String, attributes: Attributes) {
                text.clear()
                if (uri != "DAV:") return
                when (name) {
                    "response" -> {
                        href = ""
                        folder = false
                        size = 0
                        modified = 0
                    }
                    "collection" -> folder = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                text.appendRange(ch, start, start + length)
            }

            override fun endElement(uri: String, name: String, qName: String) {
                if (uri != "DAV:") return
                val value = text.toString().trim()
                when (name) {
                    // A response may name other things inside its error or lock; the first is its own
                    "href" -> if (href.isEmpty()) href = value
                    "getcontentlength" -> size = value.toLongOrNull() ?: 0
                    "getlastmodified" -> modified = runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrDefault(0)
                    "response" -> if (href.isNotEmpty()) {
                        val whole = base.resolve(href.replace(" ", "%20"))
                        // The login goes along with every address, so it must stay with this server
                        val own = whole.host.equals(base.host, ignoreCase = true) && whole.port == base.port && whole.scheme == base.scheme
                        val name = decode(whole.rawPath.trimEnd('/').substringAfterLast('/'))
                        if (own && whole.path.trimEnd('/') != base.path.trimEnd('/') && name.isNotEmpty())
                            entries += Entry(whole.toString().let { if (folder && !it.endsWith('/')) "$it/" else it }, name, folder, size, modified)
                    }
                }
                text.clear()
            }
        })
        return entries.sortedWith(compareByDescending<Entry> { it.folder }.thenBy(NaturalOrder) { it.name })
    }

    /** Escapes, but a plus is only a plus in a path. */
    fun decode(part: String): String = runCatching { URLDecoder.decode(part.replace("+", "%2B"), "UTF-8") }.getOrDefault(part)

    /** An address as people type it, or null: "cloud.example/dav" gets https, and every folder a slash at its end. */
    fun address(typed: String): String? {
        val text = typed.trim().replace(" ", "%20").let { text ->
            when {
                text.startsWith("davs://") -> "https://" + text.removePrefix("davs://")
                text.startsWith("dav://") -> "http://" + text.removePrefix("dav://")
                "://" in text -> text
                else -> "https://$text"
            }
        }
        val uri = runCatching { URI(text) }.getOrNull() ?: return null
        if (uri.scheme !in setOf("http", "https") || uri.host.isNullOrEmpty() || uri.userInfo != null) return null
        return text.substringBefore('?').substringBefore('#').trimEnd('/') + "/"
    }
}
