package dev.dsh.mobile.mesh.data

import dev.dsh.mobile.mesh.core.wire.DshApiClient
import dev.dsh.mobile.mesh.core.wire.RpcResult
import dev.dsh.mobile.mesh.core.wire.dto.CommandDescriptor
import dev.dsh.mobile.mesh.core.wire.dto.AgentPresetLabel
import dev.dsh.mobile.mesh.core.wire.dto.ExecHostOptionState
import dev.dsh.mobile.mesh.core.wire.dto.ModelCatalog
import dev.dsh.mobile.mesh.core.wire.dto.ModelSelection
import dev.dsh.mobile.mesh.core.wire.dto.ScheduleCatalogEntry
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsRequest
import dev.dsh.mobile.mesh.core.wire.dto.SessionProjectionsValue
import dev.dsh.mobile.mesh.core.wire.dto.SkillListRequest
import dev.dsh.mobile.mesh.core.wire.dto.SkillListValue
import dev.dsh.mobile.mesh.core.wire.dto.SubagentCatalog
import org.mockito.Mockito

/**
 * Answer the metadata refresh that SessionStore launches after opening a Session.
 *
 * A bare Mockito mock returns null from these suspend calls; the store then hits an unhandled
 * nullable branch on a background dispatcher after the test has already returned, surfacing as
 * an unrelated later test's uncaught coroutine exception.
 */
internal suspend fun stubSessionMetadata(api: DshApiClient) {
    Mockito.`when`(api.skillList(
        Mockito.any(SkillListRequest::class.java) ?: SkillListRequest("stub"),
    )).thenReturn(RpcResult.Ok(SkillListValue()))
    Mockito.`when`(api.modelCatalog()).thenReturn(RpcResult.Ok(ModelCatalog(
        default = ModelSelection("provider", "model"),
        groups = emptyList(),
    )))
    Mockito.`when`(api.subagentList(Mockito.anyString())).thenReturn(RpcResult.Ok(SubagentCatalog(
        entries = emptyList(),
        parentAvailable = true,
    )))
    Mockito.`when`(api.commandsList(Mockito.anyString())).thenReturn(RpcResult.Ok(emptyList<CommandDescriptor>()))
    Mockito.`when`(api.execHostOptionState(Mockito.anyString())).thenReturn(RpcResult.Ok(ExecHostOptionState()))
    Mockito.`when`(api.scheduleCatalog()).thenReturn(RpcResult.Ok(emptyList<ScheduleCatalogEntry>()))
    Mockito.`when`(api.agentPresetLabel(Mockito.anyString())).thenReturn(RpcResult.Ok<AgentPresetLabel?>(null))
    Mockito.`when`(api.sessionProjections(
        Mockito.any(SessionProjectionsRequest::class.java) ?: SessionProjectionsRequest("stub"),
    )).thenReturn(
        RpcResult.Ok<SessionProjectionsValue?>(null),
    )
}
