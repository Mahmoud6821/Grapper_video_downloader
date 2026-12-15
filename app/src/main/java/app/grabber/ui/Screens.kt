package app.grabber.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.grabber.core.DownloadOption
import app.grabber.core.MediaKind
import app.grabber.core.Sizes
import app.grabber.data.Download
import app.grabber.data.Status
import app.grabber.engine.MediaInfo
import coil.compose.AsyncImage

/** What the activity does for the screens: things that need an Activity, like opening a file. */
interface Actions {
    fun beforeDownload()
    fun open(d: Download)
    fun share(d: Download)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabberRoot(vm: MainViewModel, actions: Actions) {
    val state by vm.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }
    BackHandler(enabled = state.picking != null) { vm.closePicker() }
    BackHandler(enabled = state.picking == null && state.tab != Tab.HOME) { vm.setTab(Tab.HOME) }

    Scaffold(
        topBar = { TopAppBar(title = { Text(if (state.picking != null) "Pick quality" else titleOf(state.tab)) }) },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.picking == null) {
                NavigationBar {
                    navItem(Tab.HOME, Icons.Default.Home, state.tab, vm)
                    navItem(Tab.DOWNLOADS, Icons.Default.Refresh, state.tab, vm)
                    navItem(Tab.SAVED, Icons.Default.CheckCircle, state.tab, vm)
                    navItem(Tab.SETTINGS, Icons.Default.Settings, state.tab, vm)
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            val picking = state.picking
            when {
                picking != null -> PickScreen(picking, state.options) { option ->
                    actions.beforeDownload()
                    vm.choose(option)
                }
                state.tab == Tab.HOME -> HomeScreen(vm, state)
                state.tab == Tab.DOWNLOADS -> DownloadsScreen(vm)
                state.tab == Tab.SAVED -> SavedScreen(vm, actions)
                else -> SettingsScreen(vm, state)
            }
        }
    }
}

