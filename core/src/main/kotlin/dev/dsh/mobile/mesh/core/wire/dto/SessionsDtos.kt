package dev.dsh.mobile.mesh.core.wire.dto

import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.nullable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/**
 * Sessions-domain DTOs, ported from `packages/api/session-controller/src/types.ts`,
 * `packages/attachment/attachment/src/types.ts` and `packages/client/file-upload/src/types.ts`
 * (see [dev.dsh.mobile.mesh.core.DshCore.PROTOCOL_BASELINE]). Includes the request/response values of the `session` namespace methods
 * (list/search/create/rename/fork/selectModel/prompt/attachment/updateQueue/cancel), the
 * model-catalog shapes (including the 0.2.2 model badge), and the image and file attachment shapes.
 */

/** One Session list entry. */
@Serializable
data class SessionSummary(
    /** Whether this session currently owns a live Agent; false for older hosts omitting the field. */
    @SerialName("agentAvailable") val agentAvailable: Boolean = false,
    @SerialName("sessionId") val sessionId: String,
    /** The later of creation and the latest human-authored prompt (epoch ms). */
    @SerialName("updatedAt") val updatedAt: Long,
    /** Status of the attached agent; always false for cold (unattached) sessions. */
    @SerialName("running") val running: Boolean,
    /** Derived conversation-not-started bit: true while no turn has run. */
    @SerialName("blank") val blank: Boolean,
    /** fork/spawn lineage; absent for root sessions. */
    @SerialName("parentSessionId") val parentSessionId: String? = null,
    /**
     * Coarse durable origin used by navigation surfaces; never proves resumability.
     *
     * `"subagent"` for a delegated child, `"side"` for a side conversation (harness 0.2.3) and
     * `"rewind"` for a child that takes its history from an earlier cut of another Session
     * (harness 0.3.0). Upstream lists only the first two out, so a `"rewind"` row arrives through
     * `session/list` and is used like an ordinary Session; only `"subagent"` means the subagent
     * transcript routes apply, which is why callers compare against that literal instead of
     * testing for non-null.
     */
    @SerialName("origin") val origin: String? = null,
    /** Session working directory (header.cwd passthrough); absent when unrecorded. */
    @SerialName("cwd") val cwd: String? = null,
    /** Legacy row field; current Hosts publish the selected preset in projections.values.agentPreset. */
    @SerialName("agentPreset") val agentPreset: String? = null,
    /** Persistence format status on newer Hosts; absent on legacy Hosts. */
    @SerialName("formatStatus") val formatStatus: String? = null,
    /** Projection baseline for this row; absent when no value is available. */
    @SerialName("projections") val projections: SessionProjectionsBlock? = null,
)

/** The projection baseline block riding history tail pages and list rows. */
@Serializable
data class SessionProjectionsBlock(
    /** Sequence space; cached watermarks cannot be compared with live event sequence numbers. */
    @SerialName("kind") val kind: String = "cached",
    /** Seq of the last event the values reflect; -1 for an empty log. */
    @SerialName("asOfSeq") val asOfSeq: Int,
    /** Whole current value per registered projection key. */
    @SerialName("values") val values: Map<String, JsonElement> = emptyMap(),
) {
    /** Whether [asOfSeq] can be compared with event sequence numbers from a live follow. */
    val watermarkComparableToLive: Boolean get() = kind == "sequenced"
}

/** Request payload of `session/projections`. */
@Serializable
data class SessionProjectionsRequest(
    @SerialName("sessionId") val sessionId: String,
)

/** One non-activating projection read; null denotes a missing session. */
@Serializable
data class SessionProjectionsValue(
    @SerialName("asOfSeq") val asOfSeq: Int? = null,
    @SerialName("values") val values: Map<String, JsonElement> = emptyMap(),
    /** Old Hosts omit kind and return a sequenced baseline; new migration hints have no watermark. */
    @SerialName("kind") val kind: String = "sequenced",
) {
    /** Only a real Host sequence watermark may be merged with live event-derived projections. */
    val watermarkComparableToLive: Boolean get() = kind == "sequenced" && asOfSeq != null
}

