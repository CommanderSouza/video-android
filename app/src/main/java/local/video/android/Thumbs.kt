package local.video.android

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.util.Size
import `is`.xyz.mpv.FastThumbnails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.withContext
import local.video.core.Seen
import local.video.core.Video
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** Pictures of videos, kept in the cache. */
object Thumbs {
    private val memory = object : LruCache<String, Bitmap>(48 shl 20) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    // FFmpeg takes a processor each
    @OptIn(ExperimentalCoroutinesApi::class)
    private val workers = Dispatchers.IO.limitedParallelism(2)

    private const val WIDTH = 480
    private const val KEPT = 600

    private fun key(video: Video) = "${video.id}|${video.modified}|${video.size}"
    private fun file(context: Context, key: String) =
        File(File(context.cacheDir, "thumbs").apply { mkdirs() }, MessageDigest.getInstance("SHA-1").digest(key.toByteArray()).joinToString("") { "%02x".format(it) } + ".jpg")

    fun cached(video: Video, seen: Seen? = null): Bitmap? = memory[name(video, seen)] ?: memory[key(video)]

    private fun name(video: Video, seen: Seen?) = if (seen != null && !seen.finished && seen.started) "${key(video)}@${seen.position / 1000}" else key(video)

    /** The frame where the video was left, or else one that stands for it; null when there is none. */
    suspend fun load(context: Context, video: Video, seen: Seen? = null): Bitmap? {
        val name = name(video, seen)
        memory[name]?.let { return it }
        return withContext(workers) {
            memory[name] ?: read(context, name) ?: run {
                val left = if (name != key(video) && video.isFile) frame(context, video.id, seen!!.position, WIDTH, hardware = true) else null
                if (left != null) return@run left.also { keep(context, name, it) }
                read(context, key(video)) ?: make(context, video)?.also { keep(context, key(video), it) }
            }?.also { memory.put(name, it) }
        }
    }

    private fun make(context: Context, video: Video): Bitmap? {
        if (video.media != 0L) try {
            return context.contentResolver.loadThumbnail(Phone.uri(video), Size(WIDTH, WIDTH), null)
        } catch (_: IOException) { // Android knows fewer formats than FFmpeg
        } catch (_: SecurityException) {
        }
        if (video.isFile) return frame(context, video.id, (video.duration / 5).coerceIn(0, 60_000), WIDTH, hardware = true)
        if (video.isDocument) return runCatching {
            android.provider.DocumentsContract.getDocumentThumbnail(context.contentResolver, android.net.Uri.parse(video.id), android.graphics.Point(WIDTH, WIDTH), null)
        }.getOrNull()
        return null
    }

    /** The key frame near [position] of a file, straight from FFmpeg. */
    fun frame(context: Context, path: String, position: Long, size: Int, hardware: Boolean): Bitmap? = try {
        FastThumbnails.initialize(context)
        FastThumbnails.generate(path, position / 1000.0, size, hardware)
    } catch (_: LinkageError) { // no mpv for this processor
        null
    }

    /** Keeps the [frame] on which a video was left that is not a file here, as it cannot be made later. */
    fun remember(context: Context, video: Video, position: Long, frame: Bitmap) {
        val name = "${key(video)}@${position / 1000}"
        memory.put(name, frame)
        keep(context, name, frame)
    }

    private fun read(context: Context, key: String): Bitmap? = file(context, key).takeIf { it.exists() }?.let {
        it.setLastModified(System.currentTimeMillis())
        BitmapFactory.decodeFile(it.path)
    }

    private fun keep(context: Context, key: String, picture: Bitmap) {
        val file = file(context, key)
        try {
            val new = File(file.path + ".new")
            // JPEG cannot take a bitmap that lives in the graphics memory
            val plain = if (picture.config == Bitmap.Config.HARDWARE) picture.copy(Bitmap.Config.ARGB_8888, false) else picture
            new.outputStream().use { plain.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            new.renameTo(file)
            val all = file.parentFile?.listFiles().orEmpty()
            if (all.size > KEPT + 100) all.sortedBy { it.lastModified() }.take(all.size - KEPT).forEach { it.delete() }
        } catch (_: IOException) {
            // The cache is full; the picture is made again next time
        }
    }
}
