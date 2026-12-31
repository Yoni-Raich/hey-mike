/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

/**
 * A [JevSurface] over any app on the phone's screen, through the same
 * accessibility tools the model uses: `read_ui` to look, `tap_node`,
 * `set_text`, `type_text` and `key` to act. Their guards still hold — a tap on
 * a Send button still asks the user.
 *
 * `watch` (all optional):
 *  - `package`: the app to stay in. Default: the app in front at start.
 *  - `candidates`: which nodes are the choices — `textMatches`, `idMatches`,
 *    `classMatches` (regexes), `clickableOnly` (default true), `min` (default 2),
 *    `max` (default 12). Leave it out for a loop that only judges the screen.
 *  - `state`: the text Jev reads — `idMatches`, `textMatches` to narrow it,
 *    `ignore` (a regex removed first, e.g. a countdown), `maxChars` (default 1200).
 *  - `sig`: what counts as a new screen — `both` (default), `candidates` or `state`.
 *  - `pollMs`: how often to look, default 300.
 */
class JevScreenSurface(
    private val invoke: suspend (String, JsonObject) -> ToolResult,
    watch: JsonObject,
    private val nowMs: () -> Long = System::currentTimeMillis,
    /** Optional event-driven signal from AccessibilityEvent; falls back to [pollMs] when absent. */
    private val awaitChange: (suspend (Long) -> Boolean)? = null,
) : JevSurface {

    private val cand = watch["candidates"] as? JsonObject
    private val stateCfg = watch["state"] as? JsonObject
    private val candText = cand.regex("textMatches")
    private val candId = cand.regex("idMatches")
    private val candClass = cand.regex("classMatches")
    private val clickableOnly = (cand?.get("clickableOnly") as? JsonPrimitive)?.booleanOrNull ?: true
    private val minCandidates = if (cand == null) 0 else ((cand["min"] as? JsonPrimitive)?.intOrNull ?: 2).coerceIn(0, 50)
    private val maxCandidates = ((cand?.get("max") as? JsonPrimitive)?.intOrNull ?: 12).coerceIn(1, 50)
    private val stateId = stateCfg.regex("idMatches")
    private val stateText = stateCfg.regex("textMatches")
    private val ignore = stateCfg.regex("ignore")
    private val maxChars = ((stateCfg?.get("maxChars") as? JsonPrimitive)?.intOrNull ?: 1_200).coerceIn(100, 6_000)
    private val sigMode = (watch["sig"] as? JsonPrimitive)?.contentOrNull ?: "both"
    private val pollMs = ((watch["pollMs"] as? JsonPrimitive)?.intOrNull ?: 300).coerceIn(100, 3_000).toLong()

    /** The app the loop stays in. Fixed at the first read when `watch.package` is absent. */
    var packageName: String? = (watch["package"] as? JsonPrimitive)?.contentOrNull
        private set
    private var awaySince: Long? = null

    private data class Node(
        val id: String, val handle: String, val text: String?, val desc: String?, val resourceId: String?,
        val className: String?, val clickable: Boolean,
    ) {
        val label get() = (text ?: desc).orEmpty().replace(Regex("\\s+"), " ").trim()
    }

    private data class Read(val observation: JevObservation?, val observationId: String?, val nodes: List<Node>, val handles: List<String>)

    private suspend fun read(): Read? {
        val args = buildJsonObject {
            put("force", true)
            packageName?.let { put("package", it) }
        }
        val result = try { invoke("read_ui", args) } catch (c: CancellationException) { throw c } catch (_: Exception) { return null }
        val json = runCatching { Json.parseToJsonElement(result.text).jsonObject }.getOrNull() ?: return null
        if (!result.success || (json["ok"] as? JsonPrimitive)?.booleanOrNull == false) return null
        val active = (json["activePackage"] as? JsonPrimitive)?.contentOrNull
        if (packageName == null) packageName = active
        awaySince = if (active != null && packageName != null && active != packageName) awaySince ?: nowMs() else null
        val nodes = (json["nodes"] as? JsonArray).orEmpty().mapNotNull { e ->
            val n = e as? JsonObject ?: return@mapNotNull null
            val id = n.s("nodeId") ?: return@mapNotNull null
            val pkg = n.s("package") ?: active
            if (packageName != null && pkg != null && pkg != packageName) return@mapNotNull null
            val ancestor = (n["clickableAncestor"] as? JsonObject)?.s("nodeId")
            val clickable = (n["clickable"] as? JsonPrimitive)?.booleanOrNull ?: false
            Node(id, if (!clickable && ancestor != null) ancestor else id, n.s("text"), n.s("contentDescription"), n.s("resourceId"), n.s("class"),
                clickable || ancestor != null)
        }
        val chosen = nodes.filter { n ->
            n.label.isNotEmpty() && n.label.length <= 200 &&
                (!clickableOnly || n.clickable) &&
                (candText == null || candText.containsMatchIn(n.label)) &&
                (candId == null || candId.containsMatchIn(n.resourceId.orEmpty())) &&
                (candClass == null || candClass.containsMatchIn(n.className.orEmpty()))
        }.distinctBy { it.handle }
        val usable = cand != null && chosen.size in minCandidates..maxCandidates
        val candidates = if (usable) chosen else emptyList()
        if (minCandidates > 0 && candidates.isEmpty()) return Read(null, json.s("observationId"), nodes, emptyList())
        val candidateHandles = candidates.map { it.handle }.toSet()
        val lines = nodes.asSequence()
            .filter { it.handle !in candidateHandles && it.label.isNotEmpty() }
            .filter { stateId == null || stateId.containsMatchIn(it.resourceId.orEmpty()) }
            .filter { stateText == null || stateText.containsMatchIn(it.label) }
            .map { n -> ignore?.replace(n.label, "")?.trim() ?: n.label }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        val text = lines.joinToString(" | ").take(maxChars)
        val labels = candidates.map { c -> ignore?.replace(c.label, "")?.trim() ?: c.label }
        val sig = when (sigMode) {
            "candidates" -> labels.joinToString("\u0001")
            "state" -> text
            else -> text + "\u0002" + labels.joinToString("\u0001")
        }
        val observation = JevObservation(
            sig = sig,
            state = buildJsonObject {
                put("text", text)
                packageName?.let { put("app", it) }
            },
            candidates = labels.mapIndexed { i, l -> JevCandidate(i, l, l) },
        )
        return Read(observation, json.s("observationId"), nodes, candidates.map { it.handle })
    }

    override suspend fun next(last: String?, waitMs: Long): JevObservation? {
        val until = nowMs() + waitMs
        while (true) {
            val seen = read()?.observation
            if (seen != null && seen.sig != last) return seen
            val left = until - nowMs()
            if (left <= 0) return null
            if (awaitChange != null) awaitChange.invoke(minOf(pollMs, left)) else delay(minOf(pollMs, left))
        }
    }

    override suspend fun hold(sig: String, ms: Long): Boolean {
        val until = nowMs() + ms
        while (true) {
            val left = until - nowMs()
            if (left <= 0) return true
            val step = minOf(pollMs, left)
            if (awaitChange != null) awaitChange.invoke(step) else delay(step)
            val seen = read() ?: continue
            if (seen.observation?.sig != sig) return false
        }
    }

    override suspend fun perform(action: JevAction, observation: JevObservation, expectSig: String?): JevPerformed {
        val now = read() ?: return JevPerformed(false, "could not read the screen")
        if (expectSig != null && now.observation?.sig != expectSig) return JevPerformed(false, "the screen changed before acting")
        val obsId = now.observationId ?: return JevPerformed(false, "no observation id")
        return when (action) {
            is JevAction.TapCandidate -> {
                val handle = now.handles.getOrNull(action.index) ?: return JevPerformed(false, "the candidate is gone")
                call("tap_node", buildJsonObject { put("nodeId", handle); put("observationId", obsId) },
                    "tapped \"${observation.candidates.getOrNull(action.index)?.label?.take(40)}\"")
            }
            is JevAction.Tap -> {
                val node = find(now.nodes, action.target) ?: return JevPerformed(false, "no element matches ${action.target}")
                call("tap_node", buildJsonObject { put("nodeId", node.handle); put("observationId", obsId) }, "tapped \"${node.label.take(40)}\"")
            }
            is JevAction.Type -> {
                val target = action.target
                if (target == null) {
                    call("type_text", buildJsonObject { put("text", action.text); put("submit", action.submit) }, "typed ${action.text.length} chars")
                } else {
                    val node = find(now.nodes, target) ?: return JevPerformed(false, "no field matches $target")
                    call("set_text", buildJsonObject {
                        put("nodeId", node.id); put("observationId", obsId); put("text", action.text); put("submit", action.submit)
                    }, "typed ${action.text.length} chars into \"${node.label.take(30)}\"")
                }
            }
            is JevAction.Key -> call("key", buildJsonObject { put("keycode", action.key) }, "pressed ${action.key}")
        }
    }

    private suspend fun call(tool: String, args: JsonObject, did: String): JevPerformed {
        val result = try { invoke(tool, args) } catch (c: CancellationException) { throw c } catch (e: Exception) {
            return JevPerformed(false, "$tool failed: ${e.message.orEmpty().take(100)}")
        }
        return if (result.success) JevPerformed(true, did) else JevPerformed(false, "$tool: ${result.text.take(100)}")
    }

    private fun find(nodes: List<Node>, target: JevTarget): Node? = nodes.firstOrNull { n ->
        (target.text == null || n.text?.contains(target.text, ignoreCase = true) == true) &&
            (target.description == null || n.desc?.contains(target.description, ignoreCase = true) == true) &&
            (target.id == null || n.resourceId?.let { it == target.id || it.endsWith(":id/${target.id}") || it.endsWith("/${target.id}") } == true)
    }

    override suspend fun stillThere(): Boolean = awaySince?.let { nowMs() - it < AWAY_GRACE_MS } ?: true

    private fun JsonObject?.regex(name: String): Regex? =
        (this?.get(name) as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }?.let {
            runCatching { Regex(it, RegexOption.IGNORE_CASE) }.getOrElse { throw JevSpecException("watch: \"$it\" is not a valid regex.") }
        }

    private fun JsonObject.s(name: String) = (this[name] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    companion object {
        /** A keyboard or a dialog can take the front for a moment; leaving means staying away this long. */
        const val AWAY_GRACE_MS = 3_000L
    }
}
