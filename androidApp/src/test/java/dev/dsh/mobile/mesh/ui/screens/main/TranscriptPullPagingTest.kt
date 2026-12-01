package dev.dsh.mobile.mesh.ui.screens.main

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The paging gate a top pull is judged against, including the state it was made under. */
class TranscriptPullPagingTest {
    private fun pull(
        canPageAtStart: Boolean,
        canPageAtRelease: Boolean,
        distancePx: Float = 600f,
        firstVisible: Int = 0,
    ): Boolean = topPullRequestsOlderPage(
        pullDistancePx = distancePx,
        thresholdPx = 88f,
        firstVisible = firstVisible,
        canPageAtStart = canPageAtStart,
        canPageAtRelease = canPageAtRelease,
    )

    @Test
    fun `a pull made while a page was loading is spent when that page settles`() {
        // The reader pulls while the paging row still shows its spinner. The page library answers
        // before the finger lifts, so the gate is open again at release — the exact pull that made
        // the transcript request a second page and jump to the position the previous page captured.
        assertFalse(pull(canPageAtStart = false, canPageAtRelease = true))
    }

    @Test
    fun `a page that starts loading during the pull is not requested twice`() {
        assertFalse(pull(canPageAtStart = true, canPageAtRelease = false))
    }

    @Test
    fun `a deliberate pull under an open gate still pages`() {
        assertTrue(pull(canPageAtStart = true, canPageAtRelease = true))
    }

    @Test
    fun `holding the top while a page loads keeps its pending anchor`() {
        // The reader keeps pulling while the spinner is up. The list has nothing above it, so the
        // viewport cannot move — and the arriving page must still land anchored on the row the
        // reader was on instead of pushing it down by a page.
        assertFalse(
            shouldDiscardOlderPageAnchor(
                capturedFirstVisibleIndex = 0,
                capturedFirstVisibleOffset = 0,
                currentFirstVisibleIndex = 0,
                currentFirstVisibleOffset = 0,
            )
        )
    }

    @Test
    fun `a drag that moved the viewport abandons the pending anchor`() {
        assertTrue(
            shouldDiscardOlderPageAnchor(
                capturedFirstVisibleIndex = 0,
                capturedFirstVisibleOffset = 0,
                currentFirstVisibleIndex = 0,
                currentFirstVisibleOffset = 240,
            )
        )
        assertTrue(
            shouldDiscardOlderPageAnchor(
                capturedFirstVisibleIndex = 0,
                capturedFirstVisibleOffset = 0,
                currentFirstVisibleIndex = 2,
                currentFirstVisibleOffset = 0,
            )
        )
    }
}
