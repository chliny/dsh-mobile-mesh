package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.core.wire.dto.PromptContentPart
import dev.dsh.mobile.mesh.core.wire.dto.SessionAddress
import dev.dsh.mobile.mesh.core.wire.dto.SubagentSelectModelRequest
import dev.dsh.mobile.mesh.core.wire.dto.SubagentPromptRequest

internal fun canContinue(address: SessionAddress?): Boolean =
    (address as? SessionAddress.Subagent)?.mode == "continuable"

/**
 * Whether the model picker applies to [address]: an ordinary Session, or a child that still has
 * steps to spend a choice on.
 *
 * The Web client draws the same line (`modelSelectable`), and the Host enforces it: a one-shot
 * child has no next step, so the selection has nowhere to land.
 */
internal fun modelSelectable(address: SessionAddress?): Boolean =
    address !is SessionAddress.Subagent || canContinue(address)

/**
 * The model choice for one child, addressed through the child the Host admits it for.
 *
 * `session/selectModel` cannot carry this: a child may not be activated as an ordinary Session, so
 * its model is chosen on the subagent route. An omitted effort clears an explicit one.
 */
internal fun subagentSelectModelRequest(
    address: SessionAddress.Subagent,
    provider: String,
    model: String,
    reasoningEffort: String?,
): SubagentSelectModelRequest = SubagentSelectModelRequest(
    childSessionId = address.childSessionId,
    provider = provider,
    model = model,
    reasoningEffort = reasoningEffort,
)

internal fun subagentPromptRequest(
    address: SessionAddress.Subagent,
    requestId: String,
    text: String,
    delivery: String,
    clientTimeZone: String,
): SubagentPromptRequest = SubagentPromptRequest(
    requestId = requestId,
    parentSessionId = address.parentSessionId,
    childSessionId = address.childSessionId,
    mode = "continuable",
    delivery = delivery,
    content = listOf(PromptContentPart.Text(text)),
    clientTimeZone = clientTimeZone,
)
