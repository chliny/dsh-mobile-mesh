package dev.dsh.mobile.mesh.ui.screens.main

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.CommandDescriptor
import dev.dsh.mobile.mesh.core.wire.dto.SkillEntry
import dev.dsh.mobile.mesh.core.wire.dto.PlanStateView
import dev.dsh.mobile.mesh.ui.components.AppBottomSheet
import dev.dsh.mobile.mesh.ui.components.SelectDropdownField
import dev.dsh.mobile.mesh.ui.theme.DsSpacing

/**
 * The `+` sheet: everything you can add to a message that is not the message.
 *
 * Commands come from the harness's own per-session catalog rather than a hardcoded list, because
 * which commands exist depends on the deployment and on the session's agent preset. When the
 * harness exposes no catalog the section says so instead of inventing entries — a menu that offers
 * a command the host will reject is worse than a menu that admits it does not know.
 */
@Composable
internal fun CommandSheet(
    commands: List<CommandDescriptor>,
    commandsAvailable: Boolean,
    skills: List<SkillEntry>,
    modelsAvailable: Boolean = false,
    permissionsAvailable: Boolean = false,
    mode: String,
    running: Boolean,
    canAttach: Boolean,
    plan: PlanStateView?,
    canChangePlan: Boolean,
    onTogglePlan: (Boolean) -> Unit,
    onModeChange: (String) -> Unit,
    execHost: ExecHostOptionModel? = null,
    onExecHostPick: (String?) -> Unit = {},
    onAttach: () -> Unit,
    onAttachFile: () -> Unit,
    onRunCommand: (String) -> Unit,
    onPrefillDraft: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val filteredCommands = remember(commands, query) { commands.filterByQuery(query) { it.name to it.description } }
    val filteredSkills = remember(skills, query) { skills.filterByQuery(query) { it.name to it.description } }
    val searchable = commands.size + skills.size > 12

    AppBottomSheet(title = stringResource(R.string.chat_composer_commands), onDismiss = onDismiss) {
        // Attach ------------------------------------------------------------
        SheetRow(
            leading = {
                Icon(
                    Icons.Filled.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            },
            title = stringResource(R.string.chat_composer_attach),
            subtitle = if (canAttach) null else stringResource(R.string.err_attachment_failed),
            enabled = canAttach,
            onClick = {
                onDismiss()
                onAttach()
            },
        )
        // Harness 0.1.3 takes any file, not only pictures. The bytes go up as soon as one is
        // picked and the message cites the receipt, so the row stays enabled exactly when the
        // image one is: both need an open session to upload against.
        SheetRow(
            leading = {
                Icon(
                    Icons.Filled.AttachFile,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            },
            title = stringResource(R.string.chat_composer_attach_file),
            subtitle = null,
            enabled = canAttach,
            onClick = {
                onDismiss()
                onAttachFile()
            },
        )

        // Plan is a session projection, not a prompt queue/steer mode. A missing projection means
        // this agent preset does not provide plan mode (for example, the minimal preset).
        plan?.let { state ->
            val selected = if (state.pending) !state.active else state.active
            SheetRow(
                leading = {
                    Icon(
                        Icons.Outlined.Description,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                },
                title = stringResource(R.string.chat_composer_plan),
                subtitle = stringResource(R.string.plan_mode_hint),
                trailing = stringResource(if (selected) R.string.plan_mode_state_on else R.string.plan_mode_state_off),
                enabled = canChangePlan,
                onClick = {
                    onDismiss()
                    onTogglePlan(!selected)
                },
            )
        }

        // Send mode ---------------------------------------------------------
        SelectDropdownField(
            label = stringResource(R.string.chat_composer_mode),
            value = stringResource(
                if (mode == "steer") R.string.chat_composer_steer else R.string.chat_composer_queue,
            ),
            options = listOf(
                "queue" to stringResource(R.string.chat_composer_queue),
                "steer" to stringResource(R.string.chat_composer_steer),
            ),
            onSelect = onModeChange,
            modifier = Modifier.fillMaxWidth(),
            // Steering splices into a turn that is already running; with an idle agent there is
            // nothing to steer, so the option stays visible but inert rather than silently failing.
            optionEnabled = { option -> option != "steer" || running },
            supportingText = stringResource(
                when {
                    !running && mode == "steer" -> R.string.chat_composer_steer_idle
                    mode == "steer" -> R.string.chat_composer_mode_steer_hint
                    else -> R.string.chat_composer_mode_queue_hint
                },
            ),
        )

        // Execution host ----------------------------------------------------
        // Only offered while a new Session can still choose one: the Host lists hosts or there is
        // a selection to undo, and the Session has not started its first turn yet.
        execHost?.let { host ->
            SelectDropdownField(
                label = stringResource(R.string.exec_host_option),
                value = host.label,
                options = buildList {
                    // rc.4 fixes the host when the Session starts, so there is nothing to clear.
                    if (host.canClear) add(null to stringResource(R.string.exec_host_local))
                    host.hosts.forEach { add(it.handle to it.displayName) }
                },
                onSelect = { handle ->
                    onDismiss()
                    onExecHostPick(handle)
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !host.busy,
                supportingText = host.currentLabel,
            )
        }

        if (searchable) {
            TextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.common_search), style = MaterialTheme.typography.bodyMedium) },
                colors = dialogTextFieldColors(),
            )
        }

        // Commands and skills share one scrolling list, so a scroll that reaches the end of the
        // commands continues straight into the skills instead of stopping at each section's own
        // small window.
        LazyColumn(Modifier.heightIn(max = 320.dp)) {
            item(key = "commands-header") { SectionTitle(stringResource(R.string.chat_composer_commands)) }
            if (modelsAvailable) {
                item(key = "command:/model") {
                    SheetRow(title = "/model", subtitle = null, trailing = null, onClick = {
                        onDismiss()
                        onRunCommand("/model")
                    })
                }
            }
            if (permissionsAvailable) {
                item(key = "command:/permission") {
                    SheetRow(title = "/permission", subtitle = null, trailing = null, onClick = {
                        onDismiss()
                        onRunCommand("/permission")
                    })
                }
            }
            when {
                !commandsAvailable -> item(key = "commands-empty") {
                    Text(
                        stringResource(R.string.chat_commands_unavailable),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                filteredCommands.isEmpty() -> item(key = "commands-empty") {
                    Text(
                        stringResource(R.string.chat_commands_empty),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                else -> items(filteredCommands, key = { "command:${it.name}" }) { command ->
                    SheetRow(
                        title = command.line,
                        subtitle = command.description.ifBlank { null },
                        trailing = command.input?.hint,
                        onClick = {
                            onDismiss()
                            // A bare command runs immediately; one that takes an argument prefills
                            // the composer so the argument can be typed where the hint is visible.
                            if (command.input == null) {
                                onRunCommand(command.line)
                            } else {
                                onPrefillDraft(command.draftPrefix)
                            }
                        },
                    )
                }
            }
            if (filteredSkills.isNotEmpty()) {
                item(key = "skills-header") { SectionTitle(stringResource(R.string.skills_title)) }
                items(filteredSkills, key = { "skill:${it.name}" }) { skill ->
                    SheetRow(
                        title = "/${skill.name}",
                        subtitle = skill.description.ifBlank { null },
                        trailing = if (!skill.modelInvocable) {
                            stringResource(R.string.skills_user_only)
                        } else {
                            null
                        },
                        onClick = {
                            onDismiss()
                            onPrefillDraft("/${skill.name} ")
                        },
                    )
                }
            }
        }
    }
}

/** A section caption at Material's title-small size. */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** One tappable row of a sheet: title, optional subtitle, optional trailing hint. */
@Composable
internal fun SheetRow(
    title: String,
    subtitle: String? = null,
    trailing: String? = null,
    enabled: Boolean = true,
    leading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = DsSpacing.small),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(DsSpacing.medium))
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(DsSpacing.small))
            Text(
                trailing,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Some hints are long enough to crowd out the description they sit beside
                // (`/goal` advertises five alternatives), so the hint yields, not the name.
                modifier = Modifier.widthIn(max = 120.dp),
            )
        }
    }
}

/** Case-insensitive contains over a row's name and description. */
private inline fun <T> List<T>.filterByQuery(query: String, selector: (T) -> Pair<String, String>): List<T> {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return this
    return filter { item ->
        val (name, description) = selector(item)
        name.lowercase().contains(needle) || description.lowercase().contains(needle)
    }
}
