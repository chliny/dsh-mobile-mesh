package dev.dsh.mobile.mesh.ui.screens.settings

import android.app.Application
import androidx.lifecycle.viewModelScope
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionUiState
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RemoteStreamMux
import dev.dsh.mobile.mesh.core.wire.RpcHttpResponse
import dev.dsh.mobile.mesh.core.wire.RpcTransport
import dev.dsh.mobile.mesh.core.wire.WireJson
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.PluginInventoryEntry
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerPluginInfo
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import java.io.File
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Host-backed Webhook adapter management without local rule or delivery state. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, application = Application::class, sdk = [28])
class WebhookSettingsWorkflowTest {
    @Test
    fun `adapter config secret and plugin toggle use Host APIs and refresh`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val host = WebhookHost()
        val manager = mock(ConnectionManager::class.java)
        val api = DshApiClient(host)
        val generation = HostGeneration(HostDescription("/host"), "g1", mock(RemoteStreamMux::class.java))
        `when`(manager.generation).thenReturn(generation)
        `when`(manager.connectedApi).thenReturn(api)
        `when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState()))
        `when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        val viewModel = WebhookSettingsViewModel(manager, RuntimeEnvironment.getApplication())
        try {
            viewModel.refresh()
            advanceUntilIdle()
            var state = viewModel.state.value
            assertTrue(state.loaded)
            assertEquals(true, state.writable)
            val adapter = state.adapters.single()
            assertEquals("github-webhook-ingress", adapter.entryId)
            assertEquals(WEBHOOK_GITHUB_MODULE, adapter.moduleName)
            assertEquals("DSH_GITHUB_WEBHOOK_SECRET", adapter.secretRef)
            assertEquals("primary-github", string(adapter.namespace?.value, "source"))
            assertEquals(1, state.runtimes.size)
            assertTrue(adapter.toggleable)
            assertTrue(state.credentials["DSH_GITHUB_WEBHOOK_SECRET"]?.configured == true)

            viewModel.updateSetting(
                requireNotNull(adapter.namespace),
                listOf("source"),
                JsonPrimitive("renamed-source"),
            )
            advanceUntilIdle()
            state = viewModel.state.value
            assertEquals("renamed-source", host.values.getValue("source").jsonPrimitive.content)
            assertEquals("renamed-source", string(state.adapters.single().namespace?.value, "source"))
            assertNotNull(state.message)

            viewModel.setCredential("DSH_GITHUB_WEBHOOK_SECRET", "not-a-real-secret")
            advanceUntilIdle()
            state = viewModel.state.value
            assertEquals("DSH_GITHUB_WEBHOOK_SECRET", host.lastSecretRef)
            assertEquals("not-a-real-secret", host.lastSecretValue)
            assertTrue(state.credentials.getValue("DSH_GITHUB_WEBHOOK_SECRET").configured)
            assertFalse(state.toString().contains("not-a-real-secret"))

            viewModel.clearCredential("DSH_GITHUB_WEBHOOK_SECRET")
            advanceUntilIdle()
            state = viewModel.state.value
            assertFalse(state.credentials.getValue("DSH_GITHUB_WEBHOOK_SECRET").configured)

            host.failSecretSet = true
            viewModel.setCredential("DSH_GITHUB_WEBHOOK_SECRET", "must-not-leak")
            advanceUntilIdle()
            state = viewModel.state.value
            assertNotNull(state.error)
            assertFalse(state.error.orEmpty().contains("must-not-leak"))
            host.failSecretSet = false

            viewModel.togglePlugin(state.adapters.single())
            advanceUntilIdle()
            state = viewModel.state.value
            assertFalse(host.enabled)
            assertFalse(state.adapters.single().enabled)
            assertNull(state.adapters.single().namespace)

            viewModel.togglePlugin(state.adapters.single())
            advanceUntilIdle()
            state = viewModel.state.value
            assertTrue(host.enabled)
            assertTrue(state.adapters.single().enabled)
            assertNotNull(state.adapters.single().namespace)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `old host without inventory still recognizes the webhook-github schema`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val host = WebhookHost().apply {
            inventoryAvailable = false
            pluginManagerAvailable = false
        }
        val manager = mock(ConnectionManager::class.java)
        val api = DshApiClient(host)
        val generation = HostGeneration(HostDescription("/host"), "g1", mock(RemoteStreamMux::class.java))
        `when`(manager.generation).thenReturn(generation)
        `when`(manager.connectedApi).thenReturn(api)
        `when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState()))
        `when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        val viewModel = WebhookSettingsViewModel(manager, RuntimeEnvironment.getApplication())
        try {
            viewModel.refresh()
            advanceUntilIdle()
            val adapter = viewModel.state.value.adapters.single()
            assertEquals("github-webhook-ingress", adapter.entryId)
            assertTrue(adapter.isInferred)
            assertFalse(adapter.toggleable)
            assertNotNull(adapter.namespace)
            assertEquals("DSH_GITHUB_WEBHOOK_SECRET", adapter.secretRef)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test
    fun `catalog joins known modules and falls back only on the exact adapter schema`() {
        val namespace = SettingsNamespaceView(
            ns = "github-webhook-ingress",
            schema = schema("source", "path", "secretEnv", "maxBodyBytes"),
            value = JsonObject(mapOf("secretEnv" to JsonPrimitive("DSH_GITHUB_WEBHOOK_SECRET"))),
            applies = "live",
            revision = 1,
        )
        val unrelated = namespace.copy(ns = "settings-like", schema = schema("source", "path"))
        val known = buildWebhookCatalog(
            inventory = listOf(
                PluginInventoryEntry(
                    entryId = "github-webhook-ingress",
                    moduleName = WEBHOOK_GITHUB_MODULE,
                    enabled = true,
                    fiberPhase = null,
                ),
                PluginInventoryEntry(
                    entryId = "webhook-runtime",
                    moduleName = WEBHOOK_RUNTIME_MODULE,
                    enabled = true,
                    fiberPhase = null,
                ),
            ),
            managed = listOf(
                PluginManagerPluginInfo(
                    entryId = "github-webhook-ingress",
                    moduleName = WEBHOOK_GITHUB_MODULE,
                    enabled = true,
                    patchId = "github-webhook-ingress",
                ),
            ),
            namespaces = listOf(namespace, unrelated),
        )
        val adapter = known.adapters.single()
        assertEquals("github-webhook-ingress", adapter.entryId)
        assertEquals(WEBHOOK_GITHUB_MODULE, adapter.moduleName)
        assertTrue(adapter.toggleable)
        assertEquals("DSH_GITHUB_WEBHOOK_SECRET", adapter.secretRef)
        assertEquals("webhook-runtime", known.runtimes.single().entryId)

        val inferred = buildWebhookCatalog(emptyList(), emptyList(), listOf(namespace, unrelated))
        assertTrue(inferred.runtimes.isEmpty())
        val inferredAdapter = inferred.adapters.single()
        assertEquals("github-webhook-ingress", inferredAdapter.entryId)
        assertTrue(inferredAdapter.isInferred)
        assertFalse(inferredAdapter.toggleable)
    }

    @Test
    fun `settings entry points at the Webhook management screen`() {
        val root = "src/main/java/dev/dsh/mobile/mesh/ui/screens/settings"
        val settings = File("$root/SettingsScreen.kt").readText()
        assertTrue(settings.contains("Webhooks(R.string.webhooks_title)"))
        assertTrue(settings.contains("HostSettingsSection.Webhooks -> WebhookSettingsPage"))
        val screen = File("$root/WebhookSettings.kt").readText()
        assertTrue(screen.contains("SchemaFields("))
        assertTrue(screen.contains("setCredential("))
        assertTrue(screen.contains("clearCredential("))
        assertTrue(screen.contains("webhooks_rules_note"))
        val viewModel = File("$root/WebhookSettingsViewModel.kt").readText()
        assertTrue(viewModel.contains("settingsMutate("))
        assertTrue(viewModel.contains("credentialsSet("))
        assertTrue(viewModel.contains("setPluginManagerPluginEnabled("))
    }

    private class WebhookHost : RpcTransport {
        var enabled = true
        var inventoryAvailable = true
        var pluginManagerAvailable = true
        var failSecretSet = false
        var revision = 3L
        val values = linkedMapOf<String, JsonElement>(
            "source" to JsonPrimitive("primary-github"),
            "path" to JsonPrimitive("/github"),
            "secretEnv" to JsonPrimitive("DSH_GITHUB_WEBHOOK_SECRET"),
            "maxBodyBytes" to JsonPrimitive(1_048_576),
        )
        private val configuredRefs = mutableSetOf("DSH_GITHUB_WEBHOOK_SECRET")
        var lastSecretRef: String? = null
            private set
        var lastSecretValue: String? = null
            private set

        private fun ok(id: String, value: String) = RpcHttpResponse(
            200,
            """{"type":"server-response","rpcId":"$id","result":{"ok":true,"value":$value}}""",
        )

        private fun error(id: String, code: String, message: String) = RpcHttpResponse(
            200,
            """{"type":"server-response","rpcId":"$id","result":{"ok":false,"error":{"code":"$code","message":"$message"}}}""",
        )

        private fun namespaceJson(): String {
            val schema = schemaJson()
            val value = JsonObject(values)
            return """{"ns":"github-webhook-ingress","schema":$schema,"value":$value,"user":$value,"applies":"live","revision":$revision}"""
        }

        private fun describeJson(): String {
            val namespaces = if (enabled) "[${namespaceJson()}]" else "[]"
            return """{"writable":true,"hasDocument":true,"namespaces":$namespaces}"""
        }

        private fun phase() = if (enabled) "active" else "pending"

        private fun inventoryJson(): String =
            """{"entries":[{"entryId":"github-webhook-ingress","moduleName":"@deepseek-ai/dsh-webhook-github","enabled":$enabled,"fiberPhase":"${phase()}"},{"entryId":"webhook-runtime","moduleName":"@deepseek-ai/dsh-webhook","enabled":true,"fiberPhase":"active"}],"managementAvailable":true}"""

        private fun managedPluginsJson(): String =
            """[{"entryId":"github-webhook-ingress","moduleName":"@deepseek-ai/dsh-webhook-github","enabled":$enabled,"fiberPhase":"${phase()}","patchId":"github-webhook-ingress"},{"entryId":"webhook-runtime","moduleName":"@deepseek-ai/dsh-webhook","enabled":true,"fiberPhase":"active","patchId":"webhook-runtime"}]"""

        private fun credentialsJson(refs: JsonElement): String {
            val entries = refs.jsonArray.mapNotNull { it.jsonPrimitive.content }.joinToString(",") { ref ->
                val configured = ref in configuredRefs
                """"$ref":{"configured":$configured,"writable":true}"""
            }
            return "{$entries}"
        }

        private fun changeJson(target: String, value: Boolean): String =
            """{"changed":true,"application":"applied","stage":"enable","target":"$target","enabled":$value}"""

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            val request = WireJson.parseToJsonElement(body).jsonObject
            val id = request.getValue("rpcId").jsonPrimitive.content
            val args = request.getValue("payload").jsonObject.getValue("args").jsonObject
            return when (path) {
                "/api/settings/describe" -> ok(id, describeJson())
                "/api/pluginInventory/list" -> if (inventoryAvailable) {
                    ok(id, inventoryJson())
                } else {
                    error(id, "capability-unavailable", "inventory unavailable")
                }
                "/api/pluginManager/listPlugins" -> if (pluginManagerAvailable) {
                    ok(id, managedPluginsJson())
                } else {
                    error(id, "gateway/invocation-unavailable", "plugin manager unavailable")
                }
                "/api/credentials/describe" -> ok(id, credentialsJson(args.getValue("refs")))
                "/api/settings/mutate" -> {
                    val ns = args.getValue("ns").jsonPrimitive.content
                    val expectedRevision = args.getValue("expectedRevision").jsonPrimitive.content.toLong()
                    if (ns != "github-webhook-ingress" || expectedRevision != revision) {
                        error(id, "settings/conflict", "stale revision")
                    } else {
                        for (opElement in args.getValue("ops").jsonArray) {
                            val op = opElement.jsonObject
                            val key = op.getValue("path").jsonArray.single().jsonPrimitive.content
                            if (op.getValue("op").jsonPrimitive.content == "set") {
                                values[key] = op.getValue("value")
                            } else {
                                values.remove(key)
                            }
                        }
                        revision++
                        ok(id, namespaceJson())
                    }
                }
                "/api/credentials/set" -> if (failSecretSet) {
                    error(id, "internal", "set failed")
                } else {
                    lastSecretRef = args.getValue("ref").jsonPrimitive.content
                    lastSecretValue = args.getValue("value").jsonPrimitive.content
                    configuredRefs += lastSecretRef.orEmpty()
                    ok(id, "{}")
                }
                "/api/credentials/unset" -> {
                    configuredRefs -= args.getValue("ref").jsonPrimitive.content
                    ok(id, "{}")
                }
                "/api/pluginManager/setPluginEnabled" -> if (!pluginManagerAvailable) {
                    error(id, "gateway/invocation-unavailable", "plugin manager unavailable")
                } else {
                    val target = args.getValue("id").jsonPrimitive.content
                    val next = args.getValue("enabled").jsonPrimitive.content.toBoolean()
                    if (target == "github-webhook-ingress") enabled = next
                    ok(id, changeJson(target, next))
                }
                else -> error(id, "internal", "unexpected endpoint $path")
            }
        }

        override suspend fun <T> download(path: String, consume: (String?, String?, InputStream) -> T): T =
            error("download not expected")

        override suspend fun upload(
            path: String,
            contentType: String,
            contentLength: Long,
            body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("upload not expected")
    }

    private companion object {
        fun schema(vararg fields: String): JsonElement = Json.parseToJsonElement(
            """{"type":"object","dict":{${fields.joinToString(",") { "\"$it\":{\"type\":\"string\"}" }}}}""",
        )

        fun schemaJson(): String =
            """{"type":"object","dict":{"source":{"type":"string"},"path":{"type":"string"},"secretEnv":{"type":"string"},"maxBodyBytes":{"type":"number"}}}"""

        fun string(value: JsonElement?, field: String): String? =
            (value as? JsonObject)?.get(field)?.jsonPrimitive?.content
    }
}
