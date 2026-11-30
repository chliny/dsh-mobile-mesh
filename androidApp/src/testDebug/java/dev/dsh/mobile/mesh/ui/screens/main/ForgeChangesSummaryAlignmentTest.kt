package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.ForgeDiffFile
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The changes summary owns the columns of the list under it: the file count sits on the file-name
 * column, the fixed-width diff stats on the file rows' stat columns, and the viewed progress under
 * the trailing viewed control. Both the local changes page and a change request's changes page use
 * this header, so a drifted column here misaligns both lists the reader compares against.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "w393dp-h851dp-xxhdpi")
class ForgeChangesSummaryAlignmentTest {
    @get:Rule val compose = createComposeRule()

    private val context = RuntimeEnvironment.getApplication()

    @Test
    fun `summary columns line up with the file row below them`() {
        val filesLabel = context.getString(R.string.forge_files_count, 35)
        val reviewedLabel = context.getString(R.string.forge_viewed_progress, 0, 35)
        compose.setContent {
            DshTheme {
                Surface {
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        ForgeSummaryHeader(
                            fileCount = 35,
                            additions = 852,
                            deletions = 43,
                            reviewed = 0,
                            selectedCommits = null,
                        )
                        ForgeFileRow(
                            file = ForgeDiffFile(
                                path = "custom_components/cloud.py",
                                additions = 112,
                                deletions = 14,
                            ),
                            viewed = "unviewed",
                            onToggleViewed = {},
                            onClick = {},
                        )
                    }
                }
            }
        }

        val summaryFiles = compose.onNodeWithText(filesLabel).getUnclippedBoundsInRoot()
        val fileName = compose.onNodeWithText("cloud.py").getUnclippedBoundsInRoot()
        assertSame("file count and file name share the name column", summaryFiles.left, fileName.left)

        val summaryAdditions = compose.onNodeWithText("+852").getUnclippedBoundsInRoot()
        val fileAdditions = compose.onNodeWithText("+112").getUnclippedBoundsInRoot()
        assertSame("additions share a right-aligned column", summaryAdditions.right, fileAdditions.right)

        val summaryDeletions = compose.onNodeWithText("-43").getUnclippedBoundsInRoot()
        val fileDeletions = compose.onNodeWithText("-14").getUnclippedBoundsInRoot()
        assertSame("deletions share a right-aligned column", summaryDeletions.right, fileDeletions.right)

        val reviewed = compose.onNodeWithText(reviewedLabel).getUnclippedBoundsInRoot()
        // The 48dp checkbox touch target sits in the row's trailing 16dp, inside the list's 12dp
        // inset; the progress line ends on that same trailing edge, as on the changes page.
        val listRight = compose.onRoot().getUnclippedBoundsInRoot().right
        assertSame("viewed progress ends at the file rows' trailing viewed column", reviewed.right, listRight - 28.dp)
    }

    @Test
    fun `summary stats keep the row's trailing edge without a viewed control`() {
        compose.setContent {
            DshTheme {
                Surface {
                    Column(Modifier.padding(horizontal = 12.dp)) {
                        ForgeSummaryHeader(
                            fileCount = 2,
                            additions = 120,
                            deletions = 20,
                            reviewed = null,
                            selectedCommits = null,
                            reserveViewedColumn = false,
                        )
                        ForgeFileRow(
                            file = ForgeDiffFile(
                                path = "src/main.py",
                                additions = 112,
                                deletions = 14,
                            ),
                            viewed = null,
                            onToggleViewed = null,
                            onClick = {},
                        )
                    }
                }
            }
        }

        val summaryAdditions = compose.onNodeWithText("+120").getUnclippedBoundsInRoot()
        val fileAdditions = compose.onNodeWithText("+112").getUnclippedBoundsInRoot()
        assertSame("additions share the row's trailing edge", summaryAdditions.right, fileAdditions.right)

        val summaryDeletions = compose.onNodeWithText("-20").getUnclippedBoundsInRoot()
        val fileDeletions = compose.onNodeWithText("-14").getUnclippedBoundsInRoot()
        assertSame("deletions share the row's trailing edge", summaryDeletions.right, fileDeletions.right)

        compose.onNodeWithText(context.getString(R.string.forge_viewed_progress, 0, 2)).assertDoesNotExist()
    }

    private fun assertSame(message: String, expected: Dp, actual: Dp) {
        assertTrue(
            "$message (expected ${expected.value}dp, was ${actual.value}dp)",
            abs(expected.value - actual.value) < 0.5f,
        )
    }
}
