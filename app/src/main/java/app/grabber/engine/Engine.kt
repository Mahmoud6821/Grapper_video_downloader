package app.grabber.engine

import android.content.Context
import app.grabber.core.FormatInfo
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicInteger

data class MediaInfo(
    val url: String,
    val title: String,
    val thumbnail: String?,
    val durationSec: Int,
    val formats: List<FormatInfo>,
)

/** Thin wrapper around yt-dlp. Everything here runs on the phone; there is no server. */
object Engine {
    enum class UpdateResult { UPDATED, UP_TO_DATE, BUSY }

    private const val UPDATE_EVERY_MS = 24L * 60 * 60 * 1000
    private const val STARTUP_UPDATE_DELAY_MS = 10_000L

    private lateinit var app: Context
    private lateinit var scope: CoroutineScope

    private val initLock = Mutex()
    @Volatile private var initialized = false

    /** Held while yt-dlp is being replaced. A lookup or download takes it briefly to register itself. */
    private val gate = Mutex()
    private val running = AtomicInteger(0)

    fun start(context: Context, scope: CoroutineScope) {
        app = context.applicationContext
        this.scope = scope
        scope.launch {
            runCatching { awaitReady() }
            // Give a link shared at launch a head start: once it is running, the update waits
            // until it and its download are done.
            delay(STARTUP_UPDATE_DELAY_MS)
            updateIfDue()
        }
    }

    /** Starts yt-dlp and FFmpeg. If that failed earlier, it tries again instead of failing for good. */
    suspend fun awaitReady() {
        if (initialized) return
        initLock.withLock {
            if (initialized) return
            withContext(Dispatchers.IO) {
                YoutubeDL.init(app)
                FFmpeg.init(app)
            }
            initialized = true
        }
    }

    /**
     * Runs a link lookup or a download. yt-dlp is never replaced while one runs: if an update is
     * in progress, this waits for it, and an update that is due waits until nothing is running.
     */
    suspend fun <T> busy(block: suspend () -> T): T {
        gate.withLock { running.incrementAndGet() }
        try {
            awaitReady()
            return block()
        } finally {
            if (running.decrementAndGet() == 0) scope.launch { updateIfDue() }
        }
    }

    /**
     * The yt-dlp copy inside the library is from November 2025. Sites (YouTube above all) slow
     * old versions down to a crawl or break them, so update once a day, whenever Grabber is idle.
     */
    private suspend fun updateIfDue() {
        val prefs = app.getSharedPreferences("engine", Context.MODE_PRIVATE)
        if (System.currentTimeMillis() - prefs.getLong("lastUpdateCheck", 0L) < UPDATE_EVERY_MS) return
        runCatching { update() }
    }

    /** Updates yt-dlp itself, which keeps sites working when they change. Refuses while anything is running. */
    suspend fun update(): UpdateResult {
        awaitReady()
        val result = gate.withLock {
            if (running.get() > 0) return@withLock UpdateResult.BUSY
            withContext(Dispatchers.IO) {
                when (YoutubeDL.updateYoutubeDL(app, YoutubeDL.UpdateChannel.STABLE)) {
                    YoutubeDL.UpdateStatus.DONE -> UpdateResult.UPDATED
                    else -> UpdateResult.UP_TO_DATE
                }
            }
        }
        if (result != UpdateResult.BUSY) {
            app.getSharedPreferences("engine", Context.MODE_PRIVATE).edit()
                .putLong("lastUpdateCheck", System.currentTimeMillis()).apply()
        }
        return result
    }

    suspend fun info(url: String): MediaInfo = busy { withContext(Dispatchers.IO) {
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
                    width = f.width,
                )
            },
        )
    } }

    suspend fun version(context: Context): String? = withContext(Dispatchers.IO) {
        runCatching { awaitReady(); YoutubeDL.versionName(context) ?: YoutubeDL.version(context) }.getOrNull()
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