/**
 * The `modelSelection` projection: what this session last used, and what it will use next.
 *
 * Harness 0.1.2 moved the per-session selection out of the model listing and into a durable
 * projection, because a catalog describes the host generation while a selection describes one
 * session. `next` is a chosen-but-not-yet-used selection; it clears once a request commits with
 * it, so the session's effective choice is `next` when present and `lastUsed` otherwise.
 */
@Serializable
data class ModelSelectionProjection(
    /** The selection the most recent request actually used; absent before the first turn. */
    @SerialName("lastUsed") val lastUsed: ModelSelection? = null,
    /** A selection chosen for the next request; absent when the last used one still stands. */
    @SerialName("next") val next: ModelSelection? = null,
)

/** Complete provider/model selection for one session. */
@Serializable
data class ModelSelection(
    /** Registered provider route. */
    @SerialName("provider") val provider: String,
    /** Provider-owned model id. */
    @SerialName("model") val model: String,
    /** Adapter-owned reasoning effort; absence preserves adapter/provider default behavior. */
    @SerialName("reasoningEffort") val reasoningEffort: String? = null,
)

/** One adapter-owned reasoning effort displayed for an exact model route. */
@Serializable
data class ModelReasoningEffort(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("description") val description: String? = null,
)

/** Selectable reasoning metadata for one exact model route. */
@Serializable
data class ModelReasoning(
    /** Efforts in adapter-preferred display order. */
    @SerialName("efforts") val efforts: List<ModelReasoningEffort> = emptyList(),
    /** Adapter-configured default; absence preserves the provider default. */
    @SerialName("defaultEffort") val defaultEffort: String? = null,
)

/**
 * Provider-authored label riding one catalog model (harness 0.2.2 `ModelCatalogModel.badge`).
 *
 * Display data only: catalog membership and the session's selection remain the Host's decision, so
 * this label must never filter, sort, rank, or gate a model. [tone] is deliberately a plain string
 * rather than an enum: the Host's tone vocabulary may grow, and a tone this build does not know
 * must still decode and render (at the least emphasis) instead of failing the whole catalog.
 */
@Serializable
data class ModelBadge(
    /** One literal for every reader, or translations keyed by lowercase language id. */
    @SerialName("text") val text: ModelBadgeText,
    /** Host emphasis token, one of [TONE_NEUTRAL], [TONE_INFO], [TONE_SUCCESS], [TONE_WARNING]. */
    @SerialName("tone") val tone: String = TONE_NEUTRAL,
) {
    companion object {
        /** Least emphasis; also the rendering of an unrecognized tone. */
        const val TONE_NEUTRAL = "neutral"
        const val TONE_INFO = "info"
        const val TONE_SUCCESS = "success"
        const val TONE_WARNING = "warning"
    }
}

/**
 * A badge's text as the Host publishes it: one literal, or translations keyed by lowercase
 * language id with a required English entry (the Host validates both before publishing).
 */
@Serializable(with = ModelBadgeTextSerializer::class)
sealed class ModelBadgeText {
    /** The same text for every reader. */
    data class Literal(val value: String) : ModelBadgeText()

    /** Translations keyed by lowercase language id; [resolve] falls back to the Host's `en`. */
    data class Translations(val values: Map<String, String>) : ModelBadgeText()

    /**
     * Resolve the text for a reader locale.
     * @param languageTags lowercase BCP 47 tags, most specific first (e.g. `zh-cn`, `zh`)
     * @returns the first matching translation, else the Host's English text, else null when
     *   nothing displayable was published (the caller then hides the label, not the model)
     */
    fun resolve(languageTags: List<String>): String? = when (this) {
        is Literal -> value.takeIf { it.isNotBlank() }
        is Translations -> {
            languageTags.firstNotNullOfOrNull { tag -> values[tag]?.takeIf { it.isNotBlank() } }
                ?: values["en"]?.takeIf { it.isNotBlank() }
        }
    }
}

/** Decode the Host's `string | Record<language, string>` badge text and encode the same shape. */
object ModelBadgeTextSerializer : KSerializer<ModelBadgeText> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("ModelBadgeText")

    override fun deserialize(decoder: Decoder): ModelBadgeText =
        parseModelBadgeText((decoder as JsonDecoder).decodeJsonElement())
            ?: throw SerializationException("unsupported model badge text shape")

    override fun serialize(encoder: Encoder, value: ModelBadgeText) {
        val json = when (value) {
            is ModelBadgeText.Literal -> JsonPrimitive(value.value)
            is ModelBadgeText.Translations -> JsonObject(value.values.mapValues { JsonPrimitive(it.value) })
        }
        (encoder as JsonEncoder).encodeJsonElement(json)
    }
}

