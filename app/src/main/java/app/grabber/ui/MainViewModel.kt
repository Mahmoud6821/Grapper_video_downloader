package app.grabber.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.grabber.GrabberApp
import app.grabber.core.DownloadOption
import app.grabber.core.Formats
import app.grabber.core.Links
import app.grabber.data.Download
import app.grabber.data.Status
import app.grabber.engine.Engine
import app.grabber.engine.MediaInfo
import app.grabber.work.DownloadWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

enum class Tab { HOME, DOWNLOADS, SAVED, SETTINGS }

data class UiState(
    val tab: Tab = Tab.HOME,
    val link: String = "",
    val loading: Boolean = false,
    val error: String? = null,
    val picking: MediaInfo? = null,
    val options: List<DownloadOption> = emptyList(),
    val engineVersion: String? = null,
    val updating: Boolean = false,
    val message: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val dao = (app as GrabberApp).db.downloads()
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    val active: StateFlow<List<Download>> = dao.active().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val saved: StateFlow<List<Download>> = dao.saved().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val recent: StateFlow<List<Download>> = dao.recent().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var fetchJob: Job? = null

    init {
        viewModelScope.launch { _state.update { it.copy(engineVersion = Engine.version(app)) } }
    }

    fun setTab(tab: Tab) = _state.update { it.copy(tab = tab) }
    fun setLink(text: String) = _state.update { it.copy(link = text, error = null) }
    fun clearMessage() = _state.update { it.copy(message = null) }
    fun closePicker() {
        fetchJob?.cancel()
        _state.update { it.copy(picking = null, options = emptyList(), loading = false) }
    }

    /** Called with pasted text or text shared from another app. */
    fun fetch(text: String) {
        val url = Links.extract(text)
        if (url == null) {
            _state.update { it.copy(link = text, error = "That doesn't look like a link.") }
            return
        }
        fetchJob?.cancel()
        _state.update { it.copy(tab = Tab.HOME, link = url, loading = true, error = null, picking = null) }
        fetchJob = viewModelScope.launch {
            try {
                val info = Engine.info(url)
                val options = Formats.options(info.formats, info.durationSec)
                _state.update { it.copy(loading = false, picking = info, options = options) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (t: Throwable) {
                _state.update { it.copy(loading = false, error = Engine.friendly(t)) }
            }
        }
    }

    fun choose(option: DownloadOption) {
        val info = _state.value.picking ?: return
        val app = getApplication<Application>()
        viewModelScope.launch {
            val id = UUID.randomUUID().toString()
            dao.insert(
                Download(
                    id = id,
                    url = info.url,
                    title = info.title,
                    thumbnail = info.thumbnail,
                    optionKey = option.key,
                    optionLabel = option.label,
                )
            )
            DownloadWorker.enqueue(app, id)
            _state.update { it.copy(picking = null, options = emptyList(), link = "", tab = Tab.DOWNLOADS) }
        }
    }

    fun cancel(d: Download) {
        DownloadWorker.cancel(getApplication(), d.id)
        viewModelScope.launch { dao.stopped(d.id, Status.CANCELLED, null) }
    }

    fun retry(d: Download) = viewModelScope.launch {
        dao.requeue(d.id)
        DownloadWorker.enqueue(getApplication(), d.id)
    }

    fun dismiss(d: Download) = viewModelScope.launch { dao.delete(d.id) }

    /** Deletes the saved file from the phone and from the list. */
    fun deleteSaved(d: Download) = viewModelScope.launch {
        val removed = withContext(Dispatchers.IO) {
            runCatching {
                d.contentUri?.let { getApplication<Application>().contentResolver.delete(Uri.parse(it), null, null) }
            }.isSuccess
        }
        dao.delete(d.id)
        if (!removed) _state.update { it.copy(message = "Removed from the list. Delete the file itself from your gallery.") }
    }

    fun updateEngine() {
        val app = getApplication<Application>()
        _state.update { it.copy(updating = true) }
        viewModelScope.launch {
            val msg = try {
                when (Engine.update()) {
                    Engine.UpdateResult.UPDATED -> "Engine updated."
                    Engine.UpdateResult.UP_TO_DATE -> "Engine is already up to date."
                    Engine.UpdateResult.BUSY -> "Wait for downloads to finish, then update."
                }
            } catch (t: Throwable) {
                "Couldn't update: ${Engine.friendly(t)}"
            }
            _state.update { it.copy(updating = false, message = msg, engineVersion = Engine.version(app)) }
        }
    }
}
