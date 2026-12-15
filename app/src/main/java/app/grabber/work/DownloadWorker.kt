package app.grabber.work

import android.app.Notification
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.grabber.GrabberApp
import app.grabber.MainActivity
import app.grabber.R
import app.grabber.core.FileNames
import app.grabber.core.Formats
import app.grabber.core.MediaKind
import app.grabber.core.Sizes
import app.grabber.data.Download
import app.grabber.data.Status
import app.grabber.engine.Engine
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Runs one download in the background with a progress notification, then moves the file into
 * the shared Movies/Grabber or Music/Grabber folder so the gallery and music apps can see it.
 */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    private val dao = GrabberApp.instance.db.downloads()

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        val item = dao.get(id) ?: return Result.failure()
        val tmp = File(applicationContext.cacheDir, "dl/$id").apply { deleteRecursively(); mkdirs() }

        return try {
            setForeground(foregroundInfo(item, 0f, 0))
            dao.progress(id, Status.RUNNING, 0f, 0)

            // Engine.busy keeps a yt-dlp update from replacing the engine mid-download.
            Engine.busy {
                val request = YoutubeDLRequest(item.url).apply {
                    addOption("--no-playlist")
                    addOption("--no-mtime")
                    // Fetch 4 pieces at once on sites that split videos into pieces (HLS/DASH),
                    // instead of yt-dlp's default of one at a time.
                    addOption("--concurrent-fragments", 4)
                    addOption("-o", "${tmp.absolutePath}/%(id)s.%(ext)s")
                    addCommands(Formats.argsFor(item.optionKey))
                }

                val latest = MutableStateFlow(0f to 0L)
                coroutineScope {
                    val reporter = launch {
                        var last = -1f to -1L
                        while (isActive) {
                            val now = latest.value
                            if (now != last) {
                                last = now
                                dao.progress(id, Status.RUNNING, now.first, now.second)
                                setForeground(foregroundInfo(item, now.first, now.second))
                            }
                            delay(700)
                        }
                    }
                    try {
                        runInterruptible(Dispatchers.IO) {
                            YoutubeDL.execute(request, id) { progress, eta, _ ->
                                latest.value = progress.coerceIn(0f, 100f) to eta
                            }
                        }
                    } finally {
                        reporter.cancel()
                    }
                }
            }

            val file = tmp.listFiles()
                ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
                ?.maxByOrNull { it.length() }
                ?: error("The download finished but no file was found.")

            val (uri, mime) = withContext(Dispatchers.IO) { publish(file, item) }
            dao.done(id, uri.toString(), mime, file.length())
            notifyDone(item)
            Result.success()
        } catch (e: CancellationException) {
            Engine.cancel(id)
            withContext(NonCancellable) { dao.stopped(id, Status.CANCELLED, null) }
            throw e
        } catch (e: YoutubeDL.CanceledException) {
            dao.stopped(id, Status.CANCELLED, null)
            Result.failure()
        } catch (t: Throwable) {
            dao.stopped(id, Status.FAILED, Engine.friendly(t))
            Result.failure()
        } finally {
            tmp.deleteRecursively()
        }
    }

    private fun publish(file: File, item: Download): Pair<Uri, String> {
        val ext = file.extension.lowercase().ifBlank { "mp4" }
        val kind = Formats.kindOf(item.optionKey)
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: if (kind == MediaKind.AUDIO) "audio/mp4" else "video/mp4"
        val resolver = applicationContext.contentResolver
        val (collection, folder) = if (kind == MediaKind.AUDIO) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MUSIC
        } else {
            MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY) to Environment.DIRECTORY_MOVIES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, FileNames.safe(item.title, ext))
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$folder/Grabber")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("Couldn't save the file to your phone's storage.")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("Couldn't write the file.")
            values.clear()
            values.put(MediaStore.MediaColumns.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (t: Throwable) {
            resolver.delete(uri, null, null)
            throw t
        }
        return uri to mime
    }

    private fun foregroundInfo(item: Download, progress: Float, eta: Long): ForegroundInfo {
        val text = buildString {
            append("${progress.toInt()}%")
            Sizes.eta(eta).takeIf { it.isNotEmpty() }?.let { append(", $it") }
        }
        val n = baseNotification(item.title)
            .setContentText(text)
            .setProgress(100, progress.toInt(), progress <= 0f)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
        return ForegroundInfo(item.id.hashCode(), n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    }

    private fun notifyDone(item: Download) {
        val nm = NotificationManagerCompat.from(applicationContext)
        if (!nm.areNotificationsEnabled()) return
        val n: Notification = baseNotification(item.title)
            .setContentText("Saved")
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(item.id.hashCode() + 1, n)
        } catch (_: SecurityException) {
        }
    }

    private fun baseNotification(title: String): NotificationCompat.Builder {
        val open = PendingIntent.getActivity(
            applicationContext, 0,
            Intent(applicationContext, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(applicationContext, GrabberApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentIntent(open)
    }

    companion object {
        private const val KEY_ID = "id"

        fun enqueue(context: Context, id: String) {
            val request = OneTimeWorkRequestBuilder<DownloadWorker>()
                .setInputData(workDataOf(KEY_ID to id))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(id, ExistingWorkPolicy.REPLACE, request)
        }

        fun cancel(context: Context, id: String) {
            Engine.cancel(id)
            WorkManager.getInstance(context).cancelUniqueWork(id)
        }
    }
}