/**
 * Decode an optional badge without letting one malformed or future payload take the catalog down.
 *
 * The model list is what the sheet exists to show; a badge this build cannot read reads as absent,
 * exactly like a Host that publishes none, so its model stays visible and selectable.
 */
object ModelBadgeOrNullSerializer : KSerializer<ModelBadge?> {
    private val delegate = ModelBadge.serializer().nullable

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: ModelBadge?) = delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): ModelBadge? {
        val jsonDecoder = decoder as? JsonDecoder ?: return delegate.deserialize(decoder)
        return runCatching {
            decodeFromJsonElement(ModelBadge.serializer(), jsonDecoder.decodeJsonElement())
        }.getOrNull()
    }
}

/** Lenient text decoder for optional localized labels (auxiliary task labels, harness 0.4.0-alpha.1). */
object ModelBadgeTextOrNullSerializer : KSerializer<ModelBadgeText?> {
    private val delegate = ModelBadgeText.serializer().nullable

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun serialize(encoder: Encoder, value: ModelBadgeText?) = delegate.serialize(encoder, value)

    override fun deserialize(decoder: Decoder): ModelBadgeText? {
        val jsonDecoder = decoder as? JsonDecoder ?: return delegate.deserialize(decoder)
        return runCatching {
            parseModelBadgeText(jsonDecoder.decodeJsonElement())
        }.getOrNull()
    }
}

/** Read one wire badge text, or null when the shape is not the Host's string-or-translations form. */
private fun parseModelBadgeText(element: JsonElement?): ModelBadgeText? = when (element) {
    is JsonPrimitive -> {
        // JsonNull is a primitive too; `isString` keeps numbers and booleans out.
        if (element.isString) element.content.takeIf { it.isNotBlank() }?.let(ModelBadgeText::Literal) else null
    }
    is JsonObject -> {
        val values = LinkedHashMap<String, String>()
        for ((language, value) in element) {
            val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return null
            if (text.isNotBlank()) values[language.lowercase()] = text
        }
        values.takeIf { it.isNotEmpty() }?.let(ModelBadgeText::Translations)
    }
    else -> null
}

/** One model displayed inside its provider group. */
@Serializable
data class ModelCatalogModel(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("description") val description: String? = null,
    @SerialName("reasoning") val reasoning: ModelReasoning? = null,
    /**
     * Provider-authored label shown beside the name; display data only. Absent on Hosts released
     * before harness 0.2.2 and whenever the published payload is unreadable.
     */
    @Serializable(with = ModelBadgeOrNullSerializer::class)
    @SerialName("badge") val badge: ModelBadge? = null,
)

/** One provider and the models it advertised successfully. */
@Serializable
data class ModelProviderGroup(
    /** Provider route id used for requests. */
    @SerialName("id") val id: String,
    /** Provider display name. */
    @SerialName("name") val name: String,
    /** Models in provider-preferred order. */
    @SerialName("models") val models: List<ModelCatalogModel> = emptyList(),
)

/** A provider whose asynchronous catalog lookup failed. */
@Serializable
data class ModelCatalogFailure(
    @SerialName("id") val id: String,
    @SerialName("name") val name: String,
    @SerialName("message") val message: String,
)

/**
 * One independent auxiliary task advertised by `models/catalog` (harness 0.4.0-alpha.1).
 *
 * [settingsNs] is the task's own preference row; [label] uses the same localized-text shape as
 * badges and is display-only. Older Hosts omit the whole `auxiliarySlots` list.
 */
