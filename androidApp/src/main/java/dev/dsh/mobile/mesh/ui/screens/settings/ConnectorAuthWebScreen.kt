package dev.dsh.mobile.mesh.ui.screens.settings

import android.graphics.Bitmap
import android.graphics.Color
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.dsh.mobile.mesh.BuildConfig
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import kotlinx.coroutines.delay
import android.util.Log
import android.view.ViewGroup

/**
 * The in-app browser page for one connector or MCP authorization.
 *
 * The Host builds OAuth redirects from its own web origin, which is a loopback address in the
 * common SSH/ZeroTier deployment. This WebView rewrites that origin onto the base URL the app
 * already reaches the Host through ([ConnectorAuthRoute.reachableBase]) on every navigation and
 * after a failed main-frame load, so the provider's redirect reaches the Host through the same
 * relay as the REST API. The reachable base is first opened with the launch-token login URL to
 * establish the browser session that the Host's callback checks.
 */
@Composable
internal fun ConnectorAuthWebScreen(launch: ConnectorAuthLaunch, onClose: () -> Unit) {
    val route = launch.route
    val authUrl = rewriteHostOrigin(launch.authorizationUrl, route)
    val allowed = isAllowedAuthorizationUrl(launch.authorizationUrl)
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var rendererDead by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var mainFrameError by remember { mutableStateOf(false) }
    var stage by remember { mutableStateOf(if (launch.webLoginUrl != null) AuthStage.Login else AuthStage.Auth) }
    val rewriteAttempts = remember { mutableSetOf<String>() }
    val background = MaterialTheme.colorScheme.background.toArgb()

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }

    LaunchedEffect(loading) {
        if (!loading) return@LaunchedEffect
        delay(30_000)
        if (loading) {
            loading = false
            failed = true
        }
    }

    fun reload() {
        failed = false
        mainFrameError = false
        rendererDead = false
        rewriteAttempts.clear()
        stage = if (launch.webLoginUrl != null) AuthStage.Login else AuthStage.Auth
        loading = true
        val first = if (stage == AuthStage.Login) launch.webLoginUrl else authUrl
        val view = webView
        if (view != null && !rendererDead && first != null) {
            view.loadUrl(first)
        } else {
            generation++
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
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
                        stringResource(R.string.connectors_auth_title),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    IconButton(onClick = ::reload) {
                        Icon(Icons.Filled.Refresh, contentDescription = stringResource(R.string.common_refresh))
                    }
                }
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                Box(Modifier.fillMaxSize()) {
                    if (!allowed) {
                        Column(
                            modifier = Modifier.fillMaxSize().padding(DsSpacing.comfortable),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(
                                stringResource(R.string.connectors_auth_unavailable),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(DsSpacing.medium))
                            Button(onClick = onClose) { Text(stringResource(R.string.common_close)) }
                        }
                    } else {
                        key(generation) {
                            AndroidView(
                                modifier = Modifier.fillMaxSize(),
                                factory = { ctx ->
                                    WebView(ctx).apply {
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
                                                    Log.d("ConnectorAuth", "${message.message()} (${message.sourceId()}:${message.lineNumber()})")
                                                }
                                                return true
                                            }
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                                loading = true
                                                mainFrameError = false
                                                if (url != null && stage == AuthStage.Auth) {
                                                    val rewritten = rewriteHostOrigin(url, route)
                                                    if (rewritten != url) {
                                                        view.stopLoading()
                                                        view.loadUrl(rewritten)
                                                    }
                                                }
                                            }

                                            override fun onPageFinished(view: WebView, url: String?) {
                                                loading = false
                                                if (mainFrameError) return
                                                if (stage == AuthStage.Login) {
                                                    stage = AuthStage.Auth
                                                    loading = true
                                                    view.loadUrl(authUrl)
                                                }
                                            }

                                            override fun onReceivedError(
                                                view: WebView,
                                                request: WebResourceRequest,
                                                error: WebResourceError,
                                            ) {
                                                if (!request.isForMainFrame) return
                                                val failedUrl = request.url?.toString().orEmpty()
                                                if (stage == AuthStage.Auth) {
                                                    val rewritten = rewriteHostOrigin(failedUrl, route)
                                                    if (rewritten != failedUrl && rewriteAttempts.add(failedUrl)) {
                                                        loading = true
                                                        mainFrameError = false
                                                        view.loadUrl(rewritten)
                                                        return
                                                    }
                                                }
                                                mainFrameError = true
                                                loading = false
                                                failed = true
                                            }

                                            override fun onReceivedHttpError(
                                                view: WebView,
                                                request: WebResourceRequest,
                                                response: WebResourceResponse,
                                            ) {
                                                if (!request.isForMainFrame || response.statusCode != 401) return
                                                if (stage == AuthStage.Login) {
                                                    stage = AuthStage.Auth
                                                    loading = true
                                                    view.loadUrl(authUrl)
                                                } else {
                                                    loading = false
                                                    failed = true
                                                }
                                            }

                                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                                rendererDead = true
                                                loading = false
                                                failed = true
                                                return true
                                            }

                                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                                val target = request.url
                                                val scheme = target.scheme?.lowercase()
                                                if (scheme != "http" && scheme != "https") return true
                                                val url = target.toString()
                                                val rewritten = rewriteHostOrigin(url, route)
                                                if (rewritten != url) {
                                                    view.loadUrl(rewritten)
                                                    return true
                                                }
                                                return false
                                            }
                                        }
                                        webView = this
                                        rendererDead = false
                                        isFocusable = true
                                        isFocusableInTouchMode = true
                                        post {
                                            requestFocus()
                                            val first = if (stage == AuthStage.Login) launch.webLoginUrl else authUrl
                                            if (first != null) loadUrl(first)
                                        }
                                    }
                                },
                                onRelease = {
                                    if (webView === it) webView = null
                                    it.destroy()
                                },
                            )
                        }
                        if (failed) {
                            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
                                Column(
                                    modifier = Modifier.fillMaxSize().padding(DsSpacing.comfortable),
                                    verticalArrangement = Arrangement.Center,
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        stringResource(R.string.connectors_auth_load_failed),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.height(DsSpacing.small))
                                    Text(
                                        stringResource(R.string.connectors_auth_host_hint),
                                        style = MaterialTheme.typography.labelSmall,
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
    }
}

private enum class AuthStage { Login, Auth }
