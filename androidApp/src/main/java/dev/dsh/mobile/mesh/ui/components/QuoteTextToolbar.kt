package dev.dsh.mobile.mesh.ui.components

import android.content.ClipData
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.NativeClipboard
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import kotlin.math.roundToInt

/**
 * A selection container whose toolbar also offers the Web's quote action when [onQuoteText] is
 * provided.
 *
 * The toolbar is drawn as an overlay in the app's own window rather than as a platform action
 * mode. A platform action mode is a separate window, and tapping it also reaches the transcript
 * window underneath, which clears Compose's selection before the clicked item can read it. Here
 * the floating row is the topmost sibling of the selection container: its click runs while the
 * selection still exists.
 */
@Composable
internal fun QuoteSelectionContainer(
    onQuoteText: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    QuoteSelectionHost(onQuoteText, modifier.fillMaxSize()) {
        SelectionContainer(content = content)
    }
}

/**
 * Host one selection toolbar for every `SelectionContainer` in [content].
 *
 * Screens that render one selectable row per list item (source files, diffs) cannot put the
 * floating row inside a row: a one-line item clips the toolbar or cannot receive its taps. This
 * host keeps the single toolbar and overlay at the screen level while each row keeps only its
 * `SelectionContainer`.
 */
@Composable
internal fun QuoteSelectionHost(
    onQuoteText: ((String) -> Unit)?,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    content: @Composable () -> Unit,
) {
    val view = LocalView.current
    val clipboard = LocalClipboard.current
    val latestQuoteHandler = rememberUpdatedState(onQuoteText)
    val quoteClipboard = remember(view, clipboard) { QuoteCaptureClipboard(clipboard, view.context) }
    // Editable fields (their toolbar requests carry cut/paste/autofill) keep the toolbar that was
    // active outside this host, so the composer's long-press menu stays the platform editor menu.
    val platformToolbar = LocalTextToolbar.current
    val toolbar = remember(platformToolbar) { QuoteTextToolbar(platformToolbar) }
    val quoteLabel = actionLabel ?: stringResource(R.string.common_quote)
    // A plain holder, not snapshot state: writing layout coordinates during the first layout
    // would recompose the transcript and disturb its scroll-restore timing. The overlay only
    // reads the value when the reader has actually made a selection.
    val origin = remember { OffsetHolder() }

    Box(
        modifier
            .fillMaxWidth()
            .onGloballyPositioned { origin.value = it.positionInRoot() },
    ) {
        CompositionLocalProvider(
            LocalTextToolbar provides toolbar,
            LocalClipboard provides quoteClipboard,
        ) {
            content()
        }
        // The overlay must not take part in the host's measurement: on a host that wraps its
        // content, a floating row outside the content bounds would grow the host, move the row,
        // and loop. matchParentSize keeps the host sized by the content alone.
        Box(Modifier.matchParentSize()) {
            if (toolbar.state.visible) {
                QuoteSelectionOverlay(
                    state = toolbar.state,
                    origin = origin.value,
                    clipboard = quoteClipboard,
                    quoteLabel = quoteLabel,
                    quoteEnabled = latestQuoteHandler.value != null,
                    onQuote = { text -> latestQuoteHandler.value?.invoke(text) },
                    onDismiss = toolbar::hide,
                )
            }
        }
    }
}

private class OffsetHolder(var value: Offset = Offset.Zero)

/** The floating row Compose's selection manager asks us to show. */
internal data class QuoteToolbarState(
    val visible: Boolean = false,
    val rect: Rect = Rect.Zero,
    val onCopy: (() -> Unit)? = null,
    val onSelectAll: (() -> Unit)? = null,
)

/**
 * [TextToolbar] whose selection presentation is a Compose overlay in the caller's own window.
 *
 * Editable text fields keep [platform]'s editor menu instead: their requests carry paste, cut or
 * autofill, and the platform toolbar is a separate window with every editing action, so app
 * content such as the composer's docks can never cover it. The overlay only handles selections
 * (copy and select-all), where the quote action lives.
 */
internal class QuoteTextToolbar(private val platform: TextToolbar) : TextToolbar {
    var state by mutableStateOf(QuoteToolbarState())
        private set

