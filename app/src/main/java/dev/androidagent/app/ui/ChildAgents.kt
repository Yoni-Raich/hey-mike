package dev.androidagent.app.ui

import dev.androidagent.app.ui.theme.MikeColors
import dev.androidagent.app.ui.theme.MikeShapes
import dev.androidagent.app.ui.theme.MikeType
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidagent.core.ChatSession
import dev.androidagent.core.AgentTaskStatus
import dev.androidagent.core.EngineKind
import dev.androidagent.core.LimitPhase
import dev.androidagent.core.LimitStop
import dev.androidagent.core.SessionAgentTask
import dev.androidagent.remote.ComputerTask
import dev.androidagent.remote.RemoteState
import dev.androidagent.uilogic.resetClock
import dev.androidagent.uilogic.shortModelName
import kotlinx.coroutines.delay

/** Where a subagent belongs in the overview. A group stands above the next one because it matters more. */
enum class SubagentGroup(val title: String) { NEEDS_YOU("Needs you"), WORKING("Working"), WAITING("Waiting"), ENDED("Ended") }

data class ChildAgentItem(
    val id: String,
    val parentSessionId: String,
    val sessionId: String?,
    val title: String,
    val task: String,
    val status: String,
    val progress: String,
    val place: String,
    val result: String? = null,
    val model: String? = null,
    val reasoningEffort: String? = null,
    val engine: EngineKind? = null,
    val createdAt: Long = 0,
    val startedAt: Long? = null,
    val endedAt: Long? = null,
    /** Mike lost sight of it and is asking its computer how it ended. */
    val checking: Boolean = false,
    /** It stopped at a usage limit and goes on by itself then, epoch millis. */
    val continuesAt: Long? = null,
    /** The same work can be asked for again from here. */
    val repeatable: Boolean = false,
    /** Its files are on this phone. */
    val onPhone: Boolean = false,
) {
    val state: AgentTaskStatus get() = AgentTaskStatus.of(status)
    val terminal: Boolean get() = state.terminal
    /** Something can still happen without the user: it can be stopped, and it is not repeated meanwhile. */
    val live: Boolean get() = !terminal || checking || continuesAt != null
    val group: SubagentGroup get() = when {
        continuesAt != null || state == AgentTaskStatus.QUEUED -> SubagentGroup.WAITING
        checking -> SubagentGroup.WORKING
        state == AgentTaskStatus.WAITING_FOR_USER -> SubagentGroup.NEEDS_YOU
        terminal -> SubagentGroup.ENDED
        else -> SubagentGroup.WORKING
    }
    val label: String get() = when {
        continuesAt != null -> "Waits for the limit"
        checking -> "Checking"
        else -> when (state) {
            AgentTaskStatus.COMPLETED -> "Done"
            AgentTaskStatus.FAILED -> "Failed"
            AgentTaskStatus.CANCELLED -> "Stopped"
            AgentTaskStatus.UNKNOWN -> "Check chat"
            AgentTaskStatus.WAITING_FOR_USER -> "Needs you"
            AgentTaskStatus.STOPPING -> "Stopping"
            AgentTaskStatus.QUEUED -> "Waiting"
            AgentTaskStatus.STARTING -> "Starting"
            AgentTaskStatus.RUNNING -> "Working"
        }
    }
    /** The engine or the model it asked for, and where it works. */
    val by: String get() = listOfNotNull(model?.let(::shortModelName) ?: engine?.let(::subagentEngine), place).joinToString(" · ")
    /** The last thing it did, what it waits for, or how it ended. */
    fun line(now: Long): String = when {
        continuesAt != null -> "Usage limit reached. It goes on by itself at ${resetClock(continuesAt, now)}."
        state == AgentTaskStatus.COMPLETED -> result?.take(300) ?: progress
        else -> progress
    }
    /** How long its turn took, or has taken so far. Null when it has not begun, or its end was not seen. */
    fun time(now: Long): String? {
        val from = startedAt ?: return null
        val to = endedAt ?: if (terminal || checking) return null else now
        return workTime(to - from)
    }

    companion object {
        fun from(task: SessionAgentTask, remote: RemoteState, chats: List<ChatSession>, stop: LimitStop? = null): ChildAgentItem {
            val binding = task.sessionId?.let(remote.bindings::get)
            val chat = chats.firstOrNull { it.id == task.sessionId }
            val place = binding?.let { b ->
                val computer = remote.computers.firstOrNull { it.id == b.computerId }?.label ?: "Computer"
                "$computer · ${b.cwd.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\')}"
            } ?: task.computer?.takeUnless { it.equals("phone", true) }?.let { target ->
                val computer = remote.computers.firstOrNull { it.id == target || it.label.equals(target, true) }?.label ?: target
                listOfNotNull(computer, task.project?.trimEnd('/', '\\')?.substringAfterLast('/')?.substringAfterLast('\\')).joinToString(" · ")
            } ?: "This phone"
            // What the child last wrote is news only while it works. At its end the reason counts.
            val step = task.activity?.takeIf { it.isNotBlank() && task.state in setOf(AgentTaskStatus.RUNNING, AgentTaskStatus.STOPPING) }
            val asks = task.question?.takeIf { it.isNotBlank() && task.state == AgentTaskStatus.WAITING_FOR_USER }
            return ChildAgentItem(task.id, task.parentSessionId, task.sessionId,
                chat?.title ?: task.title, task.task, task.status, asks ?: step ?: task.progress, place, task.result,
                chat?.model ?: task.model.takeIf { chat == null || chat.engine == task.engine },
                if (chat?.model != null) chat.reasoningEffort else task.reasoningEffort.takeIf { chat == null || chat.engine == task.engine },
                chat?.engine ?: task.engine, task.createdAt, task.startedAt, task.endedAt, task.checking,
                stop?.takeIf { it.phase == LimitPhase.WAITING && task.terminal }?.continueAt,
                repeatable = task.terminal && !task.checking, onPhone = binding == null && task.sessionId != null)
        }
        fun from(task: ComputerTask, remote: RemoteState) = ChildAgentItem(task.id, task.originSessionId, task.sessionId,
            task.project.trimEnd('/', '\\').substringAfterLast('/').substringAfterLast('\\'), task.message,
            task.status, task.progress, remote.computers.firstOrNull { it.id == task.computerId }?.label ?: "Computer", task.result,
            checking = task.checking)
    }
}

