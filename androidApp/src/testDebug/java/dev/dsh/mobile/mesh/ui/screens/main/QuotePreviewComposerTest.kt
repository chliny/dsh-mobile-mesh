package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The composer keeps a long quote in its draft but presents only the Web-style shortened preview.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class QuotePreviewComposerTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aLongQuotedSelectionIsShownAsTheCollapsedPreview() {
        compose.setContent {
            DshTheme {
                Composer(
                    draft = "> " + "a".repeat(100),
                    onDraftChange = {},
                    attachments = emptyList(),
                    onRemoveAttachment = {},
                    onRetryAttachment = {},
                    permissions = null,
                    pendingPermission = null,
                    onPermissionPick = {},
                    contextBreakdown = null,
                    contextPressure = null,
                    models = null,
                    onOpenModels = {},
                    running = false,
                    enabled = true,
                    onOpenSheet = {},
                    onSend = { _, _, _ -> },
                    onStop = {},
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("“" + "a".repeat(40) + "…”").assertExists()
    }
}