    override val status: TextToolbarStatus
        get() = when {
            state.visible -> TextToolbarStatus.Shown
            platform.status == TextToolbarStatus.Shown -> TextToolbarStatus.Shown
            else -> TextToolbarStatus.Hidden
        }

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) {
        showMenu(rect, onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested, null)
    }

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) {
        // An editable field's menu carries editing actions. SelectionContainer only passes the
        // actions that apply to a transcript selection: copy and select-all. A quote needs a
        // non-empty selection, which is when copy exists.
        if (onPasteRequested != null || onCutRequested != null || onAutofillRequested != null) {
            if (state.visible) state = state.copy(visible = false)
            platform.showMenu(rect, onCopyRequested, onPasteRequested, onCutRequested, onSelectAllRequested, onAutofillRequested)
            return
        }
        platform.hide()
        state = QuoteToolbarState(
            visible = true,
            rect = rect,
            onCopy = onCopyRequested,
            onSelectAll = onSelectAllRequested,
        )
    }

    override fun hide() {
        if (state.visible) state = state.copy(visible = false)
        platform.hide()
    }
}

@Composable
private fun QuoteSelectionOverlay(
    state: QuoteToolbarState,
    origin: Offset,
    clipboard: QuoteCaptureClipboard,
    quoteLabel: String,
    quoteEnabled: Boolean,
    onQuote: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.toPx() }
    val toolbarHeight = with(density) { 44.dp.toPx() }
    val windowWidth = LocalWindowInfo.current.containerSize.width
    var measuredWidth by remember { mutableStateOf(0) }
    val above = state.rect.top - origin.y - toolbarHeight - gap
    val top = if (above >= 0f) above else state.rect.bottom - origin.y + gap

    Row(
        modifier = Modifier
            .onSizeChanged { measuredWidth = it.width }
            .offset {
                val left = state.rect.left - origin.x
                val maxLeft = (windowWidth - measuredWidth).coerceAtLeast(0).toFloat()
                IntOffset(left.roundToInt().coerceIn(0, maxLeft.roundToInt()), top.roundToInt().coerceAtLeast(0))
            }
            .background(Color(0xFF3C3C3C), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        state.onCopy?.let {
            QuoteToolbarAction(stringResource(R.string.common_copy)) {
                dismissAfter(onDismiss, it)
            }
        }
        state.onSelectAll?.let {
            // Keep the row up: select-all only changes the selection, so the reader may want to
            // follow it with copy or quote.
            QuoteToolbarAction(stringResource(R.string.common_select_all), it)
        }
        if (quoteEnabled && state.onCopy != null) {
            QuoteToolbarAction(quoteLabel) {
                val copy = state.onCopy ?: return@QuoteToolbarAction
                var selected: String? = null
                clipboard.captureNext { selected = it }
                copy()
                clipboard.cancelCapture()
                onDismiss()
                selected?.takeIf { it.isNotBlank() }?.let(onQuote)
            }
        }
    }
}

@Composable
private fun QuoteToolbarAction(label: String, onClick: () -> Unit) {
    Text(
        label,
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .semantics { role = Role.Button }
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 10.dp),
    )
}

private fun dismissAfter(onDismiss: () -> Unit, action: () -> Unit) {
    action()
    onDismiss()
}

/**
 * A [Clipboard] that can divert one clipboard write into a callback.
 *
 * Compose's selection copy is the only public route that contains the selected text, but quoting
 * must not overwrite the user's clipboard. While a capture is armed, the write is consumed and
 * reported instead of being forwarded to the platform clipboard.
 */
internal class QuoteCaptureClipboard(
    private val delegate: Clipboard,
    private val context: Context,
) : Clipboard {
    private var capture: ((String?) -> Unit)? = null

    /** Capture the next clipboard write instead of forwarding it. */
    fun captureNext(onCaptured: (String?) -> Unit) {
        capture = onCaptured
    }

    /** Disarm a capture that was not consumed, for example when the selection was empty. */
    fun cancelCapture() {
        capture = null
    }

    override suspend fun getClipEntry(): ClipEntry? = delegate.getClipEntry()

    override suspend fun setClipEntry(clipEntry: ClipEntry?) {
        val pending = capture
        if (pending == null) {
            delegate.setClipEntry(clipEntry)
            return
        }
        capture = null
        pending(clipText(clipEntry))
    }

    override val nativeClipboard: NativeClipboard
        get() = delegate.nativeClipboard

    private fun clipText(clipEntry: ClipEntry?): String? {
        val clip: ClipData = clipEntry?.clipData ?: return null
        if (clip.itemCount == 0) return null
        return clip.getItemAt(0).coerceToText(context)?.toString()
    }
}
