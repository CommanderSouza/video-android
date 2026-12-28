package local.video.core

import kotlinx.serialization.Serializable

/** What leaving the player does while a video runs. */
@Serializable
enum class Leaving { Pause, Window, Sound }

/** When subtitles come by themselves. */
@Serializable
enum class Captions { Foreign, Always, Never }

@Serializable
enum class Turning { Video, Sensor, Phone }

/** How the picture fills the screen. */
@Serializable
enum class Fit { Whole, Fill, Stretch }

/** The look of subtitles; colours are ARGB. */
@Serializable
data class Lettering(
    val font: String = "", val size: Int = 55, val bold: Boolean = false, val color: Long = 0xFFFFFFFF, val outline: Int = 3, val outlineColor: Long = 0xFF000000,
    val box: Boolean = false, val height: Int = 100, val always: Boolean = false,
)

/** The picture's own controls, from -100 to 100. */
@Serializable
data class Filters(val brightness: Int = 0, val contrast: Int = 0, val saturation: Int = 0, val gamma: Int = 0, val hue: Int = 0)

@Serializable
data class Settings(
    // Playing
    val resume: Boolean = true, val autoplay: Boolean = true, val closeAtEnd: Boolean = true, val leaving: Leaving = Leaving.Window, val turning: Turning = Turning.Video,
    val fit: Fit = Fit.Whole, val speed: Double = 1.0, val finishedAt: Int = 95, val skipButton: Boolean = true, val repeat: Repeat = Repeat.Off, val exactSeek: Boolean = false,
    // Gestures
    val jump: Int = 10, val swipeSeek: Boolean = true, val swipeLight: Boolean = true, val swipeVolume: Boolean = true, val swapSides: Boolean = false, val pinch: Boolean = true,
    val holdSpeed: Double = 2.0, val previews: Boolean = true,
    // Subtitles and sound
    val captions: Captions = Captions.Foreign, val subtitleLanguages: String = "", val lettering: Lettering = Lettering(),
    val soundLanguages: String = "", val boost: Int = 30, val level: Boolean = false,
    // Picture
    val hardware: Boolean = true, val newRenderer: Boolean = false, val vulkan: Boolean = false, val smooth: Boolean = false, val deband: Boolean = false, val filters: Filters = Filters(),
    val anime4k: String = "", val anime4kSize: String = "S",
    // The library
    val order: Order = Order.Name, val folderOrder: Order = Order.Name, val grid: Boolean = false, val tidyNames: Boolean = true, val hidden: Set<String> = emptySet(),
    // Escale
    val shareWithEscale: Boolean = true,
)

/** A list of videos that the user put together. */
@Serializable
data class Playlist(val id: Long, val name: String, val videos: List<Video> = emptyList())

/** A folder from Android's file picker, or a WebDAV server; [password] is encrypted. */
@Serializable
data class Place(val id: Long, val name: String, val address: String, val user: String = "", val password: String = "") {
    val isDocument get() = address.startsWith("content:")
}

/** Languages as people type them, "pt-BR, en", as mpv reads them. */
fun languages(text: String): String = text.split(',', ' ', ';').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(",")
