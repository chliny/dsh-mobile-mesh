package dev.dsh.mobile.mesh.ui.screens.main

import dev.dsh.mobile.mesh.core.session.ConversationSnapshot
import dev.dsh.mobile.mesh.core.session.OtherNode
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * When the transcript may replace its list with the loading skeleton.
 *
 * The blank page this guards was a returning session whose opening snapshot held only records the
 * transcript draws nothing for: the list rendered, but every row was zero height, so the reader
 * got an empty screen instead of a loading state.
 */
class TranscriptSkeletonPolicyTest {
    private fun conversation(blank: Boolean, nodes: Int = 0) = ConversationSnapshot(
        sessionId = "session-1",
        blank = blank,
        nodes = List(nodes) {
            OtherNode(seq = it.toLong() + 1, type = "plugin:turn-context", data = JsonPrimitive(""))
        },
    )

    @Test
    fun `an arriving snapshot keeps the entry skeleton`() {
        assertTrue(
            shouldShowTranscriptSkeleton(
                loading = true,
                conversation = null,
                deepDiving = false,
                rowsEmpty = true,
            ),
        )
    }

    @Test
    fun `a returning session without a drawable row shows the skeleton`() {
        assertTrue(
            shouldShowTranscriptSkeleton(
                loading = false,
                conversation = conversation(blank = false, nodes = 2),
                deepDiving = false,
                rowsEmpty = true,
            ),
        )
    }

    @Test
    fun `a brand-new empty session keeps the empty hero`() {
        assertFalse(
            shouldShowTranscriptSkeleton(
                loading = false,
                conversation = conversation(blank = false, nodes = 0),
                deepDiving = false,
                rowsEmpty = true,
            ),
        )
    }

    @Test
    fun `a blank session keeps its empty hero`() {
        assertFalse(
            shouldShowTranscriptSkeleton(
                loading = false,
                conversation = conversation(blank = true),
                deepDiving = false,
                rowsEmpty = true,
            ),
        )
    }

    @Test
    fun `a running turn keeps its waiting row`() {
        assertFalse(
            shouldShowTranscriptSkeleton(
                loading = false,
                conversation = conversation(blank = false),
                deepDiving = true,
                rowsEmpty = true,
            ),
        )
    }

    @Test
    fun `rendered rows are never replaced by the skeleton`() {
        assertFalse(
            shouldShowTranscriptSkeleton(
                loading = false,
                conversation = conversation(blank = false),
                deepDiving = false,
                rowsEmpty = false,
            ),
        )
    }

    @Test
    fun `no selected conversation keeps the empty hero`() {
        assertFalse(
            shouldShowTranscriptSkeleton(
                loading = false,
                conversation = null,
                deepDiving = false,
                rowsEmpty = true,
            ),
        )
    }
}
