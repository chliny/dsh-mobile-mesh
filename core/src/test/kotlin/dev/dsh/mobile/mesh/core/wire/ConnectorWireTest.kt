package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountButton
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountCommand
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorAccountsView
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsCustomServersList
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportPick
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportResult
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsImportSource
import dev.dsh.mobile.mesh.core.wire.dto.ConnectorsServerDraft
import dev.dsh.mobile.mesh.core.wire.dto.LocalizedText
import dev.dsh.mobile.mesh.core.wire.dto.McpProbeResult
import java.io.InputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Connector/MCP wire shapes from `client-ui-connectors/types.ts` and `ui-connector-account/types.ts`. */
class ConnectorWireTest {
    private class RecordingTransport(private val value: String = "null") : RpcTransport {
        var path: String? = null
        var body: String? = null

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            this.path = path
            this.body = body
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            return RpcHttpResponse(200, """{"type":"server-response","rpcId":"$rpcId","result":{"ok":true,"value":$value}}""")
        }

        override suspend fun <T> download(path: String, consume: (String?, String?, InputStream) -> T): T =
            error("unused")

        override suspend fun upload(
            path: String,
            contentType: String,
            contentLength: Long,
            body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("unused")

        fun args(): JsonObject = Json.parseToJsonElement(body!!).jsonObject["payload"]!!
            .jsonObject["args"]!!.jsonObject
    }

    private class FakeChannel(private val receiver: WsChannelSink) :
        WsChannel("ws://localhost/unused", OkHttpClient(), receiver) {
        val sent = mutableListOf<String>()
        override fun start() = receiver.onOpen()
        override fun send(text: String): Boolean { sent += text; return true }
        override fun close() = receiver.onClosed(null)
        fun receive(text: String) = receiver.onMessage(text)
    }

    @Test
    fun `server draft sends every form field and omits an absent token reference`() {
        val draft = ConnectorsServerDraft(
            name = "notes",
            transport = "streamable-http",
            url = "https://mcp.example/notes",
            headers = listOf(dev.dsh.mobile.mesh.core.wire.dto.ConnectorsDraftRow("X-Key", "value", secret = false)),
            args = listOf("-y", "server"),
            env = listOf(dev.dsh.mobile.mesh.core.wire.dto.ConnectorsDraftRow("TOKEN", "", secret = true, ref = "MCP_NOTES_TOKEN")),
            auth = "oauth",
            clientId = "client-1",
            scope = "read",
        )
        val json = encodeToJsonElement(ConnectorsServerDraft.serializer(), draft).jsonObject
        assertEquals(
            setOf("name", "transport", "url", "headers", "command", "args", "env", "cwd", "auth", "token", "clientId", "scope"),
            json.keys,
        )
        assertEquals("notes", json["name"]!!.jsonPrimitive.content)
        assertEquals("oauth", json["auth"]!!.jsonPrimitive.content)
        assertEquals("MCP_NOTES_TOKEN", json["env"]!!.jsonArray[0].jsonObject["ref"]!!.jsonPrimitive.content)
        assertEquals(emptyList<String>(), draft.headers.map { it.value }.filter { it.isEmpty() })
    }

    @Test
    fun `watch frame decodes unavailable and the running, failed, and inherited rows`() {
        val unavailable = decodeFromString<ConnectorsCustomServersList>("""{"available":false}""")
        assertFalse(unavailable.available)
        assertTrue(unavailable.servers.isEmpty())
        val list = decodeFromString<ConnectorsCustomServersList>(
            """{"available":true,"revision":"r1","servers":[""" +
                """{"id":"mcp-1","name":"notes","state":"on","raw":{"serverName":"notes"},"inherited":false},""" +
                """{"id":"mcp-2","name":"broken","state":"failed","error":"connect refused","inherited":true}]}""",
        )
        assertEquals("r1", list.revision)
        assertEquals("on", list.servers[0].state)
        assertEquals("connect refused", list.servers[1].error)
        assertTrue(list.servers[1].inherited)
        assertEquals("notes", (list.servers[0].raw as JsonObject)["serverName"]!!.jsonPrimitive.content)
    }

