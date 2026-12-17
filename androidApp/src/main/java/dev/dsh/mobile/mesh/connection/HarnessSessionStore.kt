package dev.dsh.mobile.mesh.connection

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import dev.dsh.mobile.mesh.core.wire.HarnessSession
import dev.dsh.mobile.mesh.core.wire.HarnessRemoteLogin
import dev.dsh.mobile.mesh.core.wire.PairingCreateOutcome
import dev.dsh.mobile.mesh.core.wire.PairingCredential
import dev.dsh.mobile.mesh.core.wire.PairingPollOutcome
import dev.dsh.mobile.mesh.core.wire.RemoteCookieGrant
import dev.dsh.mobile.mesh.core.wire.SessionExchange
import dev.dsh.mobile.mesh.core.wire.WireJson
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

private val legacyKey = stringPreferencesKey("harness_sessions_json")
private val endpointKey = stringPreferencesKey("harness_endpoint_sessions_json")
private val refreshKey = stringPreferencesKey("harness_endpoint_session_refresh_json")
private val hostsKey = stringPreferencesKey("hosts_json")
private val cookieSerializer = MapSerializer(String.serializer(), String.serializer())
private val refreshSerializer = MapSerializer(String.serializer(), Long.serializer())
private val hostsSerializer = ListSerializer(HostConfig.serializer())

private fun readCookies(prefs: Preferences, key: Preferences.Key<String>): Map<String, String> =
    prefs[key]?.let { runCatching { WireJson.decodeFromString(cookieSerializer, it) }.getOrNull() }.orEmpty()

private fun readRefreshes(prefs: Preferences): Map<String, Long> =
    prefs[refreshKey]?.let { runCatching { WireJson.decodeFromString(refreshSerializer, it) }.getOrNull() }.orEmpty()

private fun readHosts(prefs: Preferences): List<HostConfig> =
    prefs[hostsKey]?.let { runCatching { WireJson.decodeFromString(hostsSerializer, it) }.getOrNull() }.orEmpty()

/**
 * When a foreground app should exchange the launch token again: at 75% of the minted lifetime.
 *
 * A quarter of the lifetime stays as the window in which a failed renewal is still harmless; the
 * host's cookie lifetime is absolute, so waiting until the expiry would guarantee an outage. A
 * host that declares no expiry cannot be refreshed ahead of time and returns null.
 */
internal fun sessionRefreshDeadlineMillis(issuedAtMillis: Long, expiresAtMillis: Long?): Long? {
    val expiresAt = expiresAtMillis?.takeIf { it > issuedAtMillis } ?: return null
    val lifetime = expiresAt - issuedAtMillis
    return issuedAtMillis + (lifetime / 4L) * 3L
}

/** Called inside the same transaction, before changing remembered hosts. */
internal fun migrateHarnessCookies(prefs: MutablePreferences, hosts: List<HostConfig>) {
    val legacy = readCookies(prefs, legacyKey)
    if (legacy.isEmpty()) return
    val endpoints = readCookies(prefs, endpointKey).toMutableMap()
    val remaining = legacy.toMutableMap()
    hosts.forEach { host ->
        remaining.remove(host.id)?.takeIf { it.isNotBlank() }?.let {
            endpoints.putIfAbsent(host.authEndpointKey(), it)
        }
    }
    prefs[endpointKey] = WireJson.encodeToString(cookieSerializer, endpoints)
    // Orphaned host IDs must not attach to a subsequently imported or newly created profile.
    prefs.remove(legacyKey)
}

internal fun removeUnusedHarnessCookie(prefs: MutablePreferences, remainingHosts: List<HostConfig>, removedHost: HostConfig) {
    val endpoint = removedHost.authEndpointKey()
    if (remainingHosts.none { it.authEndpointKey() == endpoint }) {
        prefs[endpointKey] = WireJson.encodeToString(cookieSerializer, readCookies(prefs, endpointKey) - endpoint)
        prefs[refreshKey] = WireJson.encodeToString(refreshSerializer, readRefreshes(prefs) - endpoint)
    }
}

