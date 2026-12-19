package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.core.graphics.Insets as CoreInsets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog

/**
 * The comment card's sheet is a dialog drawn edge to edge, so the window is not resized for the
 * keyboard. Without its own IME inset handling the input field and the action row sit behind the
 * keyboard and the reader types blind.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppBottomSheetImeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun imeInsetsKeepTheCommentFieldAndActionsAboveTheKeyboard() {
        compose.setContent {
            DshTheme {
                AppBottomSheet(
                    title = "Comment",
                    onDismiss = {},
                    dragDismiss = SheetDragDismiss.FromTop(atTop = { true }),
                ) {
                    OutlinedTextField(
                        value = "",
                        onValueChange = {},
                        modifier = Modifier.testTag("field").fillMaxWidth(),
                    )
                    Button(onClick = {}, modifier = Modifier.testTag("submit")) { Text("Add") }
                }
            }
        }
        compose.waitForIdle()
        val dialog = ShadowDialog.getLatestDialog()
        val decor = dialog.window!!.decorView
        val imePx = 200
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), CoreInsets.of(0, 0, 0, imePx))
            .build()
        ViewCompat.dispatchApplyWindowInsets(decor, insets)
        compose.waitForIdle()

        val keyboardTop = decor.height - imePx
        val field = compose.onNodeWithTag("field").fetchSemanticsNode().boundsInWindow
        val submit = compose.onNodeWithTag("submit").fetchSemanticsNode().boundsInWindow
        assertTrue("field is behind the keyboard: bottom=${field.bottom}, keyboardTop=$keyboardTop", field.bottom <= keyboardTop)
        assertTrue("action row is behind the keyboard: bottom=${submit.bottom}, keyboardTop=$keyboardTop", submit.bottom <= keyboardTop)
    }
}
