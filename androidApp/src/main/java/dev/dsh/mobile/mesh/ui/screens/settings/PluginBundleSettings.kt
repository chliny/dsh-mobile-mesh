package dev.dsh.mobile.mesh.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.core.os.ConfigurationCompat
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleInfo
import dev.dsh.mobile.mesh.core.wire.dto.PluginManagerBundleRow
import dev.dsh.mobile.mesh.core.wire.dto.ReadAloudStatus
import dev.dsh.mobile.mesh.core.wire.dto.SpeechCatalog
import dev.dsh.mobile.mesh.core.wire.dto.SpeechProviderView
import dev.dsh.mobile.mesh.core.wire.dto.SettingsNamespaceView
import dev.dsh.mobile.mesh.ui.components.SelectDropdownField
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal const val TIMELINE_BUNDLE = "@deepseek-ai/dsh-timeline"
internal const val TIMELINE_SETTINGS = "timeline-experimental"
internal const val FORGE_BUNDLE = "@deepseek-ai/dsh-experimental-forge-bundle"
internal const val FORGE_WORKTREE_ROW = "worktree"
internal const val FORGE_WORKTREE_SETTINGS = "worktree"
internal const val FORGE_GITHUB_ROW = "forge-github"
internal const val FORGE_GITLAB_ROW = "forge-gitlab"
internal const val COT_TRANSLATION_BUNDLE = "@deepseek-ai/dsh-experimental-cot-translation-bundle"
internal const val COT_TRANSLATION_SETTINGS = "cot-translation"
internal const val VOICE_INPUT_BUNDLE = "@deepseek-ai/dsh-experimental-voice-input-bundle"
internal const val READ_ALOUD_BUNDLE = "@deepseek-ai/dsh-read-aloud-bundle"

private val TIMELINE_LANGUAGES = listOf("ui", "chat", "en", "zh-CN", "ja", "es", "fr", "de", "ru", "pt")
private val TIMELINE_PRECISIONS = listOf("0", "1", "2", "3")

/** The settings a known plugin bundle's detail page configures. */
@Composable
internal fun PluginBundleSettings(bundle: PluginManagerBundleInfo, state: PluginManagerUiState,
    viewModel: PluginManagerViewModel, locale: Locale,
) {
    val settings = state.settings
    val namespaces = settings?.namespaces.orEmpty().associateBy { it.ns }
    val readOnly = state.busy || state.loading || settings?.writable != true
    val busy = state.busy || state.loading
    when (bundle.name) {
        TIMELINE_BUNDLE -> namespaces[TIMELINE_SETTINGS]?.let {
            TimelineBundleSettings(it, readOnly, viewModel, locale)
        }
        FORGE_BUNDLE -> ForgeBundleSettings(bundle, namespaces, readOnly, viewModel, locale)
        COT_TRANSLATION_BUNDLE -> namespaces[COT_TRANSLATION_SETTINGS]?.let {
            CoTTranslationSettings(it, state, readOnly, viewModel)
        }
        VOICE_INPUT_BUNDLE -> if (bundle.enabled) VoiceInputBundleSettings(state, busy, viewModel)
        READ_ALOUD_BUNDLE -> if (bundle.enabled) ReadAloudBundleSettings(state, busy, viewModel)
    }
}

