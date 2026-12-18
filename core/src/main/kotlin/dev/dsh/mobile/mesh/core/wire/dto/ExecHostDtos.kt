@file:OptIn(kotlinx.serialization.InternalSerializationApi::class)

package dev.dsh.mobile.mesh.core.wire.dto

import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.encodeToJsonElement
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Execution-host option DTOs, ported from `packages/experimental/client-ui-exec-host/src/types.ts`
 * (harness 0.3.0, tag `dsh-v0.3.0-rc.3`). The feature ships as an opt-in profile bundle, so every
 * read here can answer 404 on a Host that leaves it off.
 */

/** One execution host a Session's tool calls can run on; the local machine is never listed. */
@Serializable
data class ExecHostOptionHost(
    /** Execution host handle the client passes back to select the host. */
    @SerialName("handle") val handle: String,
    /** User-facing execution host name (the SSH alias for configuration-discovered hosts). */
    @SerialName("displayName") val displayName: String,
)

/** The execution host and directory one Session's tool calls run on. */
@Serializable
data class ExecHostOptionSelection(
    /** Handle of an [ExecHostOptionHost]. */
    @SerialName("host") val host: String,
    /** Absolute directory on that execution host, which relative tool paths resolve against. */
    @SerialName("cwd") val cwd: String,
)

/** One direct subdirectory of a listed directory, or one crumb of its ancestry. */
@Serializable
data class ExecHostOptionDirectory(
    /** Basename inside the listed directory; a root crumb carries its full path. */
    @SerialName("name") val name: String,
    /** Absolute directory path on the execution host. */
    @SerialName("path") val path: String,
    /** Hidden by the execution host's platform convention, such as a dot-prefixed name on POSIX. */
    @SerialName("hidden") val hidden: Boolean = false,
)

/** One directory of one execution host, as the browser lists it. */
@Serializable
data class ExecHostOptionListing(
    /** Canonical absolute path of the listed directory. */
    @SerialName("path") val path: String,
    /** Absolute root of that path in the execution host's own syntax. */
    @SerialName("root") val root: String,
    /** Canonical home directory of the execution host; the root of the Home crumb. */
    @SerialName("home") val home: String,
    /** Ancestors from that root to the listed directory, inclusive. */
    @SerialName("crumbs") val crumbs: List<ExecHostOptionDirectory> = emptyList(),
    /** Direct subdirectories, in name order. */
    @SerialName("directories") val directories: List<ExecHostOptionDirectory> = emptyList(),
    /** True when the execution host cut the listing at its bound. */
    @SerialName("truncated") val truncated: Boolean = false,
)

/** What the option shows for one Session. */
@Serializable
data class ExecHostOptionState(
    /** Execution hosts the Session's tool calls can run on, in registration order. */
    @SerialName("hosts") val hosts: List<ExecHostOptionHost> = emptyList(),
    /** The Session's selection, or null while its tool calls run on the local machine. */
    @SerialName("selection") val selection: ExecHostOptionSelection? = null,
)

/**
 * One item of an opening connection (`execHostOption/connect`): a stage it entered, or one line
 * of its diagnostic log. Unknown kinds are carried as [Unknown] so a later Host cannot break the
 * connection whose progress it is reporting.
 */
@Serializable(with = ExecHostOptionConnectProgressSerializer::class)
sealed class ExecHostOptionConnectProgress {
    /** The wire `kind` discriminant. */
    abstract val kind: String

    /** The connection entered one stage: `connect`, `platform`, `node`, `daemon`, `ripgrep`, `start`. */
    @Serializable
    data class Stage(
        @SerialName("kind") override val kind: String = "stage",
        @SerialName("stage") val stage: String,
    ) : ExecHostOptionConnectProgress()

    /** One diagnostic log line; warnings and errors start with their level. */
    @Serializable
    data class Log(
        @SerialName("kind") override val kind: String = "log",
        @SerialName("line") val line: String,
    ) : ExecHostOptionConnectProgress()

