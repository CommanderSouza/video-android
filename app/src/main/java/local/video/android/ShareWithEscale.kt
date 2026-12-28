package local.video.android

import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import local.escale.integration.EscaleProvider
import local.video.core.Library
import local.video.core.Video

/**
 * What Escale can ask: `going` (`limit`), the unfinished videos and the next parts of series, the latest first; `search` (the
 * words; `limit`); and `thumbnail` (an id; `size` in pixels). `ready` is false until the app may see videos, and nothing is
 * shared at all when the user turned that off.
 */
class ShareWithEscale : EscaleProvider() {
    override fun answer(context: Context, method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method !in setOf("going", "search", "thumbnail")) return null
        Store.init(context)
        val state = runBlocking { withTimeoutOrNull(4000) { Store.state.first { it.loaded } } } ?: return null
        val limit = (extras?.getInt("limit", 10) ?: 10).coerceIn(0, 50)
        val shared = state.settings.shareWithEscale
        return when (method) {
            "going" -> {
                val going = if (shared) state.going.take(limit) else emptyList()
                Bundle().apply {
                    putBoolean("ready", !shared || state.access != Access.None || going.isNotEmpty())
                    put(state, going.map { it.video })
                    putLongArray("positions", going.map { it.position }.toLongArray())
                    putLongArray("durations", going.map { it.duration }.toLongArray())
                    putBooleanArray("nexts", going.map { it.next }.toBooleanArray())
                }
            }
            "search" -> {
                val found = if (shared) Library.search(state.videos, arg.orEmpty()).take(limit) else emptyList()
                Bundle().apply {
                    putBoolean("ready", !shared || state.access != Access.None)
                    put(state, found)
                    putLongArray("durations", found.map { it.duration }.toLongArray())
                }
            }
            else -> {
                val video = if (shared) state.videos.firstOrNull { it.id == arg } ?: state.seen[arg]?.video else null
                val picture = video?.let { runBlocking { withTimeoutOrNull(4000) { Thumbs.load(context, it, state.seen[it.id]) } } }
                Bundle().apply {
                    putBoolean("ready", true)
                    if (picture != null) putParcelable("thumbnail", smaller(picture, (extras?.getInt("size", 320) ?: 320).coerceIn(32, 640)))
                }
            }
        }
    }

    private fun Bundle.put(state: State, videos: List<Video>) {
        putStringArray("ids", videos.map { it.id }.toTypedArray())
        putStringArray("titles", videos.map { Phone.title(it, state.settings.tidyNames) }.toTypedArray())
        putStringArray("folders", videos.map { folderName(it).substringAfterLast('/') }.toTypedArray())
    }

    /** A bitmap goes through a pipe that takes about a megabyte. */
    private fun smaller(picture: android.graphics.Bitmap, width: Int): android.graphics.Bitmap =
        if (picture.width <= width) picture else android.graphics.Bitmap.createScaledBitmap(picture, width, (picture.height * width / picture.width).coerceAtLeast(1), true)
}
