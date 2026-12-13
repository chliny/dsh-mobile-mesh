package dev.dsh.mobile.mesh.ui.screens.main

import android.annotation.SuppressLint
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.webkit.WebResourceRequest
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardReturn
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.view.SoftwareKeyboardControllerCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.WireJson
import dev.dsh.mobile.mesh.core.wire.dto.TerminalCreateRequest
import dev.dsh.mobile.mesh.core.wire.dto.WebTerminalInfo
import dev.dsh.mobile.mesh.data.TerminalListOffline
import dev.dsh.mobile.mesh.ui.rememberConnectionManager
import dev.dsh.mobile.mesh.ui.rememberTerminalInventoryStore
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** A host's terminal environment is only valid for the connection that answered it. */
internal fun sameTerminalGeneration(requested: Any?, current: Any?): Boolean = requested === current

/** Subscribe before the initial RPC: connectedGenerations is non-replaying. */
internal suspend fun <T> observeTerminalGenerations(
    generations: Flow<T>,
    initial: suspend () -> Unit,
    refresh: suspend () -> Unit,
) = coroutineScope {
    launch(start = CoroutineStart.UNDISPATCHED) {
        generations.collectLatest { refresh() }
    }
    initial()
}

/** The first successful list or explicit request claims the initial PTY slot, exactly once. */
internal class InitialTerminalCreation {
    var pending = true
        private set

    fun listed(existingCount: Int): Boolean {
        if (!pending) return false
        pending = false
        return existingCount == 0
    }

    fun manual() { pending = false }
}

/**
 * Android WebView only opens the IME for a focus that follows a real tap. Focusing xterm through
 * `evaluateJavascript` is gesture-less, so the view must claim focus and ask for the keyboard.
 * The request waits for the JS focus to finish, otherwise the WebView has no editable state yet.
 */
private fun openTerminalKeyboard(webView: WebView) {
    webView.requestFocus()
    webView.evaluateJavascript("terminalFocus()") {
        webView.post { SoftwareKeyboardControllerCompat(webView).show() }
    }
}

/**
 * The same button opens and closes the keyboard. xterm keeps DOM focus while the IME is hidden, so
 * the visibility of the IME itself — not focus — decides which direction the tap goes.
 */
private fun toggleTerminalKeyboard(webView: WebView) {
    val shown = ViewCompat.getRootWindowInsets(webView)
        ?.isVisible(WindowInsetsCompat.Type.ime()) == true
    if (shown) SoftwareKeyboardControllerCompat(webView).hide() else openTerminalKeyboard(webView)
}

