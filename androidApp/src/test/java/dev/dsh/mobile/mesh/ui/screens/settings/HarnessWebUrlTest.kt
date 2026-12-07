package dev.dsh.mobile.mesh.ui.screens.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test fun `the stored cookie only follows the authority it was signed for`() {
        assertTrue(harnessCookieOriginMatches("http://example.test:3080", "example.test:3080"))
        assertTrue(harnessCookieOriginMatches("https://example.test:3080/", "EXAMPLE.test:3080"))
        // SSH and ZeroTier relays are loaded by their local forward, whose authority is not the
        // one the pairing request signed the cookie for.
        assertFalse(harnessCookieOriginMatches("http://127.0.0.1:43415", "plugins.example.test:3080"))
    }
}
