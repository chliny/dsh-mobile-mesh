package dev.dsh.mobile.mesh.ui.screens.main

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.ContextBreakdownView
import dev.dsh.mobile.mesh.core.wire.dto.ContextPressureView
import dev.dsh.mobile.mesh.core.wire.dto.CommandDescriptor
import dev.dsh.mobile.mesh.core.wire.dto.WorkspaceDirectoryEntry
import dev.dsh.mobile.mesh.core.wire.dto.FULL_ACCESS_PRESET
import dev.dsh.mobile.mesh.core.wire.dto.EncodedImageAttachment
import dev.dsh.mobile.mesh.core.wire.dto.FileAttachmentRef
import dev.dsh.mobile.mesh.core.wire.dto.PermissionSelect
import dev.dsh.mobile.mesh.core.wire.dto.SessionModelsValue
import dev.dsh.mobile.mesh.ui.screens.main.permissionPresetLabel
import dev.dsh.mobile.mesh.ui.components.ContextMeter
import dev.dsh.mobile.mesh.ui.components.loadingSkeleton
import dev.dsh.mobile.mesh.ui.theme.DsAnimations
import dev.dsh.mobile.mesh.ui.theme.DsSpacing

/**
 * Something picked and waiting to be sent with the next message.
 *
 * Two kinds, because the harness carries them two ways. An [Image] rides the prompt as bytes,
 * so it is held here fully encoded. A [File] is uploaded the moment it is picked — harness
 * 0.1.3 streams it to the host verbatim — and what the prompt carries is the receipt that upload
 * answered with, so the chip tracks the upload rather than the bytes.
 */
internal sealed interface PendingAttachment {
    /** Display name, when the picker had one. */
    val name: String?

    /**
     * A picked image, held with its decoded preview.
     *
     * [bytes], [width] and [height] are the encoded size and intrinsic dimensions the picker already
     * had to learn to admit the image; keeping them means the *next* pick can be measured against
     * the message's running totals without decoding everything already attached a second time.
     */
    data class Image(
        val mediaType: String,
        val base64: String,
        val preview: ImageBitmap?,
        val bytes: Int,
        val width: Int,
        val height: Int,
        override val name: String? = null,
    ) : PendingAttachment {
        /** The wire form `session/prompt` carries. */
        fun encoded(): EncodedImageAttachment = EncodedImageAttachment(mediaType, base64, name)
    }

    /** A picked file and the state of its upload. [id] is what a progress callback keys on. */
    data class File(
        val id: String,
        val uri: Uri,
        override val name: String,
        /** Size as the provider reported it; `-1` when it would not say. */
        val size: Long,
        val state: FileUploadState,
    ) : PendingAttachment {
        /** The receipt to cite, once the upload has one. */
        val receiptId: String? get() = (state as? FileUploadState.Ready)?.receiptId
    }
}

/** Where one file's upload stands. */
internal sealed interface FileUploadState {
    /** Bytes are still going up; [sent] is the running count. */
    data class Uploading(val sent: Long) : FileUploadState

    /** The host holds the file and minted a receipt for it. */
    data class Ready(val receiptId: String, val file: FileAttachmentRef) : FileUploadState

    /** The upload did not complete; the chip offers a retry. */
    data class Failed(val message: String) : FileUploadState
}

/**
 * The message composer, laid out like the harness's own: the `+` and the permission chip on the
 * left, the send affordance on the right.
 *
 * The model selector sits below the input beside the permission control, matching the web composer.
 */
internal fun mentionQueryForDraft(draft: String): String? = mentionTrigger(draft, draft.length)?.query

/**
 * Keep the host's file-reference result intact; filtering and ranking belong to the server.
 *
 * The composer still caps the number of rows rendered, but it must not turn the workspace listing
 * into a second client-side search implementation. `WorkspaceFilesStore.searchReferences` already
 * sends the complete mention query to `fileReferences/list`.
 */
internal fun matchingMentionFiles(
    fileCandidates: List<WorkspaceDirectoryEntry>,
): List<WorkspaceDirectoryEntry> = fileCandidates.take(8)

/** Insert exactly the canonical mention returned by the server, never reconstruct its URI. */
internal fun insertSessionMention(draft: String, candidate: dev.dsh.mobile.mesh.core.wire.dto.SessionReferenceCandidate): String =
    mentionTrigger(draft, draft.length)?.let { replaceMentionTrigger(draft, it, candidate.mention, complete = true) } ?: draft

