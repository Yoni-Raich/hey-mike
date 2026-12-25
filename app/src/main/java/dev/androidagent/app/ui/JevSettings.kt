package dev.androidagent.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.JevStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable internal fun jevSummary(): String {
    val app = LocalContext.current.applicationContext as? AgentApplication ?: return JevStatus.EMPTY.label
    return app.graph.jev.status.collectAsState().value.label
}

@Composable internal fun JevSettings() {
    val store = (LocalContext.current.applicationContext as AgentApplication).graph.jev
    val status by store.status.collectAsState()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var dialog by remember { mutableStateOf("") }
    val saved = status == JevStatus.ON || status == JevStatus.OFF
    fun perform(success: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        val testing = dialog == "test"
        dialog = ""
        scope.launch {
            try {
                withContext(Dispatchers.IO) { action() }
                message = success
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = when {
                    !testing -> "Could not update Jev. Check the status and try again."
                    error.message in listOf("HTTP 401", "HTTP 403") -> "TypeSafe denied access. Check your API key."
                    else -> "Could not verify this key. Check your network and TypeSafe account."
                }
            } finally { busy = false }
        }
    }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Use Jev", style = MaterialTheme.typography.titleMedium)
            Text(status.label, style = MaterialTheme.typography.bodyMedium)
        }
        Switch(checked = status == JevStatus.ON, enabled = saved && !busy,
            onCheckedChange = { on ->
                perform(if (on) "Enabled. Start a new chat if the tool is missing." else "Jev is off.") {
                    store.enable(on)
                }
            })
    }
    Text("Jev helps Mike choose answers and repeat actions. When on, Mike can send task data to TypeSafe. Screen and browser loops ask first and send the text they read. Your account may be charged.",
        style = MaterialTheme.typography.bodyMedium)
    Text("Your key is encrypted on this device. Saving a key leaves Jev off.",
        style = MaterialTheme.typography.bodyMedium)
    OutlinedButton(enabled = !busy, onClick = { dialog = "save" }) {
        Text(if (status == JevStatus.EMPTY) "Add API key" else "Replace API key")
    }
    if (status != JevStatus.EMPTY) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (saved) TextButton(enabled = !busy, onClick = { dialog = "test" }) { Text("Test key") }
            TextButton(enabled = !busy, onClick = { dialog = "remove" }) {
                Text("Remove key", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (message.isNotEmpty()) Text(message, style = MaterialTheme.typography.bodyMedium)
    if (dialog.isNotEmpty()) {
        var input by remember { mutableStateOf("") }
        val valid = input.trim().let { it.isNotEmpty() && it.length <= 4096 && it.all { ch -> ch.code in 33..126 } }
        val title = when (dialog) {
            "save" -> "TypeSafe API key"
            "test" -> "Test saved key?"
            else -> "Remove saved key?"
        }
        AlertDialog(
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            onDismissRequest = { dialog = "" },
            title = { Text(title) },
            text = {
                when (dialog) {
                    "save" -> OutlinedTextField(
                        value = input, onValueChange = { input = it }, singleLine = true,
                        label = { Text("Personal API key") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        isError = input.isNotEmpty() && !valid,
                    )
                    "test" -> Text("Send one sample equation to TypeSafe using your saved key. This may cost credits. No chat or screen data is sent. This does not change the switch.")
                    else -> Text("This turns Jev off and removes the key from Mike on this device. It stays valid at TypeSafe.")
                }
            },
            confirmButton = {
                TextButton(enabled = dialog != "save" || valid, onClick = {
                    when (dialog) {
                        "save" -> {
                            val key = input
                            input = ""
                            perform("Key saved. Jev is off.") { store.save(key) }
                        }
                        "test" -> perform("TypeSafe accepted your key.") { store.testKey() }
                        else -> perform("Key removed.") { store.remove() }
                    }
                }) { Text(when (dialog) { "save" -> "Save"; "test" -> "Send test"; else -> "Remove" }) }
            },
            dismissButton = { TextButton(onClick = { dialog = "" }) { Text("Cancel") } },
        )
    }
}