    @Test
    fun `import scan and results keep the host's blocked reasons and per-item outcome`() {
        val sources = decodeFromString<List<ConnectorsImportSource>>(
            """[{"kind":"codex","path":"/home/me/.codex/config.toml","state":"read","held":1,"servers":[""" +
                """{"id":"i1","digest":"d1","name":"notes","command":"npx notes-mcp","disabled":true},""" +
                """{"id":"i2","digest":"d2","name":"remote","blocked":{"kind":"transport","detail":"sse"}}]},""" +
                """{"kind":"claude-code","path":"/home/me/.claude.json","state":"unreadable","reason":"syntax"}]""",
        )
        assertEquals(1, sources[0].held)
        assertEquals("d1", sources[0].servers[0].digest)
        assertTrue(sources[0].servers[0].disabled)
        assertEquals("sse", sources[0].servers[1].blocked?.detail)
        assertEquals("syntax", sources[1].reason)
        val results = decodeFromString<List<ConnectorsImportResult>>(
            """[{"id":"i1","status":"imported"},{"id":"i2","status":"skipped"},""" +
                """{"id":"i3","status":"failed","message":"row refused"}]""",
        )
        assertEquals(listOf("imported", "skipped", "failed"), results.map { it.status })
        assertEquals("row refused", results[2].message)
    }

    @Test
    fun `probe result decodes success and stage-attributed failure`() {
        val ok = decodeFromString<McpProbeResult>(
            """{"ok":true,"serverInfo":{"name":"notes","version":"1.0"},"toolNames":["a","b"],""" +
                """"truncated":true,"durationMs":120,"closeConfirmed":true}""",
        )
        assertTrue(ok.ok)
        assertEquals(listOf("a", "b"), ok.toolNames)
        assertEquals("notes", ok.serverInfo?.name)
        assertTrue(ok.truncated)
        val failed = decodeFromString<McpProbeResult>(
            """{"ok":false,"stage":"connect","message":"refused","durationMs":30,"closeConfirmed":false,"cleanupError":"leak"}""",
        )
        assertFalse(failed.ok)
        assertEquals("connect", failed.stage)
        assertEquals("leak", failed.cleanupError)
    }

    @Test
    fun `connector accounts decode host text maps and every button command`() {
        val view = decodeFromString<ConnectorAccountsView>(
            """{"accounts":[{"key":"@deepseek-ai/dsh-feishu","packageName":"@deepseek-ai/dsh-feishu",""" +
                """"copy":{"title":{"en":"Feishu","zh-CN":"飞书"},"hint":"CLI account","activation":{"title":"Connect","body":"Sign in","connect":"Connect"}},""" +
                """"display":{"phase":"connecting","status":{"en":"Signing in","zh-CN":"登录中"},"badge":"Connecting",""" +
                """"buttons":[{"label":"Open","command":{"kind":"open"},"variant":"primary"},""" +
                """{"label":"Cancel","command":{"kind":"cancel"}},""" +
                """{"label":"Sign out","command":{"kind":"start","operation":"sign-out"},"confirm":{"title":"Sign out?","body":"The CLI forgets the account","label":"Sign out"}}],""" +
                """"detail":"Authorize in the browser","notes":[{"text":"Linked app","button":{"label":"Replace","command":{"kind":"start","operation":"link-app"}}}],""" +
                """"failure":{"text":"Sign in failed","details":["exit code 1"]}},""" +
                """"operation":{"id":"op-1","authorizationUrl":"https://example.test/auth"},""" +
                """"result":{"id":"op-0","notice":{"en":"Signed in","zh-CN":"已登录"}}}]}""",
        )
        val entry = view.accounts.single()
        assertEquals("Feishu", entry.copy.title.resolve("en"))
        assertEquals("飞书", entry.copy.title.resolve("zh-CN"))
        assertEquals("飞书", entry.copy.title.resolve("zh"))
        assertEquals("Signing in", entry.display.status.resolve("fr"))
        assertEquals("https://example.test/auth", entry.operation?.authorizationUrl)
        assertEquals("Signed in", entry.result?.notice?.resolve("en-us"))
        assertEquals(listOf("open", "cancel", "start"), entry.display.buttons.map { it.command.kind })
        assertEquals("sign-out", entry.display.buttons[2].command.operation)
        assertEquals("Sign out?", entry.display.buttons[2].confirm?.title?.resolve("en"))
        assertEquals("start", entry.display.notes.single().button?.command?.kind)
        assertEquals(listOf("exit code 1"), entry.display.failure?.details)
    }

