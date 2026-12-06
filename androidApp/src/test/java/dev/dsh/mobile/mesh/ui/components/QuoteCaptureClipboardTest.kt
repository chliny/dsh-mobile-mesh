package dev.dsh.mobile.mesh.ui.components

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.NativeClipboard
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * Quoting reads the selected text through Compose's copy callback. The capture must consume that
 * one write instead of forwarding it, so quoting never replaces the user's clipboard.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class QuoteCaptureClipboardTest {
    private val context = RuntimeEnvironment.getApplication()
    private val forwarded = mutableListOf<ClipEntry?>()
    private val delegate = object : Clipboard {
        override suspend fun getClipEntry(): ClipEntry? = null
        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            forwarded += clipEntry
        }

        override val nativeClipboard: NativeClipboard
            get() = context.getSystemService(ClipboardManager::class.java)
    }
    private val clipboard = QuoteCaptureClipboard(delegate, context)

    @Test
    fun `an armed capture consumes the copy and reports its text`() {
        var captured: String? = null
        clipboard.captureNext { captured = it }

        runBlocking { clipboard.setClipEntry(textClip("selected text")) }

        assertEquals("selected text", captured)
        assertTrue(forwarded.isEmpty())
    }

    @Test
    fun `an ordinary copy still reaches the platform clipboard`() {
        runBlocking { clipboard.setClipEntry(textClip("ordinary copy")) }

        assertEquals(1, forwarded.size)
        assertEquals("ordinary copy", forwarded.single()?.clipData?.getItemAt(0)?.text)
    }

    @Test
    fun `a cancelled capture does not swallow the next copy`() {
        var captured: String? = null
        clipboard.captureNext { captured = it }
        clipboard.cancelCapture()

        runBlocking { clipboard.setClipEntry(textClip("ordinary copy")) }

        assertNull(captured)
        assertEquals(1, forwarded.size)
    }

    private fun textClip(text: String): ClipEntry = ClipEntry(ClipData.newPlainText("", text))
}
