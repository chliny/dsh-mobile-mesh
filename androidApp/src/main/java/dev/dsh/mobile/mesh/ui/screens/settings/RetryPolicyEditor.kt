package dev.dsh.mobile.mesh.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.dsh.mobile.mesh.R
import dev.dsh.mobile.mesh.ui.theme.DsSpacing
import kotlin.math.abs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** One retry-policy union branch the Host schema publishes, keyed by its `mode` constant. */
internal data class RetryPolicyBranch(val mode: String, val fields: List<RetryPolicyField>)

/** The mode branches of one provider's `retryPolicy` schema. */
internal data class RetryPolicyDefinition(val branches: List<RetryPolicyBranch>) {
    /** Modes in schema order; the first is the default a stored policy may omit. */
    val modes: List<String> = branches.map { it.mode }
    val defaultMode: String? = branches.firstOrNull()?.mode

    fun branch(mode: String?): RetryPolicyBranch? = branches.firstOrNull { it.mode == mode }

    /** Inherited mode when a stored policy names none, falling back to the schema's first branch. */
    fun modeInEffect(inherited: JsonObject?): String? =
        branch(inherited.modelString("mode"))?.mode ?: defaultMode

    /** Inherited value of a field beneath the user layer, then the branch default. */
    fun inheritedValue(inherited: JsonObject?, branch: RetryPolicyBranch, path: List<String>): JsonElement? =
        inherited.retryValue(path) ?: branch.fields.flatMap { it.flatten() }
            .firstOrNull { it.path == path }?.default

    /** Inherited-or-default value after a drafted value, for cross-field rules. */
    fun effectiveValue(policy: JsonObject?, inherited: JsonObject?, branch: RetryPolicyBranch,
        path: List<String>,
    ): JsonElement? = policy.retryValue(path) ?: inheritedValue(inherited, branch, path)
}

/** One editable field of a retry-policy branch, as its schema declares it. */
internal sealed interface RetryPolicyField {
    val path: List<String>
    val default: JsonElement?

    data class Number(
        override val path: List<String>,
        val min: Double?,
        val max: Double?,
        val step: Long?,
        override val default: JsonElement?,
    ) : RetryPolicyField

    data class Codes(
        override val path: List<String>,
        val choices: List<String>,
        override val default: JsonElement?,
    ) : RetryPolicyField

    data class Group(
        override val path: List<String>,
        val fields: List<RetryPolicyField>,
        override val default: JsonElement?,
    ) : RetryPolicyField
}

/** Why a drafted retry policy is not accepted, with the bound a message names when one applies. */
internal enum class RetryPolicyIssue { Number, Integer, Positive, Minimum, Maximum, CodesInvalid, CodesDuplicate, DelayOrder }
internal data class RetryPolicyFailure(val issue: RetryPolicyIssue, val bound: Double? = null)

