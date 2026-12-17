package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

/**
 * Custom MCP server management over the `connectors` Remote, ported from
 * `packages/experimental/client-ui-connectors/src/types.ts` (upstream baseline `dsh-v0.3.0-rc.3`).
 *
 * The service lives in the experimental `@deepseek-ai/dsh-client-ui-connectors` bundle, so older
 * Hosts or profiles that leave that bundle off answer the stream with
 * `gateway/invocation-unavailable`; callers treat only that structured missing-route evidence as
 * "hide the feature". Every change names the list `revision` it was made on and can be refused
 * with `connectors/conflict { server }` (the rows changed) or `connectors/refused { server }`.
 */

/** One header or environment row; a secret row keeps its stored reference until a new value replaces it. */
@Serializable
data class ConnectorsDraftRow(
    @SerialName("key") val key: String = "",
    /** Raw value for a plain row; empty for a secret row, whose reference is [ref]. */
    @SerialName("value") val value: String = "",
    @SerialName("secret") val secret: Boolean = false,
    /** Credential reference retained for a secret row; absent when the row has no stored secret. */
    @SerialName("ref") val ref: String? = null,
)

/**
 * Every field the server form edits. `saveServer` writes the row, stores the secret values entered
 * in the form, then deletes the secrets the row stopped using; a refused step stores nothing.
 */
@Serializable
data class ConnectorsServerDraft(
    @SerialName("name") val name: String = "",
    /** `streamable-http` or `stdio`. */
    @SerialName("transport") val transport: String = "streamable-http",
    @SerialName("url") val url: String = "",
    @SerialName("headers") val headers: List<ConnectorsDraftRow> = emptyList(),
    @SerialName("command") val command: String = "",
    @SerialName("args") val args: List<String> = emptyList(),
    @SerialName("env") val env: List<ConnectorsDraftRow> = emptyList(),
    @SerialName("cwd") val cwd: String = "",
    /** `none`, `token`, or `oauth`. */
    @SerialName("auth") val auth: String = "none",
    /** Newly entered bearer token; never echoed back by the Host. */
    @SerialName("token") val token: String = "",
    /** Stored bearer-token reference; omitted when none is kept. */
    @SerialName("tokenRef") val tokenRef: String? = null,
    @SerialName("clientId") val clientId: String = "",
    @SerialName("scope") val scope: String = "",
)

/**
 * One MCP server row of the profile's composition. A `failed` row is switched on but does not run;
 * `inherited` marks a row a layer other than the profile patch adds, which can be edited and
 * switched but not removed.
 */
@Serializable
data class ConnectorsCustomServer(
    @SerialName("id") val id: String,
    /** The server name, or the row id when the row's config carries no `serverName` string. */
    @SerialName("name") val name: String = "",
    /** `on`, `off`, or `failed`. */
    @SerialName("state") val state: String = "off",
    /** The row's failure text while `state` is `failed`. */
    @SerialName("error") val error: String? = null,
    /**
     * The row's config, or null when the form cannot edit it (no `serverName`, an unknown transport,
     * or a `!!js` expression).
     */
    @SerialName("raw") val raw: JsonElement? = null,
    @SerialName("inherited") val inherited: Boolean = false,
)

/**
 * One `connectors/watchServers` frame: the profile cannot hold custom servers (`available=false`),
 * or the listed rows with the revision a change must name.
 */
@Serializable
data class ConnectorsCustomServersList(
    @SerialName("available") val available: Boolean = false,
    @SerialName("revision") val revision: String? = null,
    @SerialName("servers") val servers: List<ConnectorsCustomServer> = emptyList(),
)

/** Why a server found in another tool's configuration cannot be imported. */
@Serializable
data class ConnectorsImportBlock(
    /** `app-entry`, `template`, `directory`, `transport`, `environment`, `entry`, `name-taken`, or `draft`. */
    @SerialName("kind") val kind: String,
    /** The unsupported transport, environment id, configuration field, or holder name. */
    @SerialName("detail") val detail: String? = null,
    /** The form-level problems when `kind` is `draft`. */
    @SerialName("problems") val problems: List<String> = emptyList(),
)

/** One server another tool's user-level configuration holds, as the import preview lists it. */
@Serializable
data class ConnectorsImportItem(
    @SerialName("id") val id: String,
    /** Keyed digest of what the import would write; an import request repeats it. */
    @SerialName("digest") val digest: String,
    @SerialName("name") val name: String = "",
    /** Project directory of a Claude Code local-scope server. */
    @SerialName("project") val project: String? = null,
    @SerialName("command") val command: String? = null,
    @SerialName("disabled") val disabled: Boolean = false,
    @SerialName("blocked") val blocked: ConnectorsImportBlock? = null,
)

/**
 * One source file of an import scan: `missing`, `unreadable` with a `reason` (`access` or `syntax`),
 * or `read` with the importable `servers` and the count of servers a row already holds (`held`).
 */
@Serializable
data class ConnectorsImportSource(
    /** `codex`, `claude-code`, `kimi-code`, or `zcode`. */
    @SerialName("kind") val kind: String,
    @SerialName("path") val path: String = "",
    @SerialName("state") val state: String = "missing",
    @SerialName("reason") val reason: String? = null,
    @SerialName("servers") val servers: List<ConnectorsImportItem> = emptyList(),
    @SerialName("held") val held: Int = 0,
)

/** One previewed item to import, with the digest its preview gave it. */
@Serializable
data class ConnectorsImportPick(
    @SerialName("id") val id: String,
    @SerialName("digest") val digest: String,
)

/** What became of one picked item: `imported`, `skipped`, or `failed` with the refusal message. */
@Serializable
data class ConnectorsImportResult(
    @SerialName("id") val id: String,
    @SerialName("status") val status: String,
    @SerialName("message") val message: String? = null,
)

/** Server-reported identity of one MCP server, when its `initialize` captured one. */
@Serializable
data class McpProbeServerInfo(
    @SerialName("name") val name: String = "",
    @SerialName("version") val version: String = "",
)

/**
 * Outcome of `mcpManager/probe`: success (`ok=true`) with the advertised tools, or a failure
 * attributed to the `connect` or `list` stage; both carry the independent cleanup result.
 */
@Serializable
data class McpProbeResult(
    @SerialName("ok") val ok: Boolean = false,
    @SerialName("stage") val stage: String? = null,
    @SerialName("message") val message: String? = null,
    @SerialName("toolNames") val toolNames: List<String> = emptyList(),
    @SerialName("truncated") val truncated: Boolean = false,
    @SerialName("durationMs") val durationMs: Long? = null,
    @SerialName("serverInfo") val serverInfo: McpProbeServerInfo? = null,
    /** Transport closure is confirmed, or no transport was created. */
    @SerialName("closeConfirmed") val closeConfirmed: Boolean? = null,
    /** Cleanup failed or exceeded its budget, including after confirmed transport closure. */
    @SerialName("cleanupError") val cleanupError: String? = null,
)
