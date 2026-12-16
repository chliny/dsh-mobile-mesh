package dev.dsh.mobile.mesh.connection

import okhttp3.OkHttpClient
import okhttp3.internal.tls.OkHostnameVerifier

/**
 * Make a client verify a TLS endpoint's certificate against the harness host it names.
 *
 * SSH and mesh transports reach the harness through a loopback relay, so the URL host is
 * `127.0.0.1` even though TLS terminates on the DSH endpoint. The chain is still validated by the
 * platform trust store; only the name checked is [HostConfig.tlsServerName], the host the
 * certificate actually covers. For a direct connection the URL already names that host, so this
 * verifies exactly what the default verifier would.
 */
internal fun OkHttpClient.forTlsEndpoint(host: HostConfig): OkHttpClient =
    if (!host.useTls) {
        this
    } else {
        newBuilder()
            .hostnameVerifier { _, session -> OkHostnameVerifier.verify(host.tlsServerName, session) }
            .build()
    }
