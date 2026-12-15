package app.grabber.engine

import android.content.Context
import app.grabber.core.FormatInfo
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MediaInfo(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val durationSec: Int,
    val formats: List<FormatInfo>,
)

/** Thin wrapper around yt-dlp. Everything here runs on the phone; there is no server. */
object Engine {
    private val ready = CompletableDeferred<Result<Unit>>()

    fun start(context: Context, scope: CoroutineScope) {
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            ready.complete(runCatching {
                YoutubeDL.init(app)
                FFmpeg.init(app)
                autoUpdate(app)
            })
        }
    }

    /**
     * The yt-dlp copy inside the library is from November 2025. Sites (YouTube above all) slow
     * old versions down to a crawl or break them, so update once a day, before any download
     * starts, so a running download never has its engine swapped underneath it.
     */
    private fun autoUpdate(context: Context) {
        val prefs = context.getSharedPreferences("engine", Context.MODE_PRIVATE)
        val last = prefs.getLong("lastUpdateCheck", 0L)
        if (System.currentTimeMillis() - last < UPDATE_EVERY_MS) return
        runCatching { YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE) }
            .onSuccess { prefs.edit().putLong("lastUpdateCheck", System.currentTimeMillis()).apply() }
    }

    private const val UPDATE_EVERY_MS = 24L * 60 * 60 * 1000

    suspend fun awaitReady() {
        ready.await().getOrThrow()
    }

    suspend fun info(url: String): MediaInfo = withContext(Dispatchers.IO) {
        awaitReady()
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
        }
        val v = YoutubeDL.getInfo(request)
        MediaInfo(
            url = url,
            title = v.title ?: v.fulltitle ?: url,
            thumbnail = v.thumbnail,
            durationSec = v.duration,
            formats = v.formats.orEmpty().map { f ->
                FormatInfo(
                    formatId = f.formatId ?: "",
                    ext = f.ext,
                    height = f.height,
                    vcodec = f.vcodec,
                    acodec = f.acodec,
                    sizeBytes = if (f.fileSize > 0) f.fileSize else f.fileSizeApproximate,
                    tbrKbps = f.tbr,
                )
            },
        )
    }

    suspend fun version(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching { awaitReady(); YoutubeDL.versionName(context) ?: YoutubeDL.version(context) }.getOrNull()
    }

    /** Updates yt-dlp itself, which keeps sites working when they change. Returns true if a new version was installed. */
    suspend fun update(context: Context): Boolean = withContext(Dispatchers.IO) {
        awaitReady()
        YoutubeDL.updateYoutubeDL(context, YoutubeDL.UpdateChannel.STABLE) == YoutubeDL.UpdateStatus.DONE
    }

    fun cancel(processId: String) {
        runCatching { YoutubeDL.destroyProcessById(processId) }
    }

    /** Short, readable error instead of yt-dlp's full log. */
    fun friendly(t: Throwable): String {
        val msg = t.message.orEmpty()
        val line = msg.lineSequence().lastOrNull { it.contains("ERROR", ignoreCase = true) } ?: msg.lineSequence().firstOrNull().orEmpty()
        val clean = line.substringAfter("ERROR:").trim()
        return when {
            clean.contains("Unsupported URL", true) -> "This site isn't supported."
            clean.contains("Private video", true) -> "This video is private."
            clean.contains("Sign in", true) || clean.contains("login", true) -> "This video needs a sign-in, which Grabber doesn't do."
            clean.contains("Unable to resolve host", true) || clean.contains("Network is unreachable", true) -> "No internet connection."
            clean.isBlank() -> "Something went wrong."
            else -> clean.take(160)
        }
    }
}
