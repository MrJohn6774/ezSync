package io.github.mrjohn6774.ezsync.ui.transfers

import io.github.mrjohn6774.ezsync.ui.common.TooltipIconButton
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClearAll
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import io.github.mrjohn6774.ezsync.AppContainer
import io.github.mrjohn6774.ezsync.core.database.TaskWithFile
import io.github.mrjohn6774.ezsync.core.model.DownloadStatus
import io.github.mrjohn6774.ezsync.core.network.ConnectionState
import io.github.mrjohn6774.ezsync.core.sync.TransferProgress
import io.github.mrjohn6774.ezsync.service.SyncService
import io.github.mrjohn6774.ezsync.ui.common.EmptyState
import io.github.mrjohn6774.ezsync.ui.common.Format
import io.github.mrjohn6774.ezsync.ui.theme.StatusColors
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class TransfersUiState(
    val active: List<TaskWithFile> = emptyList(),
    val queued: List<TaskWithFile> = emptyList(),
    val failed: List<TaskWithFile> = emptyList(),
    val history: List<TaskWithFile> = emptyList(),
    val progress: TransferProgress? = null,
    val paused: Boolean = false,
    val connected: Boolean = false,
)

class TransfersViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<TransfersUiState> = combine(
        c.db.tasks().observeAll(), c.processor.progress, c.settings.settings, c.connection.state,
    ) { tasks, progress, settings, conn ->
        TransfersUiState(
            active = tasks.filter { it.task.status.isActive },
            queued = tasks.filter { it.task.status.isPending }.sortedWith(compareByDescending<TaskWithFile> { it.task.manual }.thenBy { it.task.createdAt }),
            failed = tasks.filter { it.task.status == DownloadStatus.FAILED },
            history = tasks.filter { it.task.status == DownloadStatus.COMPLETED || it.task.status == DownloadStatus.CANCELLED }.take(200),
            progress = progress, paused = settings.queuePaused, connected = conn is ConnectionState.Connected,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TransfersUiState())

    fun setPaused(paused: Boolean) = viewModelScope.launch {
        c.settings.update { it.copy(queuePaused = paused) }
        if (!paused) {
            if (c.connection.state.value is ConnectionState.Connected && !c.engine.status.value.running) SyncService.start(c.app, auto = false)
            c.engine.nudge()
        }
    }

    fun cancel(id: String) = viewModelScope.launch { c.processor.cancel(id) }
    fun retry(id: String) = viewModelScope.launch {
        c.processor.retry(id)
        if (c.connection.state.value is ConnectionState.Connected) SyncService.start(c.app, auto = false)
        c.engine.nudge()
    }
    fun retryAll() = viewModelScope.launch {
        c.db.tasks().retryAllFailed(System.currentTimeMillis())
        if (c.connection.state.value is ConnectionState.Connected) SyncService.start(c.app, auto = false)
        c.engine.nudge()
    }
    fun clearFinished() = viewModelScope.launch { c.db.tasks().clearFinished() }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransfersScreen(vm: TransfersViewModel) {
    val s by vm.state.collectAsStateWithLifecycle()
    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Transfers") },
            actions = {
                TooltipIconButton(if (s.paused) "Resume queue" else "Pause queue", onClick = { vm.setPaused(!s.paused) }) {
                    Icon(if (s.paused) Icons.Default.PlayArrow else Icons.Default.Pause, if (s.paused) "Resume queue" else "Pause queue")
                }
                if (s.failed.isNotEmpty()) TooltipIconButton("Retry all failed", onClick = vm::retryAll) { Icon(Icons.Default.Refresh, "Retry all failed") }
                TooltipIconButton("Clear completed", onClick = vm::clearFinished) { Icon(Icons.Default.ClearAll, "Clear completed") }
            },
        )
    }) { padding ->
        val empty = s.active.isEmpty() && s.queued.isEmpty() && s.failed.isEmpty() && s.history.isEmpty()
        if (empty) {
            EmptyState(Icons.Default.SwapVert, "No transfers", Modifier.padding(padding), body = "Imports appear here while they download.")
            return@Scaffold
        }
        LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (s.paused) item { Banner("Queue paused. Tap ▶ to resume.") }
            if (!s.connected && (s.queued.isNotEmpty() || s.active.isNotEmpty())) item { Banner("Waiting for the card. Queued files are kept and resume when it reconnects.") }
            section("Active", s.active) { TaskRow(it, s.progress, vm) }
            section("Pending (${s.queued.size})", s.queued) { TaskRow(it, null, vm) }
            section("Failed (${s.failed.size})", s.failed) { TaskRow(it, null, vm) }
            section("History", s.history) { TaskRow(it, null, vm) }
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.section(title: String, list: List<TaskWithFile>, row: @Composable (TaskWithFile) -> Unit) {
    if (list.isEmpty()) return
    item(key = "h_$title") {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp))
    }
    items(list, key = { it.task.id }) { row(it) }
}

@Composable
private fun Banner(text: String) {
    Text(text, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun TaskRow(t: TaskWithFile, progress: TransferProgress?, vm: TransfersViewModel) {
    val status = t.task.status
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        val (icon, tint) = when (status) {
            DownloadStatus.COMPLETED -> Icons.Default.CheckCircle to StatusColors.imported
            DownloadStatus.FAILED -> Icons.Default.Error to StatusColors.failed
            DownloadStatus.CANCELLED -> Icons.Default.Cancel to MaterialTheme.colorScheme.outline
            else -> Icons.Default.Schedule to StatusColors.pending
        }
        Icon(icon, status.name.lowercase(), tint = tint)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(t.file.filename, style = MaterialTheme.typography.bodyLarge)
            val p = progress?.takeIf { it.taskId == t.task.id }
            val detail = when {
                p != null -> "${Format.bytes(p.bytes)} / ${Format.bytes(p.total)} · ${Format.speed(p.bytesPerSecond)} · ${Format.duration(p.etaSeconds)} left"
                status == DownloadStatus.COMPLETED -> "${Format.bytes(t.task.bytesDownloaded)} · ${Format.dateTime(t.task.updatedAt)}"
                else -> listOfNotNull(statusLabel(status), Format.bytes(t.file.sizeBytes), t.task.errorMessage, if (t.task.manual) "manual" else null).joinToString(" · ")
            }
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (p != null) {
                val f = p.fraction
                if (f != null) LinearProgressIndicator(progress = { f }, Modifier.fillMaxWidth().padding(top = 4.dp))
                else LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
        }
        when {
            status == DownloadStatus.FAILED || status == DownloadStatus.CANCELLED ->
                TooltipIconButton("Retry ${t.file.filename}", onClick = { vm.retry(t.task.id) }) { Icon(Icons.Default.Refresh, "Retry ${t.file.filename}") }
            status.isPending -> TooltipIconButton("Cancel ${t.file.filename}", onClick = { vm.cancel(t.task.id) }) { Icon(Icons.Default.Cancel, "Cancel ${t.file.filename}") }
        }
    }
}

private fun statusLabel(s: DownloadStatus) = when (s) {
    DownloadStatus.DISCOVERED -> "Discovered"
    DownloadStatus.WAITING_FOR_STABILITY -> "Waiting for file to finish writing"
    DownloadStatus.QUEUED -> "Queued"
    DownloadStatus.DOWNLOADING -> "Downloading"
    DownloadStatus.VERIFYING -> "Verifying"
    DownloadStatus.COMPLETED -> "Completed"
    DownloadStatus.INTERRUPTED -> "Interrupted"
    DownloadStatus.FAILED -> "Failed"
    DownloadStatus.CANCELLED -> "Cancelled"
}
