package dev.dsh.mobile.mesh.connection

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.dsh.mobile.mesh.core.wire.TransportFailures
import java.io.Closeable
import java.io.File
import java.net.InetAddress
import java.security.PublicKey
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.connection.channel.direct.LocalPortForwarder
import net.schmizz.sshj.connection.channel.direct.Parameters
import net.schmizz.sshj.transport.kex.DHG14
import net.schmizz.sshj.transport.kex.DHGexSHA256
import net.schmizz.sshj.transport.kex.ECDHNistP
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.common.SecurityUtils

data class SshRelay(val host: String, val port: Int) {
    /** Origin for this relay, with the scheme the harness endpoint needs. */
    fun baseUrl(useTls: Boolean): String = harnessBaseUrl(host, port, useTls)
}

/** Owns one SSHJ local forwarder. SSH host-key verification is intentionally disabled. */
@Singleton
class SshTunnelManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val secrets: SshSecretStore,
) {
    private var active: ActiveTunnel? = null

    /** Called exactly once when a live SSH forwarder exits unexpectedly. */
    @Volatile
    var onRelayTerminated: ((token: Long) -> Unit)? = null

    val activeRelayToken: Long?
        get() = active?.token

    suspend fun start(
        config: HostConfig,
        sshHost: String,
        sshPort: Int,
        recovery: Boolean = false,
    ): SshRelay = withContext(Dispatchers.IO) {
        require(config.sshEnabled)
        active?.takeIf { it.canReuse(config.id, sshHost, sshPort) }?.let {
            Log.d(TAG, "Reusing authenticated SSH relay at ${it.relay.baseUrl(config.useTls)} to $sshHost:$sshPort")
            return@withContext it.relay
        }
        Log.d(TAG, "Opening SSH relay to $sshHost:$sshPort")
        stopLocked()
        val username = config.sshUsername?.takeIf { it.isNotBlank() }
            ?: throw IllegalArgumentException("SSH username is required")
        val credentials = secrets.get(config.id)?.takeIf { saved ->
            saved.hasCredentialFor(config.sshAuthentication)
        } ?: throw IllegalArgumentException("SSH credentials are missing")
        // Android's platform Bouncy Castle provider has no X25519 implementation, so avoid
        // Curve25519 while retaining the server's other modern NIST ECDH alternatives.
        // Its "BC" name otherwise makes SSHJ pin all cryptography to that incomplete provider.
        SecurityUtils.setRegisterBouncyCastle(false)
        val sshConfig = DefaultConfig().apply {
            keyExchangeFactories = listOf(
                ECDHNistP.Factory256(),
                ECDHNistP.Factory384(),
                ECDHNistP.Factory521(),
                DHGexSHA256.Factory(),
                DHG14.Factory(),
            )
        }
        fun newClient(): SSHClient {
            val handshakeTimeoutMs = sshHandshakeTimeoutMs(recovery)
            return SSHClient(sshConfig).also {
                it.addHostKeyVerifier(AcceptAllHostKeyVerifier)
                it.setConnectTimeout(SSH_CONNECT_TIMEOUT_MS)
                // SSHJ completes connect/auth through its transport callbacks and blocking API.
                // Recovery uses a short banner budget; the outer transport loop owns retries so a
                // failed attempt retires its mesh relay before opening another SSH session.
                it.setTimeout(handshakeTimeoutMs)
                it.transport.setTimeoutMs(handshakeTimeoutMs)
            }
        }
        var client = newClient()
        // Phase boundaries belong in the exportable journal, not only in logcat: a slow recovery is
        // usually diagnosed after the device log buffer has already rolled over.
        val relayStartedAt = System.nanoTime()
        var phase = "transport"
        var keyFile: File? = null
        var server: ServerSocket? = null
        var forwarder: LocalPortForwarder? = null
        try {
            // Recreate SSHJ after a failed handshake: SSHJ's transport thread cannot be restarted
            // after a banner read reset (reusing it raises IllegalThreadStateException).
            val connectStartedAt = System.nanoTime()
            // tsnet's local relay can take a moment to expose the remote SSH banner after the
            // native node becomes ready. Retry only the transport handshake; authentication is
            // never repeated blindly and remains below this block.
            var lastConnectError: Throwable? = null
            val attempts = sshConnectAttempts(recovery)
            for (attempt in 0 until attempts) {
                coroutineContext.ensureActive()
                if (attempt > 0) client = newClient()
                try {
                    client.connect(sshHost, sshPort)
                    coroutineContext.ensureActive()
                    lastConnectError = null
                    break
                } catch (error: CancellationException) {
                    runCatching { client.close() }
                    throw error
                } catch (error: Exception) {
                    lastConnectError = error
                    runCatching { client.close() }
                    if (attempt + 1 < attempts) {
                        Log.w(TAG, "SSH transport attempt ${attempt + 1} failed; retrying", error)
                        delay(SSH_CONNECT_RETRY_DELAY_MS)
                    }
                }
            }
            lastConnectError?.let { throw it }
            Log.d(TAG, "SSH transport ready in ${elapsedMs(connectStartedAt)}ms to $sshHost:$sshPort")
            phase = "auth"
            ConnectionTrace.record("ssh-phase", "phase=transport result=ok elapsedMs=${elapsedMs(relayStartedAt)} recovery=$recovery")
            // NATs commonly discard an idle SSH TCP mapping long before the app's next RPC. SSHJ's
            // transport-level keepalive both refreshes that mapping and makes a dead forward fail
            // promptly, so ConnectionLoop can rebuild the mesh + SSH path.
            client.connection.keepAlive.keepAliveInterval = KEEP_ALIVE_INTERVAL_SECONDS
            val authStartedAt = System.nanoTime()
            when (config.sshAuthentication) {
                SshAuthentication.PASSWORD -> client.authPassword(
                    username,
                    credentials.password ?: throw IllegalArgumentException("SSH password is missing"),
                )
                SshAuthentication.PRIVATE_KEY -> {
                    keyFile = File.createTempFile("ssh-key-", null, context.cacheDir).apply {
                        setReadable(false, false)
                        setWritable(false, false)
                        setReadable(true, true)
                        setWritable(true, true)
                        writeText(credentials.privateKey ?: throw IllegalArgumentException("SSH private key is missing"))
                    }
                    // SSHJ's passphrase overload calls String.toCharArray() internally and does not
                    // accept null. An unencrypted private key is represented by a missing/blank
                    // passphrase, so use the no-passphrase overload for that case.
                    val provider = if (shouldUseSshKeyPassphrase(credentials.privateKeyPassphrase)) {
                        client.loadKeys(keyFile.absolutePath, credentials.privateKeyPassphrase)
                    } else {
                        client.loadKeys(keyFile.absolutePath)
                    }
                    client.authPublickey(username, provider)
                }
            }
            Log.d(TAG, "SSH authentication ready in ${elapsedMs(authStartedAt)}ms for $sshHost:$sshPort")
            phase = "forward"
            ConnectionTrace.record("ssh-phase", "phase=auth result=ok elapsedMs=${elapsedMs(relayStartedAt)} recovery=$recovery")
            server = ServerSocket(0, 32, InetAddress.getByName("127.0.0.1"))
            forwarder = client.newLocalPortForwarder(
                Parameters("127.0.0.1", server!!.localPort, config.sshDshHost, config.port),
                server!!,
            )
            val activeServer = server!!
            val activeForwarder = forwarder!!
            val termination = RelayTerminationGate()
            val thread = Thread({
                val failure = runCatching { activeForwarder.listen() }.exceptionOrNull()
                if (termination.reportUnexpectedTermination()) {
                    Log.w(TAG, "SSH forwarder stopped unexpectedly", failure)
                    // This is a raw JVM thread. A lifecycle listener must never throw across it,
                    // because Android treats an uncaught background-thread exception as process-fatal.
                    runCatching { onRelayTerminated?.invoke(termination.token) }
                        .onFailure { Log.e(TAG, "SSH relay termination listener failed", it) }
                }
            }, "dsh-ssh-forward").apply { isDaemon = true }
            val relay = SshRelay("127.0.0.1", activeServer.localPort)
            // Publish the token before the listener can report a terminal event. A forwarder that
            // fails immediately must not be mistaken for a stale relay by ConnectionManager.
            active = ActiveTunnel(config.id, sshHost, sshPort, client, activeServer, activeForwarder, thread, relay, termination)
            thread.start()
            server = null
            forwarder = null
            Log.d(TAG, "SSH local forward ready at ${relay.baseUrl(config.useTls)} -> ${config.sshDshHost}:${config.port}")
            ConnectionTrace.record("ssh-phase", "phase=forward result=ok elapsedMs=${elapsedMs(relayStartedAt)} recovery=$recovery")
            relay
        } catch (error: Throwable) {
            // Cancellation is this app superseding its own attempt, not a diagnosable failure.
            if (error !is CancellationException) {
                ConnectionTrace.record(
                    "ssh-phase",
                    "phase=$phase result=error kind=${TransportFailures.classify(error).name}" +
                        " type=${error.javaClass.simpleName} elapsedMs=${elapsedMs(relayStartedAt)} recovery=$recovery",
                )
            }
            Log.e(TAG, "Unable to establish SSH relay to $sshHost:$sshPort", error)
            runCatching { forwarder?.close() }
            runCatching { server?.close() }
            runCatching { client.close() }
            throw error
        } finally {
            keyFile?.runCatching { delete() }
        }
    }

    suspend fun stop() = withContext(Dispatchers.IO) { stopLocked() }

    private fun stopLocked() {
        active?.close()
        active = null
    }

    private class ActiveTunnel(
        private val configId: String,
        private val sshHost: String,
        private val sshPort: Int,
        private val client: SSHClient,
        private val server: ServerSocket,
        private val forwarder: LocalPortForwarder,
        private val thread: Thread,
        val relay: SshRelay,
        private val termination: RelayTerminationGate,
    ) : Closeable {
        val token: Long get() = termination.token

        fun canReuse(configId: String, sshHost: String, sshPort: Int): Boolean =
            this.configId == configId && this.sshHost == sshHost && this.sshPort == sshPort &&
                client.isConnected && client.isAuthenticated && client.transport.isRunning && thread.isAlive

        override fun close() {
            termination.markClosing()
            runCatching { forwarder.close() }
            runCatching { server.close() }
            runCatching { client.close() }
            thread.interrupt()
        }
    }

    private fun elapsedMs(startedAt: Long): Long =
        TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

    private companion object {
        /** Below typical mobile NAT idle expiry without needlessly waking the radio. */
        const val KEEP_ALIVE_INTERVAL_SECONDS = 20
        const val SSH_CONNECT_TIMEOUT_MS = 10_000
        const val SSH_CONNECT_RETRY_DELAY_MS = 750L
        /**
         * Long enough for a slow userspace path, far short of sshj's default. A suspended peer
         * can complete TCP/banner exchange and then stop carrying bytes; recovery applies its own
         * shorter ceiling while preserving this initial-connect budget.
         */
        const val SSH_HANDSHAKE_TIMEOUT_MS = SSH_INITIAL_HANDSHAKE_TIMEOUT_MS
        const val TAG = "SshTunnelManager"
    }
}

