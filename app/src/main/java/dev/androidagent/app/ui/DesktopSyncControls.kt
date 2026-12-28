package dev.androidagent.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import dev.androidagent.app.AgentApplication
import dev.androidagent.app.DesktopInvite
import dev.androidagent.app.DesktopLinkRow
import dev.androidagent.core.PeerControlRecord
import dev.androidagent.core.PeerRouteKind
import dev.androidagent.problems.SyncHealth
import dev.androidagent.problems.SyncProblem
import dev.androidagent.remote.RemoteComputer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private class SyncSelection(val peer: DesktopLinkRow?, val code: String?, val computerId: String?)

@Composable
internal fun DesktopSyncControls(
    computers: List<RemoteComputer>,
    content: @Composable (controls: @Composable (RemoteComputer) -> Unit, hasLinks: Boolean) -> Unit,
) {
    val app = LocalContext.current.applicationContext as? AgentApplication
    if (app == null) {
        content({}, false)
        return
    }
    val sync = app.graph.desktopChatSync
    val peers by sync.computers.collectAsState()
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var target by rememberSaveable { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf<SyncSelection?>(null) }
    var stopping by remember { mutableStateOf<DesktopLinkRow?>(null) }
    val link = app.graph.nodeLink
    val sharingCodex by app.graph.phoneAccess.sharing.collectAsState()
    sharingCodex?.let { name ->
        Text("Sharing Codex with $name")
        TextButton(onClick = { app.graph.phoneAccess.stop() }) { Text("Stop sharing Codex") }
    }
    val linkRecords by link.records.collectAsState()
    val linkStates by link.states.collectAsState()
    var sharing by remember { mutableStateOf<SharePrompt?>(null) }
    var unpairing by remember { mutableStateOf<PeerControlRecord?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    val scanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val code = result.contents ?: return@rememberLauncherForActivityResult
        val invite = runCatching { DesktopInvite.parse(code) }.getOrNull()
        if (invite == null) {
            error = "Scan a pairing QR from Mike Desktop."
        } else {
            val known = peers.firstOrNull { it.pin == invite.pin }
            when {
                target != null && known?.computerId != null && known.computerId != target ->
                    error = "This desktop is already linked to another computer. Manage that link first."
                else -> selection = SyncSelection(known, code, target ?: known?.computerId)
            }
        }
    }
    fun scan(id: String?) {
        target = id
        error = null
        scanner.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            .setPrompt("Mike Desktop → Settings → Devices → Phone chat sync").setBeepEnabled(false))
    }
    fun change(action: suspend () -> Unit) {
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = "Could not update sync. Check the connection and, for pairing, scan a fresh QR."
            } finally {
                busy = false
            }
        }
    }

    TextButton(onClick = { scan(null) }, enabled = !busy) { Text("Scan desktop QR") }
    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    val standalone = peers.filter { peer -> computers.none { it.id == peer.computerId } }
    @Composable fun controls(peer: DesktopLinkRow, computer: RemoteComputer?) {
        val route = if (peer.viaSsh) "SSH" else "Direct"
        Text("Chat sync · $route · ${peer.status}", style = MaterialTheme.typography.bodyMedium)
        SyncHealthLines(peer.name, peer.health)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Projects and pinned chats", style = MaterialTheme.typography.bodyMedium)
                Text("Show project names, pinned projects and pinned chats from this phone on this desktop. Folder paths stay private.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = peer.shareLibrary, enabled = !busy,
                onCheckedChange = { enabled -> change { sync.setShareLibrary(peer.pin, enabled) } })
        }
        if (peer.shareLibrary && computer == null) {
            Text("Choose a computer in Manage sync to include its saved projects and Codex and Claude chats.",
                style = MaterialTheme.typography.bodySmall)
        }
        if (peer.shareLibrary && computer != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Include this computer’s library", style = MaterialTheme.typography.bodyMedium)
                    Text("Share saved project names and Codex and Claude chat titles from ${computer.label}. Confirm on this phone before importing messages.",
                        style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = peer.shareCatalog, enabled = !busy,
                    onCheckedChange = { enabled -> change { sync.setShareCatalog(peer.pin, enabled) } })
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text("Background sync", style = MaterialTheme.typography.bodyMedium)
                Text("Check for new chats while Mike is closed or the screen is locked. Android may delay updates.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = peer.background, enabled = !busy,
                onCheckedChange = { enabled -> change { sync.setBackground(peer.pin, enabled) } })
        }
        Row {
            TextButton(enabled = !busy, onClick = { selection = SyncSelection(peer, null, computer?.id) }) {
                Text("Manage sync")
            }
            TextButton(enabled = !busy, onClick = { stopping = peer }) { Text("Stop sync") }
        }
        val record = linkRecords.peers.firstOrNull { it.tlsPin == peer.pin && it.confirmed }
        if (record == null) {
            TextButton(enabled = !busy, onClick = { notice = null; sharing = SharePrompt(peer, null) }) {
                Text("Set up live control")
            }
        } else {
            val state = linkStates[record.peerDeviceId]
            ConnectedDeviceCard(
                peer = ConnectedPeerUiState(
                    peerDeviceId = record.peerDeviceId,
                    displayName = record.displayName,
                    route = state?.route ?: if (peer.viaSsh) PeerRouteKind.SSH_TUNNEL else PeerRouteKind.DIRECT,
                    reachable = state?.connected == true,
                    statusLabel = when {
                        !record.liveEnabled -> "Live control off"
                        state == null -> "Opens while Mike is open"
                        else -> state.detail
                    },
                    liveEnabled = record.liveEnabled,
                    sharedByThisDevice = record.grants,
                    usableOnPeer = record.peerGrants,
                ),
                onToggleLive = { on -> link.setLive(record.peerDeviceId, on) },
                onReconnect = { link.reconnect(record.peerDeviceId) },
                onUnpair = { unpairing = record },
                onChangeShares = { sharing = SharePrompt(peer, record) },
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
    for (peer in standalone) {
        if (peer.pin.isEmpty()) {
            Text(peer.status, color = MaterialTheme.colorScheme.error)
        } else {
            OutlinedCard(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                Column(Modifier.padding(14.dp)) {
                    Text(peer.name, style = MaterialTheme.typography.titleMedium)
                    controls(peer, null)
                }
            }
        }
    }
    content({ computer ->
        val linked = peers.firstOrNull { it.computerId == computer.id }
        if (linked != null) {
            controls(linked, computer)
        } else {
            TextButton(enabled = !busy, onClick = { scan(computer.id) }) { Text("Sync chats with Mike Desktop") }
            for (peer in standalone.filter { it.host in computer.hosts }) {
                TextButton(enabled = !busy, onClick = { selection = SyncSelection(peer, null, computer.id) }) {
                    Text("Link existing sync · ${peer.name}")
                }
            }
        }
    }, peers.isNotEmpty())
    selection?.let { request ->
        key(request) {
            SyncOptions(request, computers, peers, onDismiss = { selection = null },
                onScan = { selection = null; scan(it) },
                onConfirm = { computer, tunnel, replace ->
                    selection = null
                    change {
                        if (request.code != null) sync.pair(request.code, computer, tunnel, replace)
                        else sync.configure(checkNotNull(request.peer).pin, computer, tunnel)
                    }
                })
        }
    }
    stopping?.let { peer ->
        val live = linkRecords.peers.any { it.tlsPin == peer.pin && it.confirmed }
        AlertDialog(onDismissRequest = { stopping = null }, title = { Text("Stop syncing with ${peer.name}?") },
            text = {
                Text(
                    "Chat history stays on both devices. SSH projects and connections stay available." +
                        if (live) " Live control with ${peer.name} also stops." else "",
                )
            },
            confirmButton = { TextButton(onClick = {
                stopping = null
                change { link.unpairPin(peer.pin); sync.forget(peer.pin) }
            }) { Text("Stop sync") } },
            dismissButton = { TextButton(onClick = { stopping = null }) { Text("Cancel") } })
    }
    notice?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    sharing?.let { prompt ->
        val existing = prompt.record
        PhoneShareDialog(
            peerName = prompt.peer.name,
            title = if (existing == null) "Set up live control" else "Access for ${existing.displayName}",
            confirmLabel = if (existing == null) "Send request" else "Save",
            initial = existing?.grants.orEmpty(),
            onDismiss = { sharing = null },
            onConfirm = { shares ->
                sharing = null
                if (existing != null) {
                    link.updateShares(existing.peerDeviceId, shares)
                } else {
                    notice = "Confirm on ${prompt.peer.name}. Mike waits up to three minutes."
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            val outcome = link.enroll(prompt.peer.pin, shares)
                            notice = if (outcome.accepted) {
                                "Live control is set up with ${outcome.peer?.displayName ?: prompt.peer.name}."
                            } else {
                                null
                            }
                            if (!outcome.accepted) error = outcome.detail
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            notice = null
                            error = "Could not reach ${prompt.peer.name}. Open Mike Desktop and try again."
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
    }
    unpairing?.let { record ->
        AlertDialog(
            onDismissRequest = { unpairing = null },
            title = { Text("Unpair ${record.displayName}?") },
            text = { Text("Live control and chat sync stop on this phone. Chat history stays on both devices.") },
            confirmButton = {
                TextButton(onClick = {
                    unpairing = null
                    change { link.unpair(record.peerDeviceId) }
                }) { Text("Unpair") }
            },
            dismissButton = { TextButton(onClick = { unpairing = null }) { Text("Cancel") } },
        )
    }
}

/** When sync last worked, what waits, and for a failure what it is and what to do. */
@Composable
internal fun SyncHealthLines(name: String, health: SyncHealth) {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(health) {
        while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(60_000) }
    }
    Text(health.summary(now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    health.problem?.let { problem ->
        val off = problem == SyncProblem.OFFLINE
        Text(problem.what(name), style = MaterialTheme.typography.bodyMedium,
            color = if (off) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 6.dp))
        Text(problem.next(name), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private class SharePrompt(val peer: DesktopLinkRow, val record: PeerControlRecord?)

@Composable
private fun SyncOptions(
    request: SyncSelection,
    computers: List<RemoteComputer>,
    peers: List<DesktopLinkRow>,
    onDismiss: () -> Unit,
    onScan: (String?) -> Unit,
    onConfirm: (RemoteComputer?, Boolean, String?) -> Unit,
) {
    val invite = request.code?.let(DesktopInvite::parse)
    val host = invite?.host ?: checkNotNull(request.peer).host
    val match = computers.singleOrNull { host in it.hosts }
    var selected by remember { mutableStateOf(request.computerId ?: match?.id) }
    val computer = computers.firstOrNull { it.id == selected }
    val old = computer?.let { c -> peers.firstOrNull { it.computerId == c.id && it.pin != request.peer?.pin } }
    val canTunnel = computer?.hostKey != null && host in computer.hosts
    var tunnel by remember(selected) { mutableStateOf(request.peer?.viaSsh == true && canTunnel) }
    val replacing = old != null && invite != null
    val allowed = (selected == null || computer != null) && (old == null || replacing) && (!tunnel || canTunnel)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (replacing) "Replace sync for ${computer?.label}?" else "Desktop chat sync") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(listOfNotNull(request.peer?.name, host).joinToString(" · "))
                if (invite != null) Text("Both devices receive the titles and text of all existing and future chats. You can turn off background sync in Computers.",
                    Modifier.padding(top = 8.dp))
                if (request.computerId == null && computers.isNotEmpty()) {
                    Text("Save under", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                    for (item in computers) {
                        SyncOption("${item.label} · ${item.address}", selected == item.id) { selected = item.id }
                    }
                    SyncOption("Separate desktop", selected == null) { selected = null }
                }
                if (computer != null) {
                    Text("Sync for ${computer.label}", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.titleSmall)
                    if (host !in computer.hosts) {
                        Text("This address differs from the saved SSH addresses. Check that it is the same computer.")
                    }
                    SyncOption("Direct · Wi-Fi or VPN", !tunnel) { tunnel = false }
                    if (canTunnel) SyncOption("Through saved SSH connection", tunnel) { tunnel = true }
                    Text("Project chats still run over SSH.", style = MaterialTheme.typography.bodySmall)
                }
                if (old != null) Text(if (replacing) "This replaces the sync link to ${old.name}. Existing chats stay."
                    else "This computer already has a sync link. Manage it on its card.")
                if (invite == null) {
                    TextButton(onClick = { onScan(selected) }) { Text("Scan a new QR") }
                }
            }
        },
        confirmButton = { TextButton(enabled = allowed, onClick = { onConfirm(computer, tunnel, old?.pin) }) {
            Text(when {
                replacing -> "Replace sync"
                invite != null -> "Pair and sync"
                else -> "Save"
            })
        } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun SyncOption(label: String, selected: Boolean, choose: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected, role = Role.RadioButton, onClick = choose),
        verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick = null)
        Text(label, Modifier.padding(start = 8.dp))
    }
}
