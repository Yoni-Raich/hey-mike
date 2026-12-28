// Hey Mike. Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only
package dev.androidagent.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.GeminiVoiceStatus
import dev.androidagent.voice.GeminiLiveVoice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val KEYS_PAGE = "https://aistudio.google.com/apikey"

/** Whose voice carries a call. The chat's own agent does the work either way. */
@Composable internal fun CallVoiceSettings() {
    val graph = (LocalContext.current.applicationContext as? AgentApplication)?.graph ?: return
    val status by graph.geminiVoice.status.collectAsState()
    CallVoicePanel(
        status = status,
        choose = { withContext(Dispatchers.IO) { graph.geminiVoice.choose(it) } },
        save = { key ->
            graph.geminiLive.tryKey(key)?.let { error(it) }
            withContext(Dispatchers.IO) { graph.geminiVoice.save(key, on = true) }
        },
        remove = { withContext(Dispatchers.IO) { graph.geminiVoice.remove() } },
    )
}

@Composable internal fun CallVoicePanel(
    status: GeminiVoiceStatus,
    choose: suspend (gemini: Boolean) -> Unit,
    /** Try the key with Google, then keep it and use it. */
    save: suspend (key: String) -> Unit,
    remove: suspend () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var asking by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf(false) }
    val saved = status == GeminiVoiceStatus.ON || status == GeminiVoiceStatus.OFF
    fun perform(success: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                action()
                message = success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                message = failure.message ?: "That did not work. Try again."
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Voice for calls", style = MaterialTheme.typography.titleSmall)
        Text(
            "The voice listens and speaks. The chat's own agent still does the work.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.selectableGroup()) {
            VoiceOption("ChatGPT", "Uses your ChatGPT sign-in", status != GeminiVoiceStatus.ON, !busy) {
                if (status == GeminiVoiceStatus.ON) perform("") { choose(false) }
            }
            VoiceOption("Gemini Live", if (saved) "Uses your Google API key" else "Needs your own Google API key", status == GeminiVoiceStatus.ON, !busy) {
                when (status) {
                    GeminiVoiceStatus.ON -> Unit
                    GeminiVoiceStatus.OFF -> perform("") { choose(true) }
                    else -> asking = true
                }
            }
        }
        if (status == GeminiVoiceStatus.UNREADABLE) Text(
            "The saved Gemini key can no longer be read. Add it again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        if (status != GeminiVoiceStatus.EMPTY) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (saved) TextButton(enabled = !busy, onClick = { asking = true }) { Text("Replace key") }
            TextButton(enabled = !busy, onClick = { removing = true }) { Text("Remove key", color = MaterialTheme.colorScheme.error) }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (message.isNotEmpty()) Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
    }
    if (asking) KeyDialog(onDismiss = { asking = false }) { key ->
        asking = false
        perform("Google accepted the key. Calls now use Gemini Live.") { save(key) }
    }
    if (removing) AlertDialog(
        onDismissRequest = { removing = false },
        title = { Text("Remove Gemini key?") },
        text = { Text("Calls go back to ChatGPT's voice. The key stays valid at Google.") },
        confirmButton = {
            TextButton(onClick = { removing = false; perform("Key removed.", remove) }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { removing = false }) { Text("Cancel") } },
    )
}

@Composable private fun VoiceOption(name: String, detail: String, selected: Boolean, enabled: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, enabled = enabled, onClick = null)
        Column {
            Text(name, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable private fun KeyDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    val links = LocalUriHandler.current
    var input by remember { mutableStateOf("") }
    val valid = GeminiLiveVoice.usable(input.trim())
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text("Use Gemini Live") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "During a call, Google gets your voice, this chat's messages and what Mike remembers about you. " +
                        "With a free key, Google may use them to improve its products. With a paid key, Google charges you for each call.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(
                    value = input, onValueChange = { input = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text("Google API key") },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    isError = input.isNotBlank() && !valid,
                )
                Text("The key is encrypted on this phone.", Modifier.padding(horizontal = 4.dp), style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { links.openUri(KEYS_PAGE) }) { Text("Get a key from Google") }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { val key = input.trim(); input = ""; onSave(key) }) { Text("Save and use") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
