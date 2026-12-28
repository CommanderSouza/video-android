package local.video.android

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.Environment
import android.provider.MediaStore
import local.video.core.Names
import local.video.core.Video

/** How much of the phone the app may see. */
enum class Access {
    None,

    /** Only the videos that the user picked. */
    Some, Videos,

    /** Also subtitles, and changes without a question each time. */
    Files;

    companion object {
        fun of(context: Context): Access {
            fun may(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
            return when {
                Environment.isExternalStorageManager() -> Files
                may(Manifest.permission.READ_MEDIA_VIDEO) -> Videos
                may(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) -> Some
                else -> None
            }
        }
    }
}

/** The videos in Android's own media store. */
internal object Phone {
    val videos: android.net.Uri = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)

    private val columns = arrayOf(
        MediaStore.Video.Media._ID, MediaStore.Video.Media.DATA, MediaStore.Video.Media.SIZE, MediaStore.Video.Media.DURATION, MediaStore.Video.Media.WIDTH,
        MediaStore.Video.Media.HEIGHT, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.DATE_MODIFIED,
    )

    fun uri(video: Video): android.net.Uri = ContentUris.withAppendedId(videos, video.media)

    fun read(context: Context): List<Video> = read(context, videos)

    /** The video behind an address of the media store, or null for any other address. */
    fun find(context: Context, uri: android.net.Uri): Video? =
        if (uri.authority != MediaStore.AUTHORITY) null else runCatching { read(context, uri).firstOrNull() }.getOrNull()

    private fun read(context: Context, uri: android.net.Uri): List<Video> = buildList {
        context.contentResolver.query(uri, columns, null, null, null)?.use { row ->
            while (row.moveToNext()) {
                val path = row.getString(1) ?: continue
                val name = path.substringAfterLast('/')
                // Some phones list sounds in video containers here, and files that are gone
                if (name.isEmpty()) continue
                add(
                    Video(
                        path, name, path.substringBeforeLast('/').ifEmpty { "/" }, row.getLong(2), row.getLong(3), row.getInt(4), row.getInt(5),
                        row.getLong(6) * 1000, row.getLong(7) * 1000, row.getLong(0),
                    )
                )
            }
        }
    }

    /** A path that is no video of the media store, such as one in a hidden folder. */
    fun file(path: String): Video? {
        val file = java.io.File(path)
        if (!file.isFile) return null
        return Video(path, file.name, file.parent ?: "/", file.length(), added = file.lastModified(), modified = file.lastModified())
    }

    /** The name that Android gives a document or another app's file. */
    fun name(context: Context, uri: android.net.Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
    }.getOrNull()

    fun title(video: Video, tidy: Boolean): String = if (tidy) Names.title(video.name) else video.name
}