private fun subagentEngine(engine: EngineKind): String = when (engine) {
    EngineKind.CODEX -> "Codex"
    EngineKind.CLAUDE -> "Claude"
    EngineKind.ANTIGRAVITY -> "Antigravity"
}

/** `12s`, `5m`, `1h 05m`: short enough for the end of a row. */
internal fun workTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0) / 1000
    return when {
        seconds < 60 -> "${seconds}s"
        seconds < 3600 -> "${seconds / 60}m"
        else -> "${seconds / 3600}h ${(seconds / 60 % 60).toString().padStart(2, '0')}m"
    }
}

/** The subagents of [chat], their own subagents included; every one when [chat] is null. */
internal fun subagentsOf(chat: String?, all: List<ChildAgentItem>): List<ChildAgentItem> {
    if (chat == null) return all
    val family = mutableSetOf(chat)
    var found = true
    while (found) found = all.filter { it.parentSessionId in family }.mapNotNull { it.sessionId }.let(family::addAll)
    return all.filter { it.parentSessionId in family }
}

/** How many ended ones the overview keeps. Older ones stay in their chats. */
private const val ENDED_SHOWN = 20

/** The overview's groups, empty ones left out: what has waited longest first, and what ended last first. */
internal fun subagentGroups(items: List<ChildAgentItem>): List<Pair<SubagentGroup, List<ChildAgentItem>>> =
    items.groupBy { it.group }.toSortedMap().map { (group, rows) ->
        group to if (group == SubagentGroup.ENDED) rows.sortedByDescending { it.endedAt ?: it.createdAt }.take(ENDED_SHOWN)
            else rows.sortedBy { it.createdAt }
    }

