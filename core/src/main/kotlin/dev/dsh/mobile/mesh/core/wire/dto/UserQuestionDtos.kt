@file:OptIn(kotlinx.serialization.InternalSerializationApi::class)

package dev.dsh.mobile.mesh.core.wire.dto

import dev.dsh.mobile.mesh.core.wire.decodeFromJsonElement
import dev.dsh.mobile.mesh.core.wire.encodeToJsonElement
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.descriptors.buildSerialDescriptor
import kotlinx.serialization.descriptors.element
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject

/** Host-computed remaining duration from one `userQuestions/attachWait` stream item. */
@Serializable
data class UserQuestionWaitRemaining(
    @SerialName("remainingMs") val remainingMs: Long,
)

/** One timed call still answerable according to the host's `userQuestions` projection. */
@Serializable
data class PendingUserQuestion(
    @SerialName("callId") val callId: String,
    @SerialName("questions") val questions: List<AskUserQuestionItem>,
    /** `open` while the tool call can return an answer; `continued` after its foreground window. */
    @SerialName("state") val state: String,
)

/** One timed call settled with its recorded answer batch, in settlement order. */
@Serializable
data class SettledUserQuestion(
    @SerialName("callId") val callId: String,
    @SerialName("answers") val answers: List<AskUserQuestionAnswerItem>,
)

/** Read-only host projection; legacy blocking calls appear in neither list. */
@Serializable
data class UserQuestionsProjectionView(
    @SerialName("active") val active: List<PendingUserQuestion> = emptyList(),
    @SerialName("settled") val settled: List<SettledUserQuestion> = emptyList(),
)

/** Decode this registered projection from a baseline; absence means the host did not publish it. */
fun SessionProjectionsBlock.userQuestionsView(): UserQuestionsProjectionView? =
    values["userQuestions"]?.let { decodeFromJsonElement(UserQuestionsProjectionView.serializer(), it) }

/** Decode the same registered projection from the non-activating `session/projections` read. */
fun SessionProjectionsValue.userQuestionsView(): UserQuestionsProjectionView? =
    values["userQuestions"]?.let { decodeFromJsonElement(UserQuestionsProjectionView.serializer(), it) }

/**
 * Host handle of one blocking question deadline, carried as `timeout` on a forwarded
 * `user-questions/request` (harness 0.3.0-rc.2). The Host owns the timer; the client only
 * observes it through `userQuestions/watchTimeout` and may disable it with
 * `userQuestions/holdTimeout`.
 */
@Serializable
data class AskUserQuestionTimeout(
    @SerialName("id") val id: String,
)

/**
 * One item from `userQuestions/watchTimeout`: the Host's remaining deadline, or confirmation that
 * expiry was permanently disabled. A blocking question settles at expiry on the Host, so the
 * client never rejects one itself.
 */
@Serializable(with = UserQuestionTimeoutEventSerializer::class)
sealed class UserQuestionTimeoutEvent {
    /** Milliseconds left on the Host's deadline; sent once when the observation starts. */
    @Serializable
    data class Remaining(@SerialName("remainingMs") val remainingMs: Long) : UserQuestionTimeoutEvent()

    /** The deadline was permanently disabled (a `userQuestions/holdTimeout`), so no expiry follows. */
    @Serializable
    data class Held(@SerialName("held") val held: Boolean) : UserQuestionTimeoutEvent()
}

/** The two shapes share no key: presence of `remainingMs` selects the countdown, else the hold. */
object UserQuestionTimeoutEventSerializer : KSerializer<UserQuestionTimeoutEvent> {
    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("UserQuestionTimeoutEvent") {
        element("remainingMs", buildSerialDescriptor("kotlin.Long", PrimitiveKind.LONG))
    }

    override fun serialize(encoder: Encoder, value: UserQuestionTimeoutEvent) {
        val json: JsonElement = when (value) {
            is UserQuestionTimeoutEvent.Remaining ->
                encodeToJsonElement(UserQuestionTimeoutEvent.Remaining.serializer(), value)
            is UserQuestionTimeoutEvent.Held ->
                encodeToJsonElement(UserQuestionTimeoutEvent.Held.serializer(), value)
        }
        (encoder as JsonEncoder).encodeJsonElement(json)
    }

    override fun deserialize(decoder: Decoder): UserQuestionTimeoutEvent {
        val json = (decoder as JsonDecoder).decodeJsonElement().jsonObject
        return if ("remainingMs" in json) {
            decodeFromJsonElement(UserQuestionTimeoutEvent.Remaining.serializer(), json)
        } else {
            decodeFromJsonElement(UserQuestionTimeoutEvent.Held.serializer(), json)
        }
    }
}