private fun titleOf(tab: Tab) = when (tab) {
    Tab.HOME -> "Grabber"
    Tab.DOWNLOADS -> "Downloads"
    Tab.SAVED -> "Saved"
    Tab.SETTINGS -> "Settings"
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.navItem(tab: Tab, icon: ImageVector, current: Tab, vm: MainViewModel) {
    NavigationBarItem(
        selected = current == tab,
        onClick = { vm.setTab(tab) },
        icon = { Icon(icon, contentDescription = null) },
        label = { Text(titleOf(tab).let { if (tab == Tab.HOME) "Home" else it }) },
    )
}

@Composable
private fun HomeScreen(vm: MainViewModel, state: UiState) {
    val clipboard = LocalClipboardManager.current
    val recent by vm.recent.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            OutlinedTextField(
                value = state.link,
                onValueChange = vm::setLink,
                label = { Text("Paste a link") },
                singleLine = true,
                isError = state.error != null,
                supportingText = { state.error?.let { Text(it) } },
                trailingIcon = {
                    TextButton(onClick = { clipboard.getText()?.text?.let(vm::setLink) }) { Text("Paste") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item {
            Button(
                onClick = { vm.fetch(state.link) },
                enabled = !state.loading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (state.loading) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Reading the link")
                } else {
                    Text("Get video")
                }
            }
        }
        item {
            Text(
                "Or tap Share in any app and pick Grabber.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (recent.isNotEmpty()) {
            item { Text("Recent", style = MaterialTheme.typography.titleSmall) }
            items(recent, key = { it.id }) { d ->
                MediaRow(d.thumbnail, d.title, "${d.optionLabel} · ${statusText(d)}")
            }
        }
    }
}

@Composable
private fun PickScreen(info: MediaInfo, options: List<DownloadOption>, onPick: (DownloadOption) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Thumb(info.thumbnail, 112.dp, 63.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(info.title, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(Sizes.duration(info.durationSec), style = MaterialTheme.typography.bodySmall)
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        val (video, audio) = options.partition { it.kind == MediaKind.VIDEO }
        if (video.isNotEmpty()) item { Text("Video", style = MaterialTheme.typography.titleSmall) }
        items(video, key = { it.key }) { OptionRow(it, onPick) }
        if (audio.isNotEmpty()) item { Text("Audio only", style = MaterialTheme.typography.titleSmall) }
        items(audio, key = { it.key }) { OptionRow(it, onPick) }
        if (options.isEmpty()) item { Text("No downloadable formats were found for this link.") }
    }
}

@Composable
private fun OptionRow(option: DownloadOption, onPick: (DownloadOption) -> Unit) {
    OutlinedCard(Modifier.fillMaxWidth().clickable { onPick(option) }) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(option.label, Modifier.weight(1f))
            Text(Sizes.human(option.estimatedBytes), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DownloadsScreen(vm: MainViewModel) {
    val items by vm.active.collectAsStateWithLifecycle()
    if (items.isEmpty()) {
        Empty("Nothing downloading right now.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items, key = { it.id }) { d ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Thumb(d.thumbnail, 64.dp, 36.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(d.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${d.optionLabel} · ${statusText(d)}", style = MaterialTheme.typography.bodySmall)
                        }
                        if (d.status == Status.FAILED) {
                            IconButton(onClick = { vm.retry(d) }) { Icon(Icons.Default.Refresh, "Try again") }
                            IconButton(onClick = { vm.dismiss(d) }) { Icon(Icons.Default.Close, "Remove") }
                        } else {
                            IconButton(onClick = { vm.cancel(d) }) { Icon(Icons.Default.Close, "Cancel") }
                        }
                    }
                    if (d.status == Status.FAILED) {
                        Text(d.error ?: "Failed.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Spacer(Modifier.height(8.dp))
                        if (d.status == Status.QUEUED || d.progress <= 0f) {
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            LinearProgressIndicator(progress = { d.progress / 100f }, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SavedScreen(vm: MainViewModel, actions: Actions) {
    val items by vm.saved.collectAsStateWithLifecycle()
    if (items.isEmpty()) {
        Empty("Downloads you finish show up here. They're also in your gallery under Movies/Grabber, and audio is in Music/Grabber.")
        return
    }
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(items, key = { it.id }) { d ->
            Card(Modifier.fillMaxWidth().clickable { actions.open(d) }) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Thumb(d.thumbnail, 64.dp, 36.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(d.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("${d.optionLabel} · ${Sizes.human(d.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
                    }
                    IconButton(onClick = { actions.open(d) }) { Icon(Icons.Default.PlayArrow, "Play") }
                    IconButton(onClick = { actions.share(d) }) { Icon(Icons.Default.Share, "Share") }
                    IconButton(onClick = { vm.deleteSaved(d) }) { Icon(Icons.Default.Delete, "Delete") }
                }
            }
        }
    }
}

@Composable
private fun SettingsScreen(vm: MainViewModel, state: UiState) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Download engine", style = MaterialTheme.typography.titleSmall)
        Text("yt-dlp ${state.engineVersion ?: "is starting"}", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Sites change often. If a link stops working, update the engine.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedButton(onClick = vm::updateEngine, enabled = !state.updating) {
            Text(if (state.updating) "Updating" else "Update engine")
        }
        Spacer(Modifier.height(8.dp))
        Text("Where files go", style = MaterialTheme.typography.titleSmall)
        Text("Video: Movies/Grabber\nAudio: Music/Grabber", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Text(
            "Use Grabber only for videos you have the right to save.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MediaRow(thumbnail: String?, title: String, subtitle: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Thumb(thumbnail, 64.dp, 36.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun Thumb(url: String?, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp) {
    val shape = RoundedCornerShape(6.dp)
    if (url == null) {
        Box(Modifier.size(w, h).clip(shape))
    } else {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(w, h).clip(shape),
        )
    }
}

@Composable
private fun Empty(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun statusText(d: Download): String = when (d.status) {
    Status.QUEUED -> "Waiting"
    Status.RUNNING -> listOf("${d.progress.toInt()}%", Sizes.eta(d.etaSeconds)).filter { it.isNotEmpty() }.joinToString(", ")
    Status.DONE -> "Saved"
    Status.FAILED -> "Failed"
    Status.CANCELLED -> "Cancelled"
}
