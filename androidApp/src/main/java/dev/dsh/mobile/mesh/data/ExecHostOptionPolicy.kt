package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionFailureDetails
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionMissingDirectoryDetails

/**
 * Why an execution-host action failed, keeping the Host's stable reason ids for localization.
 *
 * The Host names recovery guidance by reason rather than by message, so the client maps the id
 * to its own copy; an unknown reason or a carrier failure keeps the Host's text.
 */
sealed interface ExecHostFailure {
    /** No connected harness is available to make the call. */
    data object Disconnected : ExecHostFailure

    /** The handle names no execution host the Host still registers. */
    data object UnknownHost : ExecHostFailure

    /** The path is missing or is not a directory on that execution host. */
    data class NotADirectory(val path: String, val parent: String?) : ExecHostFailure

    /** The execution host or a required Host service is unavailable. */
    data class Unavailable(val host: String?, val reason: String?) : ExecHostFailure

    /** The Host refused the selection (such as a Session that has used worktrees). Legacy rc.3 hosts only. */
    data class Refused(val host: String?, val reason: String?) : ExecHostFailure

    /** The Host could not create the local workspace directory for [cwd] on [host] (rc.4). */
    data class WorkspaceFailed(val host: String?, val cwd: String?) : ExecHostFailure

    /** Anything else; the Host's or carrier's own text. */
    data class Other(val message: String) : ExecHostFailure

    companion object {
        /** Map one Remote failure from any execution-host option call. */
        fun from(error: RpcError): ExecHostFailure = when (error.code) {
            "execHostOption/unknown-host" -> UnknownHost
            "execHostOption/not-a-directory" -> details<ExecHostOptionMissingDirectoryDetails>(error)
                ?.let { NotADirectory(it.path, it.parent) } ?: Other(error.message)
            "execHostOption/unavailable" -> details<ExecHostOptionFailureDetails>(error)
                .let { Unavailable(it?.host, it?.reason) }
            "execHostOption/refused" -> details<ExecHostOptionFailureDetails>(error)
                .let { Refused(it?.host, it?.reason) }
            "execHostOption/workspace-failed" -> details<ExecHostOptionFailureDetails>(error)
                .let { WorkspaceFailed(it?.host, it?.cwd) }
            else -> Other(error.message)
        }

        private inline fun <reified T> details(error: RpcError): T? =
            runCatching { decodeFromJsonElement<T>(error.details) }.getOrNull()
    }
}

/** Most recent log lines an open connection keeps for its progress dialog. */
internal const val EXEC_HOST_CONNECT_LOG_LIMIT = 200

/** The connection stages the Host reports, in order; a later Host may name another and it stays readable. */
internal val EXEC_HOST_CONNECT_STAGES: List<String> = listOf(
    "connect", "platform", "node", "daemon", "ripgrep", "start",
)

/** Keep the newest log lines of a connection attempt bounded. */
internal fun appendExecHostLog(lines: List<String>, line: String): List<String> =
    (lines + line).takeLast(EXEC_HOST_CONNECT_LOG_LIMIT)
