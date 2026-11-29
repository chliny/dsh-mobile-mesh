package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The comment card's downward-drag-to-close is gated twice: the excerpt must already be at its top,
 * and the gesture must start inside the excerpt. A drag inside the input field belongs to text
 * selection and must never reach the sheet.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AppBottomSheetDragTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun swipeDownInsideTheFieldDoesNotDismiss() {
        var dismissed = false
        compose.setContent { CommentLikeSheet(onDismiss = { dismissed = true }) }
        compose.onNodeWithTag("field").performTouchInput {
            swipe(
                start = androidx.compose.ui.geometry.Offset(centerX, 0f),
                end = androidx.compose.ui.geometry.Offset(centerX, height.toFloat()),
                durationMillis = 50,
            )
        }
        compose.runOnIdle { assertFalse("A drag inside the field dismissed the sheet", dismissed) }
    }

    @Test
    fun swipeDownInsideTheExcerptDismissesOnlyWhenItStartsAtTheTop() {
        var dismissed = false
        compose.setContent { CommentLikeSheet(onDismiss = { dismissed = true }) }
        val excerpt = compose.onNodeWithTag("excerpt")

        // Scrolled away from the top: a downward drag scrolls, never dismisses.
        excerpt.performTouchInput {
            swipe(
                start = androidx.compose.ui.geometry.Offset(centerX, height * 0.8f),
                end = androidx.compose.ui.geometry.Offset(centerX, height * 0.2f),
                durationMillis = 300,
            )
        }
        excerpt.performTouchInput { swipeDown() }
        compose.runOnIdle { assertFalse("A scrolled excerpt drag dismissed the sheet", dismissed) }

        // Back at the top, dragging down over the excerpt is the dismiss gesture.
        excerpt.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, -100_000f) }
        excerpt.performTouchInput { swipeDown() }
        compose.mainClock.advanceTimeBy(400)
        compose.runOnIdle { assertTrue("A top-of-excerpt drag did not dismiss the sheet", dismissed) }
    }

    @androidx.compose.runtime.Composable
    private fun CommentLikeSheet(onDismiss: () -> Unit) {
        var excerptBounds by remember { mutableStateOf(Rect.Zero) }
        val excerptScroll = rememberScrollState()
        DshTheme {
            AppBottomSheet(
                title = "Comment",
                onDismiss = onDismiss,
                dragDismiss = SheetDragDismiss.FromTop(
                    atTop = { !excerptScroll.canScrollBackward },
                    startsIn = { excerptBounds.contains(it) },
                ),
            ) {
                Column(
                    Modifier
                        .testTag("excerpt")
                        .fillMaxWidth()
                        .heightIn(max = 150.dp)
                        .onGloballyPositioned { excerptBounds = it.boundsInWindow() }
                        .verticalScroll(excerptScroll),
                ) {
                    repeat(40) { Text("line $it", Modifier.fillMaxWidth().height(24.dp)) }
                }
                Box(Modifier.testTag("field").fillMaxWidth().height(200.dp))
            }
        }
    }
}