@Serializable
data class AuxiliarySlotDescriptor(
    /** Loader row of the declaring plugin, or absent for a built-in page. */
    @SerialName("rowId") val rowId: String? = null,
    @SerialName("settingsNs") val settingsNs: String,
    /** Optional prebuilt privacy notice key: `history`, `fullAccess`, or `sessionLog`. */
    @SerialName("notice") val notice: String? = null,
    @SerialName("id") val id: String,
    @Serializable(with = ModelBadgeTextOrNullSerializer::class)
    @SerialName("label") val label: ModelBadgeText? = null,
    /** `primary` follows the conversation's model; `auxiliary` follows the shared default. */
    @SerialName("defaultModel") val defaultModel: String = "auxiliary",
    /** `lowest` uses the selected model's least effort; `inherit` follows the shared effort. */
    @SerialName("defaultEffort") val defaultEffort: String = "inherit",
)

/** Live preference value stored in one auxiliary task's settings row. */
@Serializable
data class AuxiliaryTaskPreference(
    /** `primary`, `auxiliary`, or a complete `{provider, model}` route; absent follows the task default. */
    @SerialName("model") val model: JsonElement? = null,
    /** Explicit effort override; absent uses the task's declared default effort policy. */
    @SerialName("reasoningEffort") val reasoningEffort: String? = null,
)

/** Automatic auxiliary selection previewed by `models/catalog` (harness 0.4.0-alpha.1). */
@Serializable(with = AuxiliaryAutomaticOrNullSerializer::class)
sealed class AuxiliaryAutomatic {
    /** The shared automatic choice resolves to this exact route. */
    @Serializable
    data class Route(
        @SerialName("provider") val provider: String,
        @SerialName("model") val model: String,
    ) : AuxiliaryAutomatic()

    /** No listed automatic candidate matched; requests fall back to the primary model. */
    data object Primary : AuxiliaryAutomatic()
}

