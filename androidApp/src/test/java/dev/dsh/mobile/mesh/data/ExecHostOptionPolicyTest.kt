package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.core.wire.RpcError
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The exec-host failure mapping keeps the Host's stable reason ids for localization. */
class ExecHostOptionPolicyTest {
    private fun details(json: String) = Json.parseToJsonElement(json)

    @Test
    fun `unavailable and refused keep their host and reason`() {
        val unavailable = ExecHostFailure.from(
            RpcError(
                code = "execHostOption/unavailable",
                message = "boom",
                details = details("""{"host":"dev","reason":"sshHostKeyUntrusted"}"""),
            ),
        )
        assertEquals(ExecHostFailure.Unavailable("dev", "sshHostKeyUntrusted"), unavailable)

        val refused = ExecHostFailure.from(
            RpcError(
                code = "execHostOption/refused",
                message = "locked",
                details = details("""{"host":"dev","reason":"sessionLocked"}"""),
            ),
        )
        assertEquals(ExecHostFailure.Refused("dev", "sessionLocked"), refused)

        // The local machine's refusal carries a null host.
        assertEquals(
            ExecHostFailure.Refused(null, "invalidSelection"),
            ExecHostFailure.from(
                RpcError(
                    code = "execHostOption/refused",
                    message = "no",
                    details = details("""{"host":null,"reason":"invalidSelection"}"""),
                ),
            ),
        )
    }

    @Test
    fun `not-a-directory keeps the missing path and its parent`() {
        val failure = ExecHostFailure.from(
            RpcError(
                code = "execHostOption/not-a-directory",
                message = "missing",
                details = details("""{"path":"/home/me/nope","parent":"/home/me"}"""),
            ),
        )
        assertEquals(ExecHostFailure.NotADirectory("/home/me/nope", "/home/me"), failure)
    }

    @Test
    fun `workspace failed keeps the host and directory it could not prepare`() {
        val failure = ExecHostFailure.from(
            RpcError(
                code = "execHostOption/workspace-failed",
                message = "read-only store",
                details = details("""{"host":"dev","cwd":"/srv/app"}"""),
            ),
        )
        assertEquals(ExecHostFailure.WorkspaceFailed("dev", "/srv/app"), failure)
    }

    @Test
    fun `unknown host and unrelated failures stay distinct`() {
        assertEquals(
            ExecHostFailure.UnknownHost,
            ExecHostFailure.from(RpcError("execHostOption/unknown-host", "gone", details("""{"handle":"x"}"""))),
        )
        assertEquals(
            ExecHostFailure.Other("timeout"),
            ExecHostFailure.from(RpcError("gateway/internal", "timeout", details("{}"))),
        )
    }

    @Test
    fun `connection log keeps only the newest lines`() {
        var lines = emptyList<String>()
        repeat(EXEC_HOST_CONNECT_LOG_LIMIT + 5) { lines = appendExecHostLog(lines, "line-$it") }
        assertEquals(EXEC_HOST_CONNECT_LOG_LIMIT, lines.size)
        assertEquals("line-5", lines.first())
        assertEquals("line-204", lines.last())
        assertTrue(EXEC_HOST_CONNECT_STAGES.contains("start"))
    }
}
