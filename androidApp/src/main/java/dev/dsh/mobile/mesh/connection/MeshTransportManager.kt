package dev.dsh.mobile.mesh.connection

import javax.inject.Inject
import javax.inject.Singleton

/** Selects the one userspace network stack needed by the active connection. */
@Singleton
class MeshTransportManager @Inject constructor(
    private val zeroTier: ZeroTierConnector,
    private val tailscale: TailscaleConnector,
) {
    private var active: MeshConnector? = null

    fun activeTransport(): MeshTransport? = when (active) {
        zeroTier -> MeshTransport.ZERO_TIER
        tailscale -> MeshTransport.TAILSCALE
        else -> null
    }

    suspend fun start(config: HostConfig): MeshRelay? {
        val next = when (config.meshTransport) {
            MeshTransport.ZERO_TIER -> zeroTier
            MeshTransport.TAILSCALE -> tailscale
            null -> null
        }
        if (active != null && active !== next) {
            active?.stop()
            active = null
        }
        if (next == null) return null
        return try {
            next.start(config).also {
                active = next
            }
        } catch (error: Throwable) {
            if (error is MeshAuthorizationPending) {
                active = next
                throw error
            }
            runCatching { next.stop() }
            active = null
            throw error
        }
    }

    /**
     * Refresh the active transport without unnecessarily destroying a userspace mesh identity.
     * ZeroTier can immediately reuse its running node after a network handover; stopping libzt first
     * adds up to 10 seconds of native shutdown plus another online/address wait and is unsafe when
     * the old service thread is still unwinding.
     */
    suspend fun reconnect(config: HostConfig): MeshRelay? {
        val startedAt = System.nanoTime()
        val next = when (config.meshTransport) {
            MeshTransport.ZERO_TIER -> zeroTier
            MeshTransport.TAILSCALE -> tailscale
            null -> null
        }
        if (next == null) {
            stop()
            return null
        }
        if (next === zeroTier && active === zeroTier) {
            // The node itself remains authorized and safe to retain, but its loopback TCP relay
            // may have been suspended in the background. Replace that Java relay on recovery.
            return zeroTier.renewRelay(config).also {
                android.util.Log.d("MeshTransportManager", "reconnect transport=ZERO_TIER mode=renew elapsedMs=${elapsedMs(startedAt)} result=ok")
            }
        }
        if (next === tailscale && active === tailscale) {
            // Retain the authorized tsnet server, but always replace the loopback relay. A listener
            // can remain green after Android suspended the carrier while its remote path is black-holed.
            return tailscale.renewRelay(config).also {
                android.util.Log.d("MeshTransportManager", "reconnect transport=TAILSCALE mode=renew elapsedMs=${elapsedMs(startedAt)} result=ok")
            }
        }
        stop()
        return start(config).also {
            android.util.Log.d("MeshTransportManager", "reconnect transport=${config.meshTransport ?: "direct"} mode=restart elapsedMs=${elapsedMs(startedAt)} result=ok")
        }
    }

    private fun elapsedMs(startedAt: Long): Long =
        java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt)

    fun cancelTailscaleStart() {
        tailscale.cancelStart()
    }

    /**
     * Android replaced its default network.
     *
     * The userspace node outlives a background suspension, so the paths it learned on the previous
     * underlay are still cached and preferred until ZeroTier expires them minutes later. The next
     * retained-node dial resets them instead of black-holing TCP SYNs into that network; root paths
     * are included because a self-hosted planet can itself be the dialed host.
     */
    fun noteDefaultNetworkChanged() {
        zeroTier.noteDefaultNetworkChanged()
    }

    /**
     * End-to-end verification proved the retained ZeroTier path unusable.
     *
     * The cached direct paths that produced the failure may still be preferred for minutes, so the
     * next recovery dial must reset them before it can black-hole its TCP SYNs.
     */
    fun noteRetainedPathStale() {
        if (activeTransport() == MeshTransport.ZERO_TIER) zeroTier.noteDefaultNetworkChanged()
    }

    suspend fun stop() {
        val connector = active ?: return
        active = null
        connector.stop()
    }
}