@Composable
internal fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    attachments: List<PendingAttachment>,
    onRemoveAttachment: (Int) -> Unit,
    onRetryAttachment: (Int) -> Unit,
    permissions: PermissionSelect?,
    pendingPermission: String?,
    onPermissionPick: (String) -> Unit,
    contextBreakdown: ContextBreakdownView?,
    contextPressure: ContextPressureView?,
    models: SessionModelsValue?,
    onOpenModels: () -> Unit,
    running: Boolean,
    enabled: Boolean,
    onOpenSheet: () -> Unit,
    commands: List<CommandDescriptor> = emptyList(),
    skills: List<dev.dsh.mobile.mesh.core.wire.dto.SkillEntry> = emptyList(),
    permissionsCatalogPresent: Boolean = false,
    modelsCatalogPresent: Boolean = false,
    onNativeCommand: (String) -> Unit = {},
    execHost: ExecHostChipModel? = null,
    onExecHostPick: (String?) -> Unit = {},
    execHostNotice: String? = null,
    onAddFiles: () -> Unit = {},
    fileCandidates: List<WorkspaceDirectoryEntry> = emptyList(),
    sessionCandidates: List<dev.dsh.mobile.mesh.core.wire.dto.SessionReferenceCandidate> = emptyList(),
    referenceSessionId: String? = null,
    onFileQueryChange: (String?) -> Unit = {},
    onSend: (String, List<PendingAttachment>, String?) -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val quotePreviewColor = MaterialTheme.colorScheme.onSurfaceVariant
    val quotePreview = remember(quotePreviewColor) { QuotePreviewVisualTransformation(quotePreviewColor) }
    // A file that is still uploading has no receipt to cite yet, and one that failed never will;
    // the send affordance waits for the chips rather than sending a message that names neither.
    val attachmentsSettled = attachments.none { it is PendingAttachment.File && it.state !is FileUploadState.Ready }
    val canSend = enabled && (draft.isNotBlank() || attachments.isNotEmpty()) && attachmentsSettled
    val currentDraft by rememberUpdatedState(draft)
    val currentOnDraftChange by rememberUpdatedState(onDraftChange)
    val currentOnSend by rememberUpdatedState(onSend)
    // Keep the caret across edits: a slash can occur anywhere, even before existing text.
    var input by remember { mutableStateOf(TextFieldValue(draft, TextRange(draft.length))) }
    if (input.text != draft) input = TextFieldValue(draft, TextRange(draft.length))
    var slashPickerState by remember { mutableStateOf(SlashPickerState()) }
    val activeSlash = slashTrigger(draft, input.selection.end)
    var mentionPickerState by remember { mutableStateOf(MentionPickerState()) }
    val activeMention = mentionTrigger(draft, input.selection.end)
    // A path separator inside an @ reference is not a fresh slash command.
    val commandPickerOpen = activeMention == null && slashPickerState.visible(activeSlash)
    val mentionQuery = activeMention?.query
    val mentionActive = mentionPickerState.visible(activeMention)
    LaunchedEffect(mentionQuery, activeMention?.start, mentionActive, referenceSessionId) {
        onFileQueryChange(mentionQuery.takeIf { mentionActive })
    }
    val matchingFiles = remember(fileCandidates) { matchingMentionFiles(fileCandidates) }
    val matchingSessions = sessionCandidates.take((8 - matchingFiles.size).coerceAtLeast(0))
    val commandQuery = activeSlash?.query.orEmpty()
    val matchingCommands = remember(commands, skills, permissionsCatalogPresent, modelsCatalogPresent, commandQuery) {
        val nativeNames = buildSet {
            if (enabled) add("file")
            if (modelsCatalogPresent) add("model")
            if (permissionsCatalogPresent) add("permission")
        }
        rankSlashCandidates(slashCandidates(commands, skills, nativeNames), commandQuery)
            .map { it.name to it.prefix }
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = DsSpacing.medium, vertical = DsSpacing.small)
            .animateContentSize(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.padding(DsSpacing.medium),
            verticalArrangement = Arrangement.spacedBy(DsSpacing.small),
        ) {
            TextField(
                value = input,
                onValueChange = { updated ->
                    slashPickerState = slashPickerState.onEdit(input.text, updated.text)
                    mentionPickerState = mentionPickerState.onEdit(input.text, updated.text)
                    input = updated
                    if (updated.text != draft) onDraftChange(updated.text)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                placeholder = {
                    Text(
                        stringResource(R.string.chat_composer_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                },
                minLines = 1,
                maxLines = 8,
                visualTransformation = quotePreview,
                textStyle = MaterialTheme.typography.bodyMedium,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary,
                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface,
                    disabledTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
            )

            AnimatedVisibility(visible = mentionActive && (matchingFiles.isNotEmpty() || matchingSessions.isNotEmpty())) {
                Column(
                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainer).border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.common_cancel),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable {
                                activeMention?.let { mentionPickerState = mentionPickerState.dismiss(it) }
                            }.padding(8.dp).size(18.dp),
                        )
                    }
                    matchingFiles.forEach { file ->
                        Text(
                            text = "@${file.name}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().clickable {
                                activeMention?.let { trigger ->
                                    val mention = fileMention(file, trigger.quoted)
                                    if (mention != null) {
                                        val replacement = replaceMentionTrigger(draft, trigger, mention, complete = file.type != "directory")
                                        input = TextFieldValue(replacement, TextRange(trigger.start + mention.length))
                                        if (file.type != "directory") mentionPickerState = mentionPickerState.dismiss(trigger)
                                        onDraftChange(replacement)
                                    }
                                }
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                    matchingSessions.forEach { candidate ->
                        Text(
                            text = "@${candidate.displayTitle ?: candidate.label}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.fillMaxWidth().clickable {
                                activeMention?.let { trigger ->
                                    val replacement = replaceMentionTrigger(draft, trigger, candidate.mention, complete = true)
                                    input = TextFieldValue(replacement, TextRange(trigger.start + candidate.mention.length))
                                    mentionPickerState = mentionPickerState.dismiss(trigger)
                                    onDraftChange(replacement)
                                }
                            }.padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = commandPickerOpen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 220.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, MaterialTheme.shapes.small),
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.common_cancel),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.clickable {
                                activeSlash?.let { slashPickerState = slashPickerState.dismiss(it) }
                            }.padding(8.dp).size(18.dp),
                        )
                    }
                    if (matchingCommands.isEmpty()) {
                        Text(stringResource(R.string.chat_commands_no_match), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
                    }
                    matchingCommands.take(8).forEach { (label, draftPrefix) ->
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    activeSlash?.let { trigger ->
                                        slashPickerState = slashPickerState.dismiss(trigger)
                                        if (draftPrefix == "/file") {
                                            onAddFiles()
                                        } else if (draftPrefix == "/model" || draftPrefix == "/permission") {
                                            onNativeCommand(draftPrefix.removePrefix("/"))
                                        } else {
                                            val replacement = replaceSlashTrigger(draft, trigger, draftPrefix)
                                            input = TextFieldValue(replacement, TextRange(trigger.start + draftPrefix.length))
                                            onDraftChange(replacement)
                                        }
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }

            AnimatedVisibility(visible = attachments.isNotEmpty()) {
                AttachmentStrip(attachments, onRemoveAttachment, onRetryAttachment)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(DsSpacing.compact),
            ) {
                CircleAction(
                    icon = Icons.Filled.Add,
                    contentDescription = stringResource(R.string.chat_composer_commands),
                    size = 30,
                    background = MaterialTheme.colorScheme.surfaceVariant,
                    tint = MaterialTheme.colorScheme.onSurface,
                    enabled = enabled,
                    onClick = onOpenSheet,
                )

                PermissionChip(
                    select = permissions,
                    pending = pendingPermission,
                    enabled = enabled,
                    onPick = onPermissionPick,
                )

                execHost?.let { model ->
                    ExecHostChip(model = model, enabled = enabled, onPick = onExecHostPick)
                }

                // The model gets only the space left after permission and send/stop are measured.
                // Row recalculates that space whenever the viewport changes (including rotation).
                Box(Modifier.weight(1f)) {
                    ModelChip(models = models, onClick = onOpenModels)
                }

                // Send and stop occupy the same slot: the affordance changes meaning during a turn
                // rather than the row re-flowing around a second button appearing.
                val showStop = running && !canSend
                AnimatedContent(
                    targetState = showStop,
                    transitionSpec = {
                        (fadeIn(DsAnimations.fade) + scaleIn(initialScale = 0.85f))
                            .togetherWith(fadeOut(DsAnimations.fade) + scaleOut(targetScale = 0.85f))
                    },
                    label = "sendStop",
                ) { stop ->
                    if (stop) {
                        CircleAction(
                            icon = null,
                            contentDescription = stringResource(R.string.chat_composer_stop),
                            size = 36,
                            background = MaterialTheme.colorScheme.error,
                            tint = MaterialTheme.colorScheme.onError,
                            enabled = showStop,
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                onStop()
                            },
                        ) {
                            Box(
                                Modifier
                                    .size(11.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(MaterialTheme.colorScheme.onError),
                            )
                        }
                    } else {
                        val submit: (String?) -> Unit = { sendMode ->
                            val text = currentDraft
                            currentOnDraftChange("")
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentOnSend(text, attachments.toList(), sendMode)
                        }
                        val canChooseMode = running && canSend
                        // Discard an open menu when its turn ends or the user changes sessions.
                        key(referenceSessionId, canChooseMode) {
                            var modeMenuOpen by remember { mutableStateOf(false) }
                            Box {
                                CircleAction(
                                    icon = Icons.Filled.ArrowUpward,
                                    contentDescription = stringResource(R.string.chat_composer_send),
                                    size = 36,
                                    background = if (canSend) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    tint = if (canSend) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    enabled = canSend,
                                    onClick = { submit(null) },
                                    onLongClick = { if (canChooseMode) modeMenuOpen = true },
                                    onLongClickLabel = stringResource(R.string.chat_composer_mode),
                                )
                                DropdownMenu(
                                    expanded = modeMenuOpen,
                                    onDismissRequest = { modeMenuOpen = false },
                                ) {
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.chat_composer_steer)) },
                                        onClick = {
                                            modeMenuOpen = false
                                            submit("steer")
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(stringResource(R.string.chat_composer_queue)) },
                                        onClick = {
                                            modeMenuOpen = false
                                            submit("queue")
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            execHostNotice?.let { notice ->
                Text(
                    notice,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = DsSpacing.small, vertical = 4.dp),
                )
            }
        }
    }
}

/**
 * The execution-host chip: where a new Session's tool calls run, as the Host's `execHostOption`
 * Remote describes it. Renders nothing without polling: the chip is only composed when the Host
 * listed a host or a selection that needs undoing.
 */
@Composable
private fun ExecHostChip(
    model: ExecHostChipModel,
    enabled: Boolean,
    onPick: (String?) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = enabled && !model.busy) { menuOpen = true }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                Icons.Outlined.Hub,
                contentDescription = stringResource(R.string.exec_host_option),
                tint = if (model.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                model.label,
                style = MaterialTheme.typography.bodySmall,
                color = if (model.selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp),
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp),
            )
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            Text(
                model.currentLabel,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.exec_host_local)) },
                trailingIcon = if (!model.selected) {
                    { Icon(Icons.Filled.Check, contentDescription = null) }
                } else {
                    null
                },
                onClick = {
                    menuOpen = false
                    onPick(null)
                },
            )
            if (model.hosts.isNotEmpty()) {
                HorizontalDivider()
                model.hosts.forEach { host ->
                    DropdownMenuItem(
                        text = { Text(host.displayName) },
                        trailingIcon = if (model.selectedHandle == host.handle) {
                            { Icon(Icons.Filled.Check, contentDescription = null) }
                        } else {
                            null
                        },
                        onClick = {
                            menuOpen = false
                            onPick(host.handle)
                        },
                    )
                }
            }
        }
    }
}