    /** A progress kind this client does not model; ignored, never fatal for the connection. */
    @Serializable
    data class Unknown(@SerialName("kind") override val kind: String = "") : ExecHostOptionConnectProgress() {
        /** The item as received, for diagnostics only. */
        @Transient
        var raw: JsonElement = JsonObject(emptyMap())
    }
}

/** Dispatch on the wire `kind`; an unknown kind stays readable instead of failing the stream. */
object ExecHostOptionConnectProgressSerializer : KSerializer<ExecHostOptionConnectProgress> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ExecHostOptionConnectProgress") {
        element("kind", buildSerialDescriptor("kotlin.String", PrimitiveKind.STRING))
    }

    override fun serialize(encoder: Encoder, value: ExecHostOptionConnectProgress) {
        val json: JsonElement = when (value) {
            is ExecHostOptionConnectProgress.Stage ->
                encodeToJsonElement(ExecHostOptionConnectProgress.Stage.serializer(), value)
            is ExecHostOptionConnectProgress.Log ->
                encodeToJsonElement(ExecHostOptionConnectProgress.Log.serializer(), value)
            is ExecHostOptionConnectProgress.Unknown -> JsonObject(mapOf("kind" to JsonPrimitive(value.kind)))
        }
        (encoder as JsonEncoder).encodeJsonElement(json)
    }

    override fun deserialize(decoder: Decoder): ExecHostOptionConnectProgress {
        val json = (decoder as JsonDecoder).decodeJsonElement().jsonObject
        return when (json["kind"]?.jsonPrimitive?.contentOrNull) {
            "stage" -> decodeFromJsonElement(ExecHostOptionConnectProgress.Stage.serializer(), json)
            "log" -> decodeFromJsonElement(ExecHostOptionConnectProgress.Log.serializer(), json)
            else -> decodeFromJsonElement(ExecHostOptionConnectProgress.Unknown.serializer(), json).also {
                it.raw = json
            }
        }
    }
}

/** Details of `execHostOption/unavailable` or `execHostOption/refused`: whom, and why. */
@Serializable
data class ExecHostOptionFailureDetails(
    /** Execution host handle, or null when the failure is about the local machine / no host. */
    @SerialName("host") val host: String? = null,
    /** Stable reason id; the UI localizes recovery guidance from it. */
    @SerialName("reason") val reason: String? = null,
)

/** Details of `execHostOption/not-a-directory`: the missing path and its parent as the host spells it. */
@Serializable
data class ExecHostOptionMissingDirectoryDetails(
    @SerialName("path") val path: String = "",
    /** Directory above the requested path in the execution host's own path syntax; null at its root. */
    @SerialName("parent") val parent: String? = null,
)

/**
 * The non-local execution host an open Session's following tool calls target, from the
 * `workingDirectoryHost` Session projection (`{ id, cwd } | null`). The projection is registered by
 * the working-directory service on every Host, so it exists even when the execution-host bundle is
 * off; `null` (or absence on an older Host) means the local machine.
 */
@Serializable
data class WorkingDirectoryHost(
    /** Handle of the execution host. */
    @SerialName("id") val id: String,
    /** Absolute directory on that host. */
    @SerialName("cwd") val cwd: String,
)

/** Decode the `workingDirectoryHost` projection from one Session's projection values. */
fun workingDirectoryHostOf(projections: Map<String, JsonElement>): WorkingDirectoryHost? {
    val value = projections["workingDirectoryHost"] as? JsonObject ?: return null
    return runCatching { decodeFromJsonElement(WorkingDirectoryHost.serializer(), value) }.getOrNull()
}

/** Decode the same projection from a cached/list baseline block. */
fun SessionProjectionsBlock.workingDirectoryHostView(): WorkingDirectoryHost? = workingDirectoryHostOf(values)