/** `1 needs you · 3 working · 2 waiting`, or how many ended. */
internal fun subagentSummary(items: List<ChildAgentItem>): String {
    val count = items.groupingBy { it.group }.eachCount()
    val live = listOfNotNull(
        count[SubagentGroup.NEEDS_YOU]?.let { if (it == 1) "1 needs you" else "$it need you" },
        count[SubagentGroup.WORKING]?.let { "$it working" },
        count[SubagentGroup.WAITING]?.let { "$it waiting" },
    )
    return if (live.isEmpty()) "${items.size} ended" else live.joinToString(" · ")
}

internal fun subagentColor(child: ChildAgentItem): Color = when {
    child.continuesAt != null || child.checking -> MikeColors.needs
    else -> when (child.state) {
        AgentTaskStatus.WAITING_FOR_USER, AgentTaskStatus.UNKNOWN -> MikeColors.needs
        AgentTaskStatus.FAILED -> MikeColors.failed
        AgentTaskStatus.COMPLETED -> MikeColors.done
        AgentTaskStatus.CANCELLED, AgentTaskStatus.QUEUED -> MikeColors.text2
        AgentTaskStatus.STARTING, AgentTaskStatus.RUNNING, AgentTaskStatus.STOPPING -> MikeColors.working
    }
}

/** The time now, for a row that counts. It moves each second in the first minute, then rarely, and not at all when [counts] is false. */
@Composable
internal fun subagentClock(child: ChildAgentItem): Long {
    val counts = child.live && !child.terminal && child.startedAt != null && child.endedAt == null
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(counts, child.startedAt) {
        while (counts) {
            now.longValue = System.currentTimeMillis()
            delay(if (now.longValue - (child.startedAt ?: now.longValue) < 60_000) 1_000 else 15_000)
        }
    }
    return now.longValue
}

/** Title and time, then state, engine and place, then the last step. The card and the overview's row both read like this. */
@Composable
internal fun SubagentText(child: ChildAgentItem, modifier: Modifier = Modifier, lines: Int = 2) {
    val now = subagentClock(child)
    val accent = subagentColor(child)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(child.title, style = MikeType.bodyLg, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            child.time(now)?.let { Text(it, style = MikeType.caption, color = MikeColors.text2, maxLines = 1) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.size(7.dp).background(accent, CircleShape))
            // One text, so a mirrored layout cannot pull the state and the engine apart.
            Text(buildAnnotatedString {
                withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append(child.label) }
                append(" · ${child.by}")
            }, style = MikeType.caption, color = MikeColors.text2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (lines > 0) child.line(now).takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MikeColors.text2, maxLines = lines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Stops [child]. One an earlier start of Mike lost is ended on its computer, since no run here holds it. */
internal fun AgentUiActions.stopSubagent(child: ChildAgentItem) {
    if (child.checking) onEndSubagent(child.id) else child.sessionId?.let(onStopSession)
}

/**
 * Where a subagent was started, in the chat: one quiet line that opens its chat. What it does
 * now stands on the composer, and what it found is in Mike's own reply.
 */
@Composable
internal fun ChildAgentLine(child: ChildAgentItem, actions: AgentUiActions, modifier: Modifier = Modifier) {
    val color = subagentColor(child)
    val time = child.time(subagentClock(child))
    val quiet = child.group == SubagentGroup.WORKING || child.state == AgentTaskStatus.COMPLETED
    Surface(onClick = { child.sessionId?.let(actions.onSelectSession) }, enabled = child.sessionId != null,
        color = Color.Transparent, contentColor = MikeColors.text, shape = MikeShapes.medium,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "Open subagent chat: ${child.title}" }) {
        Row(Modifier.heightIn(min = 48.dp).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(7.dp).background(color, CircleShape))
            Box(Modifier.weight(1f)) { Text(child.title, style = MikeType.body, color = MikeColors.text2, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(listOfNotNull(child.label, time).joinToString(" · "), style = MikeType.caption,
                color = if (quiet) MikeColors.text3 else color, maxLines = 1)
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MikeColors.text3)
        }
    }
}

/** A subagent on the voice screen, which has no composer to carry its state. */
@Composable
internal fun ChildAgentCard(child: ChildAgentItem, actions: AgentUiActions, modifier: Modifier = Modifier) {
    val needs = child.group == SubagentGroup.NEEDS_YOU
    Surface(onClick = { child.sessionId?.let(actions.onSelectSession) }, enabled = child.sessionId != null,
        shape = MikeShapes.bubble, color = MikeColors.surface, contentColor = MikeColors.text,
        border = if (needs) BorderStroke(1.dp, MikeColors.needs) else null,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = "Open subagent chat: ${child.title}" }) {
        SubagentText(child, Modifier.padding(16.dp), lines = 0)
    }
}

