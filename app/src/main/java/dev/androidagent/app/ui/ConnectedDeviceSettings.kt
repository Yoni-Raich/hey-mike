/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.PeerRouteKind
import dev.androidagent.remote.NodeGrantText

/** UI model for one paired computer's live control status and directional grants on Android. */
data class ConnectedPeerUiState(
    val peerDeviceId: String,
    val displayName: String,
    val route: PeerRouteKind,
    val reachable: Boolean,
    val statusLabel: String,
    val liveEnabled: Boolean,
    /** Grants this phone shares with the paired computer ("What this device shares"). */
    val sharedByThisDevice: Set<NodeGrant> = emptySet(),
    /** Grants the paired computer shares with this phone ("What I can use on Pc"). */
    val usableOnPeer: Set<NodeGrant> = emptySet(),
    val activeRemoteWork: List<String> = emptyList(),
)

/**
 * Paired device settings panel rendered inside Settings -> Computers on Android.
 * Kept strictly in Settings on unpaired devices; never adds connection warnings to local chats.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectedDeviceCard(
    peer: ConnectedPeerUiState,
    onToggleLive: (Boolean) -> Unit,
    onReconnect: () -> Unit,
    onUnpair: () -> Unit,
    onChangeShares: (() -> Unit)? = null,
    onStopRemoteWork: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val routeText = when (peer.route) {
        PeerRouteKind.DIRECT -> "Direct"
        PeerRouteKind.SSH_TUNNEL -> "SSH"
        PeerRouteKind.UNKNOWN -> "Unknown"
    }
    OutlinedCard(modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(peer.displayName, style = MaterialTheme.typography.titleMedium)
            Text(
                "Route: $routeText · ${peer.statusLabel}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Live control", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Turn off to close live channels while keeping local chats, history sync and SSH.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = peer.liveEnabled, onCheckedChange = onToggleLive)
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "What this device shares",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (peer.sharedByThisDevice.isEmpty()) "History sync only" else formatGrants(peer.sharedByThisDevice),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "What I can use on ${peer.displayName}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (peer.usableOnPeer.isEmpty()) "None granted" else formatGrants(peer.usableOnPeer),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            if (peer.activeRemoteWork.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        "Active remote work",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    peer.activeRemoteWork.forEach { line ->
                        Text(line, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (peer.activeRemoteWork.isNotEmpty() && onStopRemoteWork != null) {
                    OutlinedButton(onClick = onStopRemoteWork) { Text("Stop remote work") }
                }
                if (onChangeShares != null) TextButton(onClick = onChangeShares) { Text("Change access") }
                TextButton(onClick = onReconnect) { Text("Reconnect") }
                TextButton(onClick = onUnpair) { Text("Unpair") }
            }
        }
    }
}

internal fun formatGrants(grants: Set<NodeGrant>): String = NodeGrantText.join(grants)

/**
 * What this phone can share with its computer today. Only status is served by the phone's link so far; live
 * chats, runs, approvals and screen control join in the change that connects them, never ticked in advance.
 */
internal val phoneShareChoices: List<NodeGrant> = listOf(
    NodeGrant.READ_DEVICE_STATUS,
)

/**
 * The person on this phone picks what [peerName] may use here. Nothing is selected by default; screen control
 * still asks on this phone before each action.
 */
@Composable
internal fun PhoneShareDialog(
    peerName: String,
    title: String,
    confirmLabel: String,
    initial: Set<NodeGrant>,
    onConfirm: (Set<NodeGrant>) -> Unit,
    onDismiss: () -> Unit,
) {
    var chosen by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Choose what $peerName may use on this phone. $peerName then decides what this phone may use there. " +
                        "More options appear here as Mike adds them.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                for (grant in phoneShareChoices) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .toggleable(
                                value = grant in chosen,
                                role = Role.Checkbox,
                                onValueChange = { on -> chosen = if (on) chosen + grant else chosen - grant },
                            )
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked = grant in chosen, onCheckedChange = null)
                        Text(NodeGrantText.describe(grant), Modifier.padding(start = 8.dp), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(chosen) }) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
