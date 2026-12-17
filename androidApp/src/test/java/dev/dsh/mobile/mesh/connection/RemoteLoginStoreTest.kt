package dev.dsh.mobile.mesh.connection

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import dev.dsh.mobile.mesh.core.wire.HarnessRemoteLogin
import dev.dsh.mobile.mesh.core.wire.PairingCreateOutcome
import dev.dsh.mobile.mesh.core.wire.PairingPollOutcome
import dev.dsh.mobile.mesh.core.wire.RemoteCookieGrant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** QR and pairing exchanges must persist the issued cookie where the API clients read it. */
class RemoteLoginStoreTest {
    @get:Rule val files = TemporaryFolder()

    @Test
    fun `qr and pairing sessions are stored for the configured harness endpoint`() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val server = MockWebServer().also { it.start() }
        try {
            val data = PreferenceDataStoreFactory.create(scope = scope) { files.newFile("login.preferences_pb") }
            val sessions = HarnessSessionStore(data, OkHttpClient())
            val host = HostConfig("host", "host", "example.test", 3080)
            val token = "A".repeat(43)

            server.enqueue(
                MockResponse().setResponseCode(204)
                    .addHeader("Set-Cookie", "dsh-remote-qr=qr-cookie; Max-Age=3600; Path=/; HttpOnly"),
            )
            val qr = sessions.exchangeQr(host, server.url("/").toString(), token)
            assertTrue(qr is RemoteCookieGrant.Granted)
            val qrRequest = server.takeRequest()
            assertEquals("\"Android\"", qrRequest.getHeader("sec-ch-ua-platform"))
            assertEquals("?1", qrRequest.getHeader("sec-ch-ua-mobile"))
            assertTrue(qrRequest.getHeader("User-Agent").orEmpty().startsWith("DSH Mobile Mesh/"))
            assertEquals("dsh-remote-qr=qr-cookie", sessions.cookie(host))
            assertNotNull(sessions.refreshAt(host))

            val credential = HarnessRemoteLogin.newPairingCredential()
            val otherHost = HostConfig("other", "other", "other.test", 3080)
            server.enqueue(
                MockResponse().setResponseCode(200).setBody(
                    """{"id":"${credential.id}","secret":"${credential.secret}","code":"WXYZ6789","authority":"http://other.test:3080","sourceIp":"192.0.2.10","expiresInMs":300000,"pollIntervalMs":1000}""",
                ),
            )
            assertTrue(sessions.createPairing(otherHost, server.url("/").toString(), credential) is PairingCreateOutcome.Created)
            server.enqueue(MockResponse().setResponseCode(200).setBody("""{"status":"pending"}"""))
            assertEquals(
                PairingPollOutcome.Pending,
                sessions.pollPairing(otherHost, server.url("/").toString(), credential),
            )
            server.enqueue(
                MockResponse().setResponseCode(200).setBody("""{"status":"completed"}""")
                    .addHeader("Set-Cookie", "dsh-remote-pair=pair-cookie; Max-Age=120; Path=/; HttpOnly"),
            )
            val completed = sessions.pollPairing(otherHost, server.url("/").toString(), credential)
            assertTrue(completed is PairingPollOutcome.Completed)
            assertEquals("dsh-remote-pair=pair-cookie", sessions.cookie(otherHost))
            assertEquals("dsh-remote-qr=qr-cookie", sessions.cookie(host))
        } finally {
            server.shutdown()
            scope.cancel()
        }
    }
}
