package dev.dsh.mobile.mesh.core.wire

import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetLabel
import dev.dsh.mobile.mesh.core.wire.dto.AuxiliaryAutomatic
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResource
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentResourcesCheckRequest
import dev.dsh.mobile.mesh.core.wire.dto.EnvironmentUpdateRequest
import dev.dsh.mobile.mesh.core.wire.dto.FinishReason
import dev.dsh.mobile.mesh.core.wire.dto.JobStatus
import dev.dsh.mobile.mesh.core.wire.dto.JobView
import dev.dsh.mobile.mesh.core.wire.dto.LlmFailure
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry
import dev.dsh.mobile.mesh.core.wire.dto.SessionResumeQueueRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionWireHeader
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeBases
import dev.dsh.mobile.mesh.core.wire.dto.WorktreeUiState
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceFollowFrame
import java.io.InputStream
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Harness 0.4.0-alpha.1 wire forms and the routes the app adds for them. */
class Harness040Alpha1WireTest {
    private class Stub(private val value: String) : RpcTransport {
        var path = ""
        var args = JsonObject(emptyMap())

        override suspend fun <T> download(
            path: String,
            consume: (String?, String?, InputStream) -> T,
        ): T = error("download not expected")

        override suspend fun upload(
            path: String,
            contentType: String,
            contentLength: Long,
            body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("upload not expected")

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            this.path = path
            val request = Json.parseToJsonElement(body).jsonObject
            args = request.getValue("payload").jsonObject.getValue("args").jsonObject
            return RpcHttpResponse(
                200,
                """{"type":"server-response","rpcId":"${request.getValue("rpcId").jsonPrimitive.content}","result":{"ok":true,"value":$value}}""",
            )
        }
    }

    @Test
    fun `new session workspace and preset routes keep their exact request argument names`() = runTest {
        val stub = Stub("""{"accepted":true}""")
        assertTrue(DshApiClient(stub).sessionResumeQueue(SessionResumeQueueRequest("s")) is RpcResult.Ok)
        assertEquals("/api/session/resumeQueue", stub.path)
        assertEquals(setOf("request"), stub.args.keys)
        val resumeRequest = stub.args.getValue("request").jsonObject
        assertEquals("s", resumeRequest.getValue("sessionId").jsonPrimitive.content)

        val resources = listOf(EnvironmentResource("dir", "/work/app"))
        val envStub = Stub("""{"environment":{"environmentId":"e","resources":[]}}""")
        DshApiClient(envStub).workspaceUpdateEnvironment(EnvironmentUpdateRequest("e", resources))
        assertEquals("/api/workspace/updateEnvironment", envStub.path)
        val envRequest = envStub.args.getValue("request").jsonObject
        assertEquals("e", envRequest.getValue("environmentId").jsonPrimitive.content)
        assertEquals(1, envRequest.getValue("resources").jsonArray.size)

        val checkStub = Stub("""{"unavailable":[{"kind":"dir","path":"/gone"}]}""")
        DshApiClient(checkStub).workspaceCheckResources(
            EnvironmentResourcesCheckRequest(listOf(EnvironmentResource("dir", "/gone"))),
        )
        assertEquals("/api/workspace/checkResources", checkStub.path)
        val checkRequest = checkStub.args.getValue("request").jsonObject
        assertEquals(
            "/gone",
            checkRequest.getValue("resources").jsonArray.single().jsonObject.getValue("path").jsonPrimitive.content,
        )

        val labelStub = Stub("""{"id":"standard","name":"Standard","description":"Default"}""")
        val label = DshApiClient(labelStub).agentPresetLabel("s")
        assertEquals("/api/agentPresets/label", labelStub.path)
        assertEquals(setOf("agentId"), labelStub.args.keys)
        assertEquals("s", labelStub.args.getValue("agentId").jsonPrimitive.content)
        assertEquals("Standard", (label as RpcResult.Ok).value?.name)
        assertEquals(
            AgentPresetLabel("standard", "Standard", "Default"),
            label.value,
        )

        val nullLabel = DshApiClient(Stub("null")).agentPresetLabel("s") as RpcResult.Ok
        assertNull(nullLabel.value)
    }

