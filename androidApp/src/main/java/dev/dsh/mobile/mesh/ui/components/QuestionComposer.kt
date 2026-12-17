package dev.dsh.mobile.mesh.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.IconButton
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.focus.onFocusEvent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.components.StatusBadge
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionAnswer
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionItem
import dev.dsh.mobile.mesh.core.wire.dto.AskUserQuestionOption
import dev.dsh.mobile.mesh.ui.theme.DsAnimations
import kotlinx.coroutines.launch

/**
 * The `ask_user_question` composer — a port of the harness web client's question card
 * (`packages/client/ui-user-questions/src/client/QuestionComposer.tsx`), one question at a time
 * with a batch submit at the end.
 *
 * The card collapses to its title strip. That is the harness's own rc.7 addition, and it earns its
 * place here twice over: this panel sits between the transcript and the composer rather than
 * replacing an input bar, so a question with a long detail and six options otherwise buries the
 * very conversation it is asking about.
 */

/** Which validation complaint the footer is showing, if any. */
private enum class Complaint { Unanswered, Incomplete }

/**
 * @param requestKey the request's rpcId: the identity drafts are keyed on, so a replay of the same
 *   request does not wipe a half-filled batch.
 * @param onSubmit sends the batch; returns null when the harness took it, otherwise the message the
 *   footer should show — a refusal leaves the host's wait open, so it has to be said out loud.
 * @param onDismiss ends the request unanswered, with the same return contract.
 */
/** A place for the ChatScreen-level quote toolbar to route a question selection. */
internal class QuestionQuoteTarget {
    var handler: ((String) -> Unit)? = null
}

@Composable
internal fun QuestionsPanel(
    requestKey: String,
    questions: List<AskUserQuestionItem>,
    onSubmit: suspend (AskUserQuestionAnswer) -> String?,
    onDismiss: suspend () -> String?,
    quoteTarget: QuestionQuoteTarget? = null,
    modifier: Modifier = Modifier,
    /** Remaining time on a Host-owned deadline, or on a claimed foreground wait; null when none. */
    remainingMs: Long? = null,
    /** True once the Host confirmed a blocking deadline disabled; no countdown, no hold action. */
    deadlineHeld: Boolean = false,
    /** Disables the blocking deadline; null when this request has none (older Hosts and timed asks). */
    onHoldDeadline: (() -> Unit)? = null,
) {
    val scope = rememberCoroutineScope()

    // Keyed on the request rather than on the question list: a reconnect replays the same rpcId
    // with an equal-but-new payload, and a half-filled batch has to survive that. Collapse is a
    // view preference, so it also survives a rotation — but not a genuinely new request.
    var index by remember(requestKey) { mutableIntStateOf(0) }
    var drafts by remember(requestKey) { mutableStateOf(questions.map { QuestionDraft() }) }
    var minimized by rememberSaveable(requestKey) { mutableStateOf(false) }
    var busy by remember(requestKey) { mutableStateOf(false) }
    var complaint by remember(requestKey) { mutableStateOf<Complaint?>(null) }
    var failure by remember(requestKey) { mutableStateOf<String?>(null) }
    val bodyScroll = rememberScrollState()

    val question = questions.getOrNull(index) ?: return
    val draft = drafts.getOrElse(index) { QuestionDraft() }
    val multiSelect = question.multiSelect == true
    val options = question.options.orEmpty()

    fun clearFeedback() {
        complaint = null
        failure = null
    }

    fun send(block: suspend () -> String?) {
        busy = true
        clearFeedback()
        scope.launch {
            // On success the latch stays closed: the card leaves when the harness resolves the
            // request, and re-arming it here would offer a second submit the host would refuse as
            // `not-pending`. Only a failure hands the card back.
            val refusal = block()
            if (refusal != null) {
                busy = false
                failure = refusal
            }
        }
    }

    fun submit(values: List<QuestionDraft>) {
        val missing = firstIncomplete(values)
        if (missing >= 0) {
            index = missing
            complaint = Complaint.Incomplete
            return
        }
        send { onSubmit(encodeAnswers(questions, values)) }
    }

    fun continueFlow() {
        if (!draft.answered()) {
            complaint = Complaint.Unanswered
            return
        }
        if (index < questions.lastIndex) {
            index += 1
            clearFeedback()
        } else {
            submit(drafts)
        }
    }

    fun updateDraft(update: (QuestionDraft) -> QuestionDraft) {
        drafts = drafts.mapIndexed { at, value -> if (at == index) update(value) else value }
        clearFeedback()
    }

    fun skipQuestion() {
        val next = drafts.mapIndexed { at, value ->
            if (at == index) QuestionDraft(skipped = true) else value
        }
        drafts = next
        clearFeedback()
        if (index < questions.lastIndex) index += 1 else submit(next)
    }

    quoteTarget?.handler = { selected ->
        if (!busy) {
            updateDraft { draft ->
                draft.withCustom(
                    appendQuoteToAnswer(draft.custom, selected, singleLine = options.isNotEmpty()),
                    multiSelect,
                )
            }
        }
    }
    DisposableEffect(quoteTarget) {
        onDispose { quoteTarget?.handler = null }
    }
    BoxWithConstraints(modifier = modifier.fillMaxWidth()) {
        val cap = questionCardMaxHeight(maxHeight)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (minimized) Modifier else Modifier.heightIn(max = cap))
                .animateContentSize(DsAnimations.expand),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shadowElevation = 2.dp,
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                QuestionHeader(
                    question = question,
                    index = index,
                    count = questions.size,
                    minimized = minimized,
                    busy = busy,
                    onToggle = { minimized = !minimized },
                    onDismiss = { send { onDismiss() } },
                )

                // A blocking question is rejected by the Host when this countdown runs out; the hold
                // keeps it answerable. A claimed foreground wait shows its countdown the same way.
                val holdAvailable = onHoldDeadline != null && !deadlineHeld
                if (remainingMs != null || holdAvailable) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (remainingMs != null) {
                            Text(
                                stringResource(
                                    R.string.questions_timeout_countdown,
                                    (remainingMs + 999L) / 1000L,
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        if (holdAvailable) {
                            TextButton(onClick = onHoldDeadline, enabled = !busy) {
                                Text(stringResource(R.string.questions_hold_deadline))
                            }
                        }
                    }
                }

                if (!minimized) {
                    QuestionBody(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(bodyScroll),
                        question = question,
                        draft = draft,
                        options = options,
                        multiSelect = multiSelect,
                        busy = busy,
                        lastQuestion = index == questions.lastIndex,
                        onChoose = { label ->
                            updateDraft { it.choose(label, multiSelect) }
                            if (!multiSelect) index = advanceFrom(index, questions.size)
                        },
                        onCustomChange = { text -> updateDraft { it.withCustom(text, multiSelect) } },
                        onContinue = { continueFlow() },
                    )

                    QuestionFooter(
                        index = index,
                        count = questions.size,
                        busy = busy,
                        canContinue = draft.answered(),
                        feedback = when {
                            failure != null -> failure
                            complaint == Complaint.Unanswered -> stringResource(R.string.questions_error_unanswered)
                            complaint == Complaint.Incomplete -> stringResource(R.string.questions_error_incomplete)
                            else -> null
                        },
                        onPrevious = { index -= 1; clearFeedback() },
                        onNext = { index += 1; clearFeedback() },
                        onSkip = { skipQuestion() },
                        onContinue = { continueFlow() },
                    )
                }
            }
        }
    }
}

