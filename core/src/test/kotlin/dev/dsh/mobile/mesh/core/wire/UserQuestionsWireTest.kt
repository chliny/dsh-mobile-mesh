package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswer
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswerItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionIntent
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionRequestEvent
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionWait
import dev.dsh.mobile.mesh.core.wire.dto.UserQuestionTimeoutEvent
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrame
import dev.dsh.mobile.mesh.core.wire.dto.RemoteEventFrameSerializer
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsBlock
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsValue
import dev.dsh.mobile.mesh.core.wire.dto.userQuestionsView
import java.io.InputStream
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import okhttp3.OkHttpClient
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserQuestionsWireTest {
    @Test
    fun `legacy request without wait still decodes and timed request retains call identity`() {
        val legacy = decodeFromString<AskUserQuestionRequestEvent>(
            """{"questions":[{"id":"q","question":"Choose"}]}""",
        )
        assertNull(legacy.wait)
        val timed = decodeFromString<AskUserQuestionRequestEvent>(
            """{"questions":[{"id":"q","question":"Choose"}],"wait":{"callId":"call-1","timed":true}}""",
        )
        assertEquals(AskUserQuestionWait("call-1", true), timed.wait)
        val indefinite = decodeFromString<AskUserQuestionRequestEvent>(
            """{"questions":[],"wait":{"callId":"call-2"}}""",
        )
        assertNull(indefinite.wait?.timed)
        val frame = WireJson.decodeFromString(RemoteEventFrameSerializer,
            """{"type":"waterfall","event":"user-questions/request","eventId":"e","agentId":"agent", "request":{"questions":[],"wait":{"callId":"call-1","timed":true}}}""") as RemoteEventFrame.Waterfall
        assertEquals("call-1", decodeFromJsonElement(AskUserQuestionRequestEvent.serializer(), frame.request).wait?.callId)
    }

    @Test
    fun `new and unknown presentation intents never drop the question request`() {
        // 0.2.2 added an `approval` intent. An intent changes presentation only, so the app must
        // still show the question and its options instead of failing the whole frame.
        val approval = decodeFromString<AskUserQuestionItem>(
            """{"id":"q","question":"Allow access to Files?","options":[{"label":"Allow"},{"label":"Deny"}],
               "intent":{"kind":"approval","approve":"Allow","reject":"Deny","always":"Always allow",
               "subject":{"name":"Files","icon":"https://example.test/files.png"},
               "display":{"question":{"en":"Allow access to Files?","zh":"允许访问文件？"}}}}""",
        )
        val intent = approval.intent as AskUserQuestionIntent.Approval
        assertEquals("Allow", intent.approve)
        assertEquals("Deny", intent.reject)
        assertEquals("Always allow", intent.always)
        assertEquals("Files", intent.subject?.name)
        assertEquals("允许访问文件？", intent.display?.question?.get("zh"))

        // An intent tag from a later Host is presentation-only as well: decode it as no intent so
        // the generic option flow still answers it.
        val future = decodeFromString<AskUserQuestionItem>(
            """{"id":"q","question":"Pick one","intent":{"kind":"future-tag","detail":"x"}}""",
        )
        assertNull(future.intent)
        assertEquals("Pick one", future.question)

        val request = decodeFromString<AskUserQuestionRequestEvent>(
            """{"questions":[{"id":"q","question":"Allow?","intent":{"kind":"approval","approve":"A","reject":"R"}}]}""",
        )
        assertEquals(1, request.questions.size)
    }

    @Test
    fun `projection reads active and settled host values without deriving client state`() {
        val json = Json.parseToJsonElement("""{"active":[{"callId":"a","questions":[{"id":"q","question":"Approve?","detail":"plan markdown","intent":{"kind":"plan-review","approve":"Yes","callId":"tool-1"},"options":[{"label":"Yes"}]}],"state":"continued"}],"settled":[{"callId":"b","answers":[{"id":"q2","selected":[],"custom":"later"}]}]}""")
        val baseline = SessionProjectionsBlock(asOfSeq = 4, values = mapOf("userQuestions" to json))
        val view = baseline.userQuestionsView()!!
        assertEquals("continued", view.active.single().state)
        assertEquals("tool-1", (view.active.single().questions.single().intent as dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionIntent.PlanReview).callId)
        assertEquals("later", view.settled.single().answers.single().custom)
        assertEquals(view, SessionProjectionsValue(4, mapOf("userQuestions" to json)).userQuestionsView())
        assertNull(SessionProjectionsValue(4).userQuestionsView())
        assertTrue(decodeFromString<dev.dsh.mobile.mesh.core.wire.dto.UserQuestionsProjectionView>("""{"active":[],"settled":[]}""").active.isEmpty())
    }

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
        override suspend fun upload(path: String, contentType: String, contentLength: Long, body: InputStream, onProgress: ((Long) -> Unit)?): RpcHttpResponse = error("unused")
    }

    @Test
    fun `continued answer sends exact named remote arguments and bare boolean result`() = runTest {
        val transport = RecordingTransport()
        val result = DshApiClient(transport).userQuestionsAnswer(
            "agent-1", "call-1", AskUserQuestionAnswer(listOf(AskUserQuestionAnswerItem("q", emptyList(), "other"))),
        )
        assertEquals(RpcResult.Ok(true), result)
        assertEquals("/api/userQuestions/answer", transport.path)
        val request = Json.parseToJsonElement(transport.body).jsonObject
        assertEquals("userQuestions/answer", request["method"]!!.jsonPrimitive.content)
        val args = request["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "callId", "answer"), args.keys)
        assertEquals("agent-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals("call-1", args["callId"]!!.jsonPrimitive.content)
        assertEquals("other", args["answer"]!!.jsonObject["answers"]!!.let {
            (it as kotlinx.serialization.json.JsonArray)[0].jsonObject["custom"]!!.jsonPrimitive.content
        })
    }

    @Test
    fun `blocking timeout request names its host handle and older payloads carry none`() {
        val timed = decodeFromString<AskUserQuestionRequestEvent>(
            """{"questions":[],"timeout":{"id":"deadline-1"}}""",
        )
        assertEquals("deadline-1", timed.timeout?.id)
        assertNull(timed.wait)
        // A Host before 0.3.0-rc.2 sends no timeout; that stays an indefinite question.
        val legacy = decodeFromString<AskUserQuestionRequestEvent>("""{"questions":[]}""")
        assertNull(legacy.timeout)
        assertNull(legacy.wait)
    }

    @Test
    fun `hold timeout posts the agent and deadline id and reads a bare boolean`() = runTest {
        val transport = RecordingTransport()
        val result = DshApiClient(transport).userQuestionsHoldTimeout("agent-1", "deadline-1")
        assertEquals(RpcResult.Ok(true), result)
        assertEquals("/api/userQuestions/holdTimeout", transport.path)
        val args = Json.parseToJsonElement(transport.body).jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "id"), args.keys)
        assertEquals("agent-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals("deadline-1", args["id"]!!.jsonPrimitive.content)
    }

    private class FakeChannel(private val receiver: WsChannelSink) : WsChannel("ws://localhost/unused", OkHttpClient(), receiver) {
        val sent = mutableListOf<String>()
        override fun start() { receiver.onOpen() }
        override fun send(text: String): Boolean { sent += text; return true }
        override fun close() { receiver.onClosed(null) }
        fun receive(text: String) = receiver.onMessage(text)
    }

    @Test
    fun `attach wait opens mux with agent and call and decodes remaining milliseconds`() = runTest {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux(channelFactory = { sink -> FakeChannel(sink).also { channel = it } })
        mux.start()
        val collector = async {
            mux.userQuestionsAttachWait("agent-1", "call-1").first()
        }
        testScheduler.runCurrent()
        val opened = Json.parseToJsonElement(channel.sent.first()).jsonObject
        assertEquals("userQuestions/attachWait", opened["endpoint"]!!.jsonPrimitive.content)
        val args = opened["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "callId"), args.keys)
        assertEquals("agent-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals("call-1", args["callId"]!!.jsonPrimitive.content)
        val streamId = opened["streamId"]!!.jsonPrimitive.content
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"remainingMs":3210}}""")
        assertEquals(3210L, collector.await().remainingMs)
        assertTrue(channel.sent.any { Json.parseToJsonElement(it).jsonObject["type"]?.jsonPrimitive?.content == "cancel" })
        mux.close()
    }

    @Test
    fun `watch timeout opens mux with agent and deadline id and decodes both frames`() = runTest {
        lateinit var channel: FakeChannel
        val mux = RemoteStreamMux(channelFactory = { sink -> FakeChannel(sink).also { channel = it } })
        mux.start()
        val collector = async {
            mux.userQuestionsWatchTimeout("agent-1", "deadline-1").take(2).toList()
        }
        testScheduler.runCurrent()
        val opened = Json.parseToJsonElement(channel.sent.first()).jsonObject
        assertEquals("userQuestions/watchTimeout", opened["endpoint"]!!.jsonPrimitive.content)
        val args = opened["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "id"), args.keys)
        assertEquals("agent-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals("deadline-1", args["id"]!!.jsonPrimitive.content)
        val streamId = opened["streamId"]!!.jsonPrimitive.content
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"remainingMs":3210}}""")
        channel.receive("""{"type":"item","streamId":"$streamId","value":{"held":true}}""")
        testScheduler.runCurrent()
        assertEquals(
            listOf(UserQuestionTimeoutEvent.Remaining(3210), UserQuestionTimeoutEvent.Held(true)),
            collector.await(),
        )
        mux.close()
    }
}