    @Test
    fun `worktreeUi routes send full refs explicit nulls and the fetch retry flag`() = runTest {
        val stub = Stub("""{"current":{"ref":"refs/heads/main","name":"main"},"defaults":[],"local":[],"remotes":[]}""")
        DshApiClient(stub).worktreeUiBases("s", "ma")
        assertEquals("/api/worktreeUi/worktreeBases", stub.path)
        assertEquals("s", stub.args.getValue("sessionId").jsonPrimitive.content)
        assertEquals("ma", stub.args.getValue("query").jsonPrimitive.content)

        DshApiClient(stub).worktreeUiRequestWorktree("s", "refs/heads/main", null)
        assertEquals("/api/worktreeUi/requestWorktree", stub.path)
        assertEquals("refs/heads/main", stub.args.getValue("from").jsonPrimitive.content)
        assertEquals(JsonNull, stub.args.getValue("name"))

        DshApiClient(stub).worktreeUiRetryWorktree("s", fetch = true)
        assertEquals("/api/worktreeUi/retryWorktree", stub.path)
        assertEquals(true, stub.args.getValue("fetch").jsonPrimitive.content.toBoolean())

        DshApiClient(stub).worktreeUiCleanup("s")
        assertEquals("/api/worktreeUi/worktreeCleanup", stub.path)
        assertEquals(JsonNull, stub.args.getValue("revision"))
    }

    @Test
    fun `workspace environment follow frames and old baselines decode together`() {
        val baseline = decodeFromString<WorkspaceFollowFrame>(
            """{"type":"baseline","value":{"items":[{"workspaceId":"w","defaultEnvironmentId":"e","path":"/repo","title":"Repo","createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}],"environments":[{"environmentId":"e","resources":[{"kind":"dir","path":"/repo"},{"kind":"dir","path":"/extra"}],"createdAt":"2026-01-01T00:00:00Z","updatedAt":"2026-01-01T00:00:00Z"}],"archivedSessionIds":[]}}""",
        ) as WorkspaceFollowFrame.Baseline
        assertEquals("e", baseline.value.items.single().defaultEnvironmentId)
        assertEquals(listOf("/repo", "/extra"), baseline.value.environments.single().resources.map { it.path })

        val old = decodeFromString<WorkspaceFollowFrame>(
            """{"type":"baseline","value":{"items":[{"workspaceId":"w","path":"/repo","title":"Repo","createdAt":"","updatedAt":""}],"archivedSessionIds":[]}}""",
        ) as WorkspaceFollowFrame.Baseline
        assertEquals("", old.value.items.single().defaultEnvironmentId)
        assertTrue(old.value.environments.isEmpty())

        val changed = decodeFromString<WorkspaceFollowFrame>(
            """{"type":"environment","environment":{"environmentId":"e","resources":[{"kind":"dir","path":"/repo"}]}}""",
        ) as WorkspaceFollowFrame.Environment
        assertEquals("e", changed.environment.environmentId)
        val removed = decodeFromString<WorkspaceFollowFrame>(
            """{"type":"environmentRemoved","environmentId":"e"}""",
        ) as WorkspaceFollowFrame.EnvironmentRemoved
        assertEquals("e", removed.environmentId)
    }

    @Test
    fun `worktreeUi state carries fetch name and refs missing from the legacy panel shape`() {
        val state = decodeFromString<WorktreeUiState>(
            """
            {
              "directory": "/work/repo",
              "checkout": { "state": "ready", "checkout": { "branch": "main", "commit": "abc1234" } },
              "worktree": {
                "editable": true,
                "namePrefix": "team-",
                "blocker": null,
                "request": { "from": "refs/heads/main", "name": null },
                "creation": {
                  "phase": "fetch", "branch": "team-abc", "from": "refs/remotes/origin/main",
                  "fetch": true, "held": true
                },
                "waiting": "creation"
              }
            }
            """.trimIndent(),
        )
        assertEquals("team-", state.worktree.namePrefix)
        assertEquals("refs/heads/main", state.worktree.request?.from)
        assertNull(state.worktree.request?.name)
        assertEquals("fetch", state.worktree.creation?.phase)
        assertEquals(true, state.worktree.creation?.fetch)
        assertEquals("refs/remotes/origin/main", state.worktree.creation?.from)

        val bases = decodeFromString<WorktreeBases>(
            """
            {
              "current": { "ref": "refs/heads/main", "name": "main" },
              "defaults": [{ "ref": "refs/remotes/origin/main", "name": "origin/main", "remote": "origin" }],
              "local": [{ "ref": "refs/heads/dev", "name": "dev" }],
              "remotes": [{ "name": "origin", "repository": "owner/repo", "branches": [{ "ref": "refs/remotes/origin/dev", "name": "origin/dev" }] }]
            }
            """.trimIndent(),
        )
        assertEquals("refs/heads/dev", bases.local.single().ref)
        assertEquals("owner/repo", bases.remotes.single().repository)
        assertEquals("refs/remotes/origin/dev", bases.remotes.single().branches.single().ref)
    }

