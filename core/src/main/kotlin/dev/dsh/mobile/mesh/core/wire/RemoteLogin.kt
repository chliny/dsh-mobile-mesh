package dev.dsh.mobile.mesh.core.wire

import java.io.IOException
import java.net.URI
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okhttp3.Headers
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** Browser-generated identity for one anonymous pairing request; never the displayed code. */
data class PairingCredential(val id: String, val secret: String)

/** Ticket returned by `POST /pairing/request` after the Host retained the credential. */
@Serializable
data class PairingTicket(
    val id: String,
    val code: String = "",
    val authority: String = "",
    val sourceIp: String? = null,
    val expiresInMs: Long = 0,
    val pollIntervalMs: Long = 0,
)

sealed interface PairingCreateOutcome {
    data class Created(val ticket: PairingTicket) : PairingCreateOutcome
    data class Refused(val status: Int) : PairingCreateOutcome
    data class Unreachable(val kind: TransportFailure, val message: String?) : PairingCreateOutcome
}

sealed interface PairingPollOutcome {
    data object Pending : PairingPollOutcome
    data class Completed(val cookie: String, val expiresAtMillis: Long?) : PairingPollOutcome
    data object Denied : PairingPollOutcome
    data object Cancelled : PairingPollOutcome
    data object Expired : PairingPollOutcome
    data object SlowDown : PairingPollOutcome
    data object Unavailable : PairingPollOutcome
    data class Refused(val status: Int) : PairingPollOutcome
    data class Unreachable(val kind: TransportFailure, val message: String?) : PairingPollOutcome
}

sealed interface RemoteCookieGrant {
    data class Granted(val cookie: String, val expiresAtMillis: Long?) : RemoteCookieGrant
    data class Refused(val status: Int) : RemoteCookieGrant
    data class Unreachable(val kind: TransportFailure, val message: String?) : RemoteCookieGrant
}

/** A scanned QR login URL: advertised application root plus its one-use fragment credential. */
data class QrLoginLink(
    val host: String,
    val port: Int,
    val useTls: Boolean,
    val token: String,
)

private val QR_TOKEN = Regex("^[A-Za-z0-9_-]{43}$")

/**
 * Parse a Remote connection login QR URL.
 *
 * The Host emits `http(s)://<advertised-root>/?login=qr#<credential>`. The app connects to a bare
 * origin and has no mount-path field, so a URL with a non-root path is not usable here.
 */
fun parseQrLoginLink(raw: String): QrLoginLink? {
    val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
    val scheme = uri.scheme?.lowercase()
    val useTls = when (scheme) {
        "http" -> false
        "https" -> true
        else -> return null
    }
    val host = uri.host?.removeSurrounding("[", "]")?.takeIf { it.isNotBlank() } ?: return null
    val port = when {
        uri.port != -1 -> uri.port
        useTls -> 443
        else -> 80
    }
    if (port !in 1..65535) return null
    val path = uri.rawPath.orEmpty()
    if (path.isNotEmpty() && path != "/") return null
    val query = uri.rawQuery ?: return null
    val params = query.split('&').filter { it.isNotEmpty() }.map { part ->
        val at = part.indexOf('=')
        if (at < 0) part to "" else part.substring(0, at) to part.substring(at + 1)
    }
    if (params.count { it.first == "login" && it.second == "qr" } != 1) return null
    if (params.any { it.first == "token" }) return null
    val token = uri.rawFragment ?: return null
    if (!QR_TOKEN.matches(token)) return null
    return QrLoginLink(host = host, port = port, useTls = useTls, token = token)
}

private sealed interface HttpReply {
    data class Response(val status: Int, val body: String, val cookie: String?, val expiresAtMillis: Long?) : HttpReply
    data class Failed(val kind: TransportFailure, val message: String?) : HttpReply
}

@Serializable
private data class PairingBody(val id: String, val secret: String)

@Serializable
private data class PairingStatusBody(val status: String = "")

/** Anonymous browser login exchanges shared by QR scanning and owner-approved device pairing. */
object HarnessRemoteLogin {
    const val DEFAULT_TIMEOUT_MS = 10_000L