/** Decode the catalog's string-or-route automatic preview; null means absent or undetermined. */
object AuxiliaryAutomaticOrNullSerializer : KSerializer<AuxiliaryAutomatic?> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("AuxiliaryAutomatic")

    override fun serialize(encoder: Encoder, value: AuxiliaryAutomatic?) {
        val json = when (value) {
            null -> JsonNull
            AuxiliaryAutomatic.Primary -> JsonPrimitive("primary")
            is AuxiliaryAutomatic.Route -> JsonObject(
                mapOf("provider" to JsonPrimitive(value.provider), "model" to JsonPrimitive(value.model)),
            )
        }
        (encoder as JsonEncoder).encodeJsonElement(json)
    }

    override fun deserialize(decoder: Decoder): AuxiliaryAutomatic? {
        val element = (decoder as? JsonDecoder)?.decodeJsonElement() ?: return null
        return when (element) {
            JsonNull -> null
            is JsonPrimitive -> if (element.isString && element.content == "primary") {
                AuxiliaryAutomatic.Primary
            } else {
                null
            }
            is JsonObject -> {
                val provider = (element["provider"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val model = (element["model"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                if (provider.isNullOrBlank() || model.isNullOrBlank()) {
                    null
                } else {
                    AuxiliaryAutomatic.Route(provider, model)
                }
            }
            else -> null
        }
    }
}

/** Detached model-directory snapshot for one session (`session.models` value). */
@Serializable
data class SessionModelsValue(
    /** Model selection for the session's next assembled step. */
    @SerialName("current") val current: ModelSelection,
    /** Whether an adapter currently serves `current.provider` (can this session start a turn). */
    @SerialName("routable") val routable: Boolean,
    /** Successfully loaded provider groups. */
    @SerialName("groups") val groups: List<ModelProviderGroup> = emptyList(),
    /** Provider-local failures; successful groups remain usable. */
    @SerialName("failures") val failures: List<ModelCatalogFailure> = emptyList(),
)

/**
 * Browser-submitted prompt content; the host promotes image bytes to durable references.
 *
 * A [File] part carries the opaque receipt a preceding upload on the same session returned
 * (harness 0.1.3; see `DshApiClient.uploadFileBinary`). The bytes never ride the prompt: the
 * host resolves the receipt back to the stored file and refuses one it did not mint for this
 * session, so a wire caller can never cite an attachment it did not upload.
 */
@Serializable
sealed class PromptContentPart {
    @Serializable
    @SerialName("text")
    data class Text(
        @SerialName("text") val text: String,
    ) : PromptContentPart()

    @Serializable
    @SerialName("image")
    data class Image(
        /** Raster image media type accepted by the version-one browser wire. */
        @SerialName("mediaType") val mediaType: String,
        /** Raw image bytes (base64) as submitted by the browser. */
        @SerialName("data") val data: String,
        @SerialName("name") val name: String? = null,
    ) : PromptContentPart()

    @Serializable
    @SerialName("file")
    data class File(
        @SerialName("receiptId") val receiptId: String,
    ) : PromptContentPart()
}

/** A client-requested mutation of one still-pending queue item. */
@Serializable
@kotlinx.serialization.json.JsonClassDiscriminator("kind")
sealed class QueueAction {
    @Serializable
    @SerialName("edit")
    data class Edit(
        @SerialName("content") val content: List<ContentBlock> = emptyList(),
    ) : QueueAction()

    @Serializable
    @SerialName("remove")
    class Remove : QueueAction()

    @Serializable
    @SerialName("steer")
    class Steer : QueueAction()
}

// ---- session.* request payloads ----

/** Request payload of `session.list` (cursor is a reserved seat, unimplemented in v1). */
@Serializable
data class SessionListRequest(
    @SerialName("cursor") val cursor: String? = null,
)

/** Request payload of `session.search`. */
@Serializable
data class SessionSearchRequest(
    @SerialName("query") val query: String,
)

/** One session-content search result. */
@Serializable
data class SessionSearchItem(
    @SerialName("sessionId") val sessionId: String,
    /** Plain-text excerpt around the strongest matching visible message. */
    @SerialName("snippet") val snippet: String,
)

/**
 * Request for a new conversation (at most one of workspaceId / cwd). On Harness 86a402200d,
 * `sessionId` only proposes a reusable blank session: the Host may return another ID.
 * Omit optional fields by default for older Hosts; never select a blank session from client state.
 */
@Serializable
data class SessionCreateRequest(
    @SerialName("workspaceId") val workspaceId: String? = null,
    @SerialName("cwd") val cwd: String? = null,
    @SerialName("sessionId") val sessionId: String? = null,
    @SerialName("agentPreset") val agentPreset: String? = null,
)

/** Request payload of `session.rename`. */
@Serializable
data class SessionRenameRequest(
    @SerialName("sessionId") val sessionId: String,
    @SerialName("title") val title: String,
)

/** Request payload of `session.fork` (atSeq anchors the completed-turn cut). */
@Serializable
data class SessionForkRequest(
    @SerialName("sessionId") val sessionId: String,
    @SerialName("atSeq") val atSeq: Int? = null,
    /** Optional newer-Host migration preflight; null preserves the Host default and legacy behavior. */
    @SerialName("allowMigration") val allowMigration: Boolean? = null,
)

/**
 * Historical note: harness 0.2.3–0.3.0-rc.1 accepted an optional `origin: "side"` on
 * `session/fork`. Harness 0.3.0-rc.2 removed it; side conversations are created by the separate
 * `sidechat` plugin's own Remote route and this client never sent the field.
 */

/** Request payload of `session.models`. */
@Serializable
data class SessionModelsRequest(
    @SerialName("sessionId") val sessionId: String,
)

/** Request payload of `session.selectModel`. */
@Serializable
data class SessionSelectModelRequest(
    @SerialName("sessionId") val sessionId: String,
    @SerialName("provider") val provider: String,
    @SerialName("model") val model: String,
    @SerialName("reasoningEffort") val reasoningEffort: String? = null,
)

/** Request payload of `session.prompt`. */
@Serializable
data class SessionPromptRequest(
    /**
     * Identity of this one human message, minted by the sender before the call. Host-required.
     *
     * The host persists it on the exact message the prompt is accepted as, which is what lets a
     * sender match its own optimistic echo to the message that came back. It is per *message*,
     * not per call: a resend of the same message keeps its id, and a new message never reuses one.
     */
    @SerialName("requestId") val requestId: String,
    @SerialName("sessionId") val sessionId: String,
    /** mode maps 1:1 — queue→send, steer→steer. */
    @SerialName("mode") val mode: String,
    @SerialName("content") val content: List<PromptContentPart> = emptyList(),
    /** Optional browser zone sampled for this exact human prompt. */
    @SerialName("clientTimeZone") val clientTimeZone: String? = null,
)

/** A raster size in pixels, as `ImageAttachmentRef.originalDimensions` carries it. */
@Serializable
data class ImageDimensions(
    @SerialName("width") val width: Int,
    @SerialName("height") val height: Int,
)

/**
 * Durable image reference returned from the authenticated session lookup.
 *
 * Since harness 0.1.1-rc.2 the host normalizes images on ingest, so [mediaType], [bytes],
 * [width] and [height] describe the *stored* image, which may be a re-encode of what the
 * client uploaded — and [attachmentId] is the digest of those normalized bytes, never of
 * the upload.
 */
@Serializable
data class ImageAttachmentRef(
    /** Opaque storage identifier; never a filesystem path or bearer URL. */
    @SerialName("attachmentId") val attachmentId: String,
    /** Media type verified from the stored bytes. */
    @SerialName("mediaType") val mediaType: String,
    /** Exact encoded byte length. */
    @SerialName("bytes") val bytes: Int,
    /** Intrinsic encoded width in pixels. */
    @SerialName("width") val width: Int,
    /** Intrinsic encoded height in pixels. */
    @SerialName("height") val height: Int,
    /** Optional display name stripped of local path information. */
    @SerialName("name") val name: String? = null,
    /** Pixel size of the upload before the host normalized it; absent when nothing was scaled. */
    @SerialName("originalDimensions") val originalDimensions: ImageDimensions? = null,
)

/**
 * Durable, serializable reference to one verbatim stored file (harness 0.1.3).
 *
 * Files are stored byte-for-byte with no normalization, unlike images; [attachmentId] is the
 * sha256 digest of exactly those bytes and [name] the sanitized display filename, which is also
 * the stored object's leaf name.
 */
@Serializable
data class FileAttachmentRef(
    /** Opaque content-addressed storage identifier; never a filesystem path or bearer URL. */
    @SerialName("attachmentId") val attachmentId: String,
    @SerialName("name") val name: String,
    /** Exact byte length. */
    @SerialName("bytes") val bytes: Long,
)

/**
 * Durable receipt for one staged file upload — the value of both upload routes.
 *
 * [receiptId] is a per-upload authority accepted only inside the session it was minted for, and
 * only until the prompt that cites it is observed; a receipt is spent by one message.
 */
@Serializable
data class FileUploadValue(
    @SerialName("receiptId") val receiptId: String,
    @SerialName("file") val file: FileAttachmentRef,
)

/** The `fileUploads/upload` Remote's request: canonical base64 of the exact file bytes. */
@Serializable
data class EncodedFileUploadRequest(
    @SerialName("data") val data: String,
    /** Optional display name; the host sanitizes it into the stored leaf name. */
    @SerialName("name") val name: String? = null,
)

/**
 * Request payload of `session.attachment`.
 *
 * Harness 0.2.2 replaced the bare storage identity with the complete image reference, and
 * Hosts on both sides of that change discard request fields they do not declare: older Hosts
 * read [attachmentId] and drop [attachment], current Hosts read [attachment] and drop
 * [attachmentId]. Sending both therefore serves either generation without a capability probe,
 * which matters because this route has no other read-only way to identify its shape.
 */
@Serializable
data class SessionAttachmentRequest(
    @SerialName("sessionId") val sessionId: String,
    /** Opaque storage identity; required by hosts released before 0.2.2. */
    @SerialName("attachmentId") val attachmentId: String,
    /** Complete durable reference; required by 0.2.2 and later hosts. */
    @SerialName("attachment") val attachment: ImageAttachmentRef,
)

/** Request payload of `session.updateQueue`. */
@Serializable
data class SessionUpdateQueueRequest(
    @SerialName("sessionId") val sessionId: String,
    @SerialName("itemId") val itemId: String,
    @SerialName("action") val action: QueueAction,
)

/** Request payload of `session.resumeQueue` (harness 0.4.0-alpha.1). */
@Serializable
data class SessionResumeQueueRequest(
    @SerialName("sessionId") val sessionId: String,
)

/** Request payload of `session.cancel`. */
@Serializable
data class SessionCancelRequest(
    @SerialName("sessionId") val sessionId: String,
)

// ---- session.* response values ----

/** Value of `session.list`. */
@Serializable
data class SessionListValue(
    @SerialName("items") val items: List<SessionSummary> = emptyList(),
)

/** Value of `session.search`. */
@Serializable
data class SessionSearchValue(
    @SerialName("items") val items: List<SessionSearchItem> = emptyList(),
    @SerialName("hasMore") val hasMore: Boolean,
)

/** Host-selected identity of the created or reused Session; it may differ from the requested ID. */
@Serializable
data class SessionCreateValue(
    @SerialName("sessionId") val sessionId: String,
    @SerialName("agentPreset") val agentPreset: String? = null,
)

/** Value of `session.rename` (the normalized accepted title and its event seq). */
@Serializable
data class SessionRenameValue(
    @SerialName("title") val title: String,
    @SerialName("seq") val seq: Int,
)

/** Value of `session.fork` (the child session id). */
@Serializable
data class SessionForkValue(
    @SerialName("sessionId") val sessionId: String,
)

/** Value of `session.selectModel`. */
@Serializable
data class SessionSelectModelValue(
    @SerialName("selected") val selected: ModelSelection,
)

/**
 * The command slot the `session.prompt` schema still declares.
 *
 * Dead on arrival: the host's prompt handler never inspects the content for a leading slash and
 * therefore never fills this in. Commands are executed through the `commands/execute` remote (see
 * `docs/PROTOCOL.md`). Kept only so the schema still decodes if a host ever populates it.
 */
@Serializable
data class PromptCommand(
    @SerialName("kind") val kind: String = "success",
    @SerialName("text") val text: String? = null,
)

/** Value of `session.prompt`. [command] is always absent in practice — see [PromptCommand]. */
@Serializable
data class SessionPromptValue(
    @SerialName("accepted") val accepted: Boolean = true,
    @SerialName("command") val command: PromptCommand? = null,
)

/** Value of `session.attachment`. */
@Serializable
data class SessionAttachmentValue(
    @SerialName("attachment") val attachment: ImageAttachmentRef,
    /** Raw image bytes (base64). */
    @SerialName("data") val data: String,
)

/** Value of `session.updateQueue`. */
@Serializable
data class SessionUpdateQueueValue(
    @SerialName("accepted") val accepted: Boolean = true,
)

/** Value of `session.resumeQueue` (harness 0.4.0-alpha.1). */
@Serializable
data class SessionResumeQueueValue(
    @SerialName("accepted") val accepted: Boolean = true,
)

/** Value of `session.cancel`. */
@Serializable
data class SessionCancelValue(
    @SerialName("accepted") val accepted: Boolean = true,
)

/**
 * Value of `models/catalog`, and of its legacy spelling `session/modelCatalog` — every currently
 * routable model for a host generation.
 *
 * Replaces both `session.models` and `llm.models`. It is not session-specific despite having
 * lived in the session namespace through harness 0.2.2: the catalog belongs to the host
 * generation, and a per-session current selection is read from that session's projections
 * instead. Harness 0.2.3 moved the route to the `models` namespace without changing this shape.
 */
@Serializable
data class ModelCatalog(
    /** The deployment default applied when a new agent names no model. */
    @SerialName("default") val default: ModelSelection,
    /** Provider routes currently able to serve a request, including those with empty catalogs. */
    @SerialName("routableProviders") val routableProviders: List<String> = emptyList(),
    @SerialName("groups") val groups: List<ModelProviderGroup> = emptyList(),
    /** Providers whose catalog lookup failed; isolated so one bad route does not empty the list. */
    @SerialName("failures") val failures: List<ModelCatalogFailure> = emptyList(),
    /**
     * Active auxiliary tasks when the Host composes its auxiliary-model service (0.4.0-alpha.1).
     * Null on older Hosts and deployments without that service; an empty list is a valid answer.
     */
    @SerialName("auxiliarySlots") val auxiliarySlots: List<AuxiliarySlotDescriptor>? = null,
    /**
     * Preview of Automatic selection: an exact route, `primary` for fallback, or null when the
     * Host could not determine it (including when the field is absent on older Hosts).
     */
    @Serializable(with = AuxiliaryAutomaticOrNullSerializer::class)
    @SerialName("auxiliaryAutomatic") val auxiliaryAutomatic: AuxiliaryAutomatic? = null,
)
