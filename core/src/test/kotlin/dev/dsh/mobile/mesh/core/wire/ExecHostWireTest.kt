package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionConnectProgress
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionFailureDetails
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionListing
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionState
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionWorkspace
import dev.dsh.mobile.mesh.core.wire.dto.workingDirectoryHostOf
import java.io.InputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exec-host option Remote: exact parameter names, tolerant decoding, and stream kinds. */
class ExecHostWireTest {
    private class RecordingTransport : RpcTransport {
        var path = ""
        var body = ""
        override suspend fun post(path: String, body: String): RpcHttpResponse {
            this.path = path
            this.body = body
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            return RpcHttpResponse(200, """{"type":"server-response","rpcId":"$rpcId","result":{"ok":true,"value":true}}""")
        }
        override suspend fun <T> download(path: String, consume: (String?, String?, InputStream) -> T): T = error("unused")
        override suspend fun upload(
            path: String, contentType: String, contentLength: Long, body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("unused")
    }

    private fun RecordingTransport.args(): JsonObject =
        Json.parseToJsonElement(body).jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject

    @Test
    fun `state addresses the session and decodes hosts and selection`() = runTest {
        val transport = RecordingTransport()
        DshApiClient(transport).execHostOptionState("session-1")
        assertEquals("/api/execHostOption/state", transport.path)
        assertEquals(setOf("sessionId"), transport.args().keys)
        assertEquals("session-1", transport.args()["sessionId"]!!.jsonPrimitive.content)

        val state = decodeFromString<ExecHostOptionState>(
            """{"hosts":[{"handle":"dev","displayName":"dev"}],"selection":{"host":"dev","cwd":"/home/me"}}""",
        )
        assertEquals("dev", state.hosts.single().handle)
        assertEquals("/home/me", state.selection?.cwd)
        // A Host with no selection (or an older payload without the field) reads as the local machine.
        val local = decodeFromString<ExecHostOptionState>("""{"hosts":[]}""")
        assertNull(local.selection)
        assertTrue(local.hosts.isEmpty())
    }

    @Test
    fun `list directories omits an absent path and decodes the listing with its ancestry`() = runTest {
        val transport = RecordingTransport()
        DshApiClient(transport).execHostOptionListDirectories("dev", null)
        assertEquals("/api/execHostOption/listDirectories", transport.path)
        assertEquals(setOf("handle"), transport.args().keys)

        val withPath = RecordingTransport()
        DshApiClient(withPath).execHostOptionListDirectories("dev", "/home/me")
        assertEquals(setOf("handle", "path"), withPath.args().keys)
        assertEquals("/home/me", withPath.args()["path"]!!.jsonPrimitive.content)

        val listing = decodeFromString<ExecHostOptionListing>(
            """{"path":"/home/me","root":"/","home":"/home/me",""" +
                """"crumbs":[{"name":"/","path":"/","hidden":false},{"name":"home","path":"/home","hidden":false}],""" +
                """"directories":[{"name":".config","path":"/home/me/.config","hidden":true}],"truncated":false}""",
        )
        assertEquals("/home/me", listing.path)
        assertEquals("/", listing.root)
        assertEquals(2, listing.crumbs.size)
        assertTrue(listing.directories.single().hidden)
    }

    @Test
    fun `set and clear selection use their flat arguments and decode the committed choice`() = runTest {
        val set = RecordingTransport()
        DshApiClient(set).execHostOptionSetSelection("session-1", "dev", "/home/me")
        assertEquals("/api/execHostOption/setSelection", set.path)
        assertEquals(setOf("sessionId", "handle", "cwd"), set.args().keys)
        assertEquals("dev", set.args()["handle"]!!.jsonPrimitive.content)

        val clear = RecordingTransport()
        DshApiClient(clear).execHostOptionClearSelection("session-1")
        assertEquals("/api/execHostOption/clearSelection", clear.path)
        assertEquals(setOf("sessionId"), clear.args().keys)
    }

    @Test
    fun `create workspace names the host and directory and decodes the local placeholder`() = runTest {
        val transport = RecordingTransport()
        DshApiClient(transport).execHostOptionCreateWorkspace("dev", "/srv/app")
        assertEquals("/api/execHostOption/createWorkspace", transport.path)
        assertEquals(setOf("handle", "cwd"), transport.args().keys)
        assertEquals("dev", transport.args()["handle"]!!.jsonPrimitive.content)
        assertEquals("/srv/app", transport.args()["cwd"]!!.jsonPrimitive.content)

        val workspace = decodeFromString<ExecHostOptionWorkspace>(
            """{"path":"/home/me/.dsh/workspaces/0123456789abcdef/app"}""",
        )
        assertEquals("/home/me/.dsh/workspaces/0123456789abcdef/app", workspace.path)
    }

