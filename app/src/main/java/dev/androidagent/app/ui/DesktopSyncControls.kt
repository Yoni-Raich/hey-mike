package dev.androidagent.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.androidagent.app.AgentApplication
import kotlinx.coroutines.launch

@Composable
internal fun DesktopSyncControls() {
    val app = LocalContext.current.applicationContext as? AgentApplication ?: return
    val sync = app.graph.desktopChatSync
    val peers by sync.computers.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf<String?>(null) }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result -> confirm = result.contents }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        TextButton(onClick = { scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt("Scan the QR in Mike Desktop → Settings → Devices").setBeepEnabled(false)) }) { Text("Scan desktop QR") }
        peers.forEach { peer -> Row(verticalAlignment = Alignment.CenterVertically) {
            Text(peer.name + " · " + peer.status, Modifier.weight(1f))
            if (peer.pin.isNotEmpty()) TextButton(onClick = { scope.launch { sync.forget(peer.pin) } }) { Text("Disconnect") }
        } }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    confirm?.let { code -> AlertDialog(onDismissRequest = { confirm = null }, title = { Text("Sync chats with this computer?") },
        text = { Text("Both devices will receive the text of your existing chats and future messages.") },
        confirmButton = { TextButton(onClick = { confirm = null; scope.launch {
            error = try { sync.pair(code); null } catch (e: Exception) { "Pairing failed. Check the network and scan a fresh QR." }
        } }) { Text("Pair and sync") } },
        dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }) }
}
