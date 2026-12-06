package dev.dsh.mobile.mesh.core.wire

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlinx.coroutines.test.runTest
import dev.dsh.mobile.mesh.core.wire.dto.CommandSubmitAttachment
import dev.dsh.mobile.mesh.core.wire.dto.EncodedFileUploadRequest
import dev.dsh.mobile.mesh.core.wire.dto.EncodedImageAttachment
import dev.dsh.mobile.mesh.core.wire.dto.ImageAttachmentRef
import dev.dsh.mobile.mesh.core.wire.dto.ForgeLocalScope
import dev.dsh.mobile.mesh.core.wire.dto.ForgeReviewerRef
import dev.dsh.mobile.mesh.core.forge.forgeReviewResolveWrite
import dev.dsh.mobile.mesh.core.wire.dto.SessionAttachmentRequest
import dev.dsh.mobile.mesh.core.wire.dto.PromptContentPart
import dev.dsh.mobile.mesh.core.wire.dto.SessionPromptRequest
import dev.dsh.mobile.mesh.core.wire.dto.SubagentPromptRequest
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceUnarchiveSessionRequest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The typert Remote gateway shares the ordinary client-request envelope: `{"args": …}` is the
 * *payload*, not the body, and the envelope's `method` must equal the path. Posting a bare body —
 * which is what this client used to do — is rejected before it reaches a handler, so these tests
 * pin the shape rather than merely the happy path.
 */
class DshApiClientRemoteTest {

    private class RecordingTransport(
        private val responder: (path: String, body: String) -> RpcHttpResponse,
    ) : RpcTransport {
        var lastPath: String? = null
        var lastBody: String? = null
        var lastDownloadPath: String? = null
        var downloadBytes: ByteArray = ByteArray(0)
        var lastUploadPath: String? = null
        var lastUploadContentType: String? = null
        var lastUploadLength: Long = -1
        var lastUploadBytes: ByteArray = ByteArray(0)
        var uploadResponder: (() -> RpcHttpResponse)? = null
        var rawBody: String? = null
        var downloadFailure: RpcTransportException? = null

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            lastPath = path
            lastBody = body
            return responder(path, body)
        }

        override suspend fun <T> download(
            path: String,
            consume: (String?, String?, InputStream) -> T,
        ): T {
            lastDownloadPath = path
            downloadFailure?.let { throw it }
            return if (rawBody != null) {
                consume("application/json", null, ByteArrayInputStream(rawBody!!.toByteArray()))
            } else {
                consume("application/zip", "attachment; filename=\"x.zip\"", ByteArrayInputStream(downloadBytes))
            }
        }

        override suspend fun upload(
            path: String,
            contentType: String,
            contentLength: Long,
            body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse {
            lastUploadPath = path
            lastUploadContentType = contentType
            lastUploadLength = contentLength
            lastUploadBytes = body.readBytes()
            onProgress?.invoke(lastUploadBytes.size.toLong())
            return uploadResponder?.invoke() ?: error("no upload responder")
        }
    }

    private fun client(transport: RpcTransport) = DshApiClient(transport = transport)

    private fun ok(rpcId: String, value: String) = RpcHttpResponse(
        status = 200,
        body = """{"type":"server-response","rpcId":"$rpcId","result":{"ok":true,"value":$value}}""",
    )