internal fun shouldUseSshKeyPassphrase(passphrase: String?): Boolean = !passphrase.isNullOrBlank()

internal const val SSH_INITIAL_HANDSHAKE_TIMEOUT_MS = 25_000
internal const val SSH_RECOVERY_HANDSHAKE_TIMEOUT_MS = 8_000
internal const val SSH_INITIAL_CONNECT_ATTEMPTS = 3
/** The outer transport retry tears down the relay, so recovery must not nest another SSH retry. */
internal const val SSH_RECOVERY_CONNECT_ATTEMPTS = 1

internal fun sshHandshakeTimeoutMs(recovery: Boolean): Int =
    if (recovery) SSH_RECOVERY_HANDSHAKE_TIMEOUT_MS else SSH_INITIAL_HANDSHAKE_TIMEOUT_MS

internal fun sshConnectAttempts(recovery: Boolean): Int =
    if (recovery) SSH_RECOVERY_CONNECT_ATTEMPTS else SSH_INITIAL_CONNECT_ATTEMPTS

private object AcceptAllHostKeyVerifier : HostKeyVerifier {
    override fun verify(hostname: String, port: Int, key: PublicKey): Boolean = true

    override fun findExistingAlgorithms(hostname: String, port: Int): List<String> = emptyList()
}
