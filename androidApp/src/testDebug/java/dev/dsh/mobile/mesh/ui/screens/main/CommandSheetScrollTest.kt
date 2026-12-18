package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import dev.dsh.mobile.mesh.core.wire.dto.CommandDescriptor
import dev.dsh.mobile.mesh.core.wire.dto.SkillEntry
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The plus sheet lists commands and skills in one scrolling surface: scrolling past a long
 * command catalog reaches the skills instead of stopping at a separate, tiny skills window.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class CommandSheetScrollTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `scrolling past the commands reaches the skills in the same list`() {
        val commands = (0 until 20).map { index ->
            CommandDescriptor(name = "command$index", description = "Command $index")
        }
        val skills = listOf(
            SkillEntry(name = "alpha-skill", description = "First skill", modelInvocable = true),
            SkillEntry(name = "beta-skill", description = "Second skill", modelInvocable = true),
        )
        compose.setContent {
            DshTheme {
                CommandSheet(
                    commands = commands,
                    commandsAvailable = true,
                    skills = skills,
                    mode = "queue",
                    running = false,
                    canAttach = true,
                    plan = null,
                    canChangePlan = false,
                    onTogglePlan = {},
                    onModeChange = {},
                    onAttach = {},
                    onAttachFile = {},
                    onRunCommand = {},
                    onPrefillDraft = {},
                    onDismiss = {},
                )
            }
        }
        compose.waitForIdle()
        // The whole command catalog and the skills share one scrollable list.
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("/beta-skill"))
        compose.onNodeWithText("/beta-skill").assertExists()
    }
}
