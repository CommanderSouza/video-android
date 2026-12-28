package local.video.android

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.video.core.Dav
import local.video.core.M3u
import local.video.core.Names
import local.video.core.NaturalOrder
import local.video.core.Place
import local.video.core.Subtitles
import local.video.core.Video
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xml.sax.SAXException
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/** What is in a folder of a [Place]: folders by name and address, videos, and other files that may be subtitles. */
data class Listing(val folders: List<Pair<String, String>> = emptyList(), val videos: List<Video> = emptyList(), val subtitles: Map<String, String> = emptyMap())

/** An answer that is an error. */
class HttpException(val status: Int) : IOException("HTTP $status")

/** Looks into folders from Android's file picker, and of WebDAV servers. */
@SuppressLint("StaticFieldLeak") // the application's own context
object Places {
    private val client by lazy { OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).followRedirects(false).build() }

    suspend fun list(context: Context, place: Place, folder: String = place.address): Listing = withContext(Dispatchers.IO) {
        if (place.isDocument) documents(context, Uri.parse(folder)) else dav(place, folder)
    }

    /** The login for [address], if it is on a server that is one of the places. */
    fun login(places: List<Place>, address: String): String? =
        owner(places, address)?.let { Credentials.basic(it.user, Secrets.decrypt(it.password) ?: return null, Charsets.UTF_8) }

    /** The server with a login that [address] is on: the very same one, however much another looks like it. */
    fun owner(places: List<Place>, address: String): Place? {
        val url = address.toHttpUrlOrNull() ?: return null
        return places.filter { !it.isDocument && it.user.isNotEmpty() && address.startsWith(it.address) }
            .filter { place -> place.address.toHttpUrlOrNull()?.let { it.host == url.host && it.port == url.port && it.scheme == url.scheme } == true }.maxByOrNull { it.address.length }
    }

    private fun request(address: String, login: String?, change: Request.Builder.() -> Unit = {}): Request = try {
        Request.Builder().url(address).header("User-Agent", "Video").apply { if (login != null) header("Authorization", login) }.apply(change).build()
    } catch (e: IllegalArgumentException) {
        throw IOException(e.message, e)
    }

    private fun dav(place: Place, address: String): Listing {
        val question = request(address, login(listOf(place), address)) { method("PROPFIND", Dav.QUESTION.toRequestBody("application/xml; charset=utf-8".toMediaType())).header("Depth", "1") }
        val entries = client.newCall(question).execute().use { answer ->
            if (!answer.isSuccessful) throw HttpException(answer.code)
            // 200 is what a web page answers, not a WebDAV folder
            if (answer.code != 207) throw IOException("No WebDAV")
            val source = answer.body.source()
            if (source.request(MAX_ANSWER + 1)) throw IOException("Too long an answer")
            try {
                Dav.parse(answer.body.string(), address)
            } catch (e: SAXException) {
                throw IOException("No WebDAV", e)
            }
        }
        val files = entries.filter { !it.folder }
        return Listing(
            entries.filter { it.folder && !it.name.startsWith('.') }.map { it.name to it.address },
            files.filter { Names.isVideo(it.name) }.map { Video(it.address, it.name, address, it.size, added = it.modified, modified = it.modified) },
            files.filter { Subtitles.isSubtitle(it.name) }.associate { it.name to it.address },
        )
    }

    private val columns = arrayOf(
        DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE,
        DocumentsContract.Document.COLUMN_SIZE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
    )

    /** [folder] is the tree that was picked, or a document inside it. */
    private fun documents(context: Context, folder: Uri): Listing {
        val id = if (DocumentsContract.isDocumentUri(context, folder)) DocumentsContract.getDocumentId(folder) else DocumentsContract.getTreeDocumentId(folder)
        val folders = mutableListOf<Pair<String, String>>()
        val videos = mutableListOf<Video>()
        val subtitles = mutableMapOf<String, String>()
        val rows = try {
            context.contentResolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(folder, id), columns, null, null, null)
        } catch (e: RuntimeException) { // taken back, or the app behind it is gone or failed
            throw IOException(e.message, e)
        } ?: throw IOException("No answer")
        rows.use { row ->
            row.extras?.getString(DocumentsContract.EXTRA_ERROR)?.let { if (row.count == 0) throw IOException(it) }
            while (row.moveToNext()) {
                val name = row.getString(1) ?: continue
                val address = DocumentsContract.buildDocumentUriUsingTree(folder, row.getString(0)).toString()
                val type = row.getString(2).orEmpty()
                when {
                    name.startsWith('.') -> Unit
                    type == DocumentsContract.Document.MIME_TYPE_DIR -> folders += name to address
                    Names.isVideo(name) || type.startsWith("video/") -> videos += Video(address, name, folder.toString(), row.getLong(3), added = row.getLong(4), modified = row.getLong(4))
                    Subtitles.isSubtitle(name) -> subtitles[name] = address
                }
            }
        }
        return Listing(folders.sortedWith(compareBy(NaturalOrder) { it.first }), videos.sortedWith(compareBy(NaturalOrder) { it.name }), subtitles)
    }

    /** The subtitles beside a video that is not a file on the phone, by name; mpv finds those of files itself. */
    suspend fun subtitles(context: Context, places: List<Place>, video: Video): Map<String, String> {
        if (video.isFile || video.folder.isEmpty()) return emptyMap()
        val place = places.firstOrNull { place -> if (video.isDocument) place.isDocument && isIn(place, video.folder) else !place.isDocument && video.folder.startsWith(place.address) } ?: return emptyMap()
        val all = runCatching { list(context, place, video.folder) }.getOrNull()?.subtitles ?: return emptyMap()
        return Subtitles.of(video.name, all.keys).associateWith { all.getValue(it) }
    }

    private fun isIn(place: Place, folder: String): Boolean = runCatching {
        val tree = Uri.parse(place.address)
        val inside = Uri.parse(folder)
        tree.authority == inside.authority && DocumentsContract.getTreeDocumentId(tree) == DocumentsContract.getTreeDocumentId(inside)
    }.getOrDefault(false)

    /** A copy of a small file such as subtitles, as mpv cannot log in or open documents for them. */
    suspend fun fetch(context: Context, places: List<Place>, name: String, address: String): File? = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "subtitles").apply { mkdirs() }
        val to = File(folder, "${address.hashCode().toUInt().toString(16)}-${name.replace('/', '-').takeLast(80)}")
        try {
            if (address.startsWith("content:")) context.contentResolver.openInputStream(Uri.parse(address))?.use { copy(it, to) } ?: return@withContext null
            else client.newCall(request(address, login(places, address))).execute().use { answer ->
                if (!answer.isSuccessful) throw HttpException(answer.code)
                copy(answer.body.byteStream(), to)
            }
            to
        } catch (e: IOException) {
            android.util.Log.w("Video", "No subtitles", e)
            to.delete()
            null
        } catch (e: SecurityException) {
            null
        }
    }

    private fun copy(from: java.io.InputStream, to: File) = to.outputStream().use { out ->
        val buffer = ByteArray(1 shl 16)
        var all = 0L
        while (true) {
            val count = from.read(buffer)
            if (count < 0) break
            all += count
            if (all > MAX_SUBTITLE) throw IOException("Too long for subtitles")
            out.write(buffer, 0, count)
        }
    }

    /** The videos of a list on the web or the phone; null when it is one stream, which plays as it is, or no list. */
    suspend fun playlist(context: Context, places: List<Place>, address: String): List<Video>? = withContext(Dispatchers.IO) {
        val name = address.substringBefore('?').substringAfterLast('/').lowercase()
        if (!name.endsWith(".m3u") && !name.endsWith(".m3u8")) return@withContext null
        val text = try {
            when {
                address.startsWith("/") -> File(address).takeIf { it.length() < MAX_ANSWER }?.readText()
                address.startsWith("content:") -> context.contentResolver.openInputStream(Uri.parse(address))?.use { it.readNBytes(MAX_ANSWER.toInt()).decodeToString() }
                else -> client.newBuilder().followRedirects(true).build().newCall(request(address, login(places, address))).execute().use { answer ->
                    if (!answer.isSuccessful) return@withContext null
                    val source = answer.body.source()
                    source.request(MAX_ANSWER)
                    source.buffer.clone().readUtf8()
                }
            }
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        } ?: return@withContext null
        if (M3u.isStream(text)) return@withContext null
        M3u.parse(text, address).map { Video(it.address, it.title, address) }.ifEmpty { null }
    }

    private const val MAX_ANSWER = 8L shl 20
    private const val MAX_SUBTITLE = 50L shl 20
}
