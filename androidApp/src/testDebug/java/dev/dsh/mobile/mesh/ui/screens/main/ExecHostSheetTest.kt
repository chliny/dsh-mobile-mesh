package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionHost
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The `+` sheet's dropdowns: the send mode and the execution-host choice are Material dropdown
 * fields, and picking a host closes the sheet and hands the choice to the Session.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class ExecHostSheetTest {
    @get:Rule val compose = createComposeRule()

    private val model = ExecHostOptionModel(
        label = "dev",
        currentLabel = "Tool calls run on dev · /home/me",
        hosts = listOf(ExecHostOptionHost("dev", "dev"), ExecHostOptionHost("build", "build")),
    )

    private fun render(
        picked: AtomicReference<String?>,
        dismissals: AtomicInteger,
    ) {
        compose.setContent {
            DshTheme {
                CommandSheet(
                    commands = emptyList(),
                    commandsAvailable = false,
                    skills = emptyList(),
                    mode = "queue",
                    running = false,
                    canAttach = true,
                    plan = null,
                    canChangePlan = false,
                    onTogglePlan = {},
                    onModeChange = {},
                    execHost = model,
                    onExecHostPick = { handle -> picked.set(handle) },
                    onAttach = {},
                    onAttachFile = {},
                    onRunCommand = {},
                    onPrefillDraft = {},
                    onDismiss = { dismissals.incrementAndGet() },
                )
            }
        }
        compose.waitForIdle()
    }

    @Test
    fun `execution host is a dropdown that picks the host and closes the sheet`() {
        val picked = AtomicReference<String?>("unset")
        val dismissals = AtomicInteger(0)
        render(picked = picked, dismissals = dismissals)
        compose.onNodeWithText("Execution host").assertExists()
        compose.onNodeWithText("Tool calls run on dev · /home/me").assertExists()
        compose.onNodeWithText("dev").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Local machine").assertExists()
        compose.onNodeWithText("build").performClick()
        compose.waitForIdle()
        assertEquals("build", picked.get())
        assertTrue("picking a host closes the sheet", dismissals.get() >= 1)
    }

    @Test
    fun `send mode is a dropdown and steer follows the running state`() {
        val modeChanged = AtomicReference<String?>("unset")
        compose.setContent {
            DshTheme {
                CommandSheet(
                    commands = emptyList(),
                    commandsAvailable = false,
                    skills = emptyList(),
                    mode = "queue",
                    running = true,
                    canAttach = true,
                    plan = null,
                    canChangePlan = false,
                    onTogglePlan = {},
                    onModeChange = { modeChanged.set(it) },
                    execHost = null,
                    onAttach = {},
                    onAttachFile = {},
                    onRunCommand = {},
                    onPrefillDraft = {},
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("Send mode").assertExists()
        compose.onNodeWithText("Queue").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Steer").performClick()
        compose.waitForIdle()
        assertEquals("steer", modeChanged.get())
    }

    @Test
    fun `a host that fixes the execution host offers no local option`() {
        val picked = AtomicReference<String?>("unset")
        compose.setContent {
            DshTheme {
                CommandSheet(
                    commands = emptyList(),
                    commandsAvailable = false,
                    skills = emptyList(),
                    mode = "queue",
                    running = false,
                    canAttach = true,
                    plan = null,
                    canChangePlan = false,
                    onTogglePlan = {},
                    onModeChange = {},
                    // rc.4 records the host when the Session starts, so the picker cannot clear it.
                    execHost = model.copy(canClear = false),
                    onExecHostPick = { handle -> picked.set(handle) },
                    onAttach = {},
                    onAttachFile = {},
                    onRunCommand = {},
                    onPrefillDraft = {},
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("dev").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Local machine").assertDoesNotExist()
        compose.onNodeWithText("build").performClick()
        compose.waitForIdle()
        assertEquals("build", picked.get())
    }
}
