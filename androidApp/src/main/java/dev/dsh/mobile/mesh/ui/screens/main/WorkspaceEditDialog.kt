package dev.dsh.mobile.mesh.ui.screens.main

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResource
import dev.dsh.mobile.mesh.data.WorkspaceRow
import dev.dsh.mobile.mesh.ui.rememberSessionStore
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import kotlinx.coroutines.launch

/**
 * Edit one Workspace's name and, when the Host publishes its saved environment (harness
 * 0.4.0-alpha.1), its complete folder list. Without an environment the dialog keeps the legacy
 * name-only rename behavior so older Hosts remain fully usable.
 */
@Composable
internal fun EditWorkspaceDialog(
    workspace: WorkspaceRow,
    onDismiss: () -> Unit,
) {
    val store = rememberSessionStore()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val environments by store.workspaceEnvironments.collectAsStateWithLifecycle()
    val unavailable by store.unavailableWorkspaceDirectories.collectAsStateWithLifecycle()
    val hostInfo by store.hostInfo.collectAsStateWithLifecycle()
    val environment = workspace.defaultEnvironmentId
        .takeIf { it.isNotBlank() }
        ?.let(environments::get)
    val listedFolders = environment?.resources.orEmpty()
    var editedName by remember(workspace.workspaceId) { mutableStateOf<String?>(null) }
    var editedFolders by remember(workspace.workspaceId) { mutableStateOf<List<EnvironmentResource>?>(null) }
    var pickerOpen by remember(workspace.workspaceId) { mutableStateOf(false) }
    var busy by remember(workspace.workspaceId) { mutableStateOf(false) }
    var error by remember(workspace.workspaceId) { mutableStateOf<String?>(null) }
    val name = editedName ?: workspace.title
    val folders = editedFolders ?: listedFolders
    val foldersEditable = environment != null
    val titleChanged = name.trim() != workspace.title
    val foldersChanged = editedFolders != null && editedFolders != listedFolders
    val canSave = !busy && name.isNotBlank() && (titleChanged || foldersChanged)

    // The Host watches no folder: ask on open and whenever the saved list changes. New folders
    // being edited are intentionally left untagged until a refused save asks about them.
    LaunchedEffect(environment?.environmentId, listedFolders) {
        if (foldersEditable && listedFolders.isNotEmpty()) {
            store.checkWorkspaceResources(listedFolders)
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.chatlist_workspace_edit)) },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(DsSpacing.small),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        editedName = it
                        error = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text(stringResource(R.string.chatlist_workspace_name)) },
                    enabled = !busy,
                )
                Text(
                    stringResource(R.string.chatlist_workspace_folders),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                if (environment == null) {
                    // An older Host has no environment row; its Workspace still names one folder.
                    Text(
                        workspace.path,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    folders.forEachIndexed { index, folder ->
                        val unavailableFolder = folder.path in unavailable
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(DsSpacing.tiny),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    basename(folder.path).ifBlank { folder.path },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    if (unavailableFolder) {
                                        stringResource(R.string.common_unavailable)
                                    } else {
                                        folder.path
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (unavailableFolder) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    maxLines = 2,
                                )
                                if (index == 0 && folders.size > 1) {
                                    Text(
                                        stringResource(R.string.chatlist_workspace_main_folder),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                            if (index > 0) {
                                TextButton(
                                    onClick = {
                                        editedFolders = listOf(folder) + folders.filterIndexed { i, _ -> i != index }
                                        error = null
                                    },
                                    enabled = !busy && !unavailableFolder,
                                ) { Text(stringResource(R.string.chatlist_workspace_make_main)) }
                            }
                            IconButton(
                                onClick = {
                                    editedFolders = folders.filterIndexed { i, _ -> i != index }
                                    error = null
                                },
                                enabled = !busy && folders.size > 1,
                            ) {
                                Icon(
                                    Icons.Filled.Close,
                                    contentDescription = stringResource(R.string.common_remove),
                                )
                            }
                        }
                    }
                    if (foldersEditable) {
                        OutlinedButton(
                            onClick = { pickerOpen = true },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.chatlist_workspace_add_folder)) }
                        Text(
                            stringResource(R.string.chatlist_workspace_folder_hint),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                error?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (busy || !canSave) return@TextButton
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            if (titleChanged) {
                                when (val result = store.renameWorkspace(workspace.workspaceId, name.trim())) {
                                    is RpcResult.Ok -> Unit
                                    is RpcResult.Err -> {
                                        error = workspaceSaveFailure(context, result.error, folders.any { it.path in unavailable })
                                        return@launch
                                    }
                                }
                            }
                            if (foldersChanged && environment != null) {
                                when (val result = store.updateWorkspaceEnvironment(environment.environmentId, folders)) {
                                    is RpcResult.Ok -> Unit
                                    is RpcResult.Err -> {
                                        error = workspaceSaveFailure(context, result.error, folders.any { it.path in unavailable })
                                        if (result.error.code == "workspace/environment-resources-invalid") {
                                            store.checkWorkspaceResources(folders)
                                        }
                                        return@launch
                                    }
                                }
                            }
                            onDismiss()
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = canSave,
            ) { Text(stringResource(R.string.common_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) {
                Text(stringResource(R.string.common_cancel))
            }
        },
    )

    if (pickerOpen && environment != null) {
        WorkspaceDirectoryPickerDialog(
            titleRes = R.string.chatlist_workspace_add_folder,
            confirmRes = R.string.common_add,
            homeCwd = hostInfo?.home,
            onDismiss = { pickerOpen = false },
            onPick = { path ->
                pickerOpen = false
                error = null
                if (folders.none { it.path == path }) {
                    editedFolders = folders + EnvironmentResource(kind = "dir", path = path)
                }
            },
        )
    }
}

private fun workspaceSaveFailure(
    context: Context,
    error: RpcError,
    anyUnavailable: Boolean,
): String = when (error.code) {
    "workspace/environment-resources-invalid" -> context.getString(
        if (anyUnavailable) R.string.chatlist_workspace_folders_unavailable
        else R.string.chatlist_workspace_folder_invalid,
    )
    "workspace/not-found", "workspace/environment-not-found" ->
        context.getString(R.string.chatlist_workspace_gone)
    else -> error.message.ifBlank { context.getString(R.string.chatlist_workspace_save_failed) }
}
