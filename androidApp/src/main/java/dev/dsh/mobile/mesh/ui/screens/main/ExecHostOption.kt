package dev.dsh.mobile.mesh.ui.screens.main

import android.content.Context
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionHost
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionListing
import dev.dsh.mobile.mesh.data.ExecHostConnectionProgress
import dev.dsh.mobile.mesh.data.ExecHostFailure
import dev.dsh.mobile.mesh.data.ExecHostListingResult
import dev.dsh.mobile.mesh.ui.components.AppDialog
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import kotlinx.coroutines.launch

/** What the plus sheet's execution-host picker shows. */
internal data class ExecHostOptionModel(
    /** The picker's current choice: local machine, the selected host's name, or a stale handle. */
    val label: String,
    /** Where the Session's tool calls run right now, with host and directory. */
    val currentLabel: String,
    val hosts: List<ExecHostOptionHost>,
    val busy: Boolean = false,
    /** Whether the Host still offers returning this Session to the local machine (rc.3 only). */
    val canClear: Boolean = true,
)

/** Localized copy for one execution-host failure; [hostName] names the host the action addressed. */
internal fun execHostFailureText(
    context: Context,
    failure: ExecHostFailure,
    hostName: String?,
): String {
    val host = hostName ?: context.getString(R.string.exec_host_local)
    return when (failure) {
        ExecHostFailure.Disconnected -> context.getString(R.string.common_offline)
        ExecHostFailure.UnknownHost -> context.getString(R.string.exec_host_unknown)
        is ExecHostFailure.NotADirectory -> context.getString(R.string.exec_host_missing_dir, failure.path)
        is ExecHostFailure.Unavailable -> when {
            failure.host == null -> context.getString(R.string.exec_host_unavailable_local)
            else -> when (failure.reason) {
                "unreachable" -> context.getString(R.string.exec_host_unreachable, host)
                "nodeNotFound" -> context.getString(R.string.exec_host_node_not_found, host)
                "nodeUnsupported" -> context.getString(R.string.exec_host_node_unsupported, host)
                "nodeBootstrapFailed" -> context.getString(R.string.exec_host_node_bootstrap_failed, host)
                "sshDependencyMissing" -> context.getString(R.string.exec_host_ssh_dependency_missing, host)
                "sshHostKeyUntrusted" -> context.getString(R.string.exec_host_host_key_untrusted, host)
                "daemonIncompatible" -> context.getString(R.string.exec_host_daemon_incompatible, host)
                "bootstrapFailed" -> context.getString(R.string.exec_host_bootstrap_failed, host)
                else -> context.getString(R.string.exec_host_unavailable, host)
            }
        }
        is ExecHostFailure.WorkspaceFailed ->
            context.getString(R.string.exec_host_workspace_failed, failure.cwd.orEmpty(), host)
        is ExecHostFailure.Refused -> when {
            failure.host == null -> context.getString(R.string.exec_host_refused_local)
            failure.reason == "sessionLocked" -> context.getString(R.string.exec_host_refused_session_locked)
            failure.reason == "invalidSelection" -> context.getString(R.string.exec_host_refused_invalid, host)
            failure.reason == "aliasConflict" -> context.getString(R.string.exec_host_refused_alias_conflict, host)
            else -> context.getString(R.string.exec_host_switch_failed)
        }
        is ExecHostFailure.Other -> failure.message
    }
}

/** Localized copy for a failed directory read on one execution host; [path] is the read path. */
internal fun execHostListingFailureText(
    context: Context,
    failure: ExecHostFailure,
    hostName: String,
    path: String?,
): String = when (failure) {
    is ExecHostFailure.NotADirectory -> context.getString(R.string.exec_host_missing_dir, failure.path)
    ExecHostFailure.UnknownHost -> context.getString(R.string.exec_host_unknown)
    is ExecHostFailure.Unavailable ->
        if (failure.reason != null) {
            execHostFailureText(context, failure, hostName)
        } else if (path == null) {
            context.getString(R.string.exec_host_read_failed, hostName)
        } else {
            context.getString(R.string.exec_host_dir_read_failed, path, hostName)
        }
    else -> execHostFailureText(context, failure, hostName)
}

/** The localized name of one connection stage; a later Host's new stage stays readable as sent. */
internal fun execHostStageLabel(context: Context, stage: String): String = when (stage) {
    "connect" -> context.getString(R.string.exec_host_stage_connect)
    "platform" -> context.getString(R.string.exec_host_stage_platform)
    "node" -> context.getString(R.string.exec_host_stage_node)
    "daemon" -> context.getString(R.string.exec_host_stage_daemon)
    "ripgrep" -> context.getString(R.string.exec_host_stage_ripgrep)
    "start" -> context.getString(R.string.exec_host_stage_start)
    else -> stage
}

