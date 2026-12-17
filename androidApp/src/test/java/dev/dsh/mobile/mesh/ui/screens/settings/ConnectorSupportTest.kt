package dev.dsh.mobile.mesh.ui.screens.settings

import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsCustomServer
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Origin routing and form conversion for connector authorization and custom MCP servers. */
class ConnectorSupportTest {
    private fun route(host: String = "http://127.0.0.1:3080", base: String = "http://127.0.0.1:49873") =
        ConnectorAuthRoute(host, base)

    @Test
    fun `host origin is rewritten to the reachable base and keeps path, query, and fragment`() {
        val url = "http://127.0.0.1:3080/api/mcp/oauth/callback?code=abc&state=xyz#frag"
        assertEquals(
            "http://127.0.0.1:49873/api/mcp/oauth/callback?code=abc&state=xyz#frag",
            rewriteHostOrigin(url, route()),
        )
        // A loopback/unspecified spelling on the Host web port is the Host origin even when the
        // Host advertises another address.
        assertEquals(
            "http://127.0.0.1:49873/cb",
            rewriteHostOrigin("http://127.0.0.1:3080/cb", route(host = "http://192.168.1.5:3080")),
        )
        assertEquals(
            "http://127.0.0.1:49873/cb",
            rewriteHostOrigin("http://0.0.0.0:3080/cb", route(host = "http://127.0.0.1:3080")),
        )
    }

    @Test
    fun `vendor pages and other local services keep their own addresses`() {
        val vendor = "https://accounts.example.test/authorize?client_id=x&redirect_uri=http%3A%2F%2F127.0.0.1%3A3080%2Fcb"
        assertEquals(vendor, rewriteHostOrigin(vendor, route()))
        val otherLocalPort = "http://127.0.0.1:53682/callback"
        assertEquals(otherLocalPort, rewriteHostOrigin(otherLocalPort, route()))
        val otherHost = "http://192.168.1.9:3080/page"
        assertEquals(otherHost, rewriteHostOrigin(otherHost, route()))
        assertEquals("mailto:user@example.test", rewriteHostOrigin("mailto:user@example.test", route()))
    }

    @Test
    fun `a host without an advertised origin still rewrites loopback best effort`() {
        assertEquals(
            "http://127.0.0.1:49873/cb",
            rewriteHostOrigin("http://127.0.0.1:3080/cb", route(host = "")),
        )
        assertEquals("https://accounts.example.test/a", rewriteHostOrigin("https://accounts.example.test/a", route(host = "")))
        assertEquals("http://127.0.0.1:3080/cb", rewriteHostOrigin("http://127.0.0.1:3080/cb", null))
        assertEquals("http://127.0.0.1:49873/cb", rewriteHostOrigin("http://127.0.0.1:3080/cb",
            route(host = "http://127.0.0.1:3080", base = "http://127.0.0.1:49873/")))
    }

    @Test
    fun `authorization pages are restricted to https and http loopback`() {
        assertTrue(isAllowedAuthorizationUrl("https://accounts.example.test/authorize"))
        assertTrue(isAllowedAuthorizationUrl("http://127.0.0.1:8080/authorize"))
        assertTrue(isAllowedAuthorizationUrl("http://localhost:8080/authorize"))
        assertTrue(isAllowedAuthorizationUrl("http://[::1]:8080/authorize"))
        assertFalse(isAllowedAuthorizationUrl("http://192.168.1.5:3080/authorize"))
        assertFalse(isAllowedAuthorizationUrl("javascript:alert(1)"))
        assertFalse(isAllowedAuthorizationUrl(""))
    }

    @Test
    fun `originOf reads scheme and authority and rejects non-http values`() {
        assertEquals("http://127.0.0.1:3080", originOf("http://127.0.0.1:3080/api?x=1"))
        assertEquals("https://host.example", originOf("https://host.example/"))
        assertNull(originOf("mailto:user@example.test"))
        assertNull(originOf("not a url"))
    }

    @Test
    fun `saved server row converts to a draft with credential references kept as secret rows`() {
        val raw = Json.parseToJsonElement(
            """{"serverName":"notes","transport":"streamable-http","url":"https://mcp.example/notes",""" +
                """"headers":{"Authorization":"Bearer ${'$'}{credential:MCP_NOTES_TOKEN}","X-Key":"${'$'}{credential:MCP_NOTES_X_KEY}"},""" +
                """"oauth":{"clientId":"client-1","scope":"read","credentialKey":"mcp-client/notes","extra":"kept"}}""",
        )
        val server = ConnectorsCustomServer(id = "mcp-notes", name = "notes", state = "on", raw = raw)
        val draft = connectorDraftFromServer(server)!!
        assertEquals("notes", draft.name)
        assertEquals("streamable-http", draft.transport)
        assertEquals("https://mcp.example/notes", draft.url)
        assertEquals("token", draft.auth)
        assertEquals("MCP_NOTES_TOKEN", draft.tokenRef)
        assertEquals("", draft.token)
        assertEquals("client-1", draft.clientId)
        assertEquals("read", draft.scope)
        assertEquals(listOf("X-Key"), draft.headers.map { it.key })
        assertTrue(draft.headers.single().secret)
        assertEquals("MCP_NOTES_X_KEY", draft.headers.single().ref)
        assertEquals("", draft.headers.single().value)
        // A row the form cannot read stays non-editable rather than being guessed at.
        assertNull(connectorDraftFromServer(server.copy(raw = null)))
    }

    @Test
    fun `stdio row keeps env rows and args and reports oauth only from its config`() {
        val raw = Json.parseToJsonElement(
            """{"serverName":"local","transport":"stdio","command":"npx","args":["-y","local-mcp"],""" +
                """"env":{"API":"${'$'}{credential:MCP_LOCAL_API}"},"cwd":"/work"}""",
        )
        val draft = connectorDraftFromServer(
            ConnectorsCustomServer(id = "mcp-local", name = "local", state = "off", raw = raw),
        )!!
        assertEquals("stdio", draft.transport)
        assertEquals("npx", draft.command)
        assertEquals(listOf("-y", "local-mcp"), draft.args)
        assertEquals("/work", draft.cwd)
        assertEquals("none", draft.auth)
        assertEquals("API", draft.env.single().key)
        assertTrue(draft.env.single().secret)
        assertEquals("MCP_LOCAL_API", draft.env.single().ref)
        assertNull(draft.tokenRef)
    }
}