/** Browser sessions are shared by the actual DSH authentication endpoint. */
@Singleton
class HarnessSessionStore @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    private val okHttpClient: OkHttpClient,
) {
    suspend fun cookie(host: HostConfig): String? = endpointCookies()[host.authEndpointKey()]

    suspend fun hasSession(host: HostConfig): Boolean = cookie(host) != null

    suspend fun pair(host: HostConfig, baseUrl: String, tokenInput: String, hostHeader: String? = null): SessionExchange {
        val token = HarnessSession.tokenFrom(tokenInput) ?: return SessionExchange.Refused(0)
        val outcome = HarnessSession.exchange(
            baseUrl, token, okHttpClient.forHarnessEndpoint(host), hostHeader = hostHeader,
        )
        if (outcome is SessionExchange.Granted) {
            storeCookie(host, outcome.cookie, outcome.expiresAtMillis)
        }
        return outcome
    }

    /** Create one anonymous pairing request through the effective transport origin. */
    suspend fun createPairing(
        host: HostConfig,
        baseUrl: String,
        credential: PairingCredential,
    ): PairingCreateOutcome = HarnessRemoteLogin.createPairing(
        baseUrl = baseUrl,
        credential = credential,
        client = okHttpClient.forHarnessEndpoint(host),
        hostHeader = host.harnessAuthority,
    )

    /** Poll or cancel a pairing request and retain a newly issued browser cookie on completion. */
    suspend fun pollPairing(
        host: HostConfig,
        baseUrl: String,
        credential: PairingCredential,
        cancel: Boolean = false,
    ): PairingPollOutcome {
        val outcome = HarnessRemoteLogin.pollPairing(
            baseUrl = baseUrl,
            credential = credential,
            cancel = cancel,
            client = okHttpClient.forHarnessEndpoint(host),
            hostHeader = host.harnessAuthority,
        )
        if (!cancel && outcome is PairingPollOutcome.Completed) {
            storeCookie(host, outcome.cookie, outcome.expiresAtMillis)
        }
        return outcome
    }

    /** Redeem a scanned QR credential and retain the issued browser cookie. */
    suspend fun exchangeQr(
        host: HostConfig,
        baseUrl: String,
        token: String,
    ): RemoteCookieGrant {
        val outcome = HarnessRemoteLogin.exchangeQr(
            baseUrl = baseUrl,
            token = token,
            client = okHttpClient.forHarnessEndpoint(host),
            hostHeader = host.harnessAuthority,
        )
        if (outcome is RemoteCookieGrant.Granted) {
            storeCookie(host, outcome.cookie, outcome.expiresAtMillis)
        }
        return outcome
    }

    private suspend fun storeCookie(host: HostConfig, cookie: String, expiresAtMillis: Long?) {
        val endpoint = host.authEndpointKey()
        // The exchange time is the mint time the host signed into the cookie.
        val refreshAt = sessionRefreshDeadlineMillis(System.currentTimeMillis(), expiresAtMillis)
        dataStore.edit { prefs ->
            migrateHarnessCookies(prefs, readHosts(prefs))
            prefs[endpointKey] = WireJson.encodeToString(cookieSerializer, readCookies(prefs, endpointKey) + (endpoint to cookie))
            val refreshes = readRefreshes(prefs).toMutableMap()
            if (refreshAt != null) refreshes[endpoint] = refreshAt else refreshes.remove(endpoint)
            prefs[refreshKey] = WireJson.encodeToString(refreshSerializer, refreshes)
        }
    }

    /**
     * When a foreground renewal is due for [host], or null when its cookie declared no expiry.
     *
     * Read on the same pass as the cookie itself; a host whose stored session predates expiry
     * tracking simply waits for the authoritative 401 and the silent exchange that follows it.
     */
    suspend fun refreshAt(host: HostConfig): Long? = readRefreshes(dataStore.data.first())[host.authEndpointKey()]

    suspend fun exportCookies(hosts: List<HostConfig>): Map<String, String> {
        val cookies = endpointCookies()
        return hosts.mapNotNull { host -> cookies[host.authEndpointKey()]?.let { host.id to it } }.toMap()
    }

    /**
     * Current endpoint cookies, migrating id-keyed sessions only when some are still stored.
     *
     * Ordinary reads must not open a write transaction: this is called for every client the app
     * builds (including reconnects), and DataStore writes its file for every edit.
     */
    private suspend fun endpointCookies(): Map<String, String> {
        val prefs = dataStore.data.first()
        if (prefs[legacyKey] == null) return readCookies(prefs, endpointKey)
        var migrated = emptyMap<String, String>()
        dataStore.edit { editable ->
            migrateHarnessCookies(editable, readHosts(editable))
            migrated = readCookies(editable, endpointKey)
        }
        return migrated
    }

    suspend fun importCookies(cookies: Map<HostConfig, String>) {
        if (cookies.isEmpty()) return
        dataStore.edit { prefs ->
            migrateHarnessCookies(prefs, readHosts(prefs))
            val current = readCookies(prefs, endpointKey).toMutableMap()
            val refreshes = readRefreshes(prefs).toMutableMap()
            cookies.forEach { (host, cookie) ->
                if (cookie.isNotBlank()) {
                    val endpoint = host.authEndpointKey()
                    current[endpoint] = cookie
                    // An imported value carries no provenance, so a deadline from an older cookie
                    // of the same endpoint would renew on the wrong schedule.
                    refreshes.remove(endpoint)
                }
            }
            prefs[endpointKey] = WireJson.encodeToString(cookieSerializer, current)
            prefs[refreshKey] = WireJson.encodeToString(refreshSerializer, refreshes)
        }
    }

    suspend fun clear() {
        dataStore.edit { it.remove(legacyKey); it.remove(endpointKey); it.remove(refreshKey) }
    }
}
