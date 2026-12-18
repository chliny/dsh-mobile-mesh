package dev.dsh.mobile.mesh.ui.screens.main

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionDirectory
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionHost
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionListing
import dev.dsh.mobile.mesh.data.ExecHostFailure
import dev.dsh.mobile.mesh.data.ExecHostListingResult
import dev.dsh.mobile.mesh.ui.theme.DshTheme
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The execution-host directory browser: navigates with host-provided paths, hides dot-folders
 * until asked, opens the shown directory, and offers the parent of a missing directory.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [27], application = Application::class)
class ExecHostDirectoryBrowserTest {
    @get:Rule val compose = createComposeRule()

    private val home = ExecHostOptionListing(
        path = "/home/me",
        root = "/",
        home = "/home/me",
        crumbs = listOf(
            ExecHostOptionDirectory("/", "/", false),
            ExecHostOptionDirectory("home", "/home", false),
            ExecHostOptionDirectory("me", "/home/me", false),
        ),
        directories = listOf(
            ExecHostOptionDirectory("src", "/home/me/src", false),
            ExecHostOptionDirectory(".config", "/home/me/.config", true),
        ),
    )

    private fun render(
        listDirectories: suspend (String?) -> ExecHostListingResult,
        onOpen: (String) -> Unit = {},
    ) {
        compose.setContent {
            DshTheme {
                ExecHostDirectoryBrowser(
                    host = ExecHostOptionHost("dev", "dev"),
                    listDirectories = listDirectories,
                    onOpen = onOpen,
                    onDismiss = {},
                )
            }
        }
    }

    @Test
    fun `home listing hides dot-folders until the toggle and opens the shown directory`() {
        val loaded = CopyOnWriteArrayList<String?>()
        var opened: String? = null
        render(
            listDirectories = { path ->
                loaded += path
                ExecHostListingResult.Loaded(home)
            },
            onOpen = { opened = it },
        )
        compose.waitForIdle()
        // The browser starts at the host's home: the first read names no path.
        assertEquals(listOf<String?>(null), loaded.toList())
        compose.onNodeWithText("src").assertExists()
        assertTrue(compose.onAllNodesWithText(".config").fetchSemanticsNodes().isEmpty())

        compose.onNodeWithText("Show hidden folders").performClick()
        compose.onNodeWithText(".config").assertExists()

        compose.onNodeWithText("Open").performClick()
        compose.waitForIdle()
        assertEquals("/home/me", opened)
    }

    @Test
    fun `a missing directory keeps the previous listing and offers its parent`() {
        val loaded = CopyOnWriteArrayList<String?>()
        render(
            listDirectories = { path ->
                loaded += path
                if (path == "/home/me/nope") {
                    ExecHostListingResult.Failed(
                        ExecHostFailure.NotADirectory("/home/me/nope", "/home/me"),
                    )
                } else {
                    ExecHostListingResult.Loaded(home)
                }
            },
        )
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextReplacement("/home/me/nope")
        compose.onNodeWithText("Go").performClick()
        compose.waitForIdle()
        assertEquals(listOf<String?>(null, "/home/me/nope"), loaded.toList())
        // The missing path is reported and the parent link asks the host for the readable directory.
        compose.onNodeWithText("The execution host has no directory /home/me/nope.").assertExists()
        compose.onNodeWithText("Parent folder").performClick()
        compose.waitForIdle()
        assertEquals("/home/me", loaded.last())
        compose.onNodeWithText("src").assertExists()
    }
}
