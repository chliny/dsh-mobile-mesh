package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.core.session.ChatBlock
import dev.dsh.mobile.mesh.core.session.ConversationSnapshot
import dev.dsh.mobile.mesh.core.session.UserMessageNode
import dev.dsh.mobile.mesh.data.TranscriptPresentation
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The reader keeps pulling while the paging spinner is up. Those pulls cannot scroll, so they must
 * not cost the arriving page its anchor: loading finishes with the message the reader was on still
 * under their finger instead of pushing it down by a page.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ChatTranscriptPullAnchorTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun `pulling again while a page loads keeps the reader's message in place`() {
        val current = (21L..80L).map { seq ->
            UserMessageNode(seq, null, listOf(ChatBlock("text", "Message $seq")), null)
        }
        val older = (1L..20L).map { seq ->
            UserMessageNode(seq, null, listOf(ChatBlock("text", "Message $seq")), null)
        }
        val snapshot = mutableStateOf(ConversationSnapshot(
            "pull-anchor", nodes = current, blank = false, hasMore = true, oldestEventSeq = 21,
        ))
        val loadingOlder = mutableStateOf(false)
        val listState = LazyListState()
        val positions = TranscriptReadingPositions().apply {
            // A reader returning to this session was last looking at the oldest visible message, so
            // the transcript opens there instead of running its new-session tail restore.
            put("pull-anchor", TranscriptReadingPosition(seq = 21, offset = 0))
        }
        val disclosures = DisclosureScope(TranscriptDisclosures(), "pull-anchor")
        val started = CompletableDeferred<Unit>()
        val publish = CompletableDeferred<Unit>()
        var requests = 0
        compose.setContent {
            Box(Modifier.height(520.dp)) {
                ChatTranscript(
                    conversation = snapshot.value,
                    loading = false,
                    loadingOlder = loadingOlder.value,
                    loadOlderFailed = false,
                    context = ChatNodeContext(
                        nodes = snapshot.value.nodes, sessionId = "pull-anchor", disclosures = disclosures,
                        running = false, cwd = null, onOpenSubagent = {}, onBranchFrom = {},
                        onFeedback = { _, _ -> },
                    ),
                    presentation = TranscriptPresentation(),
                    listState = listState,
                    readingPositions = positions,
                    onLoadOlder = {
                        requests++
                        loadingOlder.value = true
                        started.complete(Unit)
                        publish.await()
                        loadingOlder.value = false
                        snapshot.value = snapshot.value.copy(nodes = older + current, oldestEventSeq = 1)
                        true
                    },
                    onRestoreOlder = {},
                )
            }
        }
        compose.waitUntil(5_000) { listState.layoutInfo.visibleItemsInfo.any { it.key == "node-21" } }

        compose.onRoot().performTouchInput { swipeDown() }
        compose.waitUntil(5_000) { started.isCompleted }
        compose.waitForIdle()
        val anchor = compose.runOnIdle {
            assertEquals("One deliberate pull should request one older page", 1, requests)
            listState.layoutInfo.visibleItemsInfo.first { it.key == "node-21" }.offset
        }

        compose.onRoot().performTouchInput { swipeDown() }
        compose.waitForIdle()
        compose.runOnIdle {
            assertEquals("A pull made while loading must not request another page", 1, requests)
        }

        compose.runOnIdle { publish.complete(Unit) }
        compose.waitForIdle()
        compose.runOnIdle {
            val landed = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "node-21" }?.offset
            assertEquals(
                "The page that was already loading must land on the reader's message",
                anchor,
                landed,
            )
        }
    }
}
