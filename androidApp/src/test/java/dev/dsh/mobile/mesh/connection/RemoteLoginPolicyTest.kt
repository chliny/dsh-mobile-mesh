package dev.dsh.mobile.mesh.connection

import dev.dsh.mobile.mesh.core.wire.QrLoginLink
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteLoginPolicyTest {
    @Test
    fun `qr login is accepted only for the authority and scheme the cookie will use`() {
        val direct = HostConfig("direct", "direct", "192.0.2.10", 3080)
        assertTrue(direct.matchesQrLoginLink(QrLoginLink("192.0.2.10", 3080, false, "token")))
        assertFalse(direct.matchesQrLoginLink(QrLoginLink("192.0.2.11", 3080, false, "token")))
        assertFalse(direct.matchesQrLoginLink(QrLoginLink("192.0.2.10", 3080, true, "token")))

        val ssh = HostConfig(
            "ssh", "ssh", "192.0.2.10", 3080,
            sshEnabled = true, sshDshHost = "127.0.0.1",
        )
        assertTrue(ssh.matchesQrLoginLink(QrLoginLink("127.0.0.1", 3080, false, "token")))
        assertFalse(ssh.matchesQrLoginLink(QrLoginLink("192.0.2.10", 3080, false, "token")))

        val forwardedTls = HostConfig(
            "ssh", "ssh", "192.0.2.10", 3080,
            useTls = true, sshEnabled = true, sshDshHost = "dsh.internal",
        )
        assertTrue(forwardedTls.matchesQrLoginLink(QrLoginLink("dsh.internal", 3080, true, "token")))
        assertFalse(forwardedTls.matchesQrLoginLink(QrLoginLink("dsh.internal", 3080, false, "token")))
        assertFalse(forwardedTls.matchesQrLoginLink(QrLoginLink("192.0.2.10", 3080, true, "token")))
    }
}