/**
 * The permission preset chip.
 *
 * Renders nothing when the projection key is absent: that means the harness composes no permission
 * service at all, and a dead control would be worse than none. Labels come from the wire, because
 * the preset table is deployment-configurable — mapping ids to local strings would mislabel any
 * deployment that renamed one.
 */
internal fun composerModelLabels(models: SessionModelsValue): Pair<String, String?> {
    val selection = models.current
    val model = models.groups.firstOrNull { it.id == selection.provider }
        ?.models?.firstOrNull { it.id == selection.model }
    val effort = model?.reasoning?.efforts?.firstOrNull { it.id == selection.reasoningEffort }
    return (model?.name ?: selection.model) to effort?.name
}

@Composable
private fun ModelChip(
    models: SessionModelsValue?,
    onClick: () -> Unit,
) {
    val (label, effortLabel) = models?.let(::composerModelLabels)
        ?: (stringResource(R.string.common_loading) to null)
    Row(
        modifier = Modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        // One text layout ellipsizes from the end: effort disappears before the model name.
        Text(
            buildAnnotatedString {
                append(label)
                effortLabel?.let { effort ->
                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurfaceVariant)) {
                        append("  ")
                        append(effort)
                    }
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            Icons.Filled.KeyboardArrowDown,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(12.dp),
        )
    }
}