    /** Generate a client identity and a 256-bit base64url secret accepted by the Host pairing routes. */
    fun newPairingCredential(random: SecureRandom = SecureRandom()): PairingCredential {
        val bytes = ByteArray(16).also(random::nextBytes)
        bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x40).toByte()
        bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
        val hex = bytes.joinToString("") { "%02x".format(it) }
        val id = "${hex.substring(0, 8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-" +
            "${hex.substring(16, 20)}-${hex.substring(20, 32)}"
        val secret = ByteArray(32).also(random::nextBytes)
            .let { Base64.getUrlEncoder().withoutPadding().encodeToString(it) }
        return PairingCredential(id = id, secret = secret)
    }

    /** Create one anonymous pairing request and return its display code and polling cadence. */
    suspend fun createPairing(
        baseUrl: String,
        credential: PairingCredential,
        client: OkHttpClient,
        hostHeader: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): PairingCreateOutcome {
        val body = WireJson.encodeToString(PairingBody.serializer(), PairingBody(credential.id, credential.secret))
        return when (val reply = postJson(endpoint(baseUrl, "/pairing/request"), body, client, hostHeader, timeoutMs)) {
            is HttpReply.Failed -> PairingCreateOutcome.Unreachable(reply.kind, reply.message)
            is HttpReply.Response -> {
                if (reply.status != 200) {
                    PairingCreateOutcome.Refused(reply.status)
                } else {
                    val ticket = runCatching { WireJson.decodeFromString(PairingTicket.serializer(), reply.body) }.getOrNull()
                    if (ticket != null && ticket.id == credential.id && ticket.code.isNotBlank() &&
                        ticket.expiresInMs > 0 && ticket.pollIntervalMs > 0
                    ) {
                        PairingCreateOutcome.Created(ticket)
                    } else {
                        PairingCreateOutcome.Refused(200)
                    }
                }
            }
        }
    }

    /** Poll or cancel one pairing request; completion carries the issued Remote browser cookie. */
    suspend fun pollPairing(
        baseUrl: String,
        credential: PairingCredential,
        cancel: Boolean = false,
        client: OkHttpClient,
        hostHeader: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): PairingPollOutcome {
        val body = WireJson.encodeToString(PairingBody.serializer(), PairingBody(credential.id, credential.secret))
        val path = if (cancel) "/pairing/cancel" else "/pairing/status"
        return when (val reply = postJson(endpoint(baseUrl, path), body, client, hostHeader, timeoutMs)) {
            is HttpReply.Failed -> PairingPollOutcome.Unreachable(reply.kind, reply.message)
            is HttpReply.Response -> when {
                reply.status == 429 -> PairingPollOutcome.SlowDown
                reply.status == 503 -> PairingPollOutcome.Unavailable
                reply.status != 200 -> PairingPollOutcome.Refused(reply.status)
                else -> {
                    val status = runCatching {
                        WireJson.decodeFromString(PairingStatusBody.serializer(), reply.body).status
                    }.getOrNull()
                    when (status) {
                        "pending" -> PairingPollOutcome.Pending
                        "completed" -> reply.cookie?.let {
                            PairingPollOutcome.Completed(it, reply.expiresAtMillis)
                        } ?: PairingPollOutcome.Unavailable
                        "denied" -> PairingPollOutcome.Denied
                        "cancelled" -> PairingPollOutcome.Cancelled
                        "expired" -> PairingPollOutcome.Expired
                        "slow-down" -> PairingPollOutcome.SlowDown
                        "unavailable" -> PairingPollOutcome.Unavailable
                        else -> PairingPollOutcome.Refused(reply.status)
                    }
                }
            }
        }
    }

    /** Redeem a scanned QR fragment credential for a Remote browser cookie. */
    suspend fun exchangeQr(
        baseUrl: String,
        token: String,
        client: OkHttpClient,
        hostHeader: String? = null,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): RemoteCookieGrant {
        val url = baseUrl.trimEnd('/') + "/?login=qr"
        return when (val reply = post(url, "text/plain", token, client, hostHeader, timeoutMs)) {
            is HttpReply.Failed -> RemoteCookieGrant.Unreachable(reply.kind, reply.message)
            is HttpReply.Response -> {
                if (reply.status == 204) {
                    reply.cookie?.let { RemoteCookieGrant.Granted(it, reply.expiresAtMillis) }
                        ?: RemoteCookieGrant.Refused(reply.status)
                } else {
                    RemoteCookieGrant.Refused(reply.status)
                }
            }
        }
    }

    private fun endpoint(baseUrl: String, path: String): String =
        baseUrl.trimEnd('/') + "/" + path.trimStart('/')

    private suspend fun postJson(
        url: String,
        body: String,
        client: OkHttpClient,
        hostHeader: String?,
        timeoutMs: Long,
    ): HttpReply = post(url, "application/json", body, client, hostHeader, timeoutMs)

    private suspend fun post(
        url: String,
        contentType: String,
        body: String,
        client: OkHttpClient,
        hostHeader: String?,
        timeoutMs: Long,
    ): HttpReply = withContext(Dispatchers.IO) {
        val bounded = client.newBuilder()
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .writeTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .build()
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(contentType.toMediaType()))
            .header("cache-control", "no-store")
            .apply { hostHeader?.let { header("Host", it) } }
            .build()
        try {
            bounded.newCall(request).execute().use { response ->
                val (cookie, expiresAt) = sessionCookie(response.headers)
                    ?: (null to null)
                HttpReply.Response(
                    status = response.code,
                    body = response.body?.string().orEmpty(),
                    cookie = cookie,
                    expiresAtMillis = expiresAt,
                )
            }
        } catch (error: IOException) {
            HttpReply.Failed(TransportFailures.classify(error), error.message)
        }
    }

    private fun sessionCookie(headers: Headers): Pair<String, Long?>? {
        val now = System.currentTimeMillis()
        for (header in headers.values("Set-Cookie")) {
            val pair = header.substringBefore(';')
            val at = pair.indexOf('=')
            if (at <= 0) continue
            val name = pair.substring(0, at).trim()
            val value = pair.substring(at + 1).trim()
            if (value.isEmpty()) continue
            if (name.startsWith("dsh-remote-") || name.startsWith("dsh-auth-")) {
                return "$name=$value" to HarnessSession.sessionCookieExpiryMillis(header, now)
            }
        }
        return null
    }
}
