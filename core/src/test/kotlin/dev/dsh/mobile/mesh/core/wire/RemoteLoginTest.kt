package dev.dsh.mobile.mesh.core.wire

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Browser sign-in exchanges against the real anonymous HTTP routes. */
class RemoteLoginTest {
    private lateinit var server: MockWebServer

    @Before fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After fun tearDown() {
        server.shutdown()
    }

    private val token = "A".repeat(43)
    private val credential = PairingCredential("11111111-1111-4111-8111-111111111111", "B".repeat(43))

    @Test
    fun `qr exchange posts the fragment credential as plain text and returns the remote cookie`() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(204)
                .addHeader("Set-Cookie", "dsh-remote-test=cookie-value; Max-Age=3600; Path=/; HttpOnly; SameSite=Strict"),
        )
        val outcome = HarnessRemoteLogin.exchangeQr(
            baseUrl = server.url("/").toString(),
            token = token,
            client = OkHttpClient(),
            hostHeader = "example.test:3080",
        )
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/?login=qr", request.path)
        assertEquals("text/plain", request.getHeader("Content-Type")?.substringBefore(';'))
        assertEquals("example.test:3080", request.getHeader("Host"))
        assertEquals(token, request.body.readUtf8())
        val granted = outcome as RemoteCookieGrant.Granted
        assertEquals("dsh-remote-test=cookie-value", granted.cookie)
        assertNotNull(granted.expiresAtMillis)
    }

    @Test
    fun `qr exchange reports a used invitation as refused`() = runTest {
        server.enqueue(MockResponse().setResponseCode(410))
        val outcome = HarnessRemoteLogin.exchangeQr(
            server.url("/").toString(), token, OkHttpClient(), "example.test:3080",
        )
        assertEquals(410, (outcome as RemoteCookieGrant.Refused).status)
    }

    @Test
    fun `pairing request poll and completion use the anonymous JSON routes`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"id":"${credential.id}","secret":"${credential.secret}","code":"ABCD2345","authority":"http://example.test:3080","sourceIp":null,"expiresInMs":300000,"pollIntervalMs":2000}""",
            ),
        )
        val created = HarnessRemoteLogin.createPairing(
            server.url("/").toString(), credential, OkHttpClient(), "example.test:3080",
        ) as PairingCreateOutcome.Created
        assertEquals("ABCD2345", created.ticket.code)
        assertEquals(2000L, created.ticket.pollIntervalMs)
        val request = server.takeRequest()
        assertEquals("/pairing/request", request.path)
        assertEquals("application/json", request.getHeader("Content-Type")?.substringBefore(';'))
        val body = request.body.readUtf8()
        assertTrue(body.contains(credential.id))
        assertTrue(body.contains(credential.secret))

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"pending"}"""))
        assertTrue(
            HarnessRemoteLogin.pollPairing(
                server.url("/").toString(), credential, false, OkHttpClient(), "example.test:3080",
            ) == PairingPollOutcome.Pending,
        )
        assertEquals("/pairing/status", server.takeRequest().path)

        server.enqueue(
            MockResponse().setResponseCode(200)
                .setBody("""{"status":"completed"}""")
                .addHeader("Set-Cookie", "dsh-remote-test=pairing-cookie; Max-Age=60; Path=/; HttpOnly"),
        )
        val completed = HarnessRemoteLogin.pollPairing(
            server.url("/").toString(), credential, false, OkHttpClient(), "example.test:3080",
        ) as PairingPollOutcome.Completed
        assertEquals("dsh-remote-test=pairing-cookie", completed.cookie)
        assertNotNull(completed.expiresAtMillis)
    }

    @Test
    fun `pairing cancel posts to the cancel route and maps denial`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"cancelled"}"""))
        assertEquals(
            PairingPollOutcome.Cancelled,
            HarnessRemoteLogin.pollPairing(
                server.url("/").toString(), credential, cancel = true, OkHttpClient(), "example.test:3080",
            ),
        )
        assertEquals("/pairing/cancel", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"denied"}"""))
        assertEquals(
            PairingPollOutcome.Denied,
            HarnessRemoteLogin.pollPairing(
                server.url("/").toString(), credential, false, OkHttpClient(), "example.test:3080",
            ),
        )
    }

    @Test
    fun `qr login link parser accepts harness roots and rejects other URLs`() {
        val valid = parseQrLoginLink("http://192.168.1.5:3080/?login=qr#$token")
        assertEquals(QrLoginLink(host = "192.168.1.5", port = 3080, useTls = false, token = token), valid)
        val https = parseQrLoginLink("https://harness.example/?login=qr#$token")
        assertEquals(QrLoginLink(host = "harness.example", port = 443, useTls = true, token = token), https)

        assertNull(parseQrLoginLink("http://192.168.1.5:3080/?login=qr#short"))
        assertNull(parseQrLoginLink("http://192.168.1.5:3080/#$token"))
        assertNull(parseQrLoginLink("http://192.168.1.5:3080/?login=qr&token=$token#$token"))
        assertNull(parseQrLoginLink("http://192.168.1.5:3080/dsh/?login=qr#$token"))
        assertNull(parseQrLoginLink("ftp://192.168.1.5:3080/?login=qr#$token"))
    }
}
