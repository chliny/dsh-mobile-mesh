package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.Serializable

/** Host-owned preparation state of one speech recognition provider. */
@Serializable
data class SpeechPreparationState(
    val phase: String,
    val reason: String? = null,
    val message: String? = null,
)

/** One recognition provider and its current resource readiness. */
@Serializable
data class SpeechProviderView(
    val id: String,
    val name: String,
    val location: String = "host-local",
    val languages: List<String> = emptyList(),
    val preparation: SpeechPreparationState? = null,
)

/** Persisted recognition provider mode and language preference. */
@Serializable
data class SpeechSelection(
    val mode: String = "auto",
    val providerId: String? = null,
    val language: String = "auto",
)

/** The complete speech recognition readiness snapshot from `speech/follow`. */
@Serializable
data class SpeechCatalog(
    val providers: List<SpeechProviderView> = emptyList(),
    val selection: SpeechSelection? = null,
)

/** Voices and audio rate of the configured read-aloud provider. */
@Serializable
data class SynthesisFacts(
    val voices: List<String> = emptyList(),
    val voice: String? = null,
)

/** Whether read-aloud can start and which voices it offers. */
@Serializable
data class ReadAloudStatus(
    val state: String = "unavailable",
    val synthesis: SynthesisFacts? = null,
)

/** Accepted reasoning translation preferences. */
@Serializable
data class CotTranslationPreferences(
    val provider: String? = null,
    val targetLanguage: String? = null,
)

/** Provider eligibility and accepted preferences from `cotTranslation/limits`. */
@Serializable
data class CotTranslationSnapshot(
    val preferences: CotTranslationPreferences? = null,
    val availableProviders: List<String> = emptyList(),
)