@Composable
internal fun ParentChatBanner(state: AgentUiState, actions: AgentUiActions) {
    val child = state.sessions.firstOrNull { it.id == state.activeSessionId } ?: return
    val parent = child.parentSessionId?.let { id -> state.sessions.firstOrNull { it.id == id } } ?: return
    Surface(onClick = { actions.onSelectSession(parent.id) }, color = MikeColors.doneBg,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Open parent chat: ${parent.title}" }) {
        Row(Modifier.heightIn(min = 48.dp).padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, null, tint = MikeColors.accent, modifier = Modifier.size(18.dp))
            Text("From ${parent.title}", style = MaterialTheme.typography.labelMedium, color = MikeColors.text,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun VoiceChatBanner(state: AgentUiState, actions: AgentUiActions) {
    val title = state.sessions.firstOrNull { it.id == state.voiceSessionId }?.title ?: "Mike"
    Surface(color = MikeColors.doneBg, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp).heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.GraphicEq, null, tint = MikeColors.accent)
            Text("Voice · $title", Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.labelMedium,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            TextButton(onClick = actions.onReturnToVoice) { Text("Return") }
            IconButton(onClick = { state.voiceSessionId?.let(actions.onStopSession) }) {
                Icon(Icons.Outlined.Stop, "End voice and stop its subagents")
            }
        }
    }
}

/** What the row on the composer says: the only one by its name, or how many and how they stand. */
internal fun runningSubagentsLabel(live: List<ChildAgentItem>): Pair<String, String> =
    live.singleOrNull()?.let { it.title to it.label } ?: ("${live.size} subagents" to subagentSummary(live))

/**
 * The subagents of this chat that still have something to do, as the top line of the
 * composer. It is there only while there is one, and opens the overview, which holds
 * Stop and the ones that ended.
 */
@Composable
internal fun RunningSubagents(live: List<ChildAgentItem>, onOpen: () -> Unit) {
    if (live.isEmpty()) return
    val needs = live.any { it.group == SubagentGroup.NEEDS_YOU }
    val only = live.singleOrNull()
    val (title, stands) = runningSubagentsLabel(live)
    val time = only?.time(subagentClock(only))
    val color = if (needs) MikeColors.needs else only?.let(::subagentColor) ?: MikeColors.working
    Surface(onClick = onOpen, color = Color.Transparent, contentColor = MikeColors.text,
        modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Running subagents: $title, $stands" }) {
        Row(Modifier.heightIn(min = 48.dp).padding(start = 20.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusDot(color, size = 7.dp, pulsing = live.any { it.group == SubagentGroup.WORKING })
            // Boxed, so a Hebrew name stays beside its dot in a left-to-right layout.
            Box(Modifier.weight(1f)) { Text(title, style = MikeType.body, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Text(listOfNotNull(stands, time).joinToString(" · "), style = MikeType.caption,
                color = if (needs) MikeColors.needs else MikeColors.text2, maxLines = 1)
            Icon(Icons.Outlined.KeyboardArrowUp, null, Modifier.size(20.dp), tint = MikeColors.text2)
        }
    }
}

@Composable
internal fun VoiceChildAgents(state: AgentUiState, actions: AgentUiActions) {
    val children = state.childAgents.filter { it.parentSessionId == state.voiceSessionId }
    if (children.isEmpty()) return
    LazyRow(contentPadding = PaddingValues(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(children, key = { it.id }) { child -> ChildAgentCard(child, actions, Modifier.width(280.dp)) }
    }
}
