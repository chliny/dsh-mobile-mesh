package dev.dsh.mobile.mesh.ui.screens.settings

import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsCustomServer
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsDraftRow
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsServerDraft
import java.net.URI
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** One official connector bundle, matching the Web Connectors tab's list and display order. */
internal data class OfficialConnector(val id: String, val packageName: String)

/**
 * The official connectors the Web Connectors tab offers (`client-ui-connectors/src/client/connectors.ts`).
 * The list lives in the Web client, not on the Host, so the app keeps the same mapping in sync.
 */
internal val OFFICIAL_CONNECTORS: List<OfficialConnector> = listOf(
    OfficialConnector("feishu", "@deepseek-ai/dsh-feishu"),
    OfficialConnector("wecom", "@deepseek-ai/dsh-wecom"),
    OfficialConnector("dingtalk", "@deepseek-ai/dsh-dingtalk"),
    OfficialConnector("tencent-meeting", "@deepseek-ai/dsh-tencent-meeting"),
    OfficialConnector("notion", "@deepseek-ai/dsh-notion"),
    OfficialConnector("tencent-docs", "@deepseek-ai/dsh-tencent-docs"),
    OfficialConnector("linear", "@deepseek-ai/dsh-linear"),
)

/** The Host's own web origin and the base URL this phone can reach the Host through. */
data class ConnectorAuthRoute(
    /** Scheme://authority the Host uses for its own web origin; empty when it could not be read. */
    val hostOrigin: String,
    /** The app's reachable Host base URL (direct, or the SSH/ZeroTier relay on the phone's loopback). */
    val reachableBase: String,
)

/** Scheme://authority of one URL, or null when it is not an http(s) URL with a host. */
internal fun originOf(url: String): String? {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase() ?: return null
    if (scheme != "http" && scheme != "https") return null
    val host = uri.host ?: return null
    return if (uri.port >= 0) "$scheme://$host:${uri.port}" else "$scheme://$host"
}

/**
 * Whether an authorization page URL may be opened in the app's WebView: HTTPS, or HTTP on a
 * loopback host, which is the same allow-list the Web client applies
 * (`ui-connector-account/src/client/state.ts`).
 */
internal fun isAllowedAuthorizationUrl(url: String): Boolean {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase() ?: return false
    val host = uri.host?.lowercase()?.trim('[', ']') ?: return false
    if (scheme == "https") return true
    if (scheme != "http") return false
    return host == "localhost" || host == "::1" || host.startsWith("127.")
}

private fun isLoopbackOrUnspecified(host: String): Boolean {
    val bare = host.lowercase().trim('[', ']')
    return bare == "localhost" || bare == "::1" || bare == "::" || bare == "0.0.0.0" ||
        bare == "0:0:0:0:0:0:0:1" || bare.startsWith("127.")
}

/**
 * Rewrite a URL that targets the Host's own web origin onto [ConnectorAuthRoute.reachableBase].
 *
 * The Host builds its OAuth redirect URI from its own web origin (`webServer.getOrigin()`), which
 * is a loopback address in the common SSH/ZeroTier deployment, so the phone's WebView must map it
 * to the base URL the app already reaches the Host through. Only the origin changes; path, query,
 * and fragment stay intact. A URL is rewritten when it matches the known Host origin, or when it
 * is a loopback/unspecified address on the Host web port; a different loopback port belongs to
 * another Host-local service and stays untouched. When the Host origin could not be read, loopback
 * addresses are rewritten on a best-effort basis.
 */
internal fun rewriteHostOrigin(url: String, route: ConnectorAuthRoute?): String {
    if (route == null) return url
    val target = runCatching { URI(url) }.getOrNull() ?: return url
    val scheme = target.scheme?.lowercase() ?: return url
    if (scheme != "http" && scheme != "https") return url
    val host = target.host ?: return url
    val targetOrigin = originOf(url) ?: return url
    val hostOrigin = originOf(route.hostOrigin) ?: route.hostOrigin.trim().trimEnd('/').takeIf { it.isNotEmpty() }
    val matchesHostOrigin = hostOrigin != null &&
        targetOrigin.equals(originOf(hostOrigin) ?: hostOrigin, ignoreCase = true)
    val hostPort = hostOrigin?.let { originOf(it)?.let(::URI)?.port }?.takeIf { it > 0 } ?: -1
    val targetPort = when {
        target.port > 0 -> target.port
        scheme == "https" -> 443
        else -> 80
    }
    if (!matchesHostOrigin) {
        val loopback = isLoopbackOrUnspecified(host)
        if (!loopback) return url
        if (hostPort > 0 && targetPort != hostPort) return url
    }
    val base = runCatching { URI(route.reachableBase.trim()) }.getOrNull() ?: return url
    val baseScheme = base.scheme?.lowercase() ?: return url
    if (baseScheme != "http" && baseScheme != "https") return url
    val baseHost = base.host?.trim('[', ']') ?: return url
    val rewritten = runCatching {
        URI(
            baseScheme, null, baseHost, base.port,
            target.path, target.query, target.fragment,
        ).toString()
    }.getOrNull() ?: return url
    return rewritten
}

private val SECRET_VALUE = Regex("^\\$\\{credential:([A-Za-z_][A-Za-z0-9_]*)\\}$")
private val BEARER_VALUE = Regex("^Bearer \\$\\{credential:([A-Za-z_][A-Za-z0-9_]*)\\}$")

private fun JsonObject.string(key: String): String =
    (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()

/**
 * Read one saved server row into the form's draft, keeping credential references as secret rows.
 *
 * A `raw` row the form cannot read (no `serverName`, an unknown transport, or a `!!js` expression)
 * is null in the Host view, and the server stays listed and switchable but not editable.
 */
internal fun connectorDraftFromServer(server: ConnectorsCustomServer): ConnectorsServerDraft? {
    val raw = server.raw as? JsonObject ?: return null
    fun record(key: String): JsonObject = raw[key] as? JsonObject ?: JsonObject(emptyMap())
    fun rows(values: JsonObject): List<ConnectorsDraftRow> = values.map { (key, value) ->
        val text = (value as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
        val secret = SECRET_VALUE.matchEntire(text)
        if (secret != null) ConnectorsDraftRow(key = key, value = "", secret = true, ref = secret.groupValues[1])
        else ConnectorsDraftRow(key = key, value = text, secret = false)
    }
    val headers = record("headers")
    val authorization = headers.keys.firstOrNull { it.equals("Authorization", ignoreCase = true) }
    val bearer = authorization?.let {
        (headers[it] as? JsonPrimitive)?.takeIf { value -> value.isString }?.contentOrNull
            ?.let(BEARER_VALUE::matchEntire)
    }
    val otherHeaders = JsonObject(headers.filterKeys { it != authorization || bearer == null })
    val oauth = record("oauth")
    val args = (raw["args"] as? JsonArray).orEmpty().mapNotNull { element ->
        (element as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
    }
    return ConnectorsServerDraft(
        name = server.name,
        transport = if (raw.string("transport") == "stdio") "stdio" else "streamable-http",
        url = raw.string("url"),
        headers = rows(otherHeaders),
        command = raw.string("command"),
        args = args,
        env = rows(record("env")),
        cwd = raw.string("cwd"),
        auth = when {
            bearer != null -> "token"
            raw["oauth"] != null -> "oauth"
            else -> "none"
        },
        token = "",
        tokenRef = bearer?.groupValues?.get(1),
        clientId = oauth.string("clientId"),
        scope = oauth.string("scope"),
    )
}
