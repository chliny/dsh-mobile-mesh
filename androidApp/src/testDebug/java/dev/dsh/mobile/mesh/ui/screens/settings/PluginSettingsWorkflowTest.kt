package dev.dsh.mobile.mesh.ui.screens.settings

import android.app.Application
import android.content.res.Configuration
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dsh.mobile.mesh.connection.ConnectionManager
import dev.dsh.mobile.mesh.connection.ConnectionPhase
import dev.dsh.mobile.mesh.connection.ConnectionUiState
import dev.dsh.mobile.mesh.connection.HostConfig
import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.HostGeneration
import dev.dsh.mobile.mesh.core.wire.RemoteStreamMux
import dev.dsh.mobile.mesh.core.wire.RpcError
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.WireJson
import dev.dsh.mobile.mesh.core.wire.dto.CotTranslationSnapshot
import dev.dsh.mobile.mesh.core.wire.dto.HostDescription
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleRow
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerPluginInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerVersionExemptions
import dev.dsh.mobile.mesh.core.wire.dto.ReadAloudStatus
import dev.dsh.mobile.mesh.core.wire.dto.SettingsDescribeValue
import dev.dsh.mobile.mesh.core.wire.dto.SettingsPathOpView
import dev.dsh.mobile.mesh.core.wire.dto.SpeechCatalog
import dev.dsh.mobile.mesh.core.wire.dto.WebProviderInfo
import dev.dsh.mobile.mesh.core.wire.dto.WebProviderList
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.robolectric.RuntimeEnvironment
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS")
class PluginSettingsWorkflowTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a built-in settings page shows an editable field from its Host schema`() {
        openSettings()
        compose.onNodeWithText("Panel heading").assertExists()
        compose.onNodeWithText("Current heading").assertExists()
        compose.onNodeWithContentDescription("Edit: heading").assertIsEnabled()
    }

    @Test fun `inherited object is replaceable but cannot receive unsafe child edits`() {
        openSettings(inherited = """"base":{"display":{"heading":"Current heading"}},""")
        compose.onNodeWithText("Panel heading").assertDoesNotExist()
        // A composite keeps the wholesale replacement editor, now under the shared Edit action.
        compose.onNodeWithContentDescription("Edit: display").assertIsEnabled()
    }

    @Test fun `redacted secret dictionary is not treated as a writable raw object`() {
        openSettings(WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"agent-loop","schema":{"uid":3,"refs":{
                "3":{"type":"object","dict":{"credentials":2}},
                "2":{"type":"dict","inner":4},
                "4":{"type":"union","list":[1,5]},
                "1":{"type":"string","meta":{"role":"secret"}},
                "5":{"type":"number"}
              }},"value":{"credentials":{}},"user":{"credentials":{}},
              "secrets":[{"path":["credentials","token"],"set":true}],"applies":"live","revision":4
            }]}
        """.trimIndent()))
        compose.onNodeWithText("Read-only", ignoreCase = true).assertExists()
        compose.onNodeWithText("Add entry", ignoreCase = true).assertDoesNotExist()
    }

    @Test fun `web-hidden and unlisted bundles stay out of the plugin list`() {
        // The Web hides the stock profile bundles outright and withholds a bundle whose manifest
        // declares `listedByDefault: false` until the profile enables, installs or runs it.
        val base = PluginManagerBundleInfo(
            name = "@deepseek-ai/dsh-base", official = true, availability = "profile", enabled = true, installed = true,
        )
        val webApp = PluginManagerBundleInfo(
            name = "@deepseek-ai/dsh-web-app", official = true, availability = "profile", enabled = true, installed = true,
        )
        val withheld = PluginManagerBundleInfo(
            name = "withheld-bundle", official = true, availability = "installation", enabled = false, listedByDefault = false,
        )
        val thirdParty = PluginManagerBundleInfo(name = "third-party-tool", availability = "profile", enabled = true, installed = true)
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(
            PluginManagerUiState(bundles = listOf(base, webApp, withheld, thirdParty))))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, viewModel = viewModel) } }

        compose.onNodeWithText(base.name).assertDoesNotExist()
        compose.onNodeWithText(webApp.name).assertDoesNotExist()
        compose.onNodeWithText(withheld.name).assertDoesNotExist()
        compose.onNodeWithText(thirdParty.name).assertExists()
    }

    @Test fun `installed directory lists only third-party bundles the profile installed`() {
        val thirdParty = PluginManagerBundleInfo(
            name = "third-party-tool", availability = "profile", enabled = true, installed = true,
        )
        // A shipped optional bundle is official even when the profile installed it; the Web keeps
        // those in the experimental catalog instead of the Installed plugins group.
        val shipped = PluginManagerBundleInfo(
            name = "@deepseek-ai/dsh-experimental-auto-review", official = true,
            availability = "installation", enabled = true, installed = true,
        )
        val offered = PluginManagerBundleInfo(
            name = "offered-tool", availability = "installation", enabled = false,
        )
        val state = MutableStateFlow(PluginManagerUiState(bundles = listOf(thirdParty, shipped, offered)))
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(state)
        compose.setContent {
            DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Installed, viewModel = viewModel) }
        }

        compose.onNodeWithText("Installed plugins").assertExists()
        compose.onNodeWithText(thirdParty.name).assertExists()
        compose.onNodeWithText(shipped.name).assertDoesNotExist()
        compose.onNodeWithText(offered.name).assertDoesNotExist()
    }

    @Test fun `experimental directory toggles an official bundle without a generated settings form`() {
        val experimental = PluginManagerBundleInfo(
            name = "@deepseek-ai/dsh-experimental-auto-review", official = true,
            availability = "installation", enabled = false,
        )
        val thirdParty = PluginManagerBundleInfo(name = "third-party-tool", availability = "profile", enabled = true)
        val state = MutableStateFlow(PluginManagerUiState(bundles = listOf(thirdParty, experimental)))
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(state)
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) } }

        compose.onNodeWithText(thirdParty.name).assertDoesNotExist()
        val toggle = compose.onNodeWithContentDescription(experimental.name)
        toggle.assertIsOff().assertIsEnabled().performTouchInput { click() }
        compose.waitForIdle()
        Mockito.verify(viewModel).toggleBundle(experimental)
        toggle.assertIsOff()

        // The rows become available when the Host reports the loaded row. The namespace the Host
        // also serves stays hidden: the Web gives a bundle no generated settings form.
        val enabled = experimental.copy(enabled = true, rows = listOf(
            PluginManagerBundleRow("auto-review", "auto-review-host", entryId = "include:auto-review"),
        ))
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"auto-review","schema":{"uid":1,"refs":{"1":{"type":"object","dict":{"reviewMode":2}},
              "2":{"type":"string"}}},"value":{"reviewMode":"manual"},"applies":"live","revision":1
            }]}
        """.trimIndent())
        val loadedPlugin = WireJson.decodeFromString<PluginManagerPluginInfo>(
            """{"entryId":"include:auto-review","moduleName":"auto-review-host","enabled":true}""")
        compose.runOnIdle { state.value = state.value.copy(
            bundles = listOf(thirdParty, enabled), plugins = listOf(loadedPlugin), settings = settings) }
        toggle.assertIsOn()
        // Contained plugins are configuration: they stay hidden until the package's settings open.
        compose.onNodeWithContentDescription("auto-review-host").assertDoesNotExist()
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.onNodeWithContentDescription("auto-review-host").assertIsOn()
        compose.onNodeWithText("reviewMode:").assertDoesNotExist()
        toggle.performTouchInput { click() }
        compose.waitForIdle()
        Mockito.verify(viewModel).toggleBundle(enabled)
    }

    @Test fun `experimental directory shows the Host title for the app language and falls back to English description`() {
        val bundle = WireJson.decodeFromString<PluginManagerBundleInfo>("""
            {"name":"example-experimental","official":true,"availability":"installation","enabled":false,
             "meta":{"title":{"en":"Example tool","es":"Herramienta de ejemplo"},
                     "description":{"en":"An experimental tool from the Host"}}}
        """.trimIndent())
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(PluginManagerUiState(bundles = listOf(bundle))))
        compose.setContent {
            val configuration = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag("es-MX")) }
            CompositionLocalProvider(LocalConfiguration provides configuration) {
                DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) }
            }
        }

        compose.onNodeWithText("Herramienta de ejemplo").assertExists()
        compose.onNodeWithText("An experimental tool from the Host").assertExists()
    }

    @Test fun `registry bundles from both Host generations can open versions but Git bundles cannot`() {
        val legacy = WireJson.decodeFromString<PluginManagerBundleInfo>(
            """{"name":"legacy-bundle","official":true,"availability":"profile","enabled":true,"updatable":true}""")
        val current = WireJson.decodeFromString<PluginManagerBundleInfo>(
            """{"name":"registry-bundle","official":true,"availability":"profile","enabled":true,"update":"registry"}""")
        val git = WireJson.decodeFromString<PluginManagerBundleInfo>(
            """{"name":"git-bundle","official":true,"availability":"profile","enabled":true,"update":"git"}""")
        val state = MutableStateFlow(PluginManagerUiState(bundles = listOf(git)))
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(state)
        compose.setContent {
            DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) }
        }

        compose.onNodeWithText(git.name).assertExists()
        compose.onNode(hasText("Update") and hasClickAction()).assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(bundles = listOf(legacy)) }
        compose.onNode(hasText("Update") and hasClickAction()).assertIsEnabled()
        compose.runOnIdle { state.value = state.value.copy(bundles = listOf(current)) }
        compose.onNode(hasText("Update") and hasClickAction()).assertIsEnabled().performClick()
        Mockito.verify(viewModel).loadVersions(current.name)
    }

    @Test fun `built-in web search writes the chosen provider to the current Host revision`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[
              {"ns":"web","schema":{"uid":1,"refs":{"1":{"type":"object","dict":{"searchProvider":2,"fetchProvider":2}},"2":{"type":"string"}}},
               "value":{"searchProvider":"deepseek-official","fetchProvider":"http"},"applies":"live","revision":12},
              {"ns":"web-search-deepseek","schema":{"uid":7,"refs":{"7":{"type":"object","dict":{"apiKeyEnv":8,"baseURL":8,"maxUses":9}},
                "8":{"type":"string"},"9":{"type":"number"}}},
               "value":{"apiKeyEnv":"DEEPSEEK_API_KEY","maxUses":3},"applies":"live","revision":1},
              {"ns":"web-deepseek-api","schema":{"uid":3,"refs":{"3":{"type":"object","dict":{"count":4,"searchBilling":2,"fetchBilling":2,
                "searchBaseURL":2,"searchApiKeyEnv":2,"fetchBaseURL":2,"fetchApiKeyEnv":2}},"2":{"type":"string"},"4":{"type":"number"}}},
               "value":{"count":10,"searchBilling":"auto","fetchBilling":"auto"},"applies":"live","revision":1}
            ]}
        """.trimIndent())
        val providers = WebProviderList(
            search = listOf(WebProviderInfo("deepseek-search-api"), WebProviderInfo("deepseek-official")),
            fetch = listOf(WebProviderInfo("http"), WebProviderInfo("deepseek-fetch-api")),
        )
        val api = Mockito.mock(DshApiClient::class.java)
        var current = settings
        val viewModel = viewModelFor(settings, api, providers)
        runBlocking {
            Mockito.`when`(api.settingsMutate(Mockito.anyString(), Mockito.anyList<SettingsPathOpView>(), Mockito.anyLong()))
                .thenAnswer { request ->
                    val ns = request.getArgument<String>(0)
                    val updated = current.namespaces.first { it.ns == ns }.let { section ->
                        val value = (section.value as JsonObject).toMutableMap().apply {
                            if (ns == "web") put("searchProvider", JsonPrimitive("deepseek-search-api"))
                            else put("searchBilling", JsonPrimitive("api-key"))
                        }
                        section.copy(revision = section.revision + 1, value = JsonObject(value))
                    }
                    current = current.copy(namespaces = current.namespaces.map { if (it.ns == ns) updated else it })
                    RpcResult.Ok(updated)
                }
            Mockito.`when`(api.settingsDescribe()).thenAnswer { RpcResult.Ok(current) }
        }
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }
        compose.onNodeWithText("Web search and fetch").assertExists()
        compose.onNodeWithText("Shell").assertDoesNotExist()
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.onNodeWithText("DeepSeek server-side search").performClick()
        compose.onNodeWithText("DeepSeek Search API").performClick()
        compose.waitForIdle()
        runBlocking {
            Mockito.verify(api).settingsMutate("web",
                listOf(SettingsPathOpView.Set(listOf("searchProvider"), JsonPrimitive("deepseek-search-api"))), 12L)
        }
    }

    @Test fun `built-in web billing writes the chosen capability mode`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[
              {"ns":"web","schema":{"uid":1,"refs":{"1":{"type":"object","dict":{"searchProvider":2,"fetchProvider":2}},"2":{"type":"string"}}},
               "value":{"searchProvider":"deepseek-search-api","fetchProvider":"http"},"applies":"live","revision":12},
              {"ns":"web-deepseek-api","schema":{"uid":3,"refs":{"3":{"type":"object","dict":{"searchBilling":2,"count":4}},
                "2":{"type":"string"},"4":{"type":"number"}}},
               "value":{"count":10,"searchBilling":"auto"},"applies":"live","revision":1}
            ]}
        """.trimIndent())
        val section = settings.namespaces.first { it.ns == "web-deepseek-api" }
        val providers = WebProviderList(
            search = listOf(WebProviderInfo("deepseek-search-api"), WebProviderInfo("deepseek-official")),
            fetch = listOf(WebProviderInfo("http"), WebProviderInfo("deepseek-fetch-api")),
        )
        val viewModel = mockViewModel(PluginManagerUiState(settings = settings,
            webProviderForm = true, webProviders = providers))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }

        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Automatic").performClick()
        compose.onNodeWithText("DeepSeek API key").performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("searchBilling"), JsonPrimitive("api-key"))
    }

    @Test fun `older Host without the provider list keeps the API-mode search switch`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[
              {"ns":"web","schema":{"uid":1,"refs":{"1":{"type":"object","dict":{"searchProvider":2,"fetchProvider":2}},"2":{"type":"string"}}},
               "value":{"searchProvider":"deepseek-official","fetchProvider":"http"},"applies":"live","revision":4},
              {"ns":"web-search-deepseek","schema":{"type":"object","dict":{"maxUses":{"type":"number"}}},
               "value":{"maxUses":3},"applies":"live","revision":1},
              {"ns":"web-deepseek-api","schema":{"type":"object","dict":{"count":{"type":"number"}}},
               "value":{"count":10},"applies":"live","revision":1}
            ]}
        """.trimIndent())
        val api = Mockito.mock(DshApiClient::class.java)
        val viewModel = viewModelFor(settings, api)
        runBlocking {
            Mockito.`when`(api.webListProviders()).thenReturn(
                RpcResult.Err(RpcError("gateway/invocation-unavailable", "route missing")))
        }
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }

        compose.onNodeWithText("Web search and fetch").assertExists()
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNode(hasText("Use Search and Fetch APIs") and hasClickAction()).assertIsEnabled()
        compose.onNodeWithText("Web search provider").assertDoesNotExist()
    }

    @Test fun `built-in setting edits only after opening the field and resets independently`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"web-search-deepseek","schema":{"type":"object","dict":{"maxUses":{"type":"number"}}},
              "value":{"maxUses":3},"applies":"live","revision":7
            }]}
        """.trimIndent())
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(
            PluginManagerUiState(settings = settings, webProviderForm = false)))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()

        val field = compose.onNode(hasText("Max searches per request") and hasSetTextAction())
        field.assertDoesNotExist()
        compose.onNodeWithContentDescription("Edit: Max searches per request").performClick()
        field.performTextReplacement("5")
        compose.onNodeWithContentDescription("Save: Max searches per request").performClick()
        field.assertDoesNotExist()
        val namespace = settings.namespaces.single()
        Mockito.verify(viewModel).updateSetting(namespace, listOf("maxUses"), JsonPrimitive(5))
        compose.onNodeWithContentDescription("Reset: Max searches per request").performClick()
        Mockito.verify(viewModel).resetSetting(namespace, listOf("maxUses"))
    }

    @Test fun `subagent picker enables on first selection and clearing all disables it safely`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"subagent-model-selection-settings","schema":{"type":"object","dict":{}},
              "value":{"enabled":false,"allowedModels":[]},"applies":"live","revision":2
            }]}
        """.trimIndent())
        val catalog = WireJson.decodeFromString<ModelCatalog>("""
            {"default":{"provider":"example","model":"alpha"},"groups":[{"id":"example","name":"Example","models":[
              {"id":"alpha","name":"Alpha"},{"id":"beta","name":"Beta"}
            ]}]}
        """.trimIndent())
        val api = Mockito.mock(DshApiClient::class.java)
        val viewModel = viewModelFor(settings, api)
        val section = settings.namespaces.single()
        val allowed = Json.parseToJsonElement("""[{"provider":"example","model":"alpha"},{"provider":"example","model":"beta"}]""")
        val enabled = section.copy(revision = 3, value = JsonObject(mapOf("enabled" to JsonPrimitive(true), "allowedModels" to allowed)))
        val cleared = section.copy(revision = 4)
        var current = settings
        runBlocking {
            Mockito.`when`(api.modelCatalog()).thenReturn(RpcResult.Ok(catalog))
            Mockito.`when`(api.settingsDescribe()).thenAnswer { RpcResult.Ok(current) }
            Mockito.`when`(api.settingsMutate(Mockito.anyString(), Mockito.anyList<SettingsPathOpView>(), Mockito.anyLong()))
                .thenAnswer { request ->
                    val result = if (request.getArgument<Long>(2) == 2L) enabled else cleared
                    current = current.copy(namespaces = listOf(result))
                    RpcResult.Ok(result)
                }
        }
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.onNodeWithText("Select all models").assertDoesNotExist()
        compose.onNode(hasText("Allow subagent model selection") and hasClickAction()).performClick()
        runBlocking {
            Mockito.verify(api, Mockito.never()).settingsMutate(Mockito.anyString(), Mockito.anyList<SettingsPathOpView>(), Mockito.anyLong())
        }
        compose.onNode(hasText("Search") and hasSetTextAction()).performScrollTo().performTextInput("Alpha")
        compose.onNodeWithText("Example / Alpha (alpha)").assertIsOff()
        compose.onNodeWithText("Example / Beta (beta)").assertDoesNotExist()
        compose.onNodeWithText("Select all models").performScrollTo().performClick()
        compose.onNodeWithText("Example / Alpha (alpha)").assertIsOn()
        compose.onNodeWithText("Deselect all models").performScrollTo().performClick()
        compose.onNodeWithText("Example / Alpha (alpha)").assertIsOff()
        runBlocking {
            Mockito.verify(api).settingsMutate(section.ns, listOf(
                SettingsPathOpView.Set(listOf("enabled"), JsonPrimitive(true)),
                SettingsPathOpView.Set(listOf("allowedModels"), allowed),
            ), 2L)
            Mockito.verify(api).settingsMutate(section.ns, listOf(
                SettingsPathOpView.Set(listOf("enabled"), JsonPrimitive(false)),
                SettingsPathOpView.Set(listOf("allowedModels"), (cleared.value as JsonObject).getValue("allowedModels")),
            ), 3L)
        }
    }

    @Test fun `the plugin list itself no longer links to the managed directories`() {
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(PluginManagerUiState()))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, viewModel = viewModel) } }

        compose.onNode(hasText("Built-in plugins") and hasClickAction()).assertDoesNotExist()
        compose.onNode(hasText("Experimental plugins") and hasClickAction()).assertDoesNotExist()
    }

    @Test fun `a built-in card shows its plugins with localized names and its own switches`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"subagent","schema":{"type":"object","dict":{}},"value":{},"applies":"live","revision":1
            }]}
        """.trimIndent())
        val row = PluginManagerBundleRow("subagent", "subagent-host", entryId = "include:subagent")
        val bundle = PluginManagerBundleInfo(name = "@deepseek-ai/dsh-subagent", availability = "profile",
            enabled = true, rows = listOf(row))
        val plugin = WireJson.decodeFromString<PluginManagerPluginInfo>("""
            {"entryId":"include:subagent","moduleName":"subagent-host","enabled":true,"patchId":"subagent",
             "meta":{"title":{"en":"Subagent tool","es":"Herramienta subagente"}}}
        """.trimIndent())
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(PluginManagerUiState(
            bundles = listOf(bundle), plugins = listOf(plugin), settings = settings)))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }

        compose.onNodeWithText("Subagents").assertExists()
        compose.onNodeWithText("subagent-host").assertDoesNotExist()
        // Contained plugins are configuration: hidden until the group's settings are opened.
        compose.onNodeWithText("Subagent tool").assertDoesNotExist()
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.onNodeWithText("Subagent tool").assertExists()
        compose.onNodeWithContentDescription("Subagent tool").assertIsOn().assertIsEnabled().performTouchInput { click() }
        Mockito.verify(viewModel).togglePlugin(plugin)
    }

    @Test fun `computer use card toggles enable and preferences`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"ui-cua","schema":{"uid":1,"refs":{
                "1":{"type":"object","dict":{"enabled":2,"blockSystemInput":2,"blockPreview":2,"blockAnimations":2}},
                "2":{"type":"boolean"}
              }},
              "value":{"enabled":true,"blockSystemInput":true,"blockPreview":false,"blockAnimations":false},
              "applies":"live","revision":3
            }]}
        """.trimIndent())
        val section = settings.namespaces.single()
        val viewModel = mockViewModel(PluginManagerUiState(settings = settings))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }

        compose.onNodeWithText("Computer use").assertExists()
        compose.onNodeWithContentDescription("Enable computer use").assertIsOn().performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("enabled"), JsonPrimitive(false))
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.onNode(hasText("Show operation animations") and hasClickAction()).performScrollTo().performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("blockAnimations"), JsonPrimitive(true))
        compose.onNode(hasText("Allow requests to use the system mouse and keyboard") and hasClickAction())
            .performScrollTo().performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("blockSystemInput"), JsonPrimitive(false))
    }

    @Test fun `subagent default model choice writes the chosen route`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"subagent-model-selection-settings","schema":{"uid":10,"refs":{
                "10":{"type":"object","dict":{"enabled":11,"allowedModels":12,"defaultModel":13}},
                "11":{"type":"boolean"},
                "12":{"type":"array","inner":14},
                "14":{"type":"object","dict":{"provider":15,"model":15}},
                "15":{"type":"string"},
                "13":{"type":"object","dict":{"provider":15,"model":15}}
              }},"value":{"enabled":false,"allowedModels":[]},"applies":"live","revision":2
            }]}
        """.trimIndent())
        val section = settings.namespaces.single()
        val catalog = WireJson.decodeFromString<ModelCatalog>("""
            {"default":{"provider":"example","model":"alpha"},"groups":[{"id":"example","name":"Example","models":[
              {"id":"alpha","name":"Alpha"},{"id":"beta","name":"Beta"}
            ]}]}
        """.trimIndent())
        val api = Mockito.mock(DshApiClient::class.java)
        val viewModel = viewModelFor(settings, api)
        runBlocking {
            Mockito.`when`(api.modelCatalog()).thenReturn(RpcResult.Ok(catalog))
            Mockito.`when`(api.settingsMutate(Mockito.anyString(), Mockito.anyList<SettingsPathOpView>(), Mockito.anyLong()))
                .thenReturn(RpcResult.Ok(section))
        }
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) } }

        compose.onNodeWithText("Subagents").assertExists()
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Edit: Default Subagent model").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Beta · Example").performScrollTo().performClick()
        compose.waitForIdle()
        runBlocking {
            Mockito.verify(api).settingsMutate("subagent-model-selection-settings", listOf(
                SettingsPathOpView.Set(listOf("defaultModel"),
                    JsonObject(mapOf("provider" to JsonPrimitive("example"), "model" to JsonPrimitive("beta")))),
            ), 2L)
        }
    }

    @Test fun `timeline plugin settings choose the Host language setting`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"timeline-experimental","schema":{"type":"object","dict":{}},
              "value":{"language":"ui","progressDecimals":2},"applies":"live","revision":4
            }]}
        """.trimIndent())
        val section = settings.namespaces.single()
        val bundle = PluginManagerBundleInfo(name = "@deepseek-ai/dsh-timeline", official = true,
            availability = "installation", enabled = true, installed = true)
        val viewModel = mockViewModel(PluginManagerUiState(bundles = listOf(bundle), settings = settings))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) } }

        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Follow app").performScrollTo().performClick()
        compose.onNodeWithText("English").performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("language"), JsonPrimitive("en"))
    }

    @Test fun `forge worktree setting opens from its bundle and writes the row namespace`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"worktree","schema":{"uid":1,"refs":{"1":{"type":"object","dict":{"retainOnArchive":2}},
                "2":{"type":"boolean"}}},
              "value":{"retainOnArchive":false},"applies":"live","revision":6
            }]}
        """.trimIndent())
        val section = settings.namespaces.single()
        val bundle = PluginManagerBundleInfo(name = "@deepseek-ai/dsh-experimental-forge-bundle", official = true,
            availability = "installation", enabled = true, installed = true,
            rows = listOf(PluginManagerBundleRow("worktree", "worktree-host")))
        val viewModel = mockViewModel(PluginManagerUiState(bundles = listOf(bundle), settings = settings))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) } }

        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Keep worktrees when archiving").performScrollTo().performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("retainOnArchive"), JsonPrimitive(true))
    }

    @Test fun `reasoning translation provider choice writes the plugin setting`() {
        val settings = WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"cot-translation","schema":{"type":"object","dict":{"provider":{"type":"string"},"targetLanguage":{"type":"string"}}},
              "value":{"provider":"bing","targetLanguage":"auto"},"applies":"live","revision":2
            }]}
        """.trimIndent())
        val section = settings.namespaces.single()
        val snapshot = WireJson.decodeFromString<CotTranslationSnapshot>("""
            {"preferences":{"provider":"bing","targetLanguage":"auto"},"availableProviders":["bing","google"]}
        """.trimIndent())
        val bundle = PluginManagerBundleInfo(name = "@deepseek-ai/dsh-experimental-cot-translation-bundle",
            official = true, availability = "installation", enabled = true, installed = true)
        val viewModel = mockViewModel(PluginManagerUiState(
            bundles = listOf(bundle), settings = settings, cotTranslation = snapshot))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) } }

        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Bing").performScrollTo().performClick()
        compose.onNodeWithText("Google").performClick()
        Mockito.verify(viewModel).updateSetting(section, listOf("provider"), JsonPrimitive("google"))
    }

    @Test fun `voice input settings configure and prepare a provider`() {
        val catalog = WireJson.decodeFromString<SpeechCatalog>("""
            {"providers":[
              {"id":"local","name":"Local speech","location":"host-local","languages":["auto","en"],
               "preparation":{"phase":"unprepared"}},
              {"id":"cloud","name":"DeepSeek cloud","location":"cloud","languages":["auto"],
               "preparation":{"phase":"ready"}}
             ],
             "selection":{"mode":"auto","providerId":"local","language":"auto"}}
        """.trimIndent())
        val bundle = PluginManagerBundleInfo(name = "@deepseek-ai/dsh-experimental-voice-input-bundle",
            official = true, availability = "installation", enabled = true, installed = true)
        val viewModel = mockViewModel(PluginManagerUiState(bundles = listOf(bundle)))
        Mockito.`when`(viewModel.speechFollow()).thenReturn(flowOf(catalog))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) } }

        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Download and prepare").performScrollTo().performClick()
        Mockito.verify(viewModel).prepareSpeech("local")
        compose.onNodeWithText("Automatic").performScrollTo().performClick()
        compose.onNode(hasText("Local speech") and hasClickAction()).performClick()
        Mockito.verify(viewModel).configureSpeech("local", null)
    }

    @Test fun `read aloud settings choose and save a voice`() {
        val status = WireJson.decodeFromString<ReadAloudStatus>("""
            {"state":"ready","synthesis":{"voices":["stella","tide"],"voice":"stella"}}
        """.trimIndent())
        val bundle = PluginManagerBundleInfo(name = "@deepseek-ai/dsh-read-aloud-bundle",
            official = true, availability = "installation", enabled = true, installed = true)
        val viewModel = mockViewModel(PluginManagerUiState(bundles = listOf(bundle)))
        Mockito.`when`(viewModel.readAloudFollow()).thenReturn(flowOf(status))
        compose.setContent { DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.Experimental, viewModel = viewModel) } }

        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Stella (female)").performScrollTo().performClick()
        compose.onNodeWithText("Tide (male)").performClick()
        Mockito.verify(viewModel).configureReadAloud("tide")
    }

    private fun mockViewModel(state: PluginManagerUiState): PluginManagerViewModel {
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(state))
        return viewModel
    }

    private fun viewModelFor(settings: SettingsDescribeValue, api: DshApiClient,
        webProviders: WebProviderList = WebProviderList(),
    ): PluginManagerViewModel {
        val manager = Mockito.mock(ConnectionManager::class.java)
        Mockito.`when`(manager.state).thenReturn(MutableStateFlow(ConnectionUiState(
            phase = ConnectionPhase.CONNECTED, host = HostConfig("test-host", "Test host", "example.test", 3080),
        )))
        Mockito.`when`(manager.generation).thenReturn(HostGeneration(HostDescription("/test"), "generation",
            Mockito.mock(RemoteStreamMux::class.java)))
        Mockito.`when`(manager.connectedApi).thenReturn(api)
        runBlocking {
            Mockito.`when`(api.listPluginManagerBundles()).thenReturn(RpcResult.Ok(emptyList()))
            Mockito.`when`(api.listPluginManagerPlugins()).thenReturn(RpcResult.Ok(emptyList()))
            Mockito.`when`(api.settingsDescribe()).thenReturn(RpcResult.Ok(settings))
            Mockito.`when`(api.webListProviders()).thenReturn(RpcResult.Ok(webProviders))
            Mockito.`when`(api.cotTranslationLimits()).thenReturn(RpcResult.Ok(CotTranslationSnapshot()))
            Mockito.`when`(api.listPluginManagerVersionExemptions()).thenReturn(RpcResult.Ok(PluginManagerVersionExemptions(emptyMap(), emptyList())))
        }
        return PluginManagerViewModel(manager, RuntimeEnvironment.getApplication())
    }

    private fun openSettings(inherited: String = "") = openSettings(WireJson.decodeFromString<SettingsDescribeValue>("""
            {"writable":true,"hasDocument":true,"namespaces":[{
              "ns":"agent-loop","schema":{"uid":53,"refs":{
                "53":{"type":"object","dict":{"display":52},"meta":{}},
                "52":{"type":"object","dict":{"heading":51},"meta":{}},
                "51":{"type":"string","meta":{"description":"Panel heading"}}
              }},"value":{"display":{"heading":"Current heading"}},${inherited}"applies":"live","revision":7
            }]}
        """.trimIndent()))

    private fun openSettings(settings: SettingsDescribeValue) {
        val viewModel = Mockito.mock(PluginManagerViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(MutableStateFlow(PluginManagerUiState(settings = settings)))
        compose.setContent {
            DshTheme { PluginManagerScreen(onClose = {}, initialDirectory = PluginDirectory.BuiltIn, viewModel = viewModel) }
        }

        compose.onNodeWithText("Agent loop").assertExists()
        compose.onNodeWithText("Settings", ignoreCase = true).performClick()
    }
}
