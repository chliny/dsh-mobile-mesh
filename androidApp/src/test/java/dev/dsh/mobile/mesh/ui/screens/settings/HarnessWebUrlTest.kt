package dev.dsh.mobile.mesh.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HarnessWebUrlTest {
    @Test fun `the launch token is encoded into the first request`() {
        assertEquals(
            "http://example.test:3080/?token=a%2Bb%2Fc%3D",
            harnessWebUrl("http://example.test:3080/", "a+b/c="),
        )
    }

    @Test fun `a blank token or a non-http origin cannot open the Web UI`() {
        assertNull(harnessWebUrl("http://example.test:3080", " "))
        assertNull(harnessWebUrl("file:///sdcard/index.html", "token"))
    }
}
