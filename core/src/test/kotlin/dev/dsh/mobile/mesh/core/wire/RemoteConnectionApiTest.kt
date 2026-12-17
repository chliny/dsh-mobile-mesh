package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.RemoteConnectionStatus
import dev.dsh.mobile.mesh.core.wire.dto.DeviceLogoutResult
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.JsonNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Remote connection and device directory endpoint names, argument keys and tolerant decoding.
 * The Host gateway rejects an unexpected or missing argument key, so these shapes are the wire
 * contract rather than an implementation detail.
 */
class RemoteConnectionApiTest {

    private class RecordingTransport(
        private val responder: (path: String, body: String) -> RpcHttpResponse,
    ) : RpcTransport {
        var lastPath: String? = null
        var lastBody: String? = null

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            lastPath = path
            lastBody = body
            return responder(path, body)
        }

        override suspend fun <T> download(
            path: String,
            consume: (contentType: String?, contentDisposition: String?, body: java.io.InputStream) -> T,
        ): T = error("download is not used")

        override suspend fun upload(
            path: String,
            contentType: String,
            contentLength: Long,
            body: java.io.InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("upload is not used")
    }

    private fun okBody(body: String, valueJson: String): RpcHttpResponse {
        val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
        return RpcHttpResponse(
            status = 200,
            body = """{"type":"server-response","rpcId":"$rpcId","result":{"ok":true,"value":$valueJson}}""",
        )
    }

    private fun argsOf(body: String) =
        Json.parseToJsonElement(body).jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject

    @Test
    fun `remote status sends a null or named invitation id`() = runTest {
        val transport = RecordingTransport { _, body ->
            okBody(body, """{"url":"http://example.test:3080/","availability":"available","loginUrlAllowed":true,"ticket":"none","pollIntervalMs":1000}""")
        }
        val client = DshApiClient(transport)
        val noTicket = client.remoteConnectionStatus(null) as RpcResult.Ok
        assertEquals("/api/remoteConnection/status", transport.lastPath)
        assertEquals(JsonNull, argsOf(transport.lastBody!!)["id"])
        assertEquals("available", noTicket.value.availability)
        assertTrue(noTicket.value.loginUrlAllowed)

        client.remoteConnectionStatus("ticket-1")
        assertEquals("ticket-1", argsOf(transport.lastBody!!)["id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `remote login url and create use the observed no-argument shape`() = runTest {
        val transport = RecordingTransport { path, body ->
            if (path.endsWith("/loginUrl")) okBody(body, """"http://example.test:3080/?token=abc"""")
            else okBody(body, """{"id":"ticket-1","url":"http://example.test:3080/?login=qr#secret","lifetimeMs":120000}""")
        }
        val client = DshApiClient(transport)
        val loginUrl = client.remoteConnectionLoginUrl() as RpcResult.Ok
        assertEquals("/api/remoteConnection/loginUrl", transport.lastPath)
        assertEquals(emptySet<String>(), argsOf(transport.lastBody!!).keys)
        assertEquals("http://example.test:3080/?token=abc", loginUrl.value)

        val ticket = client.remoteConnectionCreate() as RpcResult.Ok
        assertEquals("/api/remoteConnection/create", transport.lastPath)
        assertEquals(emptySet<String>(), argsOf(transport.lastBody!!).keys)
        assertEquals(120000L, ticket.value.lifetimeMs)
    }

    @Test
    fun `remote cancel and pairing decisions carry flat named arguments`() = runTest {
        val transport = RecordingTransport { path, body ->
            when {
                path.endsWith("/cancel") -> okBody(body, """"cancelled"""")
                path.endsWith("/decidePairing") -> okBody(body, """"approved"""")
                else -> okBody(body, """{"requests":[{"id":"p-1","code":"ABCD1234","authority":"http://example.test:3080","sourceIp":"192.0.2.10","expiresInMs":60000}],"pollIntervalMs":2000}""")
            }
        }
        val client = DshApiClient(transport)
        val requests = client.remoteConnectionPairingRequests() as RpcResult.Ok
        assertEquals("/api/remoteConnection/pairingRequests", transport.lastPath)
        assertEquals(emptySet<String>(), argsOf(transport.lastBody!!).keys)
        assertEquals("ABCD1234", requests.value.requests.single().code)
        assertEquals("192.0.2.10", requests.value.requests.single().sourceIp)

        client.remoteConnectionCancel("ticket-1")
        assertEquals("/api/remoteConnection/cancel", transport.lastPath)
        assertEquals("ticket-1", argsOf(transport.lastBody!!)["id"]!!.jsonPrimitive.content)

        client.remoteConnectionDecidePairing("p-1", "allow")
        assertEquals("/api/remoteConnection/decidePairing", transport.lastPath)
        assertEquals("p-1", argsOf(transport.lastBody!!)["id"]!!.jsonPrimitive.content)
        assertEquals("allow", argsOf(transport.lastBody!!)["decision"]!!.jsonPrimitive.content)
    }

    @Test
    fun `device hub list and logout tolerate older optional fields`() = runTest {
        val transport = RecordingTransport { path, body ->
            when {
                path.endsWith("/list") -> okBody(body, """{"hostId":"h-1","currentDeviceId":"d-1","devices":[{"id":"d-1","kind":"phone","states":[{"source":"dsh/gateway","status":"live"}]},{"id":"d-2","kind":"browser","browser":{"name":"Chrome"},"lastLoginAt":1730000000000}],"pollIntervalMs":2000}""")
                else -> okBody(body, """{"status":"rejected","reason":"not-found"}""")
            }
        }
        val client = DshApiClient(transport)
        val list = client.deviceHubList() as RpcResult.Ok
        assertEquals("/api/deviceHub/list", transport.lastPath)
        assertEquals(emptySet<String>(), argsOf(transport.lastBody!!).keys)
        assertEquals("h-1", list.value.hostId)
        assertEquals("Chrome", list.value.devices[1].browser?.name)
        assertEquals(emptyList<String>(), list.value.devices[0].states.map { it.source }.filter { it.isBlank() })
        assertEquals("live", list.value.devices[0].states.single().status)

        val logout = client.deviceHubRequestLogout("d-2") as RpcResult.Ok
        assertEquals("/api/deviceHub/requestLogout", transport.lastPath)
        assertEquals("d-2", argsOf(transport.lastBody!!)["deviceId"]!!.jsonPrimitive.content)
        assertEquals("rejected", logout.value.status)
        assertEquals("not-found", logout.value.reason)
        assertEquals(emptyList<Any>(), logout.value.issuers)
    }

    @Test
    fun `missing optional fields still decode for older peers`() = runTest {
        val transport = RecordingTransport { _, body ->
            okBody(body, """{"url":"http://example.test:3080/","availability":"untrusted-host","loginUrlAllowed":false,"ticket":"none","pollIntervalMs":1000}""")
        }
        val status = (DshApiClient(transport).remoteConnectionStatus(null) as RpcResult.Ok).value
        assertEquals("untrusted-host", status.availability)
        assertEquals(RemoteConnectionStatus(
            url = "http://example.test:3080/",
            availability = "untrusted-host",
            loginUrlAllowed = false,
            ticket = "none",
            pollIntervalMs = 1000,
        ), status)
    }
}
