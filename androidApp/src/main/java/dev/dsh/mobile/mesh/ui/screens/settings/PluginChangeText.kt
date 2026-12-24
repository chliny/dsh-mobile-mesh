package dev.dsh.mobile.mesh.ui.screens.settings

import android.content.Context
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerChangeResult

/** Host-published outcome text shared by every profile/plugin management surface. */
internal fun describePluginChange(context: Context, change: PluginManagerChangeResult): String = listOfNotNull(
    when (change.application) {
        "applied" -> context.getString(R.string.plugins_native_status_applied)
        "failed" -> context.getString(R.string.plugins_native_status_failed)
        "overridden" -> context.getString(R.string.plugins_native_status_overridden)
        "restart-required" -> context.getString(R.string.plugins_native_status_restart)
        "cancelled" -> context.getString(R.string.plugins_native_install_cancelled)
        else -> change.application
    },
    change.restartReason,
    change.error?.diagnostic ?: change.error?.code,
    change.packageResult?.kind,
    *change.warnings.toTypedArray(),
).joinToString(" · ")