@Composable
private fun TimelineBundleSettings(namespace: SettingsNamespaceView, readOnly: Boolean,
    viewModel: PluginManagerViewModel, locale: Locale,
) {
    val value = namespace.value
    val currentLanguage = jsonStringValue(value, "language") ?: "ui"
    val languageOptions = TIMELINE_LANGUAGES.map { code ->
        val label = when (code) {
            "ui" -> stringResource(R.string.plugins_native_timeline_follow_app)
            "chat" -> stringResource(R.string.plugins_native_timeline_follow_chat)
            else -> Locale.forLanguageTag(code).getDisplayLanguage(locale).takeIf { it.isNotBlank() } ?: code
        }
        code to label
    }
    val currentPrecision = ((value as? JsonObject)?.get("progressDecimals") as? JsonPrimitive)?.content ?: "2"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
        SelectDropdownField(
            label = stringResource(R.string.plugins_native_timeline_language),
            value = languageOptions.firstOrNull { it.first == currentLanguage }?.second ?: currentLanguage,
            options = languageOptions,
            onSelect = { code -> viewModel.updateSetting(namespace, listOf("language"), JsonPrimitive(code)) },
            enabled = !readOnly,
            modifier = Modifier.fillMaxWidth(),
        )
        SelectDropdownField(
            label = stringResource(R.string.plugins_native_timeline_progress_decimals),
            value = currentPrecision,
            options = TIMELINE_PRECISIONS.map { it to it },
            onSelect = { code ->
                viewModel.updateSetting(namespace, listOf("progressDecimals"), JsonPrimitive(code.toInt()))
            },
            enabled = !readOnly,
            modifier = Modifier.fillMaxWidth(),
        )
        // Language and precision are dropdowns above; the remaining fields keep the shared
        // schema editor, including the prompt arrays the Host validates.
        SchemaFields(namespace, readOnly, viewModel::updateSetting, viewModel::resetSetting,
            allowedFields = setOf("segmentedProgress", "allowTodo", "autoOpenSidebar", "reminderIterations",
                "taskPrompt", "reportsEnabled", "summaryPrompt", "levelPrompts", "intervalMs", "rollupFactors"),
            labels = mapOf(
                "segmentedProgress" to R.string.plugins_native_timeline_segmented_progress,
                "allowTodo" to R.string.plugins_native_timeline_replace_todo,
                "autoOpenSidebar" to R.string.plugins_native_timeline_auto_open_sidebar,
                "reminderIterations" to R.string.plugins_native_timeline_reminder_iterations,
                "taskPrompt" to R.string.plugins_native_timeline_task_prompt,
                "reportsEnabled" to R.string.plugins_native_timeline_reports_enabled,
                "summaryPrompt" to R.string.plugins_native_timeline_global_prompt,
                "levelPrompts" to R.string.plugins_native_timeline_level_prompt,
                "intervalMs" to R.string.plugins_native_timeline_period,
                "rollupFactors" to R.string.plugins_native_timeline_hierarchy,
            ))
    }
}

@Composable
private fun ForgeBundleSettings(bundle: PluginManagerBundleInfo, namespaces: Map<String, SettingsNamespaceView>,
    readOnly: Boolean, viewModel: PluginManagerViewModel, locale: Locale,
) {
    val rows = bundle.rows.associateBy { it.rowId }
    ForgeRowSettings(rows[FORGE_WORKTREE_ROW], FORGE_WORKTREE_ROW, namespaces[FORGE_WORKTREE_SETTINGS],
        setOf("retainOnArchive"), mapOf("retainOnArchive" to R.string.plugins_native_forge_retain_worktree),
        readOnly, viewModel, locale)
    ForgeRowSettings(rows[FORGE_GITHUB_ROW], FORGE_GITHUB_ROW, namespaces[FORGE_GITHUB_ROW],
        setOf("hosts"), mapOf("hosts" to R.string.plugins_native_forge_hosts), readOnly, viewModel, locale)
    ForgeRowSettings(rows[FORGE_GITLAB_ROW], FORGE_GITLAB_ROW, namespaces[FORGE_GITLAB_ROW],
        setOf("hosts"), mapOf("hosts" to R.string.plugins_native_forge_hosts), readOnly, viewModel, locale)
}

@Composable
private fun ForgeRowSettings(row: PluginManagerBundleRow?, rowId: String, namespace: SettingsNamespaceView?,
    allowedFields: Set<String>, labels: Map<String, Int>, readOnly: Boolean,
    viewModel: PluginManagerViewModel, locale: Locale,
) {
    if (namespace == null) return
    val title = row?.meta.localizedMetaText("title", locale) ?: rowId
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        SchemaFields(namespace, readOnly, viewModel::updateSetting, viewModel::resetSetting,
            allowedFields = allowedFields, labels = labels)
    }
    HorizontalDivider()
}