    @Test
    fun `localized text keeps a bare string and resolves missing languages to english`() {
        val plain = decodeFromString<LocalizedText>(""""Check the account"""")
        assertEquals("Check the account", plain.resolve("zh-CN"))
        val mapped = decodeFromString<LocalizedText>("""{"en":"English","zh-CN":"中文"}""")
        assertEquals("中文", mapped.resolve("zh-CN"))
        assertEquals("English", mapped.resolve("de"))
        assertTrue(ConnectorAccountButton().command is ConnectorAccountCommand)
        assertEquals("cancel", ConnectorAccountCommand("cancel").kind)
    }

    @Test
    fun `connector writes send the named remote arguments and a new save omits id`() = runTest {
        val transport = RecordingTransport("null")
        val client = DshApiClient(transport)
        val draft = ConnectorsServerDraft(name = "notes")

        client.connectorsSaveServer(draft, "rev-1")
        assertEquals("/api/connectors/saveServer", transport.path)
        assertEquals(setOf("draft", "revision"), transport.args().keys)
        assertEquals("rev-1", transport.args()["revision"]!!.jsonPrimitive.content)

        client.connectorsSaveServer(draft, "rev-1", id = "mcp-1")
        assertEquals("mcp-1", transport.args()["id"]!!.jsonPrimitive.content)

        client.connectorsRemoveServer("mcp-1", "rev-2")
        assertEquals("/api/connectors/removeServer", transport.path)
        assertEquals(setOf("id", "revision"), transport.args().keys)

        client.connectorsSetServerEnabled("mcp-1", false, "rev-2")
        assertEquals("/api/connectors/setServerEnabled", transport.path)
        assertEquals(setOf("id", "enabled", "revision"), transport.args().keys)
        assertFalse(transport.args()["enabled"]!!.jsonPrimitive.booleanOrNull!!)
    }

    @Test
    fun `import probe and account commands reach their remote routes with exact arguments`() = runTest {
        val transport = RecordingTransport("""["ok"]""")
        val client = DshApiClient(transport)
        client.connectorsScanImports()
        assertEquals("/api/connectors/scanImports", transport.path)
        assertTrue(transport.args().isEmpty())

        client.connectorsImportServers(listOf(ConnectorsImportPick("i1", "d1")))
        assertEquals("/api/connectors/importServers", transport.path)
        val picks = transport.args()["picks"]!!.jsonArray
        assertEquals("i1", picks[0].jsonObject["id"]!!.jsonPrimitive.content)
        assertEquals("d1", picks[0].jsonObject["digest"]!!.jsonPrimitive.content)

        client.mcpManagerProbe("notes")
        assertEquals("/api/mcpManager/probe", transport.path)
        assertEquals(setOf("name"), transport.args().keys)

        client.connectorAccountsStart("@deepseek-ai/dsh-feishu", "sign-in")
        assertEquals("/api/connectorAccounts/start", transport.path)
        assertEquals(setOf("key", "operation"), transport.args().keys)

        client.connectorAccountsCancel("@deepseek-ai/dsh-feishu", "op-1")
        assertEquals("/api/connectorAccounts/cancel", transport.path)
        assertEquals(setOf("key", "id"), transport.args().keys)
    }

    @Test
    fun `watch streams open their endpoints with no arguments and decode each frame`() = runTest {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux(channelFactory = { sink -> FakeChannel(sink).also { channel = it } })
        mux.start()
        val servers = async { mux.connectorsWatchServers().first() }
        testScheduler.runCurrent()
        val opened = Json.parseToJsonElement(channel.sent.first()).jsonObject
        assertEquals("connectors/watchServers", opened["endpoint"]!!.jsonPrimitive.content)
        assertEquals(0, opened["payload"]!!.jsonObject["args"]!!.jsonObject.size)
        val streamId = opened["streamId"]!!.jsonPrimitive.content
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"available":true,"revision":"r1","servers":[]}}""")
        testScheduler.runCurrent()
        assertEquals("r1", servers.await().revision)

        val accounts = async { mux.connectorAccountsWatch().take(1).toList() }
        testScheduler.runCurrent()
        val accountOpen = Json.parseToJsonElement(channel.sent.last()).jsonObject
        assertEquals("connectorAccounts/watch", accountOpen["endpoint"]!!.jsonPrimitive.content)
        val accountStream = accountOpen["streamId"]!!.jsonPrimitive.content
        channel.receive("""{"type":"item","streamId":"$accountStream","value":{"accounts":[]}}""")
        testScheduler.runCurrent()
        assertTrue(accounts.await().single().accounts.isEmpty())
        mux.close()
    }
}