/**
 * The dialog over an opening execution-host connection: current stage, diagnostic log, and the
 * outcome. A failure keeps the dialog with its localized reason and the log collected so far.
 */
@Composable
internal fun ExecHostConnectDialog(
    progress: ExecHostConnectionProgress,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val logScroll = rememberScrollState()
    LaunchedEffect(progress.lines.size) { logScroll.scrollTo(logScroll.maxValue) }
    AppDialog(
        title = stringResource(R.string.exec_host_connecting_title),
        onDismiss = onCancel,
    ) {
        Text(
            stringResource(R.string.exec_host_connecting, progress.displayName),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (progress.active) {
            progress.stage?.takeIf { it.isNotBlank() }?.let {
                Text(
                    execHostStageLabel(context, it),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        progress.failure?.let { failure ->
            Text(
                execHostFailureText(context, failure, progress.displayName),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (progress.lines.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 160.dp)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small)
                    .padding(DsSpacing.small)
                    .verticalScroll(logScroll),
            ) {
                Text(
                    progress.lines.joinToString("\n"),
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(progress.lines.joinToString("\n")))
            }) { Text(stringResource(R.string.exec_host_copy_log)) }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (progress.failure != null) {
                TextButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
            }
            TextButton(onClick = onCancel) { Text(stringResource(R.string.common_cancel)) }
        }
    }
}


/**
 * The directory browser for one execution host: breadcrumbs, parent and typed navigation, a hidden
 * folder toggle, and a directory list. Opening records the directory shown; there is no new-folder
 * action because an execution host cannot create directories.
 */
@Composable
internal fun ExecHostDirectoryBrowser(
    host: ExecHostOptionHost,
    listDirectories: suspend (String?) -> ExecHostListingResult,
    onOpen: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var listing by remember(host.handle) { mutableStateOf<ExecHostOptionListing?>(null) }
    var pathText by remember(host.handle) { mutableStateOf("") }
    var loading by remember(host.handle) { mutableStateOf(false) }
    var failure by remember(host.handle) { mutableStateOf<ExecHostFailure?>(null) }
    var failedPath by remember(host.handle) { mutableStateOf<String?>(null) }
    var showHidden by remember(host.handle) { mutableStateOf(false) }

    fun load(path: String?) {
        scope.launch {
            loading = true
            when (val result = listDirectories(path)) {
                is ExecHostListingResult.Loaded -> {
                    listing = result.listing
                    pathText = result.listing.path
                    failure = null
                    failedPath = null
                }
                is ExecHostListingResult.Failed -> {
                    failure = result.failure
                    failedPath = path
                }
            }
            loading = false
        }
    }

    LaunchedEffect(host.handle) { load(null) }

    AppDialog(
        title = stringResource(R.string.exec_host_browser_title, host.displayName),
        onDismiss = onDismiss,
    ) {
        OutlinedTextField(
            value = pathText,
            onValueChange = { pathText = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text(stringResource(R.string.exec_host_browser_path_hint)) },
            enabled = !loading,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(DsSpacing.xsmall),
        ) {
            TextButton(onClick = { load(pathText.trim().ifEmpty { null }) }, enabled = !loading) {
                Text(stringResource(R.string.exec_host_browser_go))
            }
            TextButton(onClick = { showHidden = !showHidden }, enabled = !loading) {
                Text(
                    if (showHidden) stringResource(R.string.exec_host_browser_hide_hidden)
                    else stringResource(R.string.exec_host_browser_show_hidden),
                )
            }
            listing?.let { current ->
                current.crumbs.forEach { crumb ->
                    TextButton(onClick = { load(crumb.path) }, enabled = !loading) {
                        Text(crumb.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        failure?.let { failed ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    execHostListingFailureText(context, failed, host.displayName, failedPath),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                if (failed is ExecHostFailure.NotADirectory) {
                    failed.parent?.let { parent ->
                        TextButton(onClick = { load(parent) }, enabled = !loading) {
                            Text(stringResource(R.string.exec_host_browser_parent))
                        }
                    }
                }
            }
        }
        if (loading) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        listing?.let { current ->
            if (current.truncated) {
                Text(
                    stringResource(R.string.exec_host_browser_truncated),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val directories = current.directories.filter { showHidden || !it.hidden }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                if (directories.isEmpty()) {
                    Text(
                        stringResource(R.string.exec_host_browser_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = DsSpacing.small),
                    )
                }
                directories.forEach { directory ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !loading) { load(directory.path) }
                            .padding(vertical = DsSpacing.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            directory.name,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
            TextButton(
                onClick = { listing?.let { onOpen(it.path) } },
                enabled = listing != null && failure == null && !loading,
            ) { Text(stringResource(R.string.exec_host_browser_open)) }
        }
    }
}
