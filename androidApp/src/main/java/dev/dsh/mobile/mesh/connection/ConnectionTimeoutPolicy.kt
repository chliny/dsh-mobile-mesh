package dev.dsh.mobile.mesh.connection

internal object ConnectionTimeoutPolicy {
    // Authorization is event-driven by the retained tsnet node; this bound covers only the
    // transport resume after the user has completed sign-in, not the WebView itself.
    const val authorizationResumeMs = 300_000L
    // Interactive pairing waits for approval on another device; the Host request defaults to a
    // five-minute lifetime, so leave a margin over that while polling inside the callback.
    const val transportReadyCallbackMs = 330_000L
}