@Composable
private fun PermissionChip(
    select: PermissionSelect?,
    pending: String?,
    enabled: Boolean,
    onPick: (String) -> Unit,
) {
    if (select == null) return
    var menuOpen by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf<String?>(null) }
    val effective = pending ?: select.currentValue
    val option = select.options.firstOrNull { it.value == effective }
    val label = if (option != null) {
        permissionPresetLabel(option.value, option.name)
    } else {
        stringResource(R.string.permission_custom)
    }

    Box {
        Row(
            modifier = Modifier
                .clip(MaterialTheme.shapes.small)
                .clickable(enabled = enabled && pending == null) { menuOpen = true }
                .padding(horizontal = 8.dp, vertical = 4.dp)
                .then(
                    if (pending != null) {
                        Modifier.loadingSkeleton(MaterialTheme.shapes.small)
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                Icons.Outlined.Shield,
                contentDescription = stringResource(R.string.permission_preset),
                tint = if (effective == FULL_ACCESS_PRESET) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(12.dp),
            )
        }

        if (menuOpen) {
            PermissionMenu(
                select = select,
                current = effective,
                onDismiss = { menuOpen = false },
                onPick = { value ->
                    menuOpen = false
                    // Gated presets weaken a safeguard, so they take an explicit acknowledgement
                    // the way the Web client does.
                    if (requiresPermissionConfirmation(value)) confirming = value else onPick(value)
                },
            )
        }
    }

    confirming?.let { target ->
        PermissionRiskConfirmDialog(
            preset = target,
            onDismiss = { confirming = null },
            onConfirm = {
                confirming = null
                onPick(target)
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Attachments
// ---------------------------------------------------------------------------

@Composable
private fun AttachmentStrip(
    attachments: List<PendingAttachment>,
    onRemove: (Int) -> Unit,
    onRetry: (Int) -> Unit,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
        attachments.forEachIndexed { index, attachment ->
            Box {
                when (attachment) {
                    is PendingAttachment.Image -> Box(
                        Modifier
                            .size(56.dp)
                            .clip(MaterialTheme.shapes.small)
                            .background(MaterialTheme.colorScheme.surfaceContainer),
                    ) {
                        attachment.preview?.let {
                            Image(
                                bitmap = it,
                                contentDescription = attachment.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                    is PendingAttachment.File -> FileAttachmentChip(attachment, onRetry = { onRetry(index) })
                }
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .size(18.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.inverseSurface)
                        .clickable { onRemove(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = stringResource(
                            if (attachment is PendingAttachment.File) R.string.chat_composer_remove_file
                            else R.string.chat_composer_remove_image,
                        ),
                        tint = Color.White,
                        modifier = Modifier.size(12.dp),
                    )
                }
            }
        }
    }
}

/**
 * One file in the strip: name, then either its size, its upload progress, or the failure.
 *
 * The chip is the same height as an image tile so the strip does not step. A failed upload is
 * retried by tapping the chip itself — the remove affordance stays where it is on every kind.
 */
@Composable
private fun FileAttachmentChip(file: PendingAttachment.File, onRetry: () -> Unit) {
    val failed = file.state is FileUploadState.Failed
    Row(
        modifier = Modifier
            .height(56.dp)
            .widthIn(min = 120.dp, max = 200.dp)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .border(1.dp, if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small)
            .clickable(enabled = failed, onClick = onRetry)
            .padding(start = 10.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (val state = file.state) {
            is FileUploadState.Uploading -> CircularProgressIndicator(
                progress = {
                    if (file.size > 0) (state.sent.toFloat() / file.size).coerceIn(0f, 1f) else 0f
                },
                modifier = Modifier.size(18.dp),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.outline,
                strokeWidth = 2.dp,
            )
            else -> Icon(
                Icons.Outlined.Description,
                contentDescription = null,
                tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
        Column {
            Text(
                file.name,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                when (val state = file.state) {
                    is FileUploadState.Uploading -> stringResource(R.string.chat_attachment_uploading)
                    is FileUploadState.Ready -> fileSizeText(state.file.bytes)
                    is FileUploadState.Failed -> stringResource(R.string.chat_attachment_upload_failed)
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Shared circular affordance
// ---------------------------------------------------------------------------

@Composable
private fun CircleAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    contentDescription: String,
    size: Int,
    background: Color,
    tint: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    content: (@Composable () -> Unit)? = null,
) {
    Surface(
        modifier = Modifier.size(size.dp),
        shape = CircleShape,
        color = background,
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
                .semantics { this.contentDescription = contentDescription }
                .combinedClickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                    onLongClick = onLongClick,
                    onLongClickLabel = onLongClickLabel,
                ),
        ) {
            when {
                content != null -> content()
                icon != null -> Icon(
                    icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size((size * 0.46f).dp),
                )
            }
        }
    }
}
