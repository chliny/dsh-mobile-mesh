package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Agent-preset DTOs, ported from `packages/host/apiproxy/src/api/agent-presets.schema.ts` and
 * `packages/host/apiproxy/src/api/agent-presets.ts` (v0.1.1-rc.2). Current registry rosters
 * omit legacy `trust`, `authorable`, and `hasDocument`; absent values remain explicitly unknown.
 */

/** Trust tier of an agent preset. */
@Serializable
enum class AgentPresetTrust {
    @SerialName("system")
    SYSTEM,

    @SerialName("user")
    USER,

    /** Current Registry API no longer transmits preset trust. */
    @SerialName("unknown")
    UNKNOWN,
}

/** AgentPresetEntry row of `agentPreset.list`. */
@Serializable
data class AgentPresetEntry(
    @SerialName("id") val id: String,
    @SerialName("trust") val trust: AgentPresetTrust? = null,
    @SerialName("isDefault") val isDefault: Boolean,
    @SerialName("name") val name: String? = null,
    @SerialName("description") val description: String? = null,
    /** Present when the preset is known but its composition cannot be mounted. */
    @SerialName("broken") val broken: String? = null,
)

/** Value of `agentPreset.list`. */
@Serializable
data class AgentPresetListValue(
    @SerialName("presets") val presets: List<AgentPresetEntry> = emptyList(),
    @SerialName("authorable") val authorable: Boolean = false,
    @SerialName("hasDocument") val hasDocument: Boolean = false,
)

/** Request payload of `agentPreset.select`. */
@Serializable
data class AgentPresetSelectRequest(
    @SerialName("sessionId") val sessionId: String,
    @SerialName("agentPreset") val agentPreset: String,
)

/** Value of `agentPreset.select`. */
@Serializable
data class AgentPresetSelectValue(
    @SerialName("agentPreset") val agentPreset: String,
)

/** Request payload of `agentPreset.read`. */
@Serializable
data class AgentPresetReadRequest(
    @SerialName("agentPreset") val agentPreset: String,
)

/** Value of `agentPreset.read`. */
@Serializable
data class AgentPresetReadValue(
    @SerialName("agentPreset") val agentPreset: String,
    @SerialName("trust") val trust: AgentPresetTrust? = null,
    @SerialName("content") val content: String,
    @SerialName("name") val name: String? = null,
    @SerialName("description") val description: String? = null,
)

/** Request payload of `agentPreset.copy`. */
@Serializable
data class AgentPresetCopyRequest(
    @SerialName("from") val from: String,
    @SerialName("agentPreset") val agentPreset: String,
    @SerialName("name") val name: String? = null,
)

/** Value of `agentPreset.copy`. */
@Serializable
data class AgentPresetCopyValue(
    @SerialName("agentPreset") val agentPreset: String,
)

/** Request payload of `agentPreset.openDocument`. */
@Serializable
data class AgentPresetOpenDocumentRequest(
    @SerialName("agentPreset") val agentPreset: String,
)

/**
 * Value of `agentPreset.openDocument`: `{opened: true}` when the document opened,
 * `{opened: false, path}` when the deployment cannot open it (the path names the document).
 */
@Serializable
data class AgentPresetOpenDocumentValue(
    @SerialName("opened") val opened: Boolean,
    @SerialName("path") val path: String? = null,
)

/** Request payload of `agentPreset.remove`. */
@Serializable
data class AgentPresetRemoveRequest(
    @SerialName("agentPreset") val agentPreset: String,
)

/** Value of `agentPreset.remove` (empty object). */
@Serializable
class AgentPresetRemoveValue

/** Value of `agentPresets/read`: one preset's stored composition. */
@Serializable
data class AgentPresetDocument(
    /** The preset the composition belongs to. */
    @SerialName("agentPreset") val agentPreset: String,
    /** Trust of the root this preset was discovered under. */
    @SerialName("trust") val trust: AgentPresetTrust? = null,
    /** The composition exactly as stored. */
    @SerialName("content") val content: String,
    /** Display name the preset published. */
    @SerialName("name") val name: String? = null,
    /** One sentence on what this preset is for. */
    @SerialName("description") val description: String? = null,
)

/** Value of `agentPresets/label` (harness 0.4.0-alpha.1), or null without a recorded preset. */
@Serializable
data class AgentPresetLabel(
    @SerialName("id") val id: String = "",
    @SerialName("name") val name: String? = null,
    @SerialName("description") val description: String? = null,
)