/**
 * The strip that stays when the card is collapsed.
 *
 * The whole row is the toggle. The harness spends a 24px icon button on it, which is below a touch
 * target here and would put two of them side by side in a header only a phone-width wide; tapping
 * the title is the affordance a phone already expects. The chevron stays visible as a decoration —
 * [DisclosureRow] records the same lesson, that a hover-revealed affordance is an invisible one on
 * a touchscreen — while dismiss keeps its own button, because it is destructive and must not be
 * reachable by a stray tap on the title.
 *
 * The progress count rides here rather than in the footer as the web card has it: collapsing is the
 * only way to read the transcript while a batch is pending, so the strip has to say that something
 * is still waiting, and how much of it.
 */
@Composable
private fun QuestionHeader(
    question: AskUserQuestionItem,
    index: Int,
    count: Int,
    minimized: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onDismiss: () -> Unit,
) {
    val toggleLabel = stringResource(
        if (minimized) R.string.questions_expand else R.string.questions_collapse,
    )
    val rotation by animateFloatAsState(
        targetValue = if (minimized) 0f else 90f,
        animationSpec = DsAnimations.chevron,
        label = "questionCollapse",
    )
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clickable(enabled = !busy, onClickLabel = toggleLabel, onClick = onToggle),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                FeatherIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(14.dp)
                    .graphicsLayer { rotationZ = rotation },
            )
            Spacer(Modifier.width(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                question.header?.takeIf { it.isNotBlank() }?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    question.question,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    // Keep the full prompt in the scrollable body rather than truncate its header.
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (count > 1) {
            Text(
                stringResource(R.string.questions_progress, index + 1, count),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = onDismiss, enabled = !busy) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = stringResource(R.string.questions_dismiss),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Detail, options, and the free-form field — the only part of the card that scrolls. */
@Composable
private fun QuestionBody(
    question: AskUserQuestionItem,
    draft: QuestionDraft,
    options: List<AskUserQuestionOption>,
    multiSelect: Boolean,
    busy: Boolean,
    lastQuestion: Boolean,
    onChoose: (String) -> Unit,
    onCustomChange: (String) -> Unit,
    onContinue: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // The title strip is deliberately short, but the entire question remains readable here.
        // The model writes these prompts, so it may use markdown emphasis, code spans, or lists;
        // render the body as markdown rather than flat text.
        //
        // The prompt, its detail and every option are text the reader has to be able to lift out —
        // a path, a command, a quoted requirement — so they live in one selection container. The
        // answer field stays outside it: it owns its own editing selection, and nesting the two
        // would hand the same long press to both.
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                MarkdownText(question.question, modifier = Modifier.fillMaxWidth().testTag("question_prompt"))
                question.detail?.takeIf { it.isNotBlank() }?.let { MarkdownText(it) }

                options.forEachIndexed { ordinal, option ->
                    OptionRow(
                        ordinal = ordinal + 1,
                        option = option,
                        selected = option.label in draft.selected,
                        multiSelect = multiSelect,
                        enabled = !busy,
                        onClick = { onChoose(option.label) },
                    )
                }
            }
        }

        CustomAnswerField(
            value = draft.custom,
            hasOptions = options.isNotEmpty(),
            multiSelect = multiSelect,
            enabled = !busy,
            lastQuestion = lastQuestion,
            onValueChange = onCustomChange,
            onContinue = onContinue,
        )
    }
}