/** Layers: user policy, then deployment policy, then the field default. */
internal fun retryPolicyFailure(policy: JsonObject?, definition: RetryPolicyDefinition,
    inherited: JsonObject?,
): RetryPolicyFailure? {
    if (policy == null) return null
    val branch = definition.branch(policy.modelString("mode")) ?: return null
    fun check(fields: List<RetryPolicyField>): RetryPolicyFailure? {
        for (field in fields) {
            when (field) {
                is RetryPolicyField.Number -> {
                    val raw = policy.retryValue(field.path) ?: continue
                    val primitive = raw as? JsonPrimitive
                        ?: return RetryPolicyFailure(RetryPolicyIssue.Number)
                    val value = primitive.takeIf { !it.isString }?.doubleOrNull
                        ?: return RetryPolicyFailure(RetryPolicyIssue.Number)
                    if (!value.isFinite()) return RetryPolicyFailure(RetryPolicyIssue.Number)
                    if (field.step == 1L && value % 1.0 != 0.0) {
                        return RetryPolicyFailure(RetryPolicyIssue.Integer)
                    }
                    val min = field.min
                    // The schema's positive bound is `Number.MIN_VALUE`, which no useful message can print.
                    if (min != null && min == Double.MIN_VALUE && value <= 0.0) {
                        return RetryPolicyFailure(RetryPolicyIssue.Positive)
                    }
                    if (min != null && min != Double.MIN_VALUE && value < min) {
                        return RetryPolicyFailure(RetryPolicyIssue.Minimum, min)
                    }
                    val max = field.max
                    if (max != null && value > max) return RetryPolicyFailure(RetryPolicyIssue.Maximum, max)
                }
                is RetryPolicyField.Codes -> {
                    val raw = policy.retryValue(field.path) ?: continue
                    val codes = (raw as? JsonArray)?.map {
                        (it as? JsonPrimitive)?.takeIf { value -> value.isString }?.content
                    } ?: return RetryPolicyFailure(RetryPolicyIssue.CodesInvalid)
                    if (codes.isEmpty() || codes.any { it.isNullOrBlank() }) {
                        return RetryPolicyFailure(RetryPolicyIssue.CodesInvalid)
                    }
                    if (codes.toSet().size != codes.size) {
                        return RetryPolicyFailure(RetryPolicyIssue.CodesDuplicate)
                    }
                }
                is RetryPolicyField.Group -> check(field.fields)?.let { return it }
            }
        }
        return null
    }
    check(branch.fields)?.let { return it }
    val initial = (definition.effectiveValue(policy, inherited, branch, listOf("backoff", "initialDelayMs"))
        as? JsonPrimitive)?.doubleOrNull
    val maximum = (definition.effectiveValue(policy, inherited, branch, listOf("backoff", "maxDelayMs"))
        as? JsonPrimitive)?.doubleOrNull
    return if (initial != null && maximum != null && initial > maximum) {
        RetryPolicyFailure(RetryPolicyIssue.DelayOrder)
    } else null
}

/** Keep the fields the new mode declares, as the Web editor does when its mode changes. */
internal fun retryModeSwitch(policy: JsonObject?, branch: RetryPolicyBranch): JsonObject {
    val declared = branch.fields.mapTo(HashSet()) { it.path.first() }
    return JsonObject(policy.orEmpty().filterKeys { it in declared } +
        ("mode" to JsonPrimitive(branch.mode)))
}

/** A stored policy without a mode edits under the inherited mode, so a saved policy names one. */
internal fun storedRetryDraft(value: JsonElement?, definition: RetryPolicyDefinition?,
    inherited: JsonObject?,
): JsonObject? {
    val stored = value as? JsonObject ?: return null
    if (stored.containsKey("mode")) return stored
    val mode = definition?.modeInEffect(inherited) ?: return stored
    return JsonObject(stored + ("mode" to JsonPrimitive(mode)))
}

/** Read a nested policy value by its string-key path. */
internal fun JsonObject?.retryValue(path: List<String>): JsonElement? =
    path.fold(this as JsonElement?) { node, key -> (node as? JsonObject)?.get(key) }

/** Set or remove one nested policy field, dropping a parent group that becomes empty. */
internal fun JsonObject.retryWith(path: List<String>, value: JsonElement?): JsonObject {
    if (path.isEmpty()) return this
    val key = path.first()
    val result = toMutableMap()
    if (path.size == 1) {
        if (value == null) result.remove(key) else result[key] = value
    } else {
        val child = ((this[key] as? JsonObject) ?: JsonObject(emptyMap())).retryWith(path.drop(1), value)
        if (child.isEmpty()) result.remove(key) else result[key] = child
    }
    return JsonObject(result)
}

/** Raw input text of a stored or default number, kept visible while an edit is partial. */
internal fun retryNumberText(value: JsonElement?): String = (value as? JsonPrimitive)?.contentOrNull.orEmpty()