    @Test
    fun `mods band press sends the observed generation and agent id`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"generation":8,"tree":null}""")
        }
        val result = client(transport).modsPressBand("session-1", 7, "button-2")
        assertEquals("/api/claudeCodeMods/pressBand", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!
            .jsonObject["args"]!!.jsonObject
        assertEquals("session-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals(7L, args["generation"]!!.jsonPrimitive.content.toLong())
        assertEquals("button-2", args["actionId"]!!.jsonPrimitive.content)
        assertEquals(8L, (result as RpcResult.Ok).value.generation)
    }

    @Test
    fun `job kill calls fenced job remote`() = runTest {
        val transport = RecordingTransport { path, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"outcome":"requested"}""")
        }

        val result = client(transport).jobKill(
            dev.dsh.mobile.mesh.core.wire.dto.JobKillRequest(sessionId = "s-1", jobId = "bash-2"),
        )

        assertEquals("/api/job/kill", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals("s-1", args["request"]!!.jsonObject["sessionId"]!!.jsonPrimitive.content)
        assertEquals("bash-2", args["request"]!!.jsonObject["jobId"]!!.jsonPrimitive.content)
        assertEquals("requested", (result as RpcResult.Ok).value.outcome)
    }

    @Test
    fun `attachment read sends the legacy id and the complete reference together`() = runTest {
        // 0.2.2 replaced `attachmentId` with the complete reference. Both Host generations
        // discard the request member they do not declare, so one request keeps image viewing
        // working across the upgrade without a capability probe.
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"attachment":{"attachmentId":"sha256:abc","mediaType":"image/png","bytes":3,"width":1,"height":1},"data":"AAAA"}""")
        }
        val ref = ImageAttachmentRef(
            attachmentId = "sha256:abc",
            mediaType = "image/png",
            bytes = 3,
            width = 1,
            height = 1,
        )
        val result = client(transport).sessionAttachment(
            SessionAttachmentRequest(sessionId = "s-1", attachmentId = "sha256:abc", attachment = ref),
        )
        assertEquals("/api/session/attachment", transport.lastPath)
        val request = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!
            .jsonObject["args"]!!.jsonObject["request"]!!.jsonObject
        assertEquals("s-1", request["sessionId"]!!.jsonPrimitive.content)
        assertEquals("sha256:abc", request["attachmentId"]!!.jsonPrimitive.content)
        val attachment = request["attachment"]!!.jsonObject
        assertEquals("sha256:abc", attachment["attachmentId"]!!.jsonPrimitive.content)
        assertEquals("image/png", attachment["mediaType"]!!.jsonPrimitive.content)
        assertEquals(3L, attachment["bytes"]!!.jsonPrimitive.content.toLong())
        assertEquals("AAAA", (result as RpcResult.Ok).value.data)
    }

    @Test
    fun `protocol probe reads raw session summary field without decoding defaults`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"items":[{"sessionId":"one","agentAvailable":true}]}""")
        }
        val result = client(transport).sessionListProbe() as RpcResult.Ok
        assertEquals("/api/session/list", transport.lastPath)
        assertTrue(result.value.jsonObject["items"]!!.jsonArray[0].jsonObject.containsKey("agentAvailable"))
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertTrue(args.containsKey("_request"))
    }

    @Test
    fun `session search uses the same remote and request shape as the web client`() = runTest {
        // The web sidebar calls `session.search({ query })`; the app must post the same
        // `session/search` Remote with the `request` parameter, or the two surfaces search
        // different content.
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"items":[{"sessionId":"s-1","snippet":"…needle…"}],"hasMore":true}""")
        }

        val result = client(transport).sessionSearch("needle") as RpcResult.Ok

        assertEquals("/api/session/search", transport.lastPath)
        val request = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!
            .jsonObject["args"]!!.jsonObject["request"]!!.jsonObject
        assertEquals("needle", request["query"]!!.jsonPrimitive.content)
        assertEquals("s-1", result.value.items.single().sessionId)
        assertEquals("…needle…", result.value.items.single().snippet)
        assertTrue(result.value.hasMore)
    }

    @Test
    fun `session projections calls the named request remote`() = runTest {
        val transport = RecordingTransport { path, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"asOfSeq":17,"values":{"subagentCatalog":[]}}""")
        }

        val result = client(transport).sessionProjections(
            dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest("s-1"),
        )

        assertEquals("/api/session/projections", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals("s-1", args["request"]!!.jsonObject["sessionId"]!!.jsonPrimitive.content)
        assertEquals(17, (result as RpcResult.Ok).value!!.asOfSeq)
    }

    @Test
    fun `permission catalog reads modern catalog remote`() = runTest {
        val transport = RecordingTransport { path, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"options":[{"value":"workspace-write","name":"Workspace write"}]}""")
        }

        val result = client(transport).permissionPresetsCatalog()

        assertEquals("/api/permissionPresets/catalog", transport.lastPath)
        assertTrue((result as RpcResult.Ok).value.jsonObject["options"]!!.jsonArray.isNotEmpty())
    }

    @Test
    fun `parameterless GET probe distinguishes a registered route from missing API without fake coordinates`() = runTest {
        val transport = RecordingTransport { _, _ -> error("not used") }
        val api = client(transport)
        transport.downloadFailure = RpcTransportException(400, "Invalid change summary coordinates")
        assertEquals(true, (api.probeGetRoute("changes.summary") as RpcResult.Ok).value)
        assertEquals("/api/changes.summary", transport.lastDownloadPath)
        transport.downloadFailure = RpcTransportException(404, "Not found")
        assertEquals(false, (api.probeGetRoute("changes.diff") as RpcResult.Ok).value)
        assertEquals("/api/changes.diff", transport.lastDownloadPath)
        transport.downloadFailure = RpcTransportException(401, "Unauthenticated")
        assertEquals("unauthenticated", (api.probeGetRoute("changes.summary") as RpcResult.Err).error.code)
        transport.downloadFailure = null
        assertEquals(true, (api.probeGetRoute("changes.summary") as RpcResult.Ok).value)
    }

    @Test
    fun `changes summary reads the authenticated json route`() = runTest {
        val transport = RecordingTransport { _, _ -> error("not used") }
        transport.rawBody = """{"turn":3,"files":[{"path":"src/A.kt","display":"src/A.kt","added":2,"deleted":1}],"total":1,"added":2,"deleted":1}"""

        val result = client(transport).changesSummary("session/7", 42)

        assertEquals("/api/changes.summary?sessionId=session%2F7&seq=42", transport.lastDownloadPath)
        assertEquals(3, (result as RpcResult.Ok).value.turn)
        assertEquals("src/A.kt", result.value.previewPath(result.value.files.single()))
    }

    @Test
    fun `historical changes preview the original file after the working directory moves`() = runTest {
        val transport = RecordingTransport { _, _ -> error("not used") }
        val api = client(transport)
        transport.rawBody = """{"turn":3,"cwd":"/project/first","files":[{"path":"src/A.kt","display":"src/A.kt","added":2,"deleted":1}],"total":1,"added":2,"deleted":1}"""
        val beforeMove = (api.changesSummary("session-7", 42) as RpcResult.Ok).value
        transport.rawBody = """{"turn":4,"cwd":"/project/second","files":[{"path":"src/A.kt","display":"src/A.kt","added":2,"deleted":1}],"total":1,"added":2,"deleted":1}"""
        val afterMove = (api.changesSummary("session-7", 53) as RpcResult.Ok).value

        assertEquals("/project/first/src/A.kt", beforeMove.previewPath(beforeMove.files.single()))
        assertEquals("/project/second/src/A.kt", afterMove.previewPath(afterMove.files.single()))
    }

    @Test
    fun `changes diff preserves text and unified hunk data`() = runTest {
        val transport = RecordingTransport { _, _ -> error("not used") }
        transport.rawBody = """{"kind":"text","path":"A.kt","display":"A.kt","before":true,"after":true,"coarse":false,"hunks":[{"oldStart":1,"oldLines":1,"newStart":1,"newLines":2,"lines":["-old","+new"]}]}"""

        val result = client(transport).changesDiff("s", 9, 0)

        val diff = (result as RpcResult.Ok).value as dev.dsh.mobile.mesh.core.wire.dto.ChangesDiff.Text
        assertEquals("A.kt", diff.path)
        assertEquals(listOf("-old", "+new"), diff.hunks.single().lines)
    }

    @Test
    fun `workspace files list posts scope id and non-empty root path`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "{\"path\":\"\",\"entries\":[],\"truncated\":false}")
        }
        val result = client(transport).workspaceFilesList("session-7", "")

        assertTrue(result is RpcResult.Ok)
        assertEquals("/api/workspaceFiles/list", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("workspaceFileScopeId", "path"), args.keys)
        assertEquals("session-7", args["workspaceFileScopeId"]!!.jsonPrimitive.content)
        assertEquals(".", args["path"]!!.jsonPrimitive.content)
    }

    @Test
    fun `workspace full read falls back when the modern byte route is absent`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, body ->
            paths += path
            if (path.endsWith("/workspaceFiles/readBytes")) {
                throw RpcTransportException(404, "carrier returned HTTP 404")
            }
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"absolutePath":"/work/legacy.txt","version":"v1","offset":0,"data":[214,208,206,196],"eof":true}""")
        }

        val result = client(transport).workspaceFilesReadAll("session-7", "legacy.txt")

        assertTrue(result is RpcResult.Ok)
        assertEquals(listOf("/api/workspaceFiles/readBytes", "/api/workspaceFiles/readAll"), paths)
        assertEquals(4, (result as RpcResult.Ok).value.data.size)
    }

    @Test
    fun `an older readBytes descriptor falls back to readAll instead of failing the file`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, body ->
            paths += path
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            if (path.endsWith("/workspaceFiles/readBytes")) {
                RpcHttpResponse(
                    200,
                    """{"type":"server-response","rpcId":"$rpcId","result":{"ok":false,"error":{"code":"bad-request","message":"args fields do not match the descriptor: unexpected \"options\""}}}""",
                )
            } else {
                ok(rpcId, """{"absolutePath":"/work/legacy.txt","version":"v1","offset":0,"data":[214,208,206,196],"eof":true}""")
            }
        }

        val result = client(transport).workspaceFilesReadAll("session-7", "legacy.txt")

        assertTrue(result is RpcResult.Ok)
        assertEquals(listOf("/api/workspaceFiles/readBytes", "/api/workspaceFiles/readAll"), paths)
    }

    @Test
    fun `workspace files list preserves whitespace-only directory names`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"path":" ","entries":[],"truncated":false}""")
        }
        assertTrue(client(transport).workspaceFilesList("session-7", " ") is RpcResult.Ok)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(" ", args["path"]!!.jsonPrimitive.content)
    }

    @Test
    fun `commands list posts a client-request envelope with agentId in args`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(
                rpcId,
                """[{"name":"permission","description":"Switch","definitionId":"@deepseek-ai/dsh-permission-presets","input":{"hint":"<preset>"}},""" +
                    """{"name":"goal","description":"Set","input":{"hint":"<objective>","attachments":true}}]""",
            )
        }
        val result = client(transport).commandsList("session-1")

        assertEquals("/api/commands/list", transport.lastPath)
        val envelope = Json.parseToJsonElement(transport.lastBody!!).jsonObject
        assertEquals("client-request", envelope["type"]!!.jsonPrimitive.content)
        assertEquals("commands/list", envelope["method"]!!.jsonPrimitive.content)
        assertTrue(envelope["rpcId"]!!.jsonPrimitive.content.isNotBlank())

        // The gateway matches arg names against the descriptor exactly: the session-addressed
        // parameter is `agentId`, and an unexpected key fails the whole call.
        val args = envelope["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId"), args.keys)
        assertEquals("session-1", args["agentId"]!!.jsonPrimitive.content)

        val commands = (result as RpcResult.Ok).value
        assertEquals(2, commands.size)
        assertEquals("permission", commands.first().name)
        assertEquals("@deepseek-ai/dsh-permission-presets", commands.first().definitionId)
        assertEquals("<preset>", commands.first().input?.hint)
        // `input.attachments` is only ever sent as true, so a descriptor without the key is a
        // command that takes none — which is every command but `/goal` and `/plan`.
        assertFalse(commands.first().acceptsAttachments)
        assertTrue(commands.last().acceptsAttachments)
    }

    @Test
    fun `native path request uses the current path action contract without a session id`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"opened":true}""")
        }
        client(transport).openHostPath("/home/work/report.txt", action = "reveal")
        val request = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!
            .jsonObject["args"]!!.jsonObject["request"]!!.jsonObject
        assertEquals(setOf("path", "action"), request.keys)
        assertEquals("reveal", request["action"]!!.jsonPrimitive.content)
        // Harness 0.2.3 moved the native opener out of the `session` namespace.
        assertEquals("/api/desktopFiles/open", transport.lastPath)
    }

    @Test
    fun `native path open falls back to the legacy session route when desktopFiles is absent`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, body ->
            paths.add(path)
            if (path == "/api/desktopFiles/open") throw RpcTransportException(404, "carrier returned HTTP 404")
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"opened":true}""")
        }
        val result = client(transport).openHostPath("/home/work/report.txt")
        assertEquals(listOf("/api/desktopFiles/open", "/api/session/openWorkspacePath"), paths)
        assertTrue((result as RpcResult.Ok).value.opened)
    }

    @Test
    fun `a failing desktopFiles opener is not retried on the legacy route`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, body ->
            paths.add(path)
            if (path == "/api/desktopFiles/open") {
                val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
                RpcHttpResponse(
                    status = 200,
                    body = """{"type":"server-response","rpcId":"$rpcId","result":{"ok":false,""" +
                        """"error":{"code":"gateway/bad-request","message":"Path has no verified Host path"}}}""",
                )
            } else {
                val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
                ok(rpcId, """{"opened":true}""")
            }
        }
        val result = client(transport).openHostPath("/etc/shadow")
        // Only a 404 says the route is absent. A refusal from a route that exists must reach the
        // caller, or a Host that intentionally rejected the path would be asked again elsewhere.
        assertEquals(listOf("/api/desktopFiles/open"), paths)
        assertEquals("gateway/bad-request", (result as RpcResult.Err).error.code)
    }

    @Test
    fun `desktop availability falls back to the legacy route a pre-0_2_3 host serves`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, body ->
            paths.add(path)
            if (path == "/api/desktopFiles/canOpen") throw RpcTransportException(404, "carrier returned HTTP 404")
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "true")
        }
        val result = client(transport).canOpenHostDesktop()
        assertEquals(listOf("/api/desktopFiles/canOpen", "/api/session/canOpenWorkspacePath"), paths)
        assertTrue((result as RpcResult.Ok).value)
    }

    @Test
    fun `desktop availability never reads a transport failure as a missing route`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, _ ->
            paths.add(path)
            throw RpcTransportException(401, "harness has no browser session for this client (HTTP 401)")
        }
        val result = client(transport).canOpenHostDesktop()
        // A 401 is about the caller, not about the route: falling through to the legacy spelling
        // would turn one authentication refusal into two identical ones.
        assertEquals(listOf("/api/desktopFiles/canOpen"), paths)
        assertEquals("unauthenticated", (result as RpcResult.Err).error.code)
    }

    @Test
    fun `model catalog falls back to the legacy session route when models is absent`() = runTest {
        val paths = mutableListOf<String>()
        val transport = RecordingTransport { path, body ->
            paths.add(path)
            if (path == "/api/models/catalog") throw RpcTransportException(404, "carrier returned HTTP 404")
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"default":{"provider":"p","model":"m"},"groups":[],"failures":[]}""")
        }
        val result = client(transport).modelCatalog()
        assertEquals(listOf("/api/models/catalog", "/api/session/modelCatalog"), paths)
        assertEquals("m", (result as RpcResult.Ok).value.default.model)
    }

    @Test
    fun `pin sends a session request and preserves server pin order`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"pinnedSessionIds":["s2","s1"]}""")
        }
        val result = client(transport).workspacePinSession("s2")
        assertEquals("/api/workspace/pinSession", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals("s2", args["request"]!!.jsonObject["sessionId"]!!.jsonPrimitive.content)
        assertEquals(listOf("s2", "s1"), (result as RpcResult.Ok).value.pinnedSessionIds)
    }

    @Test
    fun `agent team selection posts the session and enabled flag to its own remote`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "null")
        }
        val result = client(transport).agentTeamSetEnabled("session-1", true)
        assertEquals("/api/agentTeams/setEnabled", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "enabled"), args.keys)
        assertEquals("session-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals("true", args["enabled"]!!.jsonPrimitive.content)
        assertTrue(result is RpcResult.Ok)
    }

    @Test
    fun `session reference candidates use the server supplied canonical mention`() = runTest {
        val mention = "@[Study](dsh-session:source-2)"
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """[{"sessionId":"source-2","label":"Study","sameWorkspace":true,"createdAt":100,"mention":"$mention"}]""")
        }
        val result = client(transport).sessionReferenceCandidates("target-1", "")
        assertEquals("/api/sessionReferenceResolver/candidates", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!).jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals("target-1", args["agentId"]!!.jsonPrimitive.content)
        assertEquals("", args["query"]!!.jsonPrimitive.content)
        assertEquals(mention, (result as RpcResult.Ok).value.single().mention)
    }

    @Test
    fun `malformed command catalog is an error rather than a fabricated empty catalog`() = runTest {
        for (value in listOf("{}", """[{"name":"valid"},{}]""")) {
            val transport = RecordingTransport { _, body ->
                val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
                ok(rpcId, value)
            }
            val result = client(transport).commandsList("session-1")
            assertEquals("internal", (result as RpcResult.Err).error.code)
            assertTrue(result.error.message.contains("commands/list"))
        }
    }

    @Test
    fun `a 0-1-2 catalog's images flag is not read as attachments`() = runTest {
        // The key was renamed upstream; a host still sending the old one declares nothing this
        // client understands, and the composer must refuse rather than send attachments a
        // 0.1.3 executor would not be told about.
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """[{"name":"goal","description":"Set","input":{"hint":"<objective>","images":true}}]""")
        }
        val commands = (client(transport).commandsList("session-1") as RpcResult.Ok).value
        assertFalse(commands.single().acceptsAttachments)
    }

    @Test
    fun `a command is always sent the three-argument shape`() = runTest {
        // The third argument is named after the host method's own parameter, because the gateway
        // matches args by parameter name and refuses a missing key as readily as an unexpected
        // one. 0.1.3 renamed it from `images` to `submittedAttachments` when files joined.
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "{}")
        }
        client(transport).commandsExecute("session-2", "/compact")

        assertEquals("/api/commands/execute", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "line", "submittedAttachments"), args.keys)
        assertEquals(0, args["submittedAttachments"]!!.jsonArray.size)
    }

    @Test
    fun `an older gateway descriptor using images is retried with its legacy field`() = runTest {
        var calls = 0
        val transport = RecordingTransport { _, body ->
            calls++
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            if (calls == 1) {
                RpcHttpResponse(
                    200,
                    """{"type":"server-response","rpcId":"$rpcId","result":{"ok":false,"error":{"code":"bad-request","message":"args fields do not match the descriptor: missing \\\"images\\\"; unexpected \\\"submittedAttachments\\\""}}}""",
                )
            } else {
                ok(rpcId, "{}")
            }
        }
        client(transport).commandsExecute("session-2", "/permission full-access")

        assertEquals(2, calls)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "line", "images"), args.keys)
        assertEquals(0, args["images"]!!.jsonArray.size)
    }

    @Test
    fun `a command carries the composer's images and files with their discriminators`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "{}")
        }
        client(transport).commandsExecute(
            "session-2",
            "/goal ship it",
            listOf(
                EncodedImageAttachment("image/png", "AAAA").asSubmit(),
                CommandSubmitAttachment.File(receiptId = "receipt-9"),
            ),
        )

        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        val attachments = args["submittedAttachments"]!!.jsonArray
        val image = attachments[0].jsonObject
        assertEquals("image", image["type"]!!.jsonPrimitive.content)
        assertEquals("image/png", image["mediaType"]!!.jsonPrimitive.content)
        assertEquals("AAAA", image["data"]!!.jsonPrimitive.content)
        // explicitNulls = false: an absent display name is an absent key, not a null one.
        assertEquals(setOf("type", "mediaType", "data"), image.keys)
        val file = attachments[1].jsonObject
        assertEquals("file", file["type"]!!.jsonPrimitive.content)
        assertEquals("receipt-9", file["receiptId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a 404 becomes capability-unavailable rather than a connection failure`() = runTest {
        val transport = RecordingTransport { _, _ ->
            throw RpcTransportException(404, "carrier returned HTTP 404")
        }
        val result = client(transport).commandsList("session-3")

        // A harness that composes no command registry answers 404. That is a missing optional
        // capability, not a broken link, and callers rely on the distinction to degrade the menu
        // instead of raising a failure banner over a healthy session.
        assertEquals("capability-unavailable", (result as RpcResult.Err).error.code)
    }

    @Test
    fun `a 403 becomes forbidden`() = runTest {
        val transport = RecordingTransport { _, _ ->
            throw RpcTransportException(403, "harness trust fence rejected the request (HTTP 403)")
        }
        val result = client(transport).commandsList("session-4")
        assertEquals("forbidden", (result as RpcResult.Err).error.code)
    }

    @Test
    fun `invalid command rows report protocol drift while future fields remain readable`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """[{"name":"plan"},{"unexpected":true},{"name":"compact","future":42}]""")
        }
        val result = client(transport).commandsList("session-5")
        assertEquals("internal", (result as RpcResult.Err).error.code)
        assertTrue(result.error.message.contains("row 1"))
    }

    @Test
    fun `a prompt carries the host's required requestId`() = runTest {
        // Harness 0.1.2 made `requestId` a required field of the prompt request and validates the
        // whole `request` object against a strict codec, so a client that omits it cannot send a
        // message at all: the gateway answers `wire field "request" failed boundary validation`
        // before any agent sees the text. Nothing in this repo sent one until this test existed.
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"accepted":true}""")
        }
        val result = client(transport).sessionPrompt(
            SessionPromptRequest(
                requestId = "11111111-2222-3333-4444-555555555555",
                sessionId = "session-7",
                mode = "queue",
                content = listOf(PromptContentPart.Text("hello"), PromptContentPart.File("receipt-1")),
                clientTimeZone = "Asia/Bangkok",
            ),
        )

        assertEquals("/api/session/prompt", transport.lastPath)
        val request = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject["request"]!!.jsonObject
        assertEquals(
            setOf("requestId", "sessionId", "mode", "content", "clientTimeZone"),
            request.keys,
        )
        assertEquals("11111111-2222-3333-4444-555555555555", request["requestId"]!!.jsonPrimitive.content)
        assertEquals("file", request["content"]!!.jsonArray[1].jsonObject["type"]!!.jsonPrimitive.content)
        assertTrue((result as RpcResult.Ok).value.accepted)
    }

    @Test
    fun `a subagent prompt carries one too`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"messageId":"m1"}""")
        }
        client(transport).subagentPrompt(
            SubagentPromptRequest(
                requestId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee",
                parentSessionId = "parent-1",
                childSessionId = "child-1",
                delivery = "queue",
                content = listOf(PromptContentPart.Text("carry on")),
                clientTimeZone = "Asia/Bangkok",
            ),
        )

        val request = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject["request"]!!.jsonObject
        assertEquals("aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee", request["requestId"]!!.jsonPrimitive.content)
        // The child prompt shares the session prompt's identity vocabulary, so the discriminator
        // the host declares required rides along beside it rather than being assumed.
        assertEquals("continuable", request["mode"]!!.jsonPrimitive.content)
        assertEquals("queue", request["delivery"]!!.jsonPrimitive.content)
        // And the same prompt-part vocabulary: a text part carries its `type`.
        assertEquals("text", request["content"]!!.jsonArray.single().jsonObject["type"]!!.jsonPrimitive.content)
    }

    @Test
    fun `each message is minted its own identity`() {
        // Per message, not per call: two prompts must never claim to be the same message, or the
        // host would persist one identity on two of them.
        val ids = List(64) { newPromptRequestId() }
        assertEquals(64, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() })
    }

    @Test
    fun `unarchive session uses the workspace request envelope`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"archivedSessionIds":[]}""")
        }

        val result = client(transport).workspaceUnarchiveSession(WorkspaceUnarchiveSessionRequest("session-restore"))

        assertEquals("/api/workspace/unarchiveSession", transport.lastPath)
        val request = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject["request"]!!.jsonObject
        assertEquals(setOf("sessionId"), request.keys)
        assertEquals("session-restore", request["sessionId"]!!.jsonPrimitive.content)
        assertEquals(emptyList<String>(), (result as RpcResult.Ok).value.archivedSessionIds)
    }

    @Test
    fun `session export streams from a GET with the session id in the query`() = runTest {
        val transport = RecordingTransport { _, _ -> error("export must not POST") }
        transport.downloadBytes = "PK-zip-bytes".toByteArray()

        val result = client(transport).sessionExport("session-6", includeDescendants = true) { _, _, body ->
            body.readBytes().decodeToString()
        }

        assertEquals(
            "/api/session.export?sessionId=session-6&includeDescendants=true",
            transport.lastDownloadPath,
        )
        assertEquals("PK-zip-bytes", (result as RpcResult.Ok).value)
        assertNull(transport.lastPath)
    }

    @Test
    fun `a binary upload streams octets to the upload route and reads a bare result`() = runTest {
        // Harness 0.1.3's one non-envelope write: the route answers 200 with `{ok, value}` and
        // no server-response wrapper, and the bytes go up verbatim rather than base64 in JSON.
        val transport = RecordingTransport { _, _ -> error("upload must not POST an envelope") }
        transport.uploadResponder = {
            RpcHttpResponse(
                200,
                """{"ok":true,"value":{"receiptId":"r-1","file":{"attachmentId":"sha256:abc","name":"notes.txt","bytes":5}}}""",
            )
        }
        var progressed = 0L
        val result = client(transport).uploadFileBinary(
            sessionId = "session-8",
            name = "my notes.txt",
            contentLength = 5,
            body = ByteArrayInputStream("hello".toByteArray()),
            onProgress = { progressed = it },
        )

        assertEquals("/api/session/uploadFileBinary?sessionId=session-8&name=my%20notes.txt", transport.lastUploadPath)
        assertEquals("application/octet-stream", transport.lastUploadContentType)
        assertEquals(5L, transport.lastUploadLength)
        assertEquals("hello", transport.lastUploadBytes.decodeToString())
        assertEquals(5L, progressed)
        assertEquals("r-1", (result as RpcResult.Ok).value.receiptId)
        assertEquals("notes.txt", result.value.file.name)
        assertNull(transport.lastPath)
    }

    @Test
    fun `an upload the host refuses comes back as its business error`() = runTest {
        val transport = RecordingTransport { _, _ -> error("not used") }
        transport.uploadResponder = {
            RpcHttpResponse(
                200,
                """{"ok":false,"error":{"code":"session/attachment-invalid","message":"too big","details":{"reason":"FILE_TOO_LARGE"}}}""",
            )
        }
        val result = client(transport).uploadFileBinary("session-8", null, 1, ByteArrayInputStream(ByteArray(1)))
        assertEquals("session/attachment-invalid", (result as RpcResult.Err).error.code)
        assertEquals("/api/session/uploadFileBinary?sessionId=session-8", transport.lastUploadPath)
    }

    @Test
    fun `an upload route nobody claims is a missing capability, not a broken link`() = runTest {
        // A relay that does not proxy the raw-byte route, or a deployment that composes no
        // file-upload service, answers 404 — the caller's cue to fall back to the Remote form.
        val transport = RecordingTransport { _, _ -> error("not used") }
        transport.uploadResponder = { throw RpcTransportException(404, "carrier returned HTTP 404") }
        val result = client(transport).uploadFileBinary("session-8", null, 1, ByteArrayInputStream(ByteArray(1)))
        assertEquals("capability-unavailable", (result as RpcResult.Err).error.code)
    }

    @Test
    fun `forge local diff sends explicit nulls for the automatic branch scope`() = runTest {
        // `WireJson` omits Kotlin nulls, but the typert gateway rejects a missing declared key.
        // The panel's nullable base and commits must therefore be present as JSON null.
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"base":"origin/main","files":[],"omitted":0}""")
        }
        val result = client(transport).forgePanelLocalDiff("session-1", ForgeLocalScope.branch())

        assertEquals("/api/forgePanel/localDiff", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals("session-1", args["sessionId"]!!.jsonPrimitive.content)
        val scope = args["scope"]!!.jsonObject
        assertEquals("branch", scope["kind"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, scope["base"])
        assertEquals(JsonNull, scope["commits"])
        assertEquals("origin/main", (result as RpcResult.Ok).value.base)
    }

    @Test
    fun `forge worktree request keeps a null head base on the wire`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "{}")
        }
        client(transport).forgePanelRequestWorktree("session-1", null)

        assertEquals("/api/forgePanel/requestWorktree", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(JsonNull, args["from"])
    }

    @Test
    fun `forge review write keeps the write kind and head on the wire`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"ok":true}""")
        }
        val result = client(transport).forgePanelChangeRequestReviewWrite(
            "session-1",
            "https://github.com/owner/repo/pull/7",
            forgeReviewResolveWrite("head-sha", "thread-1", true),
        )

        assertEquals("/api/forgePanel/changeRequestReviewWrite", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        val write = args["write"]!!.jsonObject
        assertEquals("head-sha", write["headSha"]!!.jsonPrimitive.content)
        assertEquals("resolve", write["kind"]!!.jsonPrimitive.content)
        assertEquals("thread-1", write["thread"]!!.jsonPrimitive.content)
        assertEquals(true, write["resolved"]!!.jsonPrimitive.content.toBoolean())
        assertEquals(true, (result as RpcResult.Ok).value.ok)
    }

    @Test
    fun `forge review request sends reviewers and merge keeps the confirmed head`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, "{}")
        }
        client(transport).forgePanelRequestReviews(
            "session-1",
            "https://github.com/owner/repo/pull/7",
            listOf(ForgeReviewerRef("user", "alice"), ForgeReviewerRef("team", "org/reviewers")),
        )
        var args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        val reviewers = args["reviewers"]!!.jsonArray
        assertEquals("alice", reviewers[0].jsonObject["login"]!!.jsonPrimitive.content)
        assertEquals("team", reviewers[1].jsonObject["kind"]!!.jsonPrimitive.content)

        client(transport).forgePanelMerge("session-1", "https://github.com/owner/repo/pull/7", "squash", "head-sha")
        args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals("squash", args["method"]!!.jsonPrimitive.content)
        assertEquals("head-sha", args["headSha"]!!.jsonPrimitive.content)
    }

    @Test
    fun `the encoded upload is a Remote call addressed to the session`() = runTest {
        val transport = RecordingTransport { _, body ->
            val rpcId = Json.parseToJsonElement(body).jsonObject["rpcId"]!!.jsonPrimitive.content
            ok(rpcId, """{"receiptId":"r-2","file":{"attachmentId":"sha256:def","name":"a.bin","bytes":3}}""")
        }
        val result = client(transport).fileUploadEncoded("session-9", EncodedFileUploadRequest("AAAA", "a.bin"))

        assertEquals("/api/fileUploads/upload", transport.lastPath)
        val args = Json.parseToJsonElement(transport.lastBody!!)
            .jsonObject["payload"]!!.jsonObject["args"]!!.jsonObject
        assertEquals(setOf("agentId", "request"), args.keys)
        assertEquals("session-9", args["agentId"]!!.jsonPrimitive.content)
        assertEquals(setOf("data", "name"), args["request"]!!.jsonObject.keys)
        assertEquals("r-2", (result as RpcResult.Ok).value.receiptId)
    }
}
