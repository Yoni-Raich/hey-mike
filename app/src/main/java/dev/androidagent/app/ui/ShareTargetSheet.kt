/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.app.ui

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

data class IncomingShare(val text: String?, val uris: List<Uri>)

internal fun AgentUiState.keepFilesFor(next: String): Map<String, List<PendingAttachment>> {
    val open = activeSessionId
    val parked = parkedFiles - next
    return if (open == null || open == next || open in editing || attachments.isEmpty()) parked
    else parked + (open to attachments)
}

internal fun AgentUiState.receiveFiles(id: String, files: List<PendingAttachment>): AgentUiState =
    if (activeSessionId == id) copy(attachments = attachments + files)
    else copy(parkedFiles = parkedFiles + (id to (parkedFiles[id].orEmpty() + files)))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareTargetSheet(share: IncomingShare, state: AgentUiState, actions: AgentUiActions) {
    var query by remember(share) { mutableStateOf("") }
    val chats = remember(state.sessions, query, state.activeSessionId) {
        state.sessions.filter { it.title.contains(query.trim(), ignoreCase = true) }
            .sortedWith(compareByDescending<dev.androidagent.core.ChatSession> { it.id == state.activeSessionId }.thenByDescending { it.updatedAt })
    }
    ModalBottomSheet(onDismissRequest = actions.onDismissShare, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding().imePadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Share to Mike", style = MaterialTheme.typography.titleLarge)
            val count = share.uris.size
            Text(if (count > 0) "$count ${if (count == 1) "file" else "files"} · Review before sending" else "Add text to a draft",
                style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search chats") }, singleLine = true)
            FilledTonalButton(onClick = { actions.onShareTarget(null) }, modifier = Modifier.fillMaxWidth()) { Text("New chat") }
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                if (chats.isEmpty()) item { Text("No matching chats", Modifier.padding(vertical = 16.dp)) }
                items(chats, key = { it.id }) { chat ->
                    val computer = state.remoteBindings[chat.id]?.computerId?.let { id -> state.computers.find { it.id == id }?.label }
                    val editing = chat.id in state.editing
                    Column(Modifier.fillMaxWidth().clickable(enabled = !editing) { actions.onShareTarget(chat.id) }
                        .padding(vertical = 12.dp)) {
                        Text(chat.title.ifBlank { "New chat" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(providerName(chat.engine), computer, if (chat.id == state.activeSessionId) "Current" else null,
                            if (editing) "Finish editing first" else null).joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