/** Parse one number field's text; empty clears it (inherit), invalid text stays for validation. */
internal fun parseRetryNumber(text: String, field: RetryPolicyField.Number): JsonElement? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null
    if (field.step == 1L) {
        val value = trimmed.toDoubleOrNull()?.takeIf { it.isFinite() }
            ?: return JsonPrimitive(trimmed)
        // Fractional or oversized input stays numeric so validation names the bound it breaks.
        if (value % 1.0 != 0.0 || abs(value) > 9_007_199_254_740_991.0) return JsonPrimitive(value)
        return JsonPrimitive(value.toLong())
    }
    val value = trimmed.toDoubleOrNull()?.takeIf { it.isFinite() } ?: return JsonPrimitive(trimmed)
    // Integral decimal input becomes an integer, matching the Web editor's JS numbers.
    return JsonPrimitive(if (abs(value) <= 9_007_199_254_740_991.0 && value % 1.0 == 0.0) {
        value.toLong()
    } else value)
}

private fun RetryPolicyField.flatten(): List<RetryPolicyField> =
    listOf(this) + if (this is RetryPolicyField.Group) fields.flatMap { it.flatten() } else emptyList()

private fun sameCodes(first: List<String>, second: List<String>): Boolean =
    first.size == second.size && first.toSet() == second.toSet()

private fun stringList(value: JsonElement?): List<String>? =
    (value as? JsonArray)?.map { (it as? JsonPrimitive)?.takeIf { primitive -> primitive.isString }?.content }
        ?.takeIf { codes -> codes.none { it == null } }
        ?.filterIsInstance<String>()

