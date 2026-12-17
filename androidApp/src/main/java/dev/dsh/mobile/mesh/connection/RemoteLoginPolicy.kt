package dev.dsh.mobile.mesh.connection

import dev.dsh.mobile.mesh.core.wire.QrLoginLink

/** A scanned QR login must target the same authority and scheme the app would send its cookie to. */
internal fun HostConfig.matchesQrLoginLink(link: QrLoginLink): Boolean =
    useTls == link.useTls && port == link.port &&
        urlAuthority(link.host, link.port).equals(harnessAuthority.trim(), ignoreCase = true)

/** The user stopped or could not finish an interactive sign-in; never retry it automatically. */
class ConnectionSignInAbortedException(message: String) : Exception(message)