    @Test
    fun `model catalog auxiliary fields are optional and label shapes stay display-only`() {
        val old = decodeFromString<ModelCatalog>(
            """{"default":{"provider":"p","model":"m"},"groups":[]}""",
        )
        assertNull(old.auxiliarySlots)
        assertNull(old.auxiliaryAutomatic)

        val modern = decodeFromString<ModelCatalog>(
            """
            {
              "default": { "provider": "p", "model": "m" },
              "groups": [],
              "auxiliarySlots": [{
                "rowId": "auto-review", "settingsNs": "auxiliary-model-review", "notice": "fullAccess",
                "id": "review", "label": { "en": "Review", "zh": "审阅" },
                "defaultModel": "auxiliary", "defaultEffort": "lowest"
              }],
              "auxiliaryAutomatic": { "provider": "p", "model": "flash" }
            }
            """.trimIndent(),
        )
        val slot = modern.auxiliarySlots!!.single()
        assertEquals("auxiliary-model-review", slot.settingsNs)
        assertEquals("Review", slot.label?.resolve(listOf("en")))
        assertEquals("审阅", slot.label?.resolve(listOf("zh")))
        assertEquals(AuxiliaryAutomatic.Route("p", "flash"), modern.auxiliaryAutomatic)
        val primary = decodeFromString<ModelCatalog>(
            """{"default":{"provider":"p","model":"m"},"groups":[],"auxiliaryAutomatic":"primary"}""",
        )
        assertEquals(AuxiliaryAutomatic.Primary, primary.auxiliaryAutomatic)
    }

    @Test
    fun `follow header schedule workspace job description and finish fields decode`() {
        val header = decodeFromString<SessionWireHeader>(
            """{"version":2,"id":"s","createdAt":1,"cwd":"/work/repo","isSeeded":false,"agentPreset":"standard"}""",
        )
        assertEquals("/work/repo", header.cwd)
        assertEquals("standard", header.agentPreset)
        val oldHeader = decodeFromString<SessionWireHeader>("""{"version":2,"id":"s","createdAt":1}""")
        assertNull(oldHeader.cwd)

        val schedule = decodeFromString<ScheduleCatalogEntry>(
            """{"id":"t","kind":"rrule","title":"T","prompt":"P","scheduledAt":"2026-12-01T00:00:00Z","status":"active","rrule":"RRULE","target":{"kind":"new_once","create":{"workspaceId":"w1","agentPreset":"standard"}}}""",
        )
        assertEquals("w1", schedule.target?.create?.workspaceId)
        assertEquals("standard", schedule.target?.create?.agentPreset)

        val job = decodeFromString<JobView>(
            """{"id":"j","kind":"bash","label":"bash","description":"Build the app","status":"running","startedAt":1,"attached":true}""",
        )
        assertEquals("Build the app", job.description)
        assertEquals(true, job.attached)
        val oldJob = decodeFromString<JobView>(
            """{"id":"j","kind":"bash","label":"Build","status":"running","startedAt":1}""",
        )
        assertNull(oldJob.description)
        assertNull(oldJob.attached)
        assertEquals(JobStatus.RUNNING, oldJob.status)

        val maxTokens = decodeFromString<FinishReason>("""{"kind":"max-tokens","maxTokens":2048}""")
        assertEquals(2048, (maxTokens as FinishReason.MaxTokens).maxTokens ?: 0)
        val failure = decodeFromString<LlmFailure>(
            """{"message":"cut","code":"max_tokens","requestId":"r","traceId":"t"}""",
        )
        assertEquals("t", failure.traceId)
        assertFalse(failure.message.isEmpty())
    }
}
