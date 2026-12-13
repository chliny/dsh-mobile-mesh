@file:OptIn(
    kotlinx.serialization.InternalSerializationApi::class,
)

package dev.dsh.mobile.mesh.core.wire.dto

import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.encodeToJsonElement
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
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
 * Subagents-domain DTOs, ported from `packages/subagent/subagent/src/control-types.ts` and
 * `packages/subagent/subagent/src/types.ts` (see [dev.dsh.mobile.mesh.core.DshCore.PROTOCOL_BASELINE]).
 *
 * Newer Hosts use the `subagents/interruptByUser` route (see `DshApiClient`), and
 * the prompt request dropped `parentSessionId`/`mode`, which current Hosts discard as undeclared
 * members; the client still sends them for older Hosts.
 */

/**
 * Healthy and diagnostic durable catalog rows (`subagent.list`).
 *
 * The union discriminates on `kind` first ('child' | 'diagnostic'); within `child`, `mode`
 * splits one-shot from continuable (the harness sub-discriminant). A custom serializer ports
 * that two-level dispatch exactly; unknown kinds fall back to [UnknownSubagentListEntry].
 */
@Serializable(with = SubagentListEntrySerializer::class)
sealed class SubagentListEntry {
    /** The wire `kind` discriminant. */
    abstract val kind: String

    /** A healthy one-shot child (`kind: 'child'`, `mode: 'one-shot'`). */
    @Serializable
    data class ChildOneShot(
        @SerialName("id") val id: String,
        /** Whether the child Agent driver is running at the Host sampling boundary. */
        @SerialName("activity") val activity: String,
        /** Whether a direct descendant has durable `origin: 'subagent'`. */
        @SerialName("hasChildren") val hasChildren: Boolean,
        @SerialName("mode") val mode: String = "one-shot",
        @SerialName("label") val label: String? = null,
    ) : SubagentListEntry() {
        override val kind: String get() = "child"
    }

    /** A healthy continuable child (`kind: 'child'`, `mode: 'continuable'`). */
    @Serializable
    data class ChildContinuable(
        @SerialName("id") val id: String,
        @SerialName("activity") val activity: String,
        @SerialName("hasChildren") val hasChildren: Boolean,
        @SerialName("mode") val mode: String = "continuable",
        @SerialName("label") val label: String,
        /** Host-provided sibling-unique name; absent on older Hosts. */
        @SerialName("name") val name: String? = null,
    ) : SubagentListEntry() {
        override val kind: String get() = "child"
    }

    /** Presentation of a parent-owned `subagentCatalog` projection row. */
    data class Projected(val entry: SubagentCatalogProjectionEntry) : SubagentListEntry() {
        override val kind: String get() = "projection"
    }

    /** A durable row whose transcript cannot be classified by this runtime. */
    @Serializable
    data class Diagnostic(
        @SerialName("id") val id: String,
        @SerialName("reason") val reason: String,
    ) : SubagentListEntry() {
        override val kind: String get() = "diagnostic"
    }
}

/** A catalog row of an unknown `kind`; the complete raw row is preserved. */
data class UnknownSubagentListEntry(
    override val kind: String,
    val raw: JsonElement,
) : SubagentListEntry()

/** Custom two-level (kind → mode) serializer for [SubagentListEntry]. */
object SubagentListEntrySerializer : KSerializer<SubagentListEntry> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("SubagentListEntry") {
        element("kind", String.serializer().descriptor)
        element("id", String.serializer().descriptor, isOptional = true)
        element("mode", String.serializer().descriptor, isOptional = true)
        element("reason", String.serializer().descriptor, isOptional = true)
    }

    override fun serialize(encoder: Encoder, value: SubagentListEntry) {
        val json: JsonElement = when (value) {
            is SubagentListEntry.ChildOneShot ->
                encodeToJsonElement(SubagentListEntry.ChildOneShot.serializer(), value).withKind(value.kind)
            is SubagentListEntry.ChildContinuable ->
                encodeToJsonElement(SubagentListEntry.ChildContinuable.serializer(), value).withKind(value.kind)
            is SubagentListEntry.Projected ->
                encodeToJsonElement(SubagentCatalogProjectionEntry.serializer(), value.entry).withKind(value.kind)
            is SubagentListEntry.Diagnostic ->
                encodeToJsonElement(SubagentListEntry.Diagnostic.serializer(), value).withKind(value.kind)
            is UnknownSubagentListEntry -> value.raw
        }
        (encoder as JsonEncoder).encodeJsonElement(json)
    }

    override fun deserialize(decoder: Decoder): SubagentListEntry {
        val json = (decoder as JsonDecoder).decodeJsonElement().jsonObject
        val kind = json["kind"]?.jsonPrimitive?.contentOrNull ?: ""
        return when (kind) {
            "child" -> {
                val mode = json["mode"]?.jsonPrimitive?.contentOrNull
                if (mode == "continuable") {
                    decodeFromJsonElement(SubagentListEntry.ChildContinuable.serializer(), json)
                } else {
                    decodeFromJsonElement(SubagentListEntry.ChildOneShot.serializer(), json)
                }
            }
            "projection" -> SubagentListEntry.Projected(
                decodeFromJsonElement(SubagentCatalogProjectionEntry.serializer(), json),
            )
            "diagnostic" -> decodeFromJsonElement(SubagentListEntry.Diagnostic.serializer(), json)
            else -> UnknownSubagentListEntry(kind, json)
        }
    }
}

