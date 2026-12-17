package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.AnnotatedString
import dev.dsh.mobile.mesh.ui.components.MarkdownText
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** A sent quote and the reply typed after it must render as separate blocks in the transcript. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class QuoteSentDisplayTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun aSentQuoteKeepsTheAppendedReplyOutsideItsBlockquote() {
        val draft = appendQuoteToDraft("", "quoted")
        val preview = QuotePreviewVisualTransformation(Color.Black).filter(AnnotatedString(draft))
        val caret = preview.offsetMapping.transformedToOriginal(
            preview.text.text.indexOf('”') + 1,
        )
        val sent = draft.substring(0, caret) + "hello" + draft.substring(caret)

        compose.setContent {
            DshTheme { MarkdownText(sent) }
        }
        compose.waitForIdle()

        val rendered = mutableListOf<String>()
        fun collect(node: SemanticsNode) {
            runCatching { node.config[SemanticsProperties.Text] }.getOrNull()
                ?.forEach { rendered += it.text }
            node.children.forEach(::collect)
        }
        collect(compose.onRoot(useUnmergedTree = true).fetchSemanticsNode())

        assertTrue("The quoted passage must render separately: $rendered", rendered.contains("quoted"))
        assertTrue("The appended reply must render separately: $rendered", rendered.contains("hello"))
    }
}