@Composable
private fun CoTTranslationSettings(namespace: SettingsNamespaceView, state: PluginManagerUiState,
    readOnly: Boolean, viewModel: PluginManagerViewModel,
) {
    val snapshot = state.cotTranslation
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
        when {
            snapshot != null -> {
                val current = jsonStringValue(namespace.value, "provider")
                    ?: snapshot.preferences?.provider.orEmpty()
                SelectDropdownField(
                    label = stringResource(R.string.plugins_native_translation_provider),
                    value = if (current.isEmpty()) current else cotProviderLabel(current),
                    options = snapshot.availableProviders.map { it to cotProviderLabel(it) },
                    onSelect = { provider ->
                        val base = jsonStringValue(namespace.base, "provider")
                        if (provider == base) viewModel.resetSetting(namespace, listOf("provider"))
                        else viewModel.updateSetting(namespace, listOf("provider"), JsonPrimitive(provider))
                    },
                    enabled = !readOnly,
                    modifier = Modifier.fillMaxWidth(),
                )
                SchemaFields(namespace, readOnly, viewModel::updateSetting, viewModel::resetSetting,
                    allowedFields = setOf("targetLanguage"),
                    labels = mapOf("targetLanguage" to R.string.plugins_native_translation_target_language))
            }
            state.cotTranslationFailed -> {
                Text(stringResource(R.string.plugins_native_translation_unavailable),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                // Provider eligibility could not be read; the Host's schema still holds both fields.
                SchemaFields(namespace, readOnly, viewModel::updateSetting, viewModel::resetSetting,
                    allowedFields = setOf("provider", "targetLanguage"),
                    labels = mapOf("provider" to R.string.plugins_native_translation_provider,
                        "targetLanguage" to R.string.plugins_native_translation_target_language))
            }
            else -> Text(stringResource(R.string.common_loading),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun cotProviderLabel(provider: String): String = when (provider) {
    "bing" -> "Bing"
    "google" -> "Google"
    "llm" -> stringResource(R.string.plugins_native_translation_llm)
    "deepseek-account" -> stringResource(R.string.plugins_native_translation_deepseek_account)
    "deepseek-official" -> stringResource(R.string.plugins_native_translation_deepseek_official)
    else -> provider
}

@Composable
private fun VoiceInputBundleSettings(state: PluginManagerUiState, busy: Boolean,
    viewModel: PluginManagerViewModel,
) {
    var retry by remember { mutableStateOf(0) }
    var catalog by remember(state.target, retry) { mutableStateOf<SpeechCatalog?>(null) }
    var connected by remember(state.target, retry) { mutableStateOf(false) }
    var failed by remember(state.target, retry) { mutableStateOf(false) }
    LaunchedEffect(state.target, retry) {
        catalog = null
        connected = false
        failed = false
        val flow = viewModel.speechFollow()
        if (flow == null) {
            failed = true
            return@LaunchedEffect
        }
        try {
            flow.collect { value ->
                catalog = value
                connected = true
                failed = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            catalog = null
            connected = false
            failed = true
        }
    }
    when {
        catalog != null -> VoiceInputSettings(catalog!!, connected, busy, viewModel)
        failed -> {
            Text(stringResource(R.string.plugins_native_connection_unavailable),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { retry++ }, enabled = !busy) {
                Text(stringResource(R.string.common_retry))
            }
        }
        else -> Text(stringResource(R.string.common_loading),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun VoiceInputSettings(catalog: SpeechCatalog, connected: Boolean, busy: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val selection = catalog.selection
    val explicit = selection?.mode == "explicit"
    val currentProvider = if (explicit) selection?.providerId.orEmpty() else "auto"
    val selectedProvider = catalog.providers.firstOrNull { it.id == selection?.providerId }
    val autoProviderLabel = stringResource(R.string.plugins_native_web_provider_auto)
    val autoLanguageLabel = stringResource(R.string.plugins_native_voice_input_auto)
    val deviceLocale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.ENGLISH
    val providerOptions = listOf("auto" to autoProviderLabel) +
        catalog.providers.map { it.id to it.name }
    val providerValue = providerOptions.firstOrNull { it.first == currentProvider }?.second ?: currentProvider
    val selectedLanguage = selection?.language ?: "auto"
    val languages = (selectedProvider?.languages.orEmpty().ifEmpty { listOf("auto") }).let { list ->
        if (selectedLanguage !in list) list + selectedLanguage else list
    }
    val languageOptions = languages.map { code ->
        code to if (code == "auto") autoLanguageLabel else voiceLanguageLabel(code, deviceLocale)
    }
    val languageValue = languageOptions.firstOrNull { it.first == selectedLanguage }?.second
        ?: if (selectedLanguage == "auto") autoLanguageLabel
        else voiceLanguageLabel(selectedLanguage, deviceLocale)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpacing.small)) {
        SelectDropdownField(
            label = stringResource(R.string.plugins_native_voice_input_provider),
            value = providerValue,
            options = providerOptions,
            onSelect = { provider -> viewModel.configureSpeech(providerId = provider) },
            enabled = connected && !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        SelectDropdownField(
            label = stringResource(R.string.plugins_native_voice_input_language),
            value = languageValue,
            options = languageOptions,
            onSelect = { language -> viewModel.configureSpeech(language = language) },
            enabled = connected && !busy,
            modifier = Modifier.fillMaxWidth(),
        )
        catalog.providers.forEach { provider ->
            VoicePreparationRow(provider, connected && !busy, viewModel)
        }
    }
}

private fun voiceLanguageLabel(code: String, locale: Locale): String =
    Locale.forLanguageTag(code).getDisplayLanguage(locale).takeIf { it.isNotBlank() } ?: code

@Composable
private fun VoicePreparationRow(provider: SpeechProviderView, interactive: Boolean,
    viewModel: PluginManagerViewModel,
) {
    val phase = provider.preparation?.phase ?: "ready"
    val status = when (phase) {
        "ready", "standby" -> R.string.plugins_native_voice_input_status_ready
        "downloading" -> R.string.plugins_native_voice_input_status_downloading
        "unavailable" -> R.string.plugins_native_voice_input_status_unavailable
        "failed" -> R.string.plugins_native_status_failed
        "checking", "loading", "waking", "cancelling" -> R.string.plugins_native_voice_input_status_preparing
        else -> R.string.plugins_native_voice_input_status_unprepared
    }
    val canPrepare = phase in setOf("unprepared", "cancelled", "failed")
    val preparing = phase in setOf("downloading", "checking", "loading", "waking", "cancelling")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(provider.name, style = MaterialTheme.typography.bodyMedium)
            Text(stringResource(status), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (canPrepare) {
            OutlinedButton(onClick = { viewModel.prepareSpeech(provider.id) }, enabled = interactive) {
                Text(stringResource(R.string.plugins_native_voice_input_prepare))
            }
        } else if (preparing) {
            OutlinedButton(onClick = { viewModel.cancelSpeechPreparation(provider.id) },
                enabled = interactive && phase != "cancelling") {
                Text(stringResource(R.string.plugins_native_cancel))
            }
        }
    }
}

@Composable
private fun ReadAloudBundleSettings(state: PluginManagerUiState, busy: Boolean,
    viewModel: PluginManagerViewModel,
) {
    var retry by remember { mutableStateOf(0) }
    var status by remember(state.target, retry) { mutableStateOf<ReadAloudStatus?>(null) }
    var failed by remember(state.target, retry) { mutableStateOf(false) }
    LaunchedEffect(state.target, retry) {
        status = null
        failed = false
        val flow = viewModel.readAloudFollow()
        if (flow == null) {
            failed = true
            return@LaunchedEffect
        }
        try {
            flow.collect { value ->
                status = value
                failed = false
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = null
            failed = true
        }
    }
    when {
        status != null -> ReadAloudSettings(status!!, busy, viewModel)
        failed -> {
            Text(stringResource(R.string.plugins_native_connection_unavailable),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { retry++ }, enabled = !busy) {
                Text(stringResource(R.string.common_retry))
            }
        }
        else -> Text(stringResource(R.string.common_loading),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ReadAloudSettings(status: ReadAloudStatus, busy: Boolean, viewModel: PluginManagerViewModel) {
    when (status.state) {
        "sign-in-required" -> Text(stringResource(R.string.plugins_native_read_aloud_sign_in_required),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        "unavailable" -> Text(stringResource(R.string.plugins_native_read_aloud_unavailable),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        else -> {
            val synthesis = status.synthesis
            if (synthesis == null) {
                Text(stringResource(R.string.plugins_native_read_aloud_unavailable),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val current = synthesis.voice.orEmpty()
                val options = synthesis.voices.map { it to readAloudVoiceLabel(it) }
                SelectDropdownField(
                    label = stringResource(R.string.plugins_native_read_aloud_voice),
                    value = options.firstOrNull { it.first == current }?.second ?: current,
                    options = options,
                    onSelect = { voice -> viewModel.configureReadAloud(voice) },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun readAloudVoiceLabel(voice: String): String = when (voice) {
    "stella" -> stringResource(R.string.plugins_native_read_aloud_voice_stella)
    "tide" -> stringResource(R.string.plugins_native_read_aloud_voice_tide)
    else -> voice
}
