package dev.dsh.mobile.mesh.ui.screens.settings

import android.content.Intent
import android.graphics.Bitmap
import android.net.http.SslCertificate
import android.net.http.SslError
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import dev.dsh.mobile.mesh.BuildConfig
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.internal.tls.OkHostnameVerifier
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * The authenticated entrance of the Host's own Web UI.
 *
 * The launch token is a query parameter only for the first request; the Host exchanges it for a
 * signed browser cookie and redirects to the clean URL. The token therefore never appears in a
 * visible field, and the screen drops the token-bearing history entry once the clean page is up.
 */
internal fun harnessWebUrl(baseUrl: String, launchToken: String): String? {
    if (launchToken.isBlank()) return null
    val base = baseUrl.trim().trimEnd('/')
    if (!base.startsWith("http://") && !base.startsWith("https://")) return null
    val token = URLEncoder.encode(launchToken, Charsets.UTF_8.name()).replace("+", "%20")
    return "$base/?token=$token"
}

/**
 * Whether a stored session cookie belongs to the origin a WebView is about to load.
 *
 * The Host signs the cookie for the authority of the request that minted it, and rejects a
 * cookie whose signed authority differs from the request's Host. A direct connection pairs and
 * loads the same authority, while an SSH or ZeroTier local forward pairs with the Host's own
 * authority and loads the relay's, so only the former may receive the cookie.
 */
internal fun harnessCookieOriginMatches(baseUrl: String, harnessAuthority: String): Boolean {
    val authority = runCatching { java.net.URI(baseUrl.trim()).authority }.getOrNull() ?: return false
    return authority.equals(harnessAuthority.trim(), ignoreCase = true)
}

/**
 * Whether a WebView SSL error is only the relay's name over the harness's own certificate.
 *
 * A relay is dialled as `https://127.0.0.1:<port>` while TLS still terminates at the harness,
 * whose certificate names [certificateHost]. The app's OkHttp clients verify against that name
 * (see `forTlsEndpoint`), but a WebView cannot be given a hostname verifier, so it is left
 * comparing the certificate with the loopback literal. Only that mismatch is accepted, and only
 * when the presented certificate really covers the harness host: an untrusted chain or any other
 * error stays fatal.
 */
internal fun acceptsHarnessCertificate(
    primaryError: Int,
    certificate: X509Certificate?,
    certificateHost: String?,
): Boolean {
    if (certificateHost.isNullOrBlank() || certificate == null) return false
    if (primaryError != SslError.SSL_IDMISMATCH) return false
    return OkHostnameVerifier.verify(certificateHost, certificate)
}

/** The leaf certificate of a WebView [SslCertificate], for [acceptsHarnessCertificate]. */
@Suppress("DEPRECATION")
private fun SslCertificate.x509Certificate(): X509Certificate? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) return x509Certificate
    // Before Q the certificate is only reachable through the saved state bundle.
    val bytes = SslCertificate.saveState(this)?.getByteArray("x509-certificate") ?: return null
    return runCatching {
        CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    }.getOrNull()
}

/**
 * The whole Web UI. It is the only general way to render plugin pages: every plugin's
 * configuration page is a browser-half component registered into the Web shell, and the native
 * screens deliberately do not generate forms the Web does not show.
 *
 * The URL is resolved on every load, so a retry after an SSH/mesh relay was rebuilt or after the
 * Host rotated its launch token uses the current address and token instead of the ones from when
 * the screen opened.
 */
