package dev.dsh.mobile.mesh.ui.screens.settings

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import dev.dsh.mobile.mesh.core.wire.dto.CredentialInfo
import dev.dsh.mobile.mesh.core.wire.dto.LlmConfigurableProvider
import dev.dsh.mobile.mesh.core.wire.dto.SettingsDescribeValue
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.Json
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The model-management editor writes the provider retry policy the Web model page also edits. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35], qualifiers = "en-rUS")
class RetryPolicySettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `saving retry settings writes mode count codes and backoff`() {
        val (viewModel, state) = openProvider()

        compose.onNodeWithText("Max retries").performScrollTo().performTextInput("3")
        compose.onNode(hasText("Timeout") and isToggleable()).performScrollTo().performClick()
        compose.onNodeWithText("Initial delay (ms)").performScrollTo().performTextInput("1000")
        compose.onNodeWithText("Max delay (ms)").performScrollTo().performTextInput("2000")
        compose.onNodeWithText("Jitter ratio").performScrollTo().performTextInput("0.2")
        compose.onNodeWithText("Save").performClick()

        val row = state.value.providers.single()
        Mockito.verify(viewModel).saveProvider(requireNotNull(row.namespace), row, "example", mapOf(
            "models" to Json.parseToJsonElement("[]"),
            "retryPolicy" to Json.parseToJsonElement("""
                {"mode":"normal","maxRetries":3,"retryableCodes":["SERVER","TIMEOUT"],
                 "backoff":{"initialDelayMs":1000,"maxDelayMs":2000,"jitterRatio":0.2}}
            """.trimIndent()),
        ), null)
    }

    @Test fun `initial delay beyond max delay blocks saving`() {
        openProvider()

        compose.onNodeWithText("Initial delay (ms)").performScrollTo().performTextInput("20000")

        compose.onNodeWithText("Initial delay cannot exceed max delay.").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Save").assertIsNotEnabled()
    }

    @Test fun `switching to all errors saves only the always mode`() {
        val (viewModel, state) = openProvider(
            """{"mode":"normal","maxRetries":7,"retryableCodes":["SERVER"]}""")

        compose.onNodeWithText("Transient errors").performScrollTo().performClick()
        compose.onNodeWithText("All errors").performClick()
        compose.onNodeWithText("Save").performClick()

        val row = state.value.providers.single()
        Mockito.verify(viewModel).saveProvider(requireNotNull(row.namespace), row, "example", mapOf(
            "models" to Json.parseToJsonElement("[]"),
            "retryPolicy" to Json.parseToJsonElement("""{"mode":"always"}"""),
        ), null)
    }

    @Test fun `adding a custom error code saves it with the policy`() {
        val (viewModel, state) = openProvider()

        compose.onNodeWithText("Custom error code").performScrollTo().performTextInput("HTTP_429")
        compose.onNodeWithText("Add").performScrollTo().performClick()
        compose.onNodeWithText("Save").performClick()

        val row = state.value.providers.single()
        Mockito.verify(viewModel).saveProvider(requireNotNull(row.namespace), row, "example", mapOf(
            "models" to Json.parseToJsonElement("[]"),
            "retryPolicy" to Json.parseToJsonElement(
                """{"mode":"normal","retryableCodes":["SERVER","HTTP_429"]}"""),
        ), null)
    }

    private fun openProvider(retryPolicy: String = """{"mode":"normal"}"""):
        Pair<HostModelsViewModel, MutableStateFlow<HostModelsState>> {
        val provider = LlmConfigurableProvider("example", "Example", PI_AI, listOf("providers", "example"))
        val parsed = Json.parseToJsonElement(
            """{"providers":{"example":{"models":[],"retryPolicy":$retryPolicy}}}""")
        val section = SettingsNamespaceView(PI_AI, retrySchema(), parsed, user = parsed, applies = "live", revision = 1)
        val settings = SettingsDescribeValue(writable = true, hasDocument = true, namespaces = listOf(section))
        val state = MutableStateFlow(HostModelsState(settings = settings,
            providers = listOf(HostModelProvider(provider, section, live = true, credential = CredentialInfo(writable = true)))))
        val viewModel = Mockito.mock(HostModelsViewModel::class.java)
        Mockito.`when`(viewModel.state).thenReturn(state)
        compose.setContent { DshTheme { HostModelsSettings(onClose = {}, viewModel = viewModel) } }
        compose.onNodeWithText("Edit").performClick()
        return viewModel to state
    }
}

private fun retrySchema() = Json.parseToJsonElement("""
    {
      "type":"object",
      "dict":{
        "providers":{
          "type":"dict",
          "inner":{
            "type":"object",
            "dict":{
              "retryPolicy":{
                "type":"union",
                "list":[
                  {"type":"object","dict":{
                    "mode":{"type":"const","value":"normal"},
                    "maxRetries":{"type":"number","meta":{"step":1,"min":0,"max":9007199254740991,"default":5}},
                    "retryableCodes":{"type":"array","meta":{"min":1,"default":["SERVER"]},
                      "inner":{"type":"union","list":[
                        {"type":"const","value":"SERVER"},{"type":"const","value":"TIMEOUT"},{"type":"string"}]}},
                    "backoff":{"type":"object","meta":{"default":{}},"dict":{
                      "initialDelayMs":{"type":"number","meta":{"min":5e-324,"max":2147483647,"default":500}},
                      "maxDelayMs":{"type":"number","meta":{"min":5e-324,"max":2147483647,"default":10000}},
                      "jitterRatio":{"type":"number","meta":{"min":0,"max":1,"default":0.1}}
                    }}
                  }},
                  {"type":"object","dict":{
                    "mode":{"type":"const","value":"always"},
                    "backoff":{"type":"object","meta":{"default":{}},"dict":{
                      "initialDelayMs":{"type":"number","meta":{"min":5e-324,"max":2147483647,"default":500}},
                      "maxDelayMs":{"type":"number","meta":{"min":5e-324,"max":2147483647,"default":10000}},
                      "jitterRatio":{"type":"number","meta":{"min":0,"max":1,"default":0.1}}
                    }}
                  }}
                ]
              }
            }
          }
        }
      }
    }
""".trimIndent())
