package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * Connector account views over the `connectorAccounts` Remote, ported from
 * `packages/client/ui-connector-account/src/types.ts` (upstream baseline `dsh-v0.3.0-rc.3`).
 *
 * The registry is shipped in the default Web composition; an older Host without the plugin answers
 * `gateway/invocation-unavailable`, and its account section is hidden. Every display string is a
 * Host-provided [LocalizedText]; the app picks the device language and never derives account state.
 */
@Serializable(with = LocalizedTextSerializer::class)
data class LocalizedText(
    /** The English (or single-language) text the Host supplied. */
    val text: String = "",
    /** All supplied translations, keyed by lowercase language tag. */
    val translations: Map<String, String> = emptyMap(),
) {
    /**
     * Resolve this text for a language tag such as `zh-CN`: exact tag, then its language, then
     * English, then any supplied value. The Host always includes `en` in a map.
     */
    fun resolve(languageTag: String): String {
        val wanted = languageTag.trim().lowercase()
        if (wanted.isNotEmpty()) {
            translations[wanted]?.takeIf { it.isNotBlank() }?.let { return it }
            val language = wanted.substringBefore('-')
            if (language != wanted) translations[language]?.takeIf { it.isNotBlank() }?.let { return it }
            // A device language may be broader than the Host's key: `zh` finds `zh-CN`.
            translations.entries.firstOrNull { (key, value) ->
                key.substringBefore('-') == language && value.isNotBlank()
            }?.let { return it.value }
        }
        translations["en"]?.takeIf { it.isNotBlank() }?.let { return it }
        return text.ifBlank { translations.values.firstOrNull { it.isNotBlank() }.orEmpty() }
    }
}

/** The Host's text is a bare string or `{ en, ...translations }`; both decode to one value. */
object LocalizedTextSerializer : KSerializer<LocalizedText> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("LocalizedText")

    override fun serialize(encoder: Encoder, value: LocalizedText) {
        val json: JsonElement = if (value.translations.isEmpty()) {
            JsonPrimitive(value.text)
        } else {
            JsonObject(value.translations.mapValues { (_, text) -> JsonPrimitive(text) })
        }
        (encoder as JsonEncoder).encodeJsonElement(json)
    }

    override fun deserialize(decoder: Decoder): LocalizedText {
        val json = (decoder as JsonDecoder).decodeJsonElement()
        return when (json) {
            is JsonPrimitive -> LocalizedText(text = json.contentOrNull.orEmpty())
            is JsonObject -> {
                val translations = json.mapNotNull { (key, value) ->
                    (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.let { key.lowercase() to it }
                }.toMap()
                LocalizedText(text = translations["en"].orEmpty(), translations = translations)
            }
            else -> LocalizedText()
        }
    }
}

/** What one account button does: start a named operation, cancel the running one, or open its authorization page. */
@Serializable
data class ConnectorAccountCommand(
    /** `start`, `cancel`, or `open`. */
    @SerialName("kind") val kind: String,
    /** The operation kind a `start` command names. */
    @SerialName("operation") val operation: String? = null,
)

/** The question one button asks before it runs. */
@Serializable
data class ConnectorAccountConfirmation(
    @SerialName("title") val title: LocalizedText = LocalizedText(),
    @SerialName("body") val body: LocalizedText = LocalizedText(),
    @SerialName("label") val label: LocalizedText = LocalizedText(),
)

/** One button in the account section. */
@Serializable
data class ConnectorAccountButton(
    @SerialName("label") val label: LocalizedText = LocalizedText(),
    @SerialName("command") val command: ConnectorAccountCommand = ConnectorAccountCommand("cancel"),
    /** `primary` or `ghost`; absent defaults to an outline button. */
    @SerialName("variant") val variant: String? = null,
    /** Present for an action that changes the account outside DSH, such as signing out. */
    @SerialName("confirm") val confirm: ConnectorAccountConfirmation? = null,
)

/** One extra row under the status line, such as the linked app, with an optional button. */
@Serializable
data class ConnectorAccountNote(
    @SerialName("text") val text: LocalizedText = LocalizedText(),
    @SerialName("button") val button: ConnectorAccountButton? = null,
)

/** A failed operation as the section reports it. */
@Serializable
data class ConnectorAccountFailure(
    @SerialName("text") val text: LocalizedText = LocalizedText(),
    /** Untranslated diagnostic items shown after the guidance in order. */
    @SerialName("details") val details: List<String> = emptyList(),
)

/** What the activation prompt shows after the bundle is switched on while the account is disconnected. */
@Serializable
data class ConnectorAccountActivation(
    @SerialName("title") val title: LocalizedText = LocalizedText(),
    @SerialName("body") val body: LocalizedText = LocalizedText(),
    @SerialName("connect") val connect: LocalizedText = LocalizedText(),
)

/** The section's fixed text that names the service or uses its wording. */
@Serializable
data class ConnectorAccountCopy(
    @SerialName("title") val title: LocalizedText = LocalizedText(),
    @SerialName("hint") val hint: LocalizedText = LocalizedText(),
    @SerialName("activation") val activation: ConnectorAccountActivation = ConnectorAccountActivation(),
)

/** What the account section shows for the current view. */
@Serializable
data class ConnectorAccountDisplay(
    /** `checking`, `connecting`, `connected`, `disconnected`, or `unavailable`. */
    @SerialName("phase") val phase: String = "",
    @SerialName("status") val status: LocalizedText = LocalizedText(),
    /** The tag beside the bundle title; absent while nothing is settled. */
    @SerialName("badge") val badge: LocalizedText? = null,
    @SerialName("buttons") val buttons: List<ConnectorAccountButton> = emptyList(),
    /** What Connect in the activation prompt starts after opening the bundle page. */
    @SerialName("connect") val connect: ConnectorAccountCommand? = null,
    @SerialName("detail") val detail: LocalizedText? = null,
    @SerialName("notes") val notes: List<ConnectorAccountNote> = emptyList(),
    @SerialName("failure") val failure: ConnectorAccountFailure? = null,
)

/** The operation in progress, which only the browser that started it follows. */
@Serializable
data class ConnectorAccountOperation(
    @SerialName("id") val id: String,
    /** The page this operation waits on, while it waits for the person to authorize. */
    @SerialName("authorizationUrl") val authorizationUrl: String? = null,
)

/** The most recent finished operation, with the registrant's text when it succeeded. */
@Serializable
data class ConnectorAccountResult(
    @SerialName("id") val id: String,
    @SerialName("notice") val notice: LocalizedText? = null,
)

/** One registered account as the Plugins page receives it. */
@Serializable
data class ConnectorAccountEntry(
    /** The registrant's stable account key, which the page passes back to start and cancel operations. */
    @SerialName("key") val key: String = "",
    /** npm package whose bundle page carries the section and tag; absent for an account no bundle owns. */
    @SerialName("packageName") val packageName: String? = null,
    @SerialName("copy") val copy: ConnectorAccountCopy = ConnectorAccountCopy(),
    @SerialName("display") val display: ConnectorAccountDisplay = ConnectorAccountDisplay(),
    @SerialName("operation") val operation: ConnectorAccountOperation? = null,
    @SerialName("result") val result: ConnectorAccountResult? = null,
)

/** One `connectorAccounts/watch` frame: every registered account as each change publishes it. */
@Serializable
data class ConnectorAccountsView(
    @SerialName("accounts") val accounts: List<ConnectorAccountEntry> = emptyList(),
)