@Composable
internal fun HarnessWebScreen(loadUrl: suspend () -> String?, sessionCookie: suspend () -> String?,
    certificateHost: String?, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pageUrl by remember { mutableStateOf<String?>(null) }
    val authority = remember(pageUrl) { pageUrl?.let { runCatching { Uri.parse(it).authority }.getOrNull() } }
    val openExternal = remember(context) { { target: Uri ->
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, target)) }.isSuccess
    } }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var ready by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var authFailed by remember { mutableStateOf(false) }
    var clearedHistory by remember { mutableStateOf(false) }
    var mainFrameError by remember { mutableStateOf(false) }
    var rendererDead by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var loadRequest by remember { mutableIntStateOf(0) }
    val background = MaterialTheme.colorScheme.background.toArgb()

    // Seed the WebView's cookie jar with the app's own session when it belongs to this origin.
    // The Host accepts it in place of the launch token, so a direct connection keeps working
    // even after the token was rotated; a relay origin gets nothing and falls back to the token.
    LaunchedEffect(Unit) {
        val request = ++loadRequest
        loading = true
        val url = loadUrl()
        if (request != loadRequest) return@LaunchedEffect
        pageUrl = url
        if (url != null) {
            sessionCookie()?.let { cookie ->
                if (request != loadRequest) return@LaunchedEffect
                // Keep the Host's own attributes: the cookie is a bearer credential, so the
                // WebView must not let page script read it, and TLS keeps it off plain HTTP.
                val secure = if (url.startsWith("https://")) "; Secure" else ""
                CookieManager.getInstance().setCookie(url, "$cookie; Path=/; HttpOnly; SameSite=Strict$secure")
            }
        }
        if (request != loadRequest) return@LaunchedEffect
        loading = url != null
        ready = true
    }

    fun reload() {
        val request = ++loadRequest
        failed = false
        authFailed = false
        mainFrameError = false
        clearedHistory = false
        loading = true
        scope.launch {
            val next = loadUrl()
            if (request != loadRequest) return@launch
            val live = webView
            pageUrl = next
            loading = next != null
            // A live WebView reloads in place and keeps its page state. A fresh one is built only
            // when there is none, or when the system killed the renderer: a dead renderer never
            // draws or delivers page callbacks again, so replacing it is the only recovery.
            when {
                next == null -> webView = null
                live != null && !rendererDead -> live.loadUrl(next)
                else -> generation++
            }
        }
    }

    // A request that never answers (an unreachable relay, a stalled Host) would otherwise leave
    // the WebView blank forever with only its own background showing.
    LaunchedEffect(loading, pageUrl) {
        if (!loading) return@LaunchedEffect
        delay(30_000)
        if (loading) {
            loading = false
            failed = true
        }
    }

    // The Web UI is an SPA without routes, so browser history is the only back it has; the
    // screen's own back is the parent's.
    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = DsSpacing.comfortable),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onClose) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.common_back))
                }
                Text(
                    stringResource(R.string.plugins_web_title),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineMedium,
                )
                IconButton(onClick = ::reload) {
                    Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.common_refresh))
                }
            }
            if (loading || !ready) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (ready) Box(Modifier.fillMaxSize()) {
                val url = pageUrl
                if (url == null) {
                    Column(
                        modifier = Modifier.fillMaxSize().padding(DsSpacing.comfortable),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            stringResource(R.string.plugins_web_unavailable),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(DsSpacing.medium))
                        Button(onClick = ::reload) { Text(stringResource(R.string.common_retry)) }
                    }
                } else {
                    key(generation) {
                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                WebView(ctx).apply {
                                    // Chromium computes the layout viewport during the first layout.
                                    // A WebView created without layoutParams measures 0 there, and
                                    // every vh/percentage height then resolves to 0 even after it is
                                    // laid out: the page renders into a zero-height root, which
                                    // looks like a blank surface.
                                    layoutParams = ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                    if (BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                                    setBackgroundColor(background)
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.allowFileAccess = false
                                    settings.allowContentAccess = false
                                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                    settings.useWideViewPort = true
                                    settings.loadWithOverviewMode = true
                                    CookieManager.getInstance().setAcceptCookie(true)
                                    webChromeClient = object : WebChromeClient() {
                                        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                                            if (BuildConfig.DEBUG) {
                                                Log.d("HarnessWeb", "${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                                            }
                                            return true
                                        }
                                    }
                                    webViewClient = object : WebViewClient() {
                                        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                            loading = true
                                            mainFrameError = false
                                        }

                                        override fun onPageFinished(view: WebView, url: String?) {
                                            loading = false
                                            // A finish without a main-frame error means the load
                                            // succeeded, including one the watchdog below already
                                            // reported: say so instead of leaving the failure
                                            // surface over a page that is up.
                                            if (!mainFrameError) failed = false
                                            // The token is the redirect source's query, so dropping the
                                            // history once the clean page is up keeps it out of reach.
                                            if (!clearedHistory) {
                                                view.clearHistory()
                                                clearedHistory = true
                                            }
                                        }

                                        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                            if (request.isForMainFrame) {
                                                mainFrameError = true
                                                loading = false
                                                failed = true
                                            }
                                        }

                                        // The Host answers a stale or missing launch token with its own
                                        // minimal 401 page; say what to do instead of showing that text.
                                        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                                            if (request.isForMainFrame && response.statusCode == 401) {
                                                loading = false
                                                authFailed = true
                                            }
                                        }

                                        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
                                            val accepted = acceptsHarnessCertificate(
                                                error.primaryError,
                                                error.certificate.x509Certificate(),
                                                certificateHost,
                                            )
                                            if (accepted) {
                                                handler.proceed()
                                            } else {
                                                // onPageFinished still runs after a rejected handshake;
                                                // keep the failure surface instead of clearing it.
                                                mainFrameError = true
                                                loading = false
                                                failed = true
                                                handler.cancel()
                                            }
                                        }

                                        // A dead renderer leaves a black surface and stops delivering
                                        // page callbacks; report it so retry can build a fresh WebView.
                                        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                            rendererDead = true
                                            loading = false
                                            failed = true
                                            return true
                                        }

                                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                            val target = request.url
                                            if (target.scheme != "http" && target.scheme != "https") return true
                                            if (target.authority == authority) return false
                                            return openExternal(target)
                                        }
                                    }
                                    webView = this
                                    rendererDead = false
                                    // A load issued from the factory runs before the view is
                                    // attached, and the page then reports document.visibilityState
                                    // "hidden": dsh-notify-me treats that as away and sounds a
                                    // "needs you" cue for a request the user already sees. Loading
                                    // after attach makes the page visible from its first frame, and
                                    // taking focus makes document.hasFocus() true so the plugin does
                                    // not treat an on-screen page as an away tab either.
                                    isFocusable = true
                                    isFocusableInTouchMode = true
                                    post {
                                        requestFocus()
                                        loadUrl(url)
                                    }
                                }
                            },
                            onRelease = {
                                // A replaced generation is released after the new factory already
                                // bound itself, so only the current view may clear the reference.
                                if (webView === it) webView = null
                                it.destroy()
                            },
                        )
                    }
                }
                if (failed || authFailed) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(DsSpacing.comfortable),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                stringResource(if (authFailed) R.string.plugins_web_auth_failed else R.string.plugins_web_load_failed),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(DsSpacing.medium))
                            Button(onClick = ::reload) { Text(stringResource(R.string.common_retry)) }
                        }
                    }
                }
            }
        }
    }
}