/** One session-owned Host PTY. Navigating away detaches it without terminating the shell. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun TerminalScreen(sessionId: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val manager = rememberConnectionManager()
    val inventoryStore = rememberTerminalInventoryStore()
    val inventory = remember(sessionId, inventoryStore) { inventoryStore.inventory(sessionId) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var terminals by remember(sessionId) { mutableStateOf<List<WebTerminalInfo>>(emptyList()) }
    var selected by remember(sessionId) { mutableStateOf<String?>(null) }
    var status by remember(sessionId) { mutableStateOf("") }
    var agentControl by remember(sessionId) { mutableStateOf(false) }
    // The selected terminal's Host facts, so the hand-back action can tell an Agent terminal the
    // person took over from one whose Agent already released it.
    var controlInfo by remember(sessionId) { mutableStateOf<WebTerminalInfo?>(null) }
    var handBackConfirm by remember(sessionId) { mutableStateOf(false) }
    // Another terminal's facts must not decide this one's action before its own frame arrives.
    LaunchedEffect(selected) { controlInfo = null }
    var maxDimensions by remember(sessionId) { mutableStateOf(500 to 200) }
    var maxInputBytes by remember(sessionId) { mutableStateOf(65_536) }
    var modernAttachment by remember(sessionId) { mutableStateOf<Boolean?>(null) }
    var ctrl by remember { mutableStateOf(false) }
    var shift by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    var attachment by remember { mutableStateOf<String?>(null) }
    var inputQueue by remember { mutableStateOf<TerminalInputQueue?>(null) }
    var resizeQueue by remember { mutableStateOf<TerminalResizeQueue?>(null) }
    val currentInputQueue by rememberUpdatedState(inputQueue)
    val currentResizeQueue by rememberUpdatedState(resizeQueue)
    val currentAttachment by rememberUpdatedState(attachment)
    val currentSelected by rememberUpdatedState(selected)
    val currentMaxDimensions by rememberUpdatedState(maxDimensions)
    val currentMaxInputBytes by rememberUpdatedState(maxInputBytes)
    val currentCtrl by rememberUpdatedState(ctrl)
    val currentShift by rememberUpdatedState(shift)
    val currentAlt by rememberUpdatedState(alt)
    var webReady by remember { mutableStateOf(false) }
    var dimensions by remember { mutableStateOf(80 to 24) }
    var screen by remember { mutableStateOf<WebView?>(null) }
    val initialCreation = remember(sessionId) { InitialTerminalCreation() }
    var creating by remember(sessionId) { mutableStateOf(false) }
    var refreshVersion by remember(sessionId) { mutableStateOf(0) }
    suspend fun createTerminal(onCreated: suspend () -> Unit) {
        if (creating) return
        creating = true
        try {
            when (val result = manager.connectedApi?.terminalCreate(sessionId, TerminalCreateRequest(
                UUID.randomUUID().toString(), dimensions.first.coerceIn(2, maxDimensions.first), dimensions.second.coerceIn(1, maxDimensions.second),
            ))) {
                is RpcResult.Ok -> { inventory.update(result.value); selected = result.value.id; onCreated() }
                is RpcResult.Err -> status = result.error.message
                null -> status = context.getString(R.string.terminal_offline)
            }
        } finally { creating = false }
    }
    suspend fun refresh(refreshRemote: Boolean = false) {
        val version = ++refreshVersion
        try {
            val listed = inventory.read(refreshRemote)
            if (version != refreshVersion) return
            terminals = listed
            if (selected !in terminals.map { it.id }) selected = terminals.firstOrNull()?.id
            if (initialCreation.listed(terminals.size) && !creating) createTerminal { refresh() }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: TerminalListOffline) {
            if (version == refreshVersion) status = context.getString(R.string.terminal_offline)
        } catch (failure: Throwable) {
            if (version == refreshVersion) status = failure.message.orEmpty()
        }
    }
    fun updateTerminalInfo(raw: JsonElement?): WebTerminalInfo? {
        val info = raw as? JsonObject ?: return null
        return runCatching { WireJson.decodeFromJsonElement(WebTerminalInfo.serializer(), info) }
            .onSuccess(inventory::update).getOrNull()
    }
    fun render(name: String, text: String) {
        // JSON string encoding is a valid JavaScript string literal (quotes, controls and emojis).
        val literal = JsonPrimitive(text).toString()
        screen?.evaluateJavascript("$name($literal)", null)
    }
    fun write(data: String) {
        status = terminalInputFailure(inputQueue, data, maxInputBytes)?.let {
            context.getString(if (it == TerminalInputFailure.UNAVAILABLE) R.string.terminal_input_unavailable else R.string.terminal_input_full)
        } ?: ""
    }
    /**
     * Return input control of the selected terminal to its Agent.
     *
     * `needs-confirmation` asks the person to accept that a program other than the shell may
     * receive the Agent's input; the dialog retries with `confirmed`.
     */
    suspend fun handBack(id: String, confirmed: Boolean) {
        when (val result = manager.connectedApi?.terminalHandBack(sessionId, id, confirmed)) {
            null -> status = context.getString(R.string.terminal_offline)
            is RpcResult.Ok -> when (result.value) {
                "returned" -> {
                    agentControl = true
                    controlInfo = controlInfo?.copy(control = "agent")
                    status = ""
                }
                "needs-confirmation" -> handBackConfirm = true
                else -> status = context.getString(R.string.terminal_hand_back_unavailable)
            }
            is RpcResult.Err -> status = result.error.message
        }
    }
    LaunchedEffect(sessionId) {
        suspend fun updateFromHost(refreshRemote: Boolean) {
            val requestedGeneration = manager.generation
            modernAttachment = null
            val environment = manager.connectedApi?.terminalEnvironment(sessionId)
            if (!sameTerminalGeneration(requestedGeneration, manager.generation)) return
            when (val env = environment) {
                is RpcResult.Ok -> {
                    maxDimensions = env.value.maxCols to env.value.maxRows
                    maxInputBytes = env.value.maxInputBytes
                    modernAttachment = env.value.maxBufferedBytes != null
                }
                else -> Unit
            }
            refresh(refreshRemote)
        }
        // The first RPC may suspend indefinitely. Subscribe to non-replaying generation events
        // first, so a reconnect can refresh the screen without waiting for the old Host.
        observeTerminalGenerations(
            manager.connectedGenerations,
            initial = { updateFromHost(refreshRemote = false) },
            refresh = { updateFromHost(refreshRemote = true) },
        )
    }
    LaunchedEffect(selected, webReady, screen, manager.generation, modernAttachment) {
        val id = selected ?: return@LaunchedEffect
        if (!webReady) return@LaunchedEffect
        val useAttach = modernAttachment ?: return@LaunchedEffect
        // Each attachment has its own control identity; the server supplies the baseline screen.
        while (isActive) {
            val generation = manager.generation
            if (generation == null || manager.connectedApi == null) {
                status = context.getString(R.string.terminal_offline)
                delay(1000)
                continue
            }
            val token = UUID.randomUUID().toString()
            val args = buildJsonObject {
                put("agentId", JsonPrimitive(sessionId))
                put("id", JsonPrimitive(id))
                put("attachmentId", JsonPrimitive(token))
            }
            val hold = generation.mux.openStream("terminal/retain", buildJsonObject {
                put("sessionId", JsonPrimitive(sessionId)); put("id", JsonPrimitive(id))
            })
            var holdJob: Job? = null
            var writerJob: Job? = null
            var resizeJob: Job? = null
            var modernInput: TerminalAttachmentInput? = null
            try {
                // A hold survives transient output follower disconnections until leaving this view.
                val retained = CompletableDeferred<Unit>()
                holdJob = launch {
                    try {
                        hold.collect { frame ->
                            if (frame.jsonObject["type"]?.jsonPrimitive?.content == "retained") retained.complete(Unit)
                        }
                        if (!retained.isCompleted) retained.completeExceptionally(IllegalStateException("Terminal hold ended"))
                    } catch (failure: Exception) {
                        if (!retained.isCompleted) retained.completeExceptionally(failure)
                    }
                }
                kotlinx.coroutines.withTimeout(10_000) { retained.await() }
                if (useAttach) {
                    val stream = generation.mux.open("terminal/attach", buildJsonObject {
                        put("agentId", JsonPrimitive(sessionId))
                        put("id", JsonPrimitive(id))
                    })
                    val input = TerminalAttachmentInput(stream)
                    modernInput = input
                    fun installQueues() {
                        if (inputQueue != null) return
                        val queue = TerminalInputQueue { data -> input.write(data) }
                        val resize = TerminalResizeQueue { size ->
                            input.resize(size.first.coerceIn(2, currentMaxDimensions.first),
                                size.second.coerceIn(1, currentMaxDimensions.second))
                        }
                        inputQueue = queue
                        resizeQueue = resize
                        attachment = token
                        writerJob = launch { queue.drain { status = it.message.orEmpty() } }
                        resizeJob = launch { resize.drain() }
                        resize.offer(dimensions.first to dimensions.second)
                    }
                    fun readControlInfo(frame: JsonObject): WebTerminalInfo? =
                        updateTerminalInfo(frame["info"]).also { info ->
                            controlInfo = info
                            agentControl = info?.control?.let { it != "user" } == true
                        }
                    var sequence: Int? = null
                    while (isActive) {
                        val raw = stream.receive() ?: break
                        val frame = raw.jsonObject
                        when (frame["type"]?.jsonPrimitive?.content) {
                            "snapshot" -> {
                                sequence = frame["sequence"]?.jsonPrimitive?.intOrNull
                                render("terminalReset", frame["screen"]?.jsonPrimitive?.content.orEmpty())
                                val info = readControlInfo(frame)
                                if (input.snapshot(
                                        info != null && frame["writable"]?.jsonPrimitive?.content == "true",
                                        frame["inputWindow"] as? JsonObject,
                                        info?.control,
                                    )) installQueues()
                                status = ""
                            }
                            "ack" -> input.acknowledge(frame["sequence"]?.jsonPrimitive?.intOrNull ?: -1,
                                frame["refusal"]?.jsonPrimitive?.content)
                            "state" -> {
                                val info = readControlInfo(frame)
                                val writable = input.state(
                                    info != null && frame["writable"]?.jsonPrimitive?.content == "true",
                                    info?.control,
                                )
                                if (!writable) {
                                    inputQueue?.close()
                                    inputQueue = null
                                    resizeQueue?.close()
                                    resizeQueue = null
                                    attachment = null
                                    writerJob?.cancel()
                                    resizeJob?.cancel()
                                } else installQueues()
                                if (frame["info"]?.jsonObject?.get("state")?.jsonPrimitive?.content != "running") refresh(refreshRemote = true)
                            }
                            "output" -> {
                                val next = frame["sequence"]?.jsonPrimitive?.intOrNull
                                if (sequence == null || next != sequence!! + 1) error("Terminal output gap")
                                sequence = next
                                render("terminalWrite", frame["data"]?.jsonPrimitive?.content.orEmpty())
                            }
                        }
                    }
                } else {
                var sequence: Int? = null
                var writableToken: String? = null
                generation.mux.openStream("terminal/follow", args).collect { raw ->
                    val frame = raw.jsonObject
                    when (frame["type"]?.jsonPrimitive?.content) {
                        "snapshot" -> {
                            sequence = frame["sequence"]?.jsonPrimitive?.intOrNull
                            render("terminalReset", frame["screen"]?.jsonPrimitive?.content.orEmpty())
                            updateTerminalInfo(frame["info"])
                            val info = frame["info"]?.jsonObject
                            if (info?.get("controllerId")?.jsonPrimitive?.content != token && writableToken == token) {
                                writableToken = null
                                inputQueue?.close()
                                inputQueue = null
                                resizeQueue?.close()
                                resizeQueue = null
                                attachment = null
                                writerJob?.cancel()
                                writerJob = null
                                resizeJob?.cancel()
                                resizeJob = null
                            }
                            if (info?.get("controllerId")?.jsonPrimitive?.content == token && writableToken != token) {
                                writableToken = token
                                inputQueue?.close()
                                resizeQueue?.close()
                                writerJob?.cancel()
                                resizeJob?.cancel()
                                lateinit var queue: TerminalInputQueue
                                queue = TerminalInputQueue { data ->
                                    when (val result = manager.connectedApi?.terminalWrite(sessionId, id, token, data)) {
                                        is RpcResult.Err -> {
                                            status = result.error.message
                                            throw IllegalStateException(result.error.message)
                                        }
                                        null -> {
                                            status = context.getString(R.string.terminal_offline)
                                            throw IllegalStateException(status)
                                        }
                                        else -> Unit
                                    }
                                }
                                inputQueue = queue
                                attachment = token
                                val resize = TerminalResizeQueue { size ->
                                    when (val result = manager.connectedApi?.terminalResize(sessionId, id, token,
                                        size.first.coerceIn(2, currentMaxDimensions.first),
                                        size.second.coerceIn(1, currentMaxDimensions.second))) {
                                        is RpcResult.Err -> status = result.error.message
                                        null -> status = context.getString(R.string.terminal_offline)
                                        else -> Unit
                                    }
                                }
                                resizeQueue = resize
                                resizeJob = launch { resize.drain() }
                                resize.offer(dimensions.first to dimensions.second)
                                writerJob = launch { queue.drain { status = it.message.orEmpty() } }
                            }
                            if (writableToken == token) status = ""
                        }
                        "output" -> {
                            val next = frame["sequence"]?.jsonPrimitive?.intOrNull
                            if (sequence == null || next != sequence!! + 1) error("Terminal output gap")
                            sequence = next
                            render("terminalWrite", frame["data"]?.jsonPrimitive?.content.orEmpty())
                        }
                        "state" -> {
                            controlInfo = updateTerminalInfo(frame["info"])
                            if (frame["info"]?.jsonObject?.get("state")?.jsonPrimitive?.content != "running") refresh(refreshRemote = true)
                        }
                    }
                }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { status = failure.message.orEmpty() }
            finally {
                modernInput?.close()
                agentControl = false
                controlInfo = null
                inputQueue?.close()
                inputQueue = null
                resizeQueue?.close()
                resizeQueue = null
                attachment = null
                writerJob?.cancel()
                resizeJob?.cancel()
                holdJob?.cancel()
            }
            delay(1000)
        }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.common_back),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                stringResource(R.string.terminal_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f).padding(start = 4.dp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            IconButton(
                onClick = {
                    // An explicit request wins over an in-flight initial list; never auto-create a second PTY.
                    initialCreation.manual()
                    scope.launch { createTerminal { refresh() } }
                },
                enabled = !creating && (!initialCreation.pending || status.isNotEmpty()),
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.terminal_new)) }
            val handBackAvailable = controlInfo?.let { info ->
                info.origin == "agent" && info.control == "user" && info.agentReleased != true
            } == true
            if (handBackAvailable) {
                IconButton(
                    onClick = {
                        val id = selected ?: return@IconButton
                        scope.launch { handBack(id, confirmed = false) }
                    },
                    colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
                ) {
                    Icon(
                        Icons.AutoMirrored.Filled.KeyboardReturn,
                        contentDescription = stringResource(R.string.terminal_hand_back),
                    )
                }
            }
            IconButton(
                onClick = {
                    val id = selected ?: return@IconButton
                    scope.launch {
                        when (val result = manager.connectedApi?.terminalClose(sessionId, id)) {
                            is RpcResult.Ok -> { inventory.remove(id); selected = null; refresh() }
                            is RpcResult.Err -> status = result.error.message
                            null -> status = context.getString(R.string.terminal_offline)
                        }
                    }
                },
                enabled = selected != null,
                colors = IconButtonDefaults.iconButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant),
            ) { Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.terminal_close)) }
        }
        if (terminals.size > 1) Row(Modifier.horizontalScroll(rememberScrollState())) {
            terminals.forEach { terminal ->
                TextButton(onClick = { selected = terminal.id }) { Text(terminal.title) }
            }
        }
        if (status.isNotEmpty()) Text(status)
        else if (agentControl) Text(stringResource(R.string.terminal_input_unavailable))
        AndroidView(
            factory = {
                WebView(it).apply {
                    if (dev.dsh.mobile.mesh.BuildConfig.DEBUG) WebView.setWebContentsDebuggingEnabled(true)
                    setBackgroundColor(android.graphics.Color.rgb(16, 20, 29))
                    settings.javaScriptEnabled = true
                    settings.allowFileAccess = true
                    settings.allowContentAccess = false
                    settings.domStorageEnabled = false
                    settings.allowFileAccessFromFileURLs = false
                    settings.allowUniversalAccessFromFileURLs = false
                    addJavascriptInterface(object {
                        @JavascriptInterface fun input(data: String) { post {
                            val modified = terminalTextInput(data, currentCtrl, currentShift, currentAlt)
                            status = terminalInputFailure(currentInputQueue, modified, currentMaxInputBytes)?.let {
                                context.getString(if (it == TerminalInputFailure.UNAVAILABLE) R.string.terminal_input_unavailable else R.string.terminal_input_full)
                            } ?: ""
                            ctrl = false; shift = false; alt = false
                        } }
                        @JavascriptInterface fun resize(cols: Int, rows: Int) {
                            post {
                                dimensions = cols to rows
                                val id = currentSelected
                                val token = currentAttachment
                                if (id != null && token != null) {
                                    currentResizeQueue?.offer(cols to rows)
                                }
                            }
                        }
                    }, "AndroidTerminal")
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                            request.url.toString() != "file:///android_asset/terminal/index.html"

                        override fun onPageFinished(view: WebView, url: String) {
                            webReady = url == "file:///android_asset/terminal/index.html"
                        }
                    }
                    screen = this
                    loadUrl("file:///android_asset/terminal/index.html")
                }
            }, modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = { webView ->
                webReady = false
                screen = null
                webView.stopLoading()
                webView.removeJavascriptInterface("AndroidTerminal")
                webView.destroy()
            },
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
            TextButton(onClick = { screen?.let(::toggleTerminalKeyboard) }) { Text("⌨") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = ctrl, onCheckedChange = { ctrl = it }); Text("Ctrl")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = shift, onCheckedChange = { shift = it }); Text("Shift")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = alt, onCheckedChange = { alt = it }); Text("Alt")
            }
            listOf("Esc", "Tab", "Up", "Down", "Left", "Right", "Delete", "Insert", "Home", "End", "PageUp", "PageDown", "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12").forEach { key ->
                TextButton(onClick = {
                    write(terminalKey(key, ctrl, shift, alt))
                    ctrl = false; shift = false; alt = false
                }) { Text(key) }
            }
        }
    }
    if (handBackConfirm) {
        ConfirmDialog(
            title = stringResource(R.string.terminal_hand_back),
            body = stringResource(R.string.terminal_hand_back_confirm),
            confirmLabel = stringResource(R.string.common_ok),
            onDismiss = { handBackConfirm = false },
            onConfirm = {
                handBackConfirm = false
                selected?.let { id -> scope.launch { handBack(id, confirmed = true) } }
            },
        )
    }
}
