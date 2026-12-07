package nl.tader.suite

import nl.tader.agent.AgentContextExtension
import nl.tader.agent.AgentIo
import nl.tader.agent.AgentProviderRegistry
import nl.tader.agent.AgentSource
import nl.tader.agent.contextExtension
import org.json.JSONObject

internal fun contextSources(
 registry: AgentProviderRegistry, io: AgentIo, capabilities: JSONObject, sources: List<AgentSource>
): List<AgentSource> = sources.filter { it.enabled && registry.contextExtension(io, capabilities, it) != null }

internal fun contextSource(sources: List<AgentSource>, provider: String, source: String): AgentSource? =
 sources.singleOrNull { it.id == source && it.providerId == provider.ifEmpty { "hermes" } }

/** Reconcile the existing admission operation; this path never issues a POST. */
internal fun recoverContextAdmission(extension: AgentContextExtension, binding: String, op: String, canReconcile: Boolean = true): JSONObject? {
 val initial = runCatching { extension.session(binding, op) }.getOrNull() ?: return null
 if (initial.optString("status") in listOf("accepted", "rejected")) return initial
 if (!canReconcile) return null
 runCatching { extension.reconcile(binding, op) }.getOrElse { return null }
 return runCatching { extension.session(binding, op) }.getOrNull()
     ?.takeIf { it.optString("status") in listOf("accepted", "rejected") }
}
