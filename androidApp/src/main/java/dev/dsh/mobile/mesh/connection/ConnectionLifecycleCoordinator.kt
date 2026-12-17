package dev.dsh.mobile.mesh.connection

/**
 * Single-writer intent model for connection lifecycle decisions.
 *
 * Resource work happens outside this class, tagged with [Token]. A completion may publish only
 * while [accepts] remains true. Backgrounding with retention disabled preserves the latest target
 * but changes the run epoch, making every in-flight startup/recovery completion stale.
 */
internal class ConnectionLifecycleCoordinator<T> {
    data class Token(val targetRevision: Long, val runEpoch: Long)
    data class Target<T>(val value: T, val token: Token)

    private var targetRevision = 0L
    private var runEpoch = 0L
    private var foreground = false
    private var retainInBackground = false
    private var desired: T? = null
    private var authorizationPaused = false

    @Synchronized
    fun request(value: T): Target<T> {
        desired = value
        targetRevision += 1
        runEpoch += 1
        return target(value)
    }

    @Synchronized
    fun disconnect(): Token {
        authorizationPaused = false
        desired = null
        targetRevision += 1
        runEpoch += 1
        return Token(targetRevision, runEpoch)
    }

    @Synchronized
    fun foreground(): Target<T>? {
        if (!foreground) {
            foreground = true
            if (!retainInBackground) runEpoch += 1
        }
        return desired?.let(::target)
    }

    @Synchronized
    fun background(): Target<T>? {
        if (foreground) {
            foreground = false
            if (!retainInBackground) runEpoch += 1
        }
        return desired?.let(::target)
    }

    @Synchronized
    fun isForeground(): Boolean = foreground

    @Synchronized
    fun setRetainInBackground(retain: Boolean): Target<T>? {
        if (retainInBackground == retain) return desired?.let(::target)
        retainInBackground = retain
        if (!mayRunLocked()) runEpoch += 1
        return desired?.let(::target)
    }

    @Synchronized
    fun retryToken(): Target<T>? {
        if (authorizationPaused) return null
        val value = desired ?: return null
        runEpoch += 1
        return target(value)
    }

    @Synchronized
    fun pauseForAuthorization() {
        authorizationPaused = true
        runEpoch += 1
    }

    @Synchronized
    fun resumeAfterAuthorization(): Target<T>? {
        authorizationPaused = false
        return desired?.let(::target)
    }

    @Synchronized
    fun current(): Target<T>? = desired?.let(::target)

    /**
     * Replace the stored target value without invalidating the running operation.
     *
     * Used when the Host refreshes a credential that belongs to the same connection intent: the
     * target revision and run epoch stay put, so the currently connected generation keeps owning
     * the lifecycle while later retries read the updated credential.
     */
    @Synchronized
    fun update(transform: (T) -> T) {
        desired = desired?.let(transform)
    }

    @Synchronized
    fun mayRun(): Boolean = mayRunLocked() && !authorizationPaused

    /** Authorization resume must check lifecycle eligibility before clearing authorizationPaused. */
    @Synchronized
    fun mayResumeAuthorization(): Boolean = foreground || retainInBackground

    @Synchronized
    fun accepts(token: Token): Boolean =
        mayRunLocked() && desired != null &&
            token.targetRevision == targetRevision && token.runEpoch == runEpoch

    private fun target(value: T) = Target(value, Token(targetRevision, runEpoch))
    private fun mayRunLocked(): Boolean = (foreground || retainInBackground) && !authorizationPaused
}