/** One offered choice: its marker, its label without the recommendation suffix, its description. */
@Composable
private fun OptionRow(
    ordinal: Int,
    option: AskUserQuestionOption,
    selected: Boolean,
    multiSelect: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val display = remember(option.label) { parseRecommendedLabel(option.label) }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick),
        shape = MaterialTheme.shapes.small,
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.primary) else null,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            // Top, not centre: a wrapped description would otherwise drift the marker down the
            // copy block and stop it reading as a control.
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OptionMarker(ordinal = ordinal, selected = selected, multiSelect = multiSelect)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        display.display,
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (display.recommended) {
                        StatusBadge(
                            stringResource(R.string.questions_recommended),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
                option.description?.takeIf { it.isNotBlank() }?.let {
                    MarkdownText(it)
                }
            }
        }
    }
}

/** The ordinal badge of a single choice, or the check box of a multiple one. */
@Composable
private fun OptionMarker(ordinal: Int, selected: Boolean, multiSelect: Boolean) {
    Surface(
        modifier = Modifier.size(20.dp),
        shape = if (multiSelect) MaterialTheme.shapes.extraSmall else CircleShape,
        color = if (selected) MaterialTheme.colorScheme.primary else Color.Transparent,
        border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (multiSelect) {
                if (selected) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(12.dp),
                    )
                }
            } else {
                Text(
                    ordinal.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * The free-form answer.
 *
 * Deliberately unfocused on arrival. The web card autofocuses the optionless textarea once per
 * question and keeps a ref so re-expanding never steals focus back; on a phone a focus also raises
 * the keyboard, which would cover the transcript the user collapsed the card to read — so the
 * cheapest way to honour that intent here is never to take focus at all.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CustomAnswerField(
    value: String,
    hasOptions: Boolean,
    multiSelect: Boolean,
    enabled: Boolean,
    lastQuestion: Boolean,
    onValueChange: (String) -> Unit,
    onContinue: () -> Unit,
) {
    val bringIntoViewRequester = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    TextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("question_custom_answer")
            .bringIntoViewRequester(bringIntoViewRequester)
            .onFocusEvent { state ->
                if (state.isFocused) scope.launch { bringIntoViewRequester.bringIntoView() }
            },
        enabled = enabled,
        placeholder = {
            Text(
                stringResource(R.string.questions_custom_placeholder),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        leadingIcon = if (!hasOptions) {
            null
        } else {
            {
                if (multiSelect) {
                    OptionMarker(ordinal = 0, selected = value.isNotBlank(), multiSelect = true)
                } else {
                    Icon(
                        Icons.Filled.Edit,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
        // The web card continues on Enter and guards against the IME committing a composition as
        // one. An IME action never fires mid-composition, so the guard has no counterpart here.
        singleLine = hasOptions,
        minLines = if (hasOptions) 1 else 2,
        keyboardOptions = KeyboardOptions(
            imeAction = if (lastQuestion) ImeAction.Done else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(
            onDone = { onContinue() },
            onNext = { onContinue() },
        ),
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surface,
            unfocusedContainerColor = MaterialTheme.colorScheme.surface,
            disabledContainerColor = MaterialTheme.colorScheme.surface,
            focusedIndicatorColor = MaterialTheme.colorScheme.primary,
            unfocusedIndicatorColor = MaterialTheme.colorScheme.outlineVariant,
        ),
    )
}

/** Pager, the one feedback line, and the two actions that move the batch along. */
@Composable
private fun QuestionFooter(
    index: Int,
    count: Int,
    busy: Boolean,
    canContinue: Boolean,
    feedback: String?,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSkip: () -> Unit,
    onContinue: () -> Unit,
) {
    feedback?.let {
        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (count > 1) {
            IconButton(onClick = onPrevious, enabled = index > 0 && !busy) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.questions_nav_previous),
                )
            }
            IconButton(onClick = onNext, enabled = index < count - 1 && !busy) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.questions_nav_next),
                )
            }
        }
        Spacer(Modifier.weight(1f))
        TextButton(onClick = onSkip, enabled = !busy) {
            Text(stringResource(R.string.questions_skip))
        }
        Spacer(Modifier.width(8.dp))
        Button(onClick = onContinue, enabled = canContinue && !busy) {
            Text(
                when {
                    busy -> stringResource(R.string.questions_submitting)
                    index < count - 1 -> stringResource(R.string.questions_next)
                    else -> stringResource(R.string.questions_submit)
                },
            )
        }
    }
}
