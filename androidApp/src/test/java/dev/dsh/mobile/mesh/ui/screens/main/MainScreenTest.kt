package dev.dsh.mobile.mesh.ui.screens.main

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MainScreenTest {
    @Test
    fun `windows absolute file links keep the host address`() {
        assertEquals("C:/work/project/src/main.kt", safePreviewPath("C:\\work\\project\\src\\main.kt", "C:\\work\\project"))
    }

    @Test
    fun `preview paths accept relative paths`() {
        assertEquals("src/main.kt", safePreviewPath("src/main.kt", "/home/me/project"))
    }

    @Test
    fun `serializable main page route restores files and preview destinations`() {
        assertEquals("terminal", MainPageRoute(kind = "terminal").restoredKind())
        assertEquals("files", MainPageRoute(kind = "files", path = "src").restoredKind())
        assertEquals("preview", MainPageRoute(kind = "preview", path = "README.md", returnKind = "files").restoredKind())
        assertEquals("diff", MainPageRoute(kind = "diff", path = "src/Main.kt", seq = 14, index = 2, added = 8, deleted = 3).restoredKind())
        assertEquals("chat", MainPageRoute(kind = "unknown").restoredKind())
    }

    @Test
    fun `previews opened from previews keep their return chain across route restore`() {
        val files = MainPage.Files(path = "src", rootTitle = "src", rootPath = ".")
        val nested = MainPage.Preview(
            "C.kt", "C.kt",
            MainPage.Preview(
                "B.kt", "B.kt",
                MainPage.Preview("A.kt", "A.kt", files, line = 12),
                line = 3,
            ),
        )
        assertEquals(nested, nested.toRoute().toPage())
        val fromChat = MainPage.Preview(
            "B.kt", "B.kt",
            MainPage.Preview("A.kt", "A.kt", MainPage.Chat),
        )
        assertEquals(fromChat, fromChat.toRoute().toPage())
    }

    @Test
    fun `invalid preview paths are rejected`() {
        assertNull(safePreviewPath("", "/home/me/project"))
        assertNull(safePreviewPath(".", "/home/me/project"))
        assertNull(safePreviewPath("../secret.txt", "/home/me/project"))
    }
}
