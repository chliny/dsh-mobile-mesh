package dev.dsh.mobile.mesh.ui.screens.settings

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.DeviceInfo
import dev.dsh.mobile.mesh.ui.components.AppToastHost
import dev.dsh.mobile.mesh.ui.components.rememberAppToast
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import dev.dsh.mobile.mesh.ui.theme.statusColors
import java.util.Date
import java.util.Locale

/**
 * Native mirror of the Web Remote connection settings: access address, QR login, pairing
 * approvals and device management. Invitation URLs and the token-bearing access link live only in
 * this screen's ViewModel and are discarded when the page leaves composition.
 */
@Composable
internal fun RemoteConnectionSettingsPage(
    onClose: () -> Unit,
    viewModel: RemoteConnectionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val toast = rememberAppToast()
    var confirmLogout by remember { mutableStateOf<Pair<String, String>?>(null) }

    DisposableEffect(Unit) {
        viewModel.setActive(true)
        onDispose { viewModel.setActive(false) }
    }

    LaunchedEffect(state.pairingNoticeSequence) {
        val notice = state.pairingNotice ?: return@LaunchedEffect
        toast.second(context.getString(when (notice) {
            RemotePairingNotice.Approved -> R.string.remote_connection_pairing_approved
            RemotePairingNotice.Denied -> R.string.remote_connection_pairing_denied
            RemotePairingNotice.Unavailable -> R.string.remote_connection_pairing_unavailable
            RemotePairingNotice.Failed -> R.string.remote_connection_pairing_failed
        }))
        viewModel.dismissPairingNotice(state.pairingNoticeSequence)
    }
    LaunchedEffect(state.logoutNoticeSequence) {
        val notice = state.logoutNotice ?: return@LaunchedEffect
        val name = state.logoutNoticeDeviceName.orEmpty()
        val res = when (notice) {
            RemoteLogoutOutcome.Completed -> R.string.remote_connection_logout_completed
            RemoteLogoutOutcome.Partial -> R.string.remote_connection_logout_partial
            RemoteLogoutOutcome.Failed -> R.string.remote_connection_logout_failed
            RemoteLogoutOutcome.Unknown -> R.string.remote_connection_logout_unknown
            RemoteLogoutOutcome.NotFound -> R.string.remote_connection_logout_not_found
            RemoteLogoutOutcome.InProgress -> R.string.remote_connection_logout_in_progress
            RemoteLogoutOutcome.NoKnownIssuer -> R.string.remote_connection_logout_no_known_issuer
            RemoteLogoutOutcome.Unsupported -> R.string.remote_connection_logout_unsupported
            RemoteLogoutOutcome.CurrentDevice -> R.string.remote_connection_logout_current_device
            RemoteLogoutOutcome.DeviceRequired -> R.string.remote_connection_logout_device_required
        }
        toast.second(context.getString(res, name))
        viewModel.dismissLogoutNotice(state.logoutNoticeSequence)
    }

    Box(Modifier.fillMaxSize()) {
        HostSettingsPage(
            title = stringResource(R.string.remote_connection_title),
            onClose = onClose,
            action = {
                IconButton(onClick = viewModel::refreshAll) {
                    Icon(
                        Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.plugins_native_refresh),
                    )
                }
            },
        ) {
            when {
                state.unsupported -> Text(
                    stringResource(R.string.remote_connection_unavailable),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                state.deployment == null && state.phase == RemoteConnectionPhase.Loading ->
                    Text(stringResource(R.string.remote_connection_loading), color = MaterialTheme.colorScheme.onSurfaceVariant)
                else -> {
                    val deployment = state.deployment
                    if (deployment != null && deployment.availability != "available") {
                        RemoteWarning(
                            title = null,
                            body = stringResource(
                                if (deployment.availability == "unreachable-host") {
                                    R.string.remote_connection_unreachable_host
                                } else {
                                    R.string.remote_connection_untrusted_host
                                },
                            ),
                            showHttp = false,
                        )
                    }
                    AccessAddressSection(
                        state = state,
                        deployment = deployment,
                        copy = { text, credential ->
                            runCatching { clipboard.setText(AnnotatedString(text)) }
                                .onSuccess {
                                    toast.second(context.getString(R.string.remote_connection_link_copied))
                                    viewModel.onLinkCopied(credential)
                                }
                                .onFailure {
                                    toast.second(context.getString(R.string.remote_connection_copy_failed))
                                }
                        },
                        retry = { viewModel.refreshAll() },
                    )
                    if (deployment?.availability == "available") {
                        QrLoginSection(state = state, viewModel = viewModel)
                    }
                    if (state.pairingSupported) {
                        PairingRequestsSection(state = state, viewModel = viewModel)
                    }
                    if (state.devicesSupported) {
                        DeviceManagementSection(
                            state = state,
                            onLogout = { id, name -> confirmLogout = id to name },
                            onRetry = viewModel::retryDevices,
                        )
                    }
                }
            }
        }
        AppToastHost(toast, Modifier.align(Alignment.TopCenter))
    }

    confirmLogout?.let { (deviceId, name) ->
        AlertDialog(
            onDismissRequest = { confirmLogout = null },
            title = { Text(stringResource(R.string.remote_connection_devices_logout_confirm, name)) },
            text = { Text(stringResource(R.string.remote_connection_devices_logout_impact)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmLogout = null
                    viewModel.logoutDevice(deviceId, name)
                }) { Text(stringResource(R.string.remote_connection_devices_logout)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmLogout = null }) {
                    Text(stringResource(R.string.common_cancel))
                }
            },
        )
    }
}