/**
 * Concrete serializers omit the computed [SubagentListEntry.kind]; restore it for the wire.
 * `mode` distinguishes child subtypes and survives because `WireJson` encodes defaults.
 */
private fun JsonElement.withKind(kind: String): JsonElement = JsonObject(
    linkedMapOf<String, JsonElement>().apply {
        putAll(this@withKind.jsonObject)
        put("kind", JsonPrimitive(kind))
    },
)

/** Parent-owned `session/projections.values.subagentCatalog` direct-child row. */
@Serializable
data class SubagentCatalogProjectionEntry(
    @SerialName("id") val id: String,
    @SerialName("createdAt") val createdAt: Long,
    /** `one-shot`, `continuable`, `unknown`, or `external` work without a readable child Session. */
    @SerialName("mode") val mode: String,
    @SerialName("label") val label: String? = null,
    /** Host-provided name unique among siblings; absent on older or historical records. */
    @SerialName("name") val name: String? = null,
)

/** Complete direct-child catalog plus the delivery-time parent availability hint. */
@Serializable
data class SubagentCatalog(
    @SerialName("entries") val entries: List<SubagentListEntry> = emptyList(),
    @SerialName("parentAvailable") val parentAvailable: Boolean,
)

/** Server-folded active-turn timing for one descriptor-backed subagent Session. */
@Serializable
data class SubagentTimingProjection(
    /** Milliseconds accumulated across completed turns after the child's own descriptor. */
    @SerialName("settledMs") val settledMs: Long = 0,
    /** Bounds of the currently open turn at this projection cut. */
    @SerialName("active") val active: ActiveTurn? = null,
    /** Whether the last closed turn completed normally; absent while active or before a turn. */
    @SerialName("lastTurnCompleted") val lastTurnCompleted: Boolean? = null,
    /** Epoch ms when the latest closed turn after the child's own descriptor ended (harness 0.3.0). */
    @SerialName("lastTurnEndedAt") val lastTurnEndedAt: Long? = null,
) {
    /** One Host-measured open turn interval in epoch milliseconds. */
    @Serializable
    data class ActiveTurn(
        @SerialName("since") val since: Long,
        @SerialName("through") val through: Long,
    )
}

/** Durable parent/child address that selects subagent transport in the client. */
@Serializable
data class SubagentAddress(
    @SerialName("parentSessionId") val parentSessionId: String,
    @SerialName("childSessionId") val childSessionId: String,
    /** 'one-shot' | 'continuable'. */
    @SerialName("mode") val mode: String,
)

/** Request payload of `subagent.list`. */
@Serializable
data class SubagentListRequest(
    @SerialName("parentSessionId") val parentSessionId: String,
)

/** Request payload of `subagents/prompt` (continuable children only). */
@Serializable
data class SubagentPromptRequest(
    /**
     * Identity of this one human message, minted by the sender before the call. Host-required.
     *
     * Carries the same `session-request-id` brand an ordinary session prompt does, so a child
     * message and a session message share one identity vocabulary.
     */
    @SerialName("requestId") val requestId: String,
    @SerialName("parentSessionId") val parentSessionId: String,
    @SerialName("childSessionId") val childSessionId: String,
    @SerialName("mode") val mode: String = "continuable",
    /** Queue for a later turn or steer the nearest running step. */
    @SerialName("delivery") val delivery: String,
    /**
     * Browser prompt parts, the same vocabulary `session/prompt` takes. Since harness 0.1.2-alpha.3
     * the host admits image parts before delivery; file parts are refused for a child
     * (`SUBAGENT_FILE_UNSUPPORTED`).
     */
    @SerialName("content") val content: List<PromptContentPart> = emptyList(),
    /** Optional browser zone sampled for this exact human prompt. */
    @SerialName("clientTimeZone") val clientTimeZone: String? = null,
)

/** Value of `subagent.prompt` (the inbox receipt). */
@Serializable
data class SubagentPromptValue(
    @SerialName("messageId") val messageId: String,
)

/** Request payload of `subagent.interrupt` (continuable children only). */
@Serializable
data class SubagentInterruptRequest(
    @SerialName("parentSessionId") val parentSessionId: String,
    @SerialName("childSessionId") val childSessionId: String,
    @SerialName("mode") val mode: String = "continuable",
)

/** Value of `subagent.interrupt`. */
@Serializable
data class SubagentInterruptValue(
    @SerialName("accepted") val accepted: Boolean = true,
)

/**
 * Request payload of `subagents/selectModelByUser` (harness 0.2.3).
 *
 * A child's model is not chosen through `session/selectModel`: the child belongs to its creator, so
 * the Host admits the choice only under the target Session's permission. An omitted effort clears
 * an explicit one and leaves the model's adapter default in place.
 */
@Serializable
data class SubagentSelectModelRequest(
    @SerialName("childSessionId") val childSessionId: String,
    @SerialName("provider") val provider: String,
    @SerialName("model") val model: String,
    @SerialName("reasoningEffort") val reasoningEffort: String? = null,
)

/** Value of `subagents/selectModelByUser`: the choice after the child's persistence barrier. */
@Serializable
data class SubagentSelectModelReceipt(
    @SerialName("selected") val selected: ModelSelection,
)
