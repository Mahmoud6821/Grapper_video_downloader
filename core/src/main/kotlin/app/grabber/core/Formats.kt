package app.grabber.core

/** One format as yt-dlp reports it, without any Android or library types. */
data class FormatInfo(
    val formatId: String,
    val ext: String?,
    val height: Int,
    val vcodec: String?,
    val acodec: String?,
    val sizeBytes: Long,
    val tbrKbps: Int = 0,
) {
    val hasVideo: Boolean get() = !vcodec.isNullOrBlank() && vcodec != "none"
    val hasAudio: Boolean get() = !acodec.isNullOrBlank() && acodec != "none"
}

enum class MediaKind { VIDEO, AUDIO }

/**
 * A choice shown on the quality screen. [key] is stored with the download and turned back
 * into yt-dlp arguments by [Formats.argsFor], so the database never holds raw arguments.
 */
data class DownloadOption(
    val key: String,
    val label: String,
    val kind: MediaKind,
    val estimatedBytes: Long?,
)

object Formats {
    private val STANDARD_HEIGHTS = listOf(2160, 1440, 1080, 720, 480, 360, 240, 144)

    const val KEY_BEST = "video:best"
    const val KEY_M4A = "audio:m4a"
    const val KEY_MP3 = "audio:mp3"

    /** Builds the list for the quality screen, best first, then audio-only choices. */
    fun options(formats: List<FormatInfo>, durationSec: Int = 0): List<DownloadOption> {
        val bestAudio = formats.filter { it.hasAudio && !it.hasVideo }
            .maxByOrNull { size(it, durationSec) ?: 0L }
        val audioBytes = bestAudio?.let { size(it, durationSec) }

        val videoHeights = formats.filter { it.hasVideo && it.height > 0 }
            .map { snapHeight(it.height) }
            .distinct()
            .sortedDescending()

        val result = mutableListOf<DownloadOption>()
        if (videoHeights.isEmpty()) {
            val single = formats.maxByOrNull { size(it, durationSec) ?: 0L }
            result += DownloadOption(KEY_BEST, "Best available", MediaKind.VIDEO, single?.let { size(it, durationSec) })
        } else {
            result += DownloadOption(
                KEY_BEST,
                "Best quality (${label(videoHeights.first())})",
                MediaKind.VIDEO,
                videoSize(formats, videoHeights.first(), durationSec, audioBytes),
            )
            for (h in videoHeights) {
                result += DownloadOption("video:$h", "${label(h)} MP4", MediaKind.VIDEO, videoSize(formats, h, durationSec, audioBytes))
            }
        }
        if (formats.any { it.hasAudio }) {
            result += DownloadOption(KEY_M4A, "Audio only, M4A", MediaKind.AUDIO, audioBytes)
            result += DownloadOption(KEY_MP3, "Audio only, MP3", MediaKind.AUDIO, audioBytes)
        }
        return result
    }

    fun kindOf(key: String): MediaKind = if (key.startsWith("audio:")) MediaKind.AUDIO else MediaKind.VIDEO

    /** yt-dlp arguments for a stored option key. Unknown keys fall back to best quality. */
    fun argsFor(key: String): List<String> = when {
        key == KEY_M4A -> listOf("-f", "ba[ext=m4a]/ba", "-x", "--audio-format", "m4a")
        key == KEY_MP3 -> listOf("-f", "ba", "-x", "--audio-format", "mp3", "--audio-quality", "0")
        key.startsWith("video:") && key.removePrefix("video:").toIntOrNull() != null -> {
            val h = key.removePrefix("video:").toInt()
            listOf(
                "-f", "bv*[height<=$h]+ba/b[height<=$h]/bv*+ba/b",
                "--merge-output-format", "mp4",
                "--remux-video", "mp4",
            )
        }
        else -> listOf("-f", "bv*+ba/b", "--merge-output-format", "mp4", "--remux-video", "mp4")
    }

    fun label(height: Int): String = when (height) {
        2160 -> "4K"
        1440 -> "1440p"
        else -> "${height}p"
    }

    /** Rounds odd heights (like 1072 or 1088) to the nearest standard step. */
    internal fun snapHeight(h: Int): Int = STANDARD_HEIGHTS.minByOrNull { kotlin.math.abs(it - h) } ?: h

    private fun videoSize(formats: List<FormatInfo>, height: Int, durationSec: Int, audioBytes: Long?): Long? {
        val candidates = formats.filter { it.hasVideo && it.height > 0 && snapHeight(it.height) == height }
        val best = candidates.maxByOrNull { size(it, durationSec) ?: 0L } ?: return null
        val v = size(best, durationSec) ?: return null
        return if (best.hasAudio) v else v + (audioBytes ?: 0L)
    }

    private fun size(f: FormatInfo, durationSec: Int): Long? = when {
        f.sizeBytes > 0 -> f.sizeBytes
        f.tbrKbps > 0 && durationSec > 0 -> f.tbrKbps.toLong() * 1000 / 8 * durationSec
        else -> null
    }
}