@Composable
private fun AccessAddressSection(
    state: RemoteConnectionUiState,
    deployment: dev.dsh.mobile.mesh.core.wire.dto.RemoteConnectionStatus?,
    copy: (String, Boolean) -> Unit,
    retry: () -> Unit,
) {
    SettingsBlock {
        Text(
            stringResource(R.string.remote_connection_address_title),
            style = MaterialTheme.typography.titleSmall,
        )
        if (deployment == null) {
            if (state.phase == RemoteConnectionPhase.Error) {
                Text(
                    stringResource(R.string.remote_connection_load_failed),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                )
                OutlinedButton(onClick = retry) { Text(stringResource(R.string.common_retry)) }
            }
            return@SettingsBlock
        }
        if (deployment.availability == "available" && deployment.url.isNotBlank()) {
            Text(
                stringResource(R.string.remote_connection_address_description),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.error == RemoteConnectionError.LoadFailed) {
            Text(
                stringResource(R.string.remote_connection_load_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
            )
            OutlinedButton(onClick = retry) { Text(stringResource(R.string.common_retry)) }
        }
        val credentialUrl = deployment.loginUrlAllowed.takeIf { it }?.let { state.linkUrl }
        val linkText = credentialUrl ?: deployment.url
        Text(
            linkText,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedButton(
            onClick = { copy(linkText, credentialUrl != null) },
            enabled = deployment.url.isNotBlank() && state.linkPhase != RemoteLinkPhase.Loading,
            modifier = Modifier.fillMaxWidth(),
        ) { Text(stringResource(R.string.remote_connection_copy_link)) }
        if (state.copiedCredential && credentialUrl != null) {
            RemoteWarning(
                title = stringResource(R.string.remote_connection_link_warning_title),
                body = stringResource(R.string.remote_connection_link_warning),
                showHttp = deployment.url.startsWith("http://"),
            )
        }
    }
}

@Composable
private fun QrLoginSection(state: RemoteConnectionUiState, viewModel: RemoteConnectionViewModel) {
    val busy = state.phase == RemoteConnectionPhase.Creating || state.phase == RemoteConnectionPhase.Cancelling
    val regenerate = state.ticket != null || state.retainDetails ||
        state.phase == RemoteConnectionPhase.Used ||
        state.phase == RemoteConnectionPhase.Expired ||
        state.phase == RemoteConnectionPhase.Replaced
    val showTicket = state.phase == RemoteConnectionPhase.Pending && state.ticket != null && state.ticketUrl != null
    val showDetails = showTicket || state.retainDetails
    val http = state.deployment?.url?.startsWith("http://") == true
    SettingsBlock {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.remote_connection_qr_title),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Button(
                onClick = viewModel::createTicket,
                enabled = !busy && state.deployment?.availability == "available",
            ) {
                Text(stringResource(
                    if (regenerate) R.string.remote_connection_qr_regenerate else R.string.remote_connection_qr_generate,
                ))
            }
            if (state.ticket != null || state.phase == RemoteConnectionPhase.Creating) {
                OutlinedButton(
                    onClick = viewModel::cancelTicket,
                    enabled = !busy,
                    modifier = Modifier.padding(start = DsSpacing.tiny),
                ) { Text(stringResource(R.string.common_cancel)) }
            }
        }
        if (busy) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(
                    stringResource(
                        if (state.phase == RemoteConnectionPhase.Creating) R.string.remote_connection_creating
                        else R.string.remote_connection_cancelling,
                    ),
                    modifier = Modifier.padding(start = DsSpacing.small),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (showTicket) {
            QrCodeImage(state.ticketUrl.orEmpty())
        }
        if (showDetails) {
            Text(
                stringResource(R.string.remote_connection_qr_expires, state.remainingSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RemoteWarning(
                title = stringResource(R.string.remote_connection_qr_warning_title),
                body = stringResource(R.string.remote_connection_qr_warning),
                showHttp = http,
            )
        }
        when (state.phase) {
            RemoteConnectionPhase.Expired -> RemoteWarning(
                title = null,
                body = stringResource(R.string.remote_connection_qr_expired),
                showHttp = false,
            )
            RemoteConnectionPhase.Used -> Text(
                stringResource(R.string.remote_connection_qr_used),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            RemoteConnectionPhase.Replaced -> Text(
                stringResource(R.string.remote_connection_qr_replaced),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            else -> Unit
        }
        state.error?.let { error ->
            val inQr = error == RemoteConnectionError.CreateFailed ||
                error == RemoteConnectionError.CancelFailed ||
                error == RemoteConnectionError.StatusFailed
            if (inQr) {
                Text(
                    stringResource(when (error) {
                        RemoteConnectionError.CreateFailed -> R.string.remote_connection_create_failed
                        RemoteConnectionError.CancelFailed -> R.string.remote_connection_cancel_failed
                        else -> R.string.remote_connection_status_failed
                    }),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.labelSmall,
                )
                if (error == RemoteConnectionError.StatusFailed) {
                    OutlinedButton(onClick = viewModel::refreshAll) {
                        Text(stringResource(R.string.common_retry))
                    }
                }
            }
        }
    }
}

@Composable
private fun QrCodeImage(value: String) {
    val bitmap = remember(value) {
        runCatching {
            val hints = mapOf(
                EncodeHintType.MARGIN to 1,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            )
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 720, 720, hints)
            val pixels = IntArray(matrix.width * matrix.height)
            for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                    pixels[y * matrix.width + x] = if (matrix[x, y]) {
                        android.graphics.Color.BLACK
                    } else {
                        android.graphics.Color.WHITE
                    }
                }
            }
            Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, matrix.width, 0, 0, matrix.width, matrix.height)
            }
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = stringResource(R.string.remote_connection_qr_label),
            modifier = Modifier.size(240.dp),
            contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun PairingRequestsSection(state: RemoteConnectionUiState, viewModel: RemoteConnectionViewModel) {
    SettingsBlock {
        Text(
            stringResource(R.string.remote_connection_pairing_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Text(
            stringResource(R.string.remote_connection_pairing_description),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val requests = state.pairing?.requests.orEmpty()
        if (requests.isNotEmpty()) {
            RemoteWarning(
                title = null,
                body = stringResource(R.string.remote_connection_pairing_permission),
                showHttp = false,
            )
        }
        if (state.pairingLoading && state.pairing == null) {
            Text(
                stringResource(R.string.remote_connection_pairing_loading),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.pairingFailed) {
            Text(
                stringResource(R.string.remote_connection_pairing_read_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
            )
            OutlinedButton(onClick = viewModel::retryPairing) {
                Text(stringResource(R.string.common_retry))
            }
        }
        requests.forEachIndexed { index, request ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.tiny)) {
                Text(
                    stringResource(R.string.remote_connection_pairing_code),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    formatPairingCode(request.code),
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    stringResource(R.string.remote_connection_pairing_source_ip) + ": " +
                        (request.sourceIp?.takeIf { it.isNotBlank() }
                            ?: stringResource(R.string.remote_connection_pairing_unknown)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
                    Button(
                        onClick = { viewModel.decidePairing(request.id, "allow") },
                        enabled = !state.pairingBusy,
                    ) { Text(stringResource(R.string.remote_connection_pairing_approve)) }
                    OutlinedButton(
                        onClick = { viewModel.decidePairing(request.id, "deny") },
                        enabled = !state.pairingBusy,
                    ) { Text(stringResource(R.string.remote_connection_pairing_deny)) }
                }
            }
        }
    }
}

@Composable
private fun DeviceManagementSection(
    state: RemoteConnectionUiState,
    onLogout: (String, String) -> Unit,
    onRetry: () -> Unit,
) {
    val devices = state.devices
    if (devices != null && devices.devices.isEmpty()) return
    if (state.devicesFailed) {
        SettingsBlock {
            Text(
                stringResource(R.string.remote_connection_devices_title),
                style = MaterialTheme.typography.titleSmall,
            )
            Text(
                stringResource(R.string.remote_connection_devices_load_failed),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
            )
            OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.common_retry)) }
        }
        return
    }
    if (devices == null) {
        if (state.devicesLoading) {
            SettingsBlock {
                Text(
                    stringResource(R.string.remote_connection_devices_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    stringResource(R.string.remote_connection_devices_loading),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        return
    }
    val currentId = devices.currentDeviceId
    val rows = sortedRemoteDevices(devices.devices, currentId)
    val formatter = remember {
        java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.MEDIUM,
            java.text.DateFormat.SHORT,
            Locale.getDefault(),
        )
    }
    SettingsBlock {
        Text(
            stringResource(R.string.remote_connection_devices_title),
            style = MaterialTheme.typography.titleSmall,
        )
        rows.forEachIndexed { index, device ->
            if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val presence = remoteDevicePresence(device.states)
            val name = deviceDisplayName(device)
            val current = device.id == currentId
            val canLogout = currentId != null && !current && presence != RemoteDevicePresence.Pairing
            Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.tiny)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        name,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (current) {
                        Text(
                            stringResource(R.string.remote_connection_devices_current),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = DsSpacing.small),
                        )
                    }
                    Text(
                        stringResource(when (presence) {
                            RemoteDevicePresence.Live -> R.string.remote_connection_devices_live
                            RemoteDevicePresence.Pairing -> R.string.remote_connection_devices_pairing
                            RemoteDevicePresence.WaitingForConnection -> R.string.remote_connection_devices_waiting
                            RemoteDevicePresence.Disconnected -> R.string.remote_connection_devices_disconnected
                            RemoteDevicePresence.Unknown -> R.string.remote_connection_devices_unknown_presence
                        }),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = DsSpacing.small),
                    )
                }
                device.lastLoginAt?.let { loginAt ->
                    Text(
                        stringResource(R.string.remote_connection_devices_last_login) + ": " +
                            formatter.format(Date(loginAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (canLogout) {
                    OutlinedButton(
                        onClick = { onLogout(device.id, name) },
                        enabled = device.id !in state.logoutPending,
                    ) { Text(stringResource(R.string.remote_connection_devices_logout)) }
                }
            }
        }
    }
}

@Composable
private fun RemoteWarning(title: String?, body: String, showHttp: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(DsSpacing.tiny)) {
        title?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelLarge,
                color = statusColors.warningText,
            )
        }
        Text(
            body,
            style = MaterialTheme.typography.labelSmall,
            color = statusColors.warningText,
        )
        if (showHttp) {
            Text(
                stringResource(R.string.remote_connection_http_warning),
                style = MaterialTheme.typography.labelSmall,
                color = statusColors.warningText,
            )
        }
    }
}

private fun formatPairingCode(code: String): String =
    if (code.length > 4) "${code.take(4)} ${code.drop(4)}" else code

@Composable
private fun deviceDisplayName(device: DeviceInfo): String {
    val platform = device.platform?.takeIf { it.isNotBlank() }?.let { raw ->
        when (raw) {
            "macos" -> "macOS"
            "ios" -> "iOS"
            "android" -> "Android"
            "windows" -> "Windows"
            "linux" -> "Linux"
            "chromeos" -> "Chrome OS"
            else -> raw
        }
    }
    device.model?.takeIf { it.isNotBlank() }?.let { return it }
    val browser = device.browser?.name?.takeIf { it.isNotBlank() }
    if (browser != null && platform != null) {
        return stringResource(R.string.remote_connection_devices_browser_on_platform, browser, platform)
    }
    if (browser != null) return browser
    val kind = stringResource(when (device.kind) {
        "phone" -> R.string.remote_connection_devices_phone
        "desktop" -> R.string.remote_connection_devices_desktop
        "browser" -> R.string.remote_connection_devices_browser
        else -> R.string.remote_connection_devices_unknown
    })
    if (platform != null) {
        return stringResource(R.string.remote_connection_devices_kind_on_platform, kind, platform)
    }
    return kind
}
