package local.video.core

/** How mpv wants things written. */
object Mpv {
    /** The options behind a `loadfile`: each value with its length in bytes, so that nothing inside it ends it early. */
    fun options(options: Map<String, String>): String = options.entries.joinToString(",") { (name, value) -> "$name=%${value.toByteArray().size}%$value" }

    /** A list such as `http-header-fields`, whose parts may hold commas. */
    fun list(parts: List<String>): String = parts.joinToString(",") { it.replace("\\", "\\\\").replace(",", "\\,") }

    /** `#AARRGGBB`. */
    fun color(argb: Long): String = "#%08X".format(argb and 0xFFFFFFFFL)

    /** Seconds, never with a comma for the point. */
    fun seconds(ms: Long): String = java.math.BigDecimal(ms).movePointLeft(3).stripTrailingZeros().toPlainString()

    /** The shaders of Anime4K for a [mode] ("A", "B", "C", "AA", "BB", "CA") and a [size] (S, M or L), in their order. */
    fun anime4k(mode: String, size: String): List<String> {
        val steps = when (mode) {
            "A" -> listOf("Restore_CNN_$size", "Upscale_CNN_x2_$size", "AutoDownscalePre_x2", "Upscale_CNN_x2_$size")
            "B" -> listOf("Restore_CNN_Soft_$size", "Upscale_CNN_x2_$size", "AutoDownscalePre_x2", "Upscale_CNN_x2_$size")
            "C" -> listOf("Upscale_Denoise_CNN_x2_$size", "AutoDownscalePre_x2", "Upscale_CNN_x2_$size")
            "AA" -> listOf("Restore_CNN_$size", "Upscale_CNN_x2_$size", "AutoDownscalePre_x2", "Restore_CNN_$size", "Upscale_CNN_x2_$size")
            "BB" -> listOf("Restore_CNN_Soft_$size", "Upscale_CNN_x2_$size", "AutoDownscalePre_x2", "Restore_CNN_Soft_$size", "Upscale_CNN_x2_$size")
            "CA" -> listOf("Upscale_Denoise_CNN_x2_$size", "AutoDownscalePre_x2", "Restore_CNN_$size", "Upscale_CNN_x2_$size")
            else -> return emptyList()
        }
        return (listOf("Clamp_Highlights") + steps).map { "Anime4K_$it.glsl" }
    }
}