/** Provider retry-policy fields, built from the union schema the Host publishes for that route. */
@Composable
internal fun RetryPolicySection(definition: RetryPolicyDefinition, policy: JsonObject?, inherited: JsonObject?,
    failure: RetryPolicyFailure?, enabled: Boolean, texts: Map<String, String>,
    addedCodes: Map<String, List<String>>, onText: (String, String) -> Unit,
    onCodeAdded: (String, String) -> Unit, onPolicy: (JsonObject?) -> Unit,
) {
    val branch = definition.branch(policy.modelString("mode"))
    val defaultMode = definition.modeInEffect(inherited) ?: definition.defaultMode
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(DsSpacing.tiny)) {
        RetryModeRow(policy.modelString("mode"), defaultMode, definition.modes, enabled) { mode ->
            onPolicy(if (mode == null) null else definition.branch(mode)?.let { retryModeSwitch(policy, it) })
        }
        if (branch != null) {
            if (branch.mode == "always") {
                Text(stringResource(R.string.host_models_retry_always_hint), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            RetryPolicyFields(branch, policy ?: JsonObject(emptyMap()), inherited, definition, enabled, texts,
                addedCodes, onText, onCodeAdded, onPolicy)
        }
        failure?.let { Text(retryFailureText(it), color = MaterialTheme.colorScheme.error,
            style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun RetryPolicyFields(branch: RetryPolicyBranch, policy: JsonObject, inherited: JsonObject?,
    definition: RetryPolicyDefinition, enabled: Boolean, texts: Map<String, String>,
    addedCodes: Map<String, List<String>>, onText: (String, String) -> Unit,
    onCodeAdded: (String, String) -> Unit, onPolicy: (JsonObject?) -> Unit,
) {
    branch.fields.forEach { field ->
        when (field) {
            is RetryPolicyField.Number -> {
                val key = field.path.joinToString(".")
                val text = texts[key] ?: retryNumberText(policy.retryValue(field.path))
                val inheritedText = retryNumberText(definition.inheritedValue(inherited, branch, field.path))
                OutlinedTextField(text, onValueChange = { input ->
                    onText(key, input)
                    onPolicy(policy.retryWith(field.path, parseRetryNumber(input, field)))
                }, label = { Text(retryFieldLabel(field.path.last())) },
                    supportingText = inheritedText.takeIf { it.isNotEmpty() && text.isBlank() }?.let {
                        { Text(stringResource(R.string.host_models_retry_inherited, it)) }
                    },
                    enabled = enabled, singleLine = true, modifier = Modifier.fillMaxWidth())
            }
            is RetryPolicyField.Codes -> {
                val key = field.path.joinToString(".")
                val fallback = stringList(field.default).orEmpty()
                val inheritedCodes = stringList(inherited.retryValue(field.path)) ?: fallback
                val selected = stringList(policy.retryValue(field.path)) ?: inheritedCodes
                val choices = (field.choices + inheritedCodes + selected + addedCodes[key].orEmpty()).distinct()
                Text(retryFieldLabel(field.path.last()))
                choices.forEach { code ->
                    val checked = code in selected
                    // The schema requires one code; the last checked choice cannot be cleared.
                    val locked = checked && selected.size == 1
                    Row(Modifier.fillMaxWidth()
                        .toggleable(value = checked, enabled = enabled && !locked, role = Role.Checkbox) { on ->
                            val next = if (on) (selected + code).distinct() else selected - code
                            val value = if (sameCodes(next, inheritedCodes)) null
                            else JsonArray(next.map(::JsonPrimitive))
                            onPolicy(policy.retryWith(field.path, value))
                        }
                        .heightIn(min = DsSpacing.touchTarget), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled && !locked)
                        Text(retryCodeLabel(code), Modifier.padding(start = DsSpacing.tiny),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpacing.tiny),
                    verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(texts[key].orEmpty(), onValueChange = { onText(key, it) },
                        label = { Text(stringResource(R.string.host_models_retry_code_custom)) }, singleLine = true,
                        enabled = enabled, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = {
                        val code = texts[key].orEmpty().trim()
                        onText(key, "")
                        if (code.isNotEmpty()) {
                            onCodeAdded(key, code)
                            if (code !in selected) {
                                val next = selected + code
                                val value = if (sameCodes(next, inheritedCodes)) null
                                else JsonArray(next.map(::JsonPrimitive))
                                onPolicy(policy.retryWith(field.path, value))
                            }
                        }
                    }, enabled = enabled && !texts[key].isNullOrBlank()) {
                        Text(stringResource(R.string.host_models_retry_code_add))
                    }
                }
            }
            is RetryPolicyField.Group -> {
                Text(retryFieldLabel(field.path.last()), style = MaterialTheme.typography.labelMedium)
                RetryPolicyFields(RetryPolicyBranch(branch.mode, field.fields), policy, inherited, definition,
                    enabled, texts, addedCodes, onText, onCodeAdded, onPolicy)
            }
        }
    }
}

@Composable
private fun RetryModeRow(current: String?, defaultMode: String?, modes: List<String>, enabled: Boolean,
    select: (String?) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(DsSpacing.small),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.host_models_retry_policy), Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall)
        Box(Modifier.weight(1.4f, fill = false)) {
            OutlinedButton(onClick = { expanded = true }, enabled = enabled) {
                Text(current?.let { retryModeLabel(it) }
                    ?: stringResource(R.string.host_models_retry_mode_default, defaultMode?.let { retryModeLabel(it) }.orEmpty()))
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                DropdownMenuItem(text = {
                    Text(stringResource(R.string.host_models_retry_mode_default,
                        defaultMode?.let { retryModeLabel(it) }.orEmpty()))
                }, onClick = { expanded = false; select(null) })
                modes.forEach { mode ->
                    DropdownMenuItem(text = { Text(retryModeLabel(mode)) }, onClick = {
                        expanded = false
                        select(mode)
                    })
                }
            }
        }
    }
}

@Composable
private fun retryModeLabel(mode: String): String = when (mode) {
    "normal" -> stringResource(R.string.host_models_retry_mode_normal)
    "always" -> stringResource(R.string.host_models_retry_mode_always)
    else -> mode
}

@Composable
private fun retryFieldLabel(key: String): String = when (key) {
    "maxRetries" -> stringResource(R.string.host_models_retry_max_retries)
    "retryableCodes" -> stringResource(R.string.host_models_retry_codes)
    "backoff" -> stringResource(R.string.host_models_retry_backoff)
    "initialDelayMs" -> stringResource(R.string.host_models_retry_initial_delay)
    "maxDelayMs" -> stringResource(R.string.host_models_retry_max_delay)
    "jitterRatio" -> stringResource(R.string.host_models_retry_jitter)
    else -> key
}

@Composable
private fun retryCodeLabel(code: String): String = when (code) {
    "EMPTY_RESPONSE" -> stringResource(R.string.host_models_retry_code_empty_response)
    "RATE_LIMIT" -> stringResource(R.string.host_models_retry_code_rate_limit)
    "SERVER" -> stringResource(R.string.host_models_retry_code_server)
    "TIMEOUT" -> stringResource(R.string.host_models_retry_code_timeout)
    "TRANSPORT" -> stringResource(R.string.host_models_retry_code_transport)
    "STREAM_CLOSED" -> stringResource(R.string.host_models_retry_code_stream_closed)
    "MALFORMED_RESPONSE" -> stringResource(R.string.host_models_retry_code_malformed_response)
    "QUOTA" -> stringResource(R.string.host_models_retry_code_quota)
    else -> code
}

@Composable
private fun retryFailureText(failure: RetryPolicyFailure): String = when (failure.issue) {
    RetryPolicyIssue.Number -> stringResource(R.string.host_models_retry_value_number)
    RetryPolicyIssue.Integer -> stringResource(R.string.host_models_retry_value_integer)
    RetryPolicyIssue.Positive -> stringResource(R.string.host_models_retry_value_positive)
    RetryPolicyIssue.Minimum -> stringResource(R.string.host_models_retry_value_min,
        failure.bound?.let(::retryBoundText).orEmpty())
    RetryPolicyIssue.Maximum -> stringResource(R.string.host_models_retry_value_max,
        failure.bound?.let(::retryBoundText).orEmpty())
    RetryPolicyIssue.CodesInvalid -> stringResource(R.string.host_models_retry_codes_invalid)
    RetryPolicyIssue.CodesDuplicate -> stringResource(R.string.host_models_retry_codes_duplicate)
    RetryPolicyIssue.DelayOrder -> stringResource(R.string.host_models_retry_delay_order)
}

private fun retryBoundText(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

/** Parse one `retryPolicy` union node into its modes and fields. */
internal fun retryPolicyDefinition(node: JsonObject?, resolve: (JsonElement?) -> JsonObject?): RetryPolicyDefinition? {
    if (node.modelString("type") != "union") return null
    val branches = (node?.get("list") as? JsonArray).orEmpty().mapNotNull { resolve(it) }.mapNotNull { branch ->
        val dict = branch["dict"] as? JsonObject ?: return@mapNotNull null
        val mode = resolve(dict["mode"]).modelString("value") ?: return@mapNotNull null
        RetryPolicyBranch(mode, dict.filterKeys { it != "mode" }
            .mapNotNull { (key, raw) -> retryPolicyField(listOf(key), resolve(raw), resolve) })
    }
    return RetryPolicyDefinition(branches).takeIf { it.branches.isNotEmpty() }
}

private fun retryPolicyField(path: List<String>, node: JsonObject?,
    resolve: (JsonElement?) -> JsonObject?,
): RetryPolicyField? {
    val meta = node?.get("meta") as? JsonObject
    val default = meta?.get("default")
    return when (node.modelString("type")) {
        "number" -> RetryPolicyField.Number(path,
            min = (meta?.get("min") as? JsonPrimitive)?.doubleOrNull,
            max = (meta?.get("max") as? JsonPrimitive)?.doubleOrNull,
            step = (meta?.get("step") as? JsonPrimitive)?.longOrNull,
            default = default)
        "array" -> RetryPolicyField.Codes(path,
            (resolve(node?.get("inner"))?.get("list") as? JsonArray).orEmpty()
                .mapNotNull { resolve(it).modelString("value") },
            default)
        "object" -> RetryPolicyField.Group(path,
            (node?.get("dict") as? JsonObject).orEmpty()
                .mapNotNull { (key, raw) -> retryPolicyField(path + key, resolve(raw), resolve) },
            default)
        else -> null
    }
}