    @Test
    fun `workspace failed details keep the host and directory the Host named`() {
        val details = decodeFromString<ExecHostOptionFailureDetails>(
            """{"host":"dev","cwd":"/srv/app"}""",
        )
        assertEquals("dev", details.host)
        assertEquals("/srv/app", details.cwd)
        // The legacy refused payload has a null host and no cwd; both stay optional.
        val legacy = decodeFromString<ExecHostOptionFailureDetails>("""{"host":null,"reason":"sessionLocked"}""")
        assertNull(legacy.host)
        assertNull(legacy.cwd)
        assertEquals("sessionLocked", legacy.reason)
    }

    private class FakeChannel(private val receiver: WsChannelSink) : WsChannel("ws://localhost/unused", OkHttpClient(), receiver) {
        val sent = mutableListOf<String>()
        override fun start() { receiver.onOpen() }
        override fun send(text: String): Boolean { sent += text; return true }
        override fun close() { receiver.onClosed(null) }
        fun receive(text: String) = receiver.onMessage(text)
    }

    @Test
    fun `connect opens the mux for the handle and keeps an unknown progress kind readable`() = runTest {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux(channelFactory = { sink -> FakeChannel(sink).also { channel = it } })
        mux.start()
        val collector = async {
            mux.execHostOptionConnect("dev").take(4).toList()
        }
        testScheduler.runCurrent()
        val opened = Json.parseToJsonElement(channel.sent.first()).jsonObject
        assertEquals("execHostOption/connect", opened["endpoint"]!!.jsonPrimitive.content)
        val args = opened["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("handle"), args.keys)
        assertEquals("dev", args["handle"]!!.jsonPrimitive.content)
        val streamId = opened["streamId"]!!.jsonPrimitive.content
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"kind":"stage","stage":"connect"}}""")
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"kind":"log","line":"warning: slow"}}""")
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"kind":"future-kind","x":1}}""")
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"kind":"log","line":"done"}}""")
        testScheduler.runCurrent()
        val items = collector.await()
        assertEquals(ExecHostOptionConnectProgress.Stage(stage = "connect"), items[0])
        assertEquals(ExecHostOptionConnectProgress.Log(line = "warning: slow"), items[1])
        assertEquals("future-kind", items[2].kind)
        assertEquals("done", (items[3] as ExecHostOptionConnectProgress.Log).line)
        mux.close()
    }

    @Test
    fun `watch hosts opens the mux without arguments and decodes each list`() = runTest {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux(channelFactory = { sink -> FakeChannel(sink).also { channel = it } })
        mux.start()
        val collector = async { mux.execHostOptionWatchHosts().take(2).toList() }
        testScheduler.runCurrent()
        val opened = Json.parseToJsonElement(channel.sent.first()).jsonObject
        assertEquals("execHostOption/watchHosts", opened["endpoint"]!!.jsonPrimitive.content)
        assertTrue(opened["payload"]!!.jsonObject["args"]!!.jsonObject.isEmpty())
        val streamId = opened["streamId"]!!.jsonPrimitive.content
        channel.receive("""{"type":"item","streamId":"$streamId","value":[{"handle":"dev","displayName":"dev"}]}""")
        channel.receive("""{"type":"item","streamId":"$streamId","value":[]}""")
        testScheduler.runCurrent()
        val lists = collector.await()
        assertEquals("dev", lists[0].single().handle)
        assertTrue(lists[1].isEmpty())
        mux.close()
    }

    @Test
    fun `workingDirectoryHost projection reads only an object and falls back to the local machine`() {
        val host = workingDirectoryHostOf(
            mapOf(
                "workingDirectoryHost" to Json.parseToJsonElement("""{"id":"dev","cwd":"/home/me"}"""),
            ),
        )
        assertEquals("dev", host?.id)
        assertEquals("/home/me", host?.cwd)
        // Null value, a missing key, and an older Host all mean "tool calls run on the local machine".
        assertNull(workingDirectoryHostOf(mapOf("workingDirectoryHost" to Json.parseToJsonElement("null"))))
        assertNull(workingDirectoryHostOf(emptyMap()))
    }
}
