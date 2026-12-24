package dev.dsh.mobile.mesh.ui.screens.settings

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
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

@OptIn(ExperimentalCoroutinesApi::class)
class HostModelsWorkflowTest {
    @Test fun `custom model discovery and add persist the provider while storing the key separately`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val manager = mock(ConnectionManager::class.java)
        val host = ModelHost()
        val api = DshApiClient(host)
        val generation = HostGeneration(HostDescription("/host"), "g1", mock(RemoteStreamMux::class.java))
        `when`(manager.generation).thenReturn(generation)
        `when`(manager.connectedApi).thenReturn(api)
        `when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState()))
        `when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        val viewModel = HostModelsViewModel(manager)
        try {
            viewModel.refresh()
            advanceUntilIdle()
            val settings = requireNotNull(viewModel.state.value.customNamespace)
            viewModel.discover(settings, null, "https://models.example/v1", "openai-completions", INPUT_KEY)
            advanceUntilIdle()
            val model = viewModel.state.value.discovered.orEmpty().single()
            assertEquals("demo", model.id)
            assertFalse(host.hasProfile)
            assertFalse(host.keyStored)

            viewModel.saveProvider(settings, null, "example-provider", mapOf(
                "baseURL" to JsonPrimitive("https://models.example/v1"),
                "api" to JsonPrimitive("openai-completions"),
                "models" to JsonArray(listOf(JsonObject(mapOf("id" to JsonPrimitive(model.id))))),
            ), INPUT_KEY)
            advanceUntilIdle()
            val provider = viewModel.state.value.providers.single()
            assertEquals("example-provider", provider.entry.provider)
            assertTrue(provider.credential?.configured == true)
            assertTrue(host.keyStored)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    @Test fun `auxiliary model choices come from the catalog and save through settings mutate`() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val manager = mock(ConnectionManager::class.java)
        val host = ModelHost().apply { includeAuxiliary = true }
        val api = DshApiClient(host)
        val generation = HostGeneration(HostDescription("/host"), "g1", mock(RemoteStreamMux::class.java))
        `when`(manager.generation).thenReturn(generation)
        `when`(manager.connectedApi).thenReturn(api)
        `when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState()))
        `when`(manager.connectedGenerations).thenReturn(MutableSharedFlow<HostGeneration>())
        val viewModel = HostModelsViewModel(manager)
        try {
            viewModel.refresh()
            advanceUntilIdle()
            val catalog = requireNotNull(viewModel.state.value.modelCatalog)
            assertEquals("translation", catalog.auxiliarySlots?.single()?.id)
            assertEquals("auxiliary-model-translation", catalog.auxiliarySlots?.single()?.settingsNs)
            val shared = requireNotNull(requireNotNull(viewModel.state.value.settings).namespace("auxiliary-model"))

            viewModel.saveAuxiliaryModel(shared, JsonPrimitive("automatic"))
            advanceUntilIdle()
            val sharedOps = host.auxiliaryOps.last()
            assertEquals("auxiliary-model", sharedOps.first)
            assertEquals(listOf("model", "reasoningEffort"), sharedOps.second.map { it.jsonObject.getValue("path").jsonArray.last().jsonPrimitive.content })
            assertEquals("automatic", sharedOps.second.first().jsonObject.getValue("value").jsonPrimitive.content)
            assertEquals("unset", sharedOps.second.last().jsonObject.getValue("op").jsonPrimitive.content)

            val translation = requireNotNull(
                requireNotNull(viewModel.state.value.settings).namespace("auxiliary-model-translation"),
            )
            viewModel.saveAuxiliaryModel(translation, JsonPrimitive("primary"))
            advanceUntilIdle()
            assertEquals("primary", host.auxiliaryOps.last().second.first().jsonObject.getValue("value").jsonPrimitive.content)

            val refreshed = requireNotNull(
                requireNotNull(viewModel.state.value.settings).namespace("auxiliary-model-translation"),
            )
            viewModel.saveAuxiliaryEffort(refreshed, "high")
            advanceUntilIdle()
            val effortOps = host.auxiliaryOps.last()
            assertEquals("set", effortOps.second.single().jsonObject.getValue("op").jsonPrimitive.content)
            assertEquals("high", effortOps.second.single().jsonObject.getValue("value").jsonPrimitive.content)
            assertEquals(null, viewModel.state.value.failure)
        } finally {
            viewModel.viewModelScope.cancel()
            Dispatchers.resetMain()
        }
    }

    private class ModelHost : RpcTransport {
        private var profile: JsonObject? = null
        val hasProfile get() = profile != null
        var keyStored = false
            private set
        private var revision = 12L
        var includeAuxiliary = false
        private var auxiliaryRevision = 4L
        private val auxiliaryValues = mutableMapOf<String, JsonObject>()
        val auxiliaryOps = mutableListOf<Pair<String, JsonArray>>()

        private fun namespace() = """{"ns":"llm-pi-ai","schema":{},"value":{"providers":${providers()}},"user":{"providers":${providers()}},"applies":"live","revision":$revision}"""
        private fun providers() = profile?.let { """{"example-provider":$it}""" } ?: "{}"
        private fun auxiliaryNamespace(ns: String): String {
            val value = (auxiliaryValues[ns] ?: JsonObject(emptyMap())).toString()
            return """{"ns":"$ns","schema":{},"value":$value,"user":$value,"applies":"live","revision":$auxiliaryRevision}"""
        }
        private fun settingsNamespaces(): String = buildList {
            add(namespace())
            if (includeAuxiliary) {
                add(auxiliaryNamespace("auxiliary-model"))
                add(auxiliaryNamespace("auxiliary-model-translation"))
            }
        }.joinToString(",")

        override suspend fun post(path: String, body: String): RpcHttpResponse {
            val request = WireJson.parseToJsonElement(body).jsonObject
            val id = request.getValue("rpcId").jsonPrimitive.content
            val args = request.getValue("payload").jsonObject.getValue("args").jsonObject
            val result = when (path) {
                "/api/settings/describe" -> """{"writable":true,"hasDocument":true,"namespaces":[${settingsNamespaces()}]}"""
                "/api/llm/listProviders" -> "[]"
                "/api/models/catalog" -> if (includeAuxiliary) """
                    {
                      "default": { "provider": "example-provider", "model": "demo" },
                      "routableProviders": ["example-provider"],
                      "groups": [{
                        "id": "example-provider", "name": "Example",
                        "models": [{
                          "id": "demo", "name": "Demo",
                          "reasoning": { "efforts": [{ "id": "low", "name": "Low" }, { "id": "high", "name": "High" }] }
                        }]
                      }],
                      "auxiliarySlots": [{
                        "settingsNs": "auxiliary-model-translation", "id": "translation",
                        "label": { "en": "Translation" }, "defaultModel": "auxiliary", "defaultEffort": "lowest"
                      }],
                      "auxiliaryAutomatic": { "provider": "example-provider", "model": "demo" }
                    }
                """.trimIndent() else """{"default":{"provider":"example-provider","model":"demo"},"groups":[]}"""
                "/api/llm/listConfigurableProviders" -> if (hasProfile)
                    """[{"provider":"example-provider","displayName":"Example","settingsNs":"llm-pi-ai","settingsPath":["providers","example-provider"],"declared":true}]""" else "[]"
                "/api/llm/discoverModels" -> {
                    assertEquals(INPUT_KEY, args.getValue("request").jsonObject.getValue("apiKey").jsonPrimitive.content)
                    """[{"id":"demo","inputModalities":["text","image"]}]"""
                }
                "/api/credentials/describe" -> """{"EXAMPLE_PROVIDER_API_KEY":{"configured":$keyStored,"writable":true}}"""
                "/api/settings/mutate" -> {
                    val ns = args.getValue("ns").jsonPrimitive.content
                    if (ns.startsWith("auxiliary-model")) {
                        val ops = args.getValue("ops").jsonArray
                        auxiliaryOps += ns to ops
                        val updated = auxiliaryValues.getOrPut(ns) { JsonObject(emptyMap()) }.toMutableMap()
                        for (opElement in ops) {
                            val op = opElement.jsonObject
                            val key = op.getValue("path").jsonArray.last().jsonPrimitive.content
                            if (op.getValue("op").jsonPrimitive.content == "set") {
                                updated[key] = op.getValue("value")
                            } else {
                                updated.remove(key)
                            }
                        }
                        auxiliaryValues[ns] = JsonObject(updated)
                        auxiliaryRevision++
                        auxiliaryNamespace(ns)
                    } else {
                        assertFalse(body.contains(INPUT_KEY))
                        assertEquals(revision, args.getValue("expectedRevision").jsonPrimitive.content.toLong())
                        val operation = args.getValue("ops").jsonArray.single().jsonObject
                        assertEquals(listOf("providers", "example-provider"), operation.getValue("path").jsonArray.map { it.jsonPrimitive.content })
                        profile = operation.getValue("value").jsonObject
                        assertEquals("EXAMPLE_PROVIDER_API_KEY", profile?.get("apiKeyEnv")?.jsonPrimitive?.content)
                        revision++
                        namespace()
                    }
                }
                "/api/credentials/set" -> {
                    assertTrue(hasProfile)
                    assertEquals("EXAMPLE_PROVIDER_API_KEY", args.getValue("ref").jsonPrimitive.content)
                    assertEquals(INPUT_KEY, args.getValue("value").jsonPrimitive.content)
                    keyStored = true
                    "{}"
                }
                else -> error("Unexpected endpoint $path")
            }
            return RpcHttpResponse(200, """{"type":"server-response","rpcId":"$id","result":{"ok":true,"value":$result}}""")
        }

        override suspend fun <T> download(path: String, consume: (String?, String?, InputStream) -> T): T = error("unused")
        override suspend fun upload(path: String, contentType: String, contentLength: Long, body: InputStream,
            onProgress: ((Long) -> Unit)?,
        ): RpcHttpResponse = error("unused")
    }

    companion object { private const val INPUT_KEY = "fake-key-for-test" }
}
