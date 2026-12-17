package dev.dsh.mobile.mesh.ui.screens.connect

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.components.AppDialog
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import dev.dsh.mobile.mesh.ui.theme.statusColors

/**
 * Sign-in choices for one harness: startup token, owner-approved pairing or a QR scan.
 * Interactive pairing is reported while the connection attempt holds its relay open.
 */
@Composable
internal fun ConnectionSignInDialog(
    signingIn: Boolean,
    error: SignInError?,
    pairing: PairingSignInUiState,
    onDismiss: () -> Unit,
    onSubmitToken: (String) -> Unit,
    onStartPairing: () -> Unit,
    onCancelPairing: () -> Unit,
    onQrScanned: (String) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    var scannerOpen by remember { mutableStateOf(false) }
    val pairingActive = pairing.phase == PairingSignInPhase.Requesting ||
        pairing.phase == PairingSignInPhase.Waiting
    if (scannerOpen) {
        AppDialog(
            title = stringResource(R.string.connect_qr_scan_title),
            onDismiss = { scannerOpen = false },
            fullScreen = true,
        ) {
            QrScannerContent(
                modifier = Modifier.fillMaxWidth().weight(1f),
                onScanned = { raw ->
                    scannerOpen = false
                    onQrScanned(raw)
                },
            )
        }
        return
    }
    AppDialog(title = stringResource(R.string.connect_sign_in_title), onDismiss = onDismiss) {
        if (pairingActive) {
            PairingStatusContent(
                pairing = pairing,
                onCancelPairing = onCancelPairing,
            )
            return@AppDialog
        }
        if (pairing.phase != PairingSignInPhase.Idle) {
            PairingStatusContent(
                pairing = pairing,
                onCancelPairing = null,
            )
            OutlinedButton(
                onClick = onStartPairing,
                enabled = !signingIn,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.connect_pairing_again),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
            HorizontalDivider()
        }
        Text(
            stringResource(R.string.connect_sign_in_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextField(
            value = input,
            onValueChange = { input = it },
            singleLine = true,
            enabled = !signingIn,
            label = { Text(stringResource(R.string.connect_sign_in_label)) },
            colors = connectFieldColors(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (error != null && pairing.phase == PairingSignInPhase.Idle) {
            Text(
                signInErrorText(error),
                style = MaterialTheme.typography.labelSmall,
                color = statusColors.warningText,
            )
        }
        Button(
            onClick = { onSubmitToken(input) },
            enabled = !signingIn && input.isNotBlank(),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.connect_sign_in),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        OutlinedButton(
            onClick = { scannerOpen = true },
            enabled = !signingIn,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.connect_login_qr),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        if (pairing.phase == PairingSignInPhase.Idle) {
            OutlinedButton(
                onClick = onStartPairing,
                enabled = !signingIn,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    stringResource(R.string.connect_login_pair),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun PairingStatusContent(
    pairing: PairingSignInUiState,
    onCancelPairing: (() -> Unit)?,
) {
    val message = when (pairing.phase) {
        PairingSignInPhase.Requesting -> stringResource(R.string.connect_pairing_requesting)
        PairingSignInPhase.Waiting -> stringResource(R.string.connect_sign_in_pairing_body)
        PairingSignInPhase.Denied -> stringResource(R.string.connect_pairing_denied)
        PairingSignInPhase.Expired -> stringResource(R.string.connect_pairing_expired)
        PairingSignInPhase.Cancelled -> stringResource(R.string.connect_pairing_cancelled)
        PairingSignInPhase.Failed -> pairing.error?.let { signInErrorText(it) }
            ?: stringResource(R.string.connect_pairing_failed)
        PairingSignInPhase.Idle -> ""
    }
    Text(
        message,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (pairing.phase == PairingSignInPhase.Waiting && pairing.code != null) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(DsSpacing.xsmall),
        ) {
            Text(
                stringResource(R.string.connect_pairing_code),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                formatPairingCode(pairing.code),
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                stringResource(R.string.connect_pairing_remaining, pairing.remainingSeconds),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.connect_pairing_waiting),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (pairing.phase == PairingSignInPhase.Waiting && onCancelPairing != null) {
        OutlinedButton(
            onClick = onCancelPairing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.connect_pairing_cancel),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
    if (pairing.phase == PairingSignInPhase.Requesting && onCancelPairing != null) {
        OutlinedButton(
            onClick = onCancelPairing,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                stringResource(R.string.connect_pairing_cancel),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun formatPairingCode(code: String): String =
    if (code.length > 4) "${code.take(4)} ${code.drop(4)}" else code

/** Localized copy for a sign-in failure shared by the dialog and the connect form. */
@Composable
internal fun signInErrorText(error: SignInError): String = stringResource(when (error) {
    SignInError.NoHost -> R.string.connect_sign_in_no_host
    SignInError.Refused -> R.string.connect_sign_in_refused
    SignInError.Unreachable -> R.string.connect_sign_in_unreachable
    SignInError.QrInvalid -> R.string.connect_qr_invalid
    SignInError.QrExpired -> R.string.connect_qr_expired
    SignInError.QrForbidden -> R.string.connect_qr_forbidden
    SignInError.QrUnavailable -> R.string.connect_qr_unavailable
    SignInError.QrFailed -> R.string.connect_qr_failed
    SignInError.QrHostMismatch -> R.string.connect_qr_host_mismatch
    SignInError.PairingRefused -> R.string.connect_pairing_refused
    SignInError.PairingBusy -> R.string.connect_pairing_busy
    SignInError.PairingUnavailable -> R.string.connect_pairing_unavailable
})
