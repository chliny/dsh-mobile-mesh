package dev.dsh.mobile.mesh.core.wire.dto

import kotlinx.serialization.Serializable

/** One registered web search or fetch provider from `web/listProviders`. */
@Serializable
data class WebProviderInfo(
    val id: String,
    val title: String? = null,
    val description: LocalizedText? = null,
)

/** Every registered search and fetch provider, in registration order. */
@Serializable
data class WebProviderList(
    val search: List<WebProviderInfo> = emptyList(),
    val fetch: List<WebProviderInfo> = emptyList(),
)
