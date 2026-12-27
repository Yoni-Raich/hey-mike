/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.ApprovalCoordinator
import dev.androidagent.core.BoundApproval
import dev.androidagent.core.ControlOverlay
import dev.androidagent.core.DeviceLease
import dev.androidagent.core.DeviceToolGateway
import dev.androidagent.core.GrantDenialReason
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.NodeWireMessage
import dev.androidagent.core.PeerDeviceKind
import dev.androidagent.core.PeerIdentity
import dev.androidagent.core.ToolDefinition
import dev.androidagent.core.ToolResult
import dev.androidagent.remote.ChatLink
import dev.androidagent.remote.DesktopToolEndpoint
import dev.androidagent.remote.LocalNodeStatusSnapshot
import dev.androidagent.remote.NodeLinkClient
import dev.androidagent.remote.NodeLinkServer
import dev.androidagent.remote.NodeMuxSession
import dev.androidagent.remote.PeerGrantStore
import dev.androidagent.remote.PhoneToolEndpoint
import dev.androidagent.remote.RemoteToolGateway
import dev.androidagent.remote.SealedLinkFile
import dev.androidagent.remote.SecretBox
import dev.androidagent.store.JvmSessionStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Commit 6 acceptance tests:
 * Bidirectional remote tools over real TLSv1.3 `mike-node/1`.
 * - PC reads phone battery through the phone's DeviceLease + DeviceToolGateway.
 * - PC screen actions preserve DeviceLease, visible ControlOverlay, target-named approval ("Mobile"),
 *   and re-check grants AFTER approval (denied or mid-approval revoked actions NEVER reach the tool).
 * - Busy phone screen returns TARGET_BUSY without corrupting an active local phone run.
 * - Phone runs an allowed PC project task (with approval naming "Pc"); denied, out-of-scope,
 *   traversal, revoked, or offline requests NEVER reach the executor and NEVER fall back to SSH.
 */
class BidirectionalRemoteToolsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val plainBox = object : SecretBox {
        override fun seal(plain: ByteArray) = plain
        override fun open(sealed: ByteArray) = sealed
    }

    @Test(timeout = 30_000)
    fun toolsWorkInBothDirectionsAndEnforceGrantsApprovalsLeaseAndProjectScope(): Unit = runBlocking {
        val pcId = "pc-${UUID.randomUUID()}"
        val phoneId = "phone-${UUID.randomUUID()}"
        val pcIdentity = PeerIdentity(pcId, "Pc", PeerDeviceKind.DESKTOP, "0.17.0")
        val phoneIdentity = PeerIdentity(phoneId, "Mobile", PeerDeviceKind.PHONE, "0.17.0")
        val allowedProject = tmp.newFolder("allowed-pc-project")
        val secretProject = tmp.newFolder("forbidden-pc-project")

        val pcGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "pc-grants.bin"), plainBox), pcId, maxPeers = 1)
        val phoneGrants = PeerGrantStore(SealedLinkFile(File(tmp.root, "phone-grants.bin"), plainBox), phoneId)

        // Spy phone device gateway + real DeviceLease + spy ControlOverlay.
        val phoneStatusCalls = AtomicInteger(0)
        val phoneScreenCalls = AtomicInteger(0)
        val overlayEvents = CopyOnWriteArrayList<String>()
        val lease = DeviceLease()

        val phoneGateway = object : DeviceToolGateway {
            override val definitions: List<ToolDefinition> = emptyList()
            override fun beginRun(runId: String, workspace: File) = Unit
            override fun revoke() = Unit
            override fun needsControl(name: String): Boolean = name != "device_status"
            override suspend fun invoke(name: String, arguments: JsonObject): ToolResult {
                return when (name) {
                    "device_status" -> {
                        phoneStatusCalls.incrementAndGet()
                        ToolResult("Battery: 87%, charging: false")
                    }
                    else -> {
                        phoneScreenCalls.incrementAndGet()
                        ToolResult("Tapped ${arguments["target"]?.jsonPrimitive?.content}")
                    }
                }
            }
            override suspend fun cancel() = Unit
        }
        val spyOverlay = object : ControlOverlay {
            override suspend fun show(status: String) { overlayEvents += "show:$status" }
            override fun update(status: String) { overlayEvents += "update:$status" }
            override fun hide() { overlayEvents += "hide" }
        }

        val phoneApprovals = ApprovalCoordinator()
        var nextPhoneApproval = CompletableDeferred<BoundApproval>()
        val phoneWorkspace = tmp.newFolder("phone-chat-ws")
        val phoneToolEndpoint = PhoneToolEndpoint(
            localIdentity = { phoneIdentity },
            deviceGateway = phoneGateway,
            deviceLease = lease,
            overlay = spyOverlay,
            grantStore = phoneGrants,
            approvals = phoneApprovals,
            workspaceForChat = { phoneWorkspace },
            onApprovalRequested = { nextPhoneApproval.complete(it) },
            leaseTimeoutMs = 300L,
        )

        // Spy PC task executor + approval coordinator.
        val pcTaskCalls = AtomicInteger(0)
        val pcApprovals = ApprovalCoordinator()
        var nextPcApproval = CompletableDeferred<BoundApproval>()
        val pcToolEndpoint = DesktopToolEndpoint(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            statusProvider = { LocalNodeStatusSnapshot(identity = pcIdentity, activeRuns = 1) },
            taskExecutor = { projectDir, args ->
                pcTaskCalls.incrementAndGet()
                ToolResult("Ran ${args["task"]?.jsonPrimitive?.content} in ${projectDir.name}")
            },
            approvals = pcApprovals,
            onApprovalRequested = { nextPcApproval.complete(it) },
        )

        val pcSessionReady = CompletableDeferred<NodeMuxSession>()
        val nodeServer = NodeLinkServer(
            localIdentity = { pcIdentity },
            grantStore = pcGrants,
            onSessionReady = { pcSessionReady.complete(it) },
            onMessage = { session, env ->
                val msg = env.message
                if (msg is NodeWireMessage.ToolInvoke) {
                    pcToolEndpoint.handleToolInvoke(session, env, msg)
                }
            },
        )
        val pcStore = JvmSessionStore(tmp.newFolder("pc-store"))
        val server = ChatSyncServer(tmp.newFolder("pc-sync"), plainBox, pcStore, port = 0, liveNodeServer = nodeServer)

        try {
            val invite = server.invite("127.0.0.1").split(':')
            val pin = invite[3]
            val port = server.boundPort
            val syncKey = ChatLink.token()
            val phoneToPcToken = ChatLink.token()
            val pcToPhoneToken = ChatLink.token()

            pcGrants.recordSyncOnlyPairing(phoneId, "Mobile", PeerDeviceKind.PHONE, syncKey = syncKey)
            pcGrants.confirmInboundControl(
                phoneId,
                setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.RUN_COMMANDS),
                allowedProjects = setOf(allowedProject.path),
                token = phoneToPcToken,
            )
            pcGrants.bindOutboundControl(phoneId, pcToPhoneToken)

            phoneGrants.recordSyncOnlyPairing(pcId, "Pc", PeerDeviceKind.DESKTOP, tlsPin = pin, syncKey = syncKey)
            phoneGrants.confirmInboundControl(
                pcId,
                setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.SCREEN_CONTROL),
                token = pcToPhoneToken,
            )
            phoneGrants.bindOutboundControl(pcId, phoneToPcToken)

            val phoneSession = NodeLinkClient.connectDirect(
                host = "127.0.0.1",
                port = port,
                pinnedCert = pin,
                localIdentity = phoneIdentity,
                authToken = phoneToPcToken,
                grantStore = phoneGrants,
                onMessage = { session, env ->
                    val msg = env.message
                    if (msg is NodeWireMessage.ToolInvoke) {
                        phoneToolEndpoint.handleToolInvoke(session, env, msg)
                    }
                },
            )
            val pcSession = withTimeout(5_000) { pcSessionReady.await() }

            val pcCallingPhone = RemoteToolGateway(phoneId, "Mobile", { pcSession })
            val phoneCallingPc = RemoteToolGateway(pcId, "Pc", { phoneSession })

            try {
                // ---- Direction 1: PC -> Phone ----

                // 1a. PC reads allowed phone battery status through DeviceLease + DeviceToolGateway.
                val statusRes = pcCallingPhone.invokeRemote("device_status")
                assertTrue(statusRes.ok)
                assertTrue(statusRes.output.contains("87%"))
                assertEquals(1, phoneStatusCalls.get())

                // 1b. Wrong target device ID is rejected directly.
                val wrongTarget = pcCallingPhone.invokeRemote("device_status", targetDeviceIdOverride = "wrong-phone")
                assertFalse(wrongTarget.ok)
                assertEquals(GrantDenialReason.WRONG_TARGET.name, wrongTarget.errorCode)
                assertEquals(1, phoneStatusCalls.get())

                // 1c. PC screen action denied on approval NEVER reaches DeviceToolGateway!
                nextPhoneApproval = CompletableDeferred()
                val deniedJob = async(Dispatchers.IO) {
                    pcCallingPhone.invokeRemote("tap", buildJsonObject { put("target", "Send") })
                }
                val apr1 = withTimeout(5_000) { nextPhoneApproval.await() }
                assertTrue("Approval title must name Mobile", apr1.title.contains("Mobile"))
                phoneApprovals.resolve(apr1.approvalId, "local-phone", false, apr1.chatId, apr1.runId, apr1.actionHash, approved = false)
                val deniedCall = deniedJob.await()
                assertFalse(deniedCall.ok)
                assertEquals("APPROVAL_DENIED", deniedCall.errorCode)
                assertEquals("Denied action must NEVER invoke tool", 0, phoneScreenCalls.get())

                // 1d. Grant revoked MID-APPROVAL NEVER reaches DeviceToolGateway!
                nextPhoneApproval = CompletableDeferred()
                val revokedMidJob = async(Dispatchers.IO) {
                    pcCallingPhone.invokeRemote("tap", buildJsonObject { put("target", "Settings") })
                }
                val apr2 = withTimeout(5_000) { nextPhoneApproval.await() }
                phoneGrants.updateGrants(pcId, setOf(NodeGrant.READ_DEVICE_STATUS)) // Revoke SCREEN_CONTROL mid-approval!
                phoneApprovals.resolve(apr2.approvalId, "local-phone", false, apr2.chatId, apr2.runId, apr2.actionHash, approved = true)
                val revokedMidCall = revokedMidJob.await()
                assertFalse(revokedMidCall.ok)
                assertEquals("Revoked action must NEVER invoke tool", 0, phoneScreenCalls.get())

                // Re-grant SCREEN_CONTROL and approve -> preserves DeviceLease + ControlOverlay!
                phoneGrants.updateGrants(pcId, setOf(NodeGrant.READ_DEVICE_STATUS, NodeGrant.SCREEN_CONTROL))
                nextPhoneApproval = CompletableDeferred()
                val approvedJob = async(Dispatchers.IO) {
                    pcCallingPhone.invokeRemote("tap", buildJsonObject { put("target", "Open") })
                }
                val apr3 = withTimeout(5_000) { nextPhoneApproval.await() }
                phoneApprovals.resolve(apr3.approvalId, "local-phone", false, apr3.chatId, apr3.runId, apr3.actionHash, approved = true)
                val approvedCall = approvedJob.await()
                assertTrue(approvedCall.ok)
                assertTrue(approvedCall.output.contains("Tapped Open"))
                assertEquals(1, phoneScreenCalls.get())
                assertTrue(overlayEvents.any { it.startsWith("show:") })
                assertTrue(overlayEvents.contains("hide"))
                assertEquals("DeviceLease must be released after tool completes", null, lease.holder)

                // 1e. Busy phone screen (local phone chat holds DeviceLease) returns TARGET_BUSY without corrupting local run!
                val localPhoneRunOwner = Any()
                assertTrue(lease.tryAcquire(localPhoneRunOwner))
                try {
                    nextPhoneApproval = CompletableDeferred()
                    val busyJob = async(Dispatchers.IO) {
                        pcCallingPhone.invokeRemote("tap", buildJsonObject { put("target", "Busy") })
                    }
                    val aprBusy = withTimeout(5_000) { nextPhoneApproval.await() }
                    phoneApprovals.resolve(aprBusy.approvalId, "local-phone", false, aprBusy.chatId, aprBusy.runId, aprBusy.actionHash, approved = true)
                    val busyCall = busyJob.await()
                    assertFalse(busyCall.ok)
                    assertEquals("TARGET_BUSY", busyCall.errorCode)
                    assertTrue("Local phone run must still hold DeviceLease intact", lease.isHeldBy(localPhoneRunOwner))
                    assertEquals(1, phoneScreenCalls.get())
                } finally {
                    lease.release(localPhoneRunOwner)
                }

                // ---- Direction 2: Phone -> PC ----

                // 2a. Phone reads PC status.
                val pcStatusRes = phoneCallingPc.invokeRemote("pc_status")
                assertTrue(pcStatusRes.ok)
                assertTrue(pcStatusRes.output.contains("Pc"))

                // 2b. Phone runs an allowed PC project task (with approval naming "Pc").
                nextPcApproval = CompletableDeferred()
                val pcTaskJob = async(Dispatchers.IO) {
                    phoneCallingPc.invokeRemote(
                        toolName = "pc_run_task",
                        arguments = buildJsonObject { put("task", "test-server") },
                        projectPath = allowedProject.path,
                    )
                }
                val pcApr1 = withTimeout(5_000) { nextPcApproval.await() }
                assertTrue("PC approval title must name Pc", pcApr1.title.contains("Pc"))
                pcApprovals.resolve(pcApr1.approvalId, "local-pc", false, pcApr1.chatId, pcApr1.runId, pcApr1.actionHash, approved = true)
                val pcTaskRes = pcTaskJob.await()
                assertTrue(pcTaskRes.ok)
                assertTrue(pcTaskRes.output.contains("test-server"))
                assertEquals(1, pcTaskCalls.get())

                // 2c. Out-of-scope project and path traversal are strictly denied (zero SSH fallback, never reaches executor).
                val outOfScope = phoneCallingPc.invokeRemote(
                    "pc_run_task",
                    buildJsonObject { put("task", "nope") },
                    projectPath = secretProject.path,
                )
                assertFalse(outOfScope.ok)
                assertEquals(GrantDenialReason.PROJECT_NOT_ALLOWED.name, outOfScope.errorCode)

                val traversal = phoneCallingPc.invokeRemote(
                    "pc_run_task",
                    buildJsonObject { put("task", "escape") },
                    projectPath = File(allowedProject, "../forbidden-pc-project").path,
                )
                assertFalse(traversal.ok)
                assertEquals(GrantDenialReason.PROJECT_NOT_ALLOWED.name, traversal.errorCode)
                assertEquals(1, pcTaskCalls.get())

                // 2d. Revoking RUN_COMMANDS on PC blocks immediately (never reaches executor, never falls back to SSH).
                pcGrants.updateGrants(phoneId, setOf(NodeGrant.READ_DEVICE_STATUS))
                val afterPcRevoke = phoneCallingPc.invokeRemote(
                    "pc_run_task",
                    buildJsonObject { put("task", "revoked") },
                    projectPath = allowedProject.path,
                )
                assertFalse(afterPcRevoke.ok)
                assertEquals(GrantDenialReason.MISSING_GRANT.name, afterPcRevoke.errorCode)
                assertEquals(1, pcTaskCalls.get())
            } finally {
                phoneSession.close()
            }

            // 2e. Offline PC returns TARGET_OFFLINE with ZERO SSH fallback.
            val offlineCall = phoneCallingPc.invokeRemote("pc_status")
            assertFalse(offlineCall.ok)
            assertEquals("TARGET_OFFLINE", offlineCall.errorCode)
        } finally {
            server.close()
            nodeServer.close()
            pcToolEndpoint.close()
            phoneToolEndpoint.close()
            pcStore.close()
        }
    }
}
