package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * A Markdown file may embed an SVG diagram directly as raw `<svg>` markup. The Compose renderer
 * dropped raw HTML blocks entirely, so the embedded image disappeared; it must render through the
 * shared Markdown image path instead.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkdownEmbeddedSvgTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `embedded svg markup renders as an image`() {
        compose.setContent {
            DshTheme {
                SelectionContainer {
                    Column(Modifier.size(200.dp)) {
                        MarkdownText(
                            "before\n\n" +
                                "<svg width=\"40\" height=\"40\" xmlns=\"http://www.w3.org/2000/svg\">" +
                                "<rect width=\"40\" height=\"40\" fill=\"#ff0000\"/></svg>\n\nafter",
                        )
                    }
                }
            }
        }
        compose.waitUntil(timeoutMillis = 5_000) { solidRedPixels() > 0 }
    }

    private fun solidRedPixels(): Int {
        val root = compose.onRoot().fetchSemanticsNode()
        val view = (root.root as ViewRootForTest).view
        val bitmap = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val pixels = bitmap.asImageBitmap().toPixelMap()
        var red = 0
        for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
            val color = pixels[x, y]
            if (color.alpha > 0.9f && color.red > 0.9f && color.green < 0.1f && color.blue < 0.1f) red++
        }
        return red
    }
}
