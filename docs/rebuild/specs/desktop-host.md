# desktop-host

## Purpose

Ship a small Mike app for the user's computer that owns the link to the phone and runs the computer engines locally. It replaces hand-configured SSH as the main computer route for P14 and adds [P23](../05-product-spec.md#p23-desktop-host-for-computers). SSH stays as a fallback route, for example for a headless Ubuntu server without the host. Phone-side code sees the host as one more transport behind the transport registry. Session, run and engine contracts do not change.

The SSH route works, but much of its cost came from the route itself:

- Windows OpenSSH kills relays when the exec channel closes, and its stdin stalls under load.
- A stale relay lease blocked recovery.
- PowerShell 5.1 code pages broke Hebrew JSON.
- Tailscale SSH intercepts port 22.
- Windows Firewall drops LAN port 22 on a Public network.
- An SSH session has no access to the user's desktop, so Desktop handoff needs a scheduled-task workaround.

The retained relay and its five-minute recovery window exist only to work around these limits. (`docs/rebuild/01-history.md:318,403`, `docs/rebuild/02-lessons-from-history.md:111-122`, `remote/src/main/kotlin/dev/androidagent/remote/CodexRelayProcess.kt:19-31`, `remote/src/main/kotlin/dev/androidagent/remote/SshLink.kt:77-112`.)

## Runtime shape

| Platform | Shape |
| --- | --- |
| Windows | A tray app in the signed-in user's session. It starts at login, has no admin rights at run time, and can read the desktop (screenshots, windows, clipboard) when the phone asks and the user has allowed it. |
| Linux | A headless `systemd --user` service. It pairs from the terminal with a printed QR or code. A tray UI on Linux desktops is optional. **Assumption:** the first Linux scope is Ubuntu LTS. |
| Engines | The host starts and supervises Codex app-server, Claude Code and Antigravity in the user's session. A run belongs to the host, not to the phone link. A dropped or sleeping phone never kills a run, and the phone reattaches to the same run with a sequence cursor. |

**Recommendation:** use Kotlin/JVM, with Compose Desktop for the tray and settings window. The phone app can then share `contracts`, the host wire protocol and the engine adapters' protocol code as plain JVM modules, with no Android dependency, and the run/event types stay identical on both ends. The alternative is .NET, which gives a smaller install and native Windows APIs. It was not chosen: it would need a second copy of the protocol, contracts and engine adapters, and a second test suite that has to stay in step. Keep the JVM small with a bundled runtime image (`jlink`). Call the few Windows APIs the host needs (desktop capture, firewall check) through JNA or small helper executables.

## Public API

```kotlin
// Shared plain-JVM module `host-protocol`, used by the phone transport and the host.
sealed interface HostFrame { val seq: Long }

interface HostSession {
    val status: StateFlow<HostLinkStatus>          // Pairing, Connecting, Connected, Away, Revoked
    suspend fun startRun(request: HostRunRequest): Outcome<HostRunRef>
    suspend fun attach(run: HostRunRef, after: Long): Outcome<ProcessLink>
    suspend fun reply(call: HostToolCallId, result: ToolReply): Outcome<Unit>
    suspend fun listProjects(dir: HostDirectoryRef): Outcome<FolderPage>
    suspend fun listNativeChats(project: HostDirectoryRef): Outcome<List<NativeThreadRef>>
    suspend fun openFiles(scope: HostFileScope): Outcome<HostFileLink>
    suspend fun engines(): Outcome<List<HostEngineStatus>>
}

// Phone side: implements the existing ComputerTransport from specs/transports.md.
class DesktopHostTransport(/* pinned keys, routes */) : ComputerTransport
```

`HostRunRequest` carries the frozen turn from the session builder. The host never decides policy. Phone-tool calls, approvals and questions come back to the phone as `HostFrame` requests with stable call IDs. The phone gateway answers them as it does for SSH today.

## Pairing and security

| Step | Rule |
| --- | --- |
| Pair | The host shows a QR code. It holds the host ID, LAN and Tailscale addresses, port, host key fingerprint and a one-time secret that expires after five minutes. The phone scans it, connects, proves the secret and sends its own public key. Both screens show the same short code, and the user confirms on the computer. |
| Keys | Each side pins the other's key. Every connection uses mutual authentication and an encrypted channel (TLS 1.3 with the pinned keys). A changed key blocks the link and needs a new pairing. Nothing is trusted on first use outside pairing. |
| Authority | The phone remains the review point. The host cannot approve its own tool calls, grant phone access or widen the saved computer policy. Phone-side approvals for privileged actions stay on the phone. |
| Revoke | The phone can forget a computer, and the host can remove a phone from its paired list. Both delete the pin, and open links close. The phone's private key is device-bound and never moves to a new phone. |
| Listen | Bind only to private LAN and Tailscale interfaces, never to a public interface by default. Refuse connections from outside those ranges. |

## Network route

Use the LAN first and Tailscale second, with the same pinned key on both, as the SSH route does today. The host uses its own port, so Tailscale SSH interception of port 22 does not apply. The Windows installer adds a firewall rule for Private networks only. The host checks the active network profile. On a Public profile it says so on the computer and on the phone, and offers Tailscale or a switch to Private (`docs/rebuild/02-lessons-from-history.md:122`). Optional LAN discovery uses mDNS. A cloud relay for use outside LAN and Tailscale is deferred. It costs money to run and sends traffic through a third party. It is an open question for the owner.

## States, events and errors

| Input | Behavior |
| --- | --- |
| Phone link drops during a run | The run continues on the host. Output is kept in a bounded per-run log with sequence numbers. On reconnect the phone attaches after its last cursor and sees each event once. |
| Engine asks for a phone tool, approval or question while the phone is away | The call waits with its stable ID. The host never answers it. If the wait passes the tool's own budget (for example the eight-minute `ask_user` limit), the engine gets a typed "phone unavailable" reply. A write whose dispatch the phone cannot confirm reports unknown. |
| Stop from the phone | The phone fences new calls first, then sends Stop. The host interrupts the engine and reports the terminal state. If the link is down, the phone shows Stopping until the host confirms. |
| Engine missing or signed out | Report per engine. Install or update after the user agrees on the phone. Sign-in can open the browser on the computer, since the host runs in the desktop session, or use the device-code flow on the phone. |
| Files and projects | List drives and folders, create a project and list native Codex and Claude chats. Copy files with hash checks and atomic publish over the host's own channel instead of SFTP. Cancelling a transfer never touches a live run. |
| Desktop actions | Open the native app on the desktop directly. Screenshots, window lists and the clipboard are host tools, off by default per computer. Each use passes the phone gateway and its review policy. |
| Host update | A signed update applies when no run is active, or after the user agrees. Runs in progress are never killed by an update. |

## Mapping from the SSH computer features

| Current SSH feature (P14) | With the desktop host |
| --- | --- |
| Saved host, LAN/VPN addresses, default | Same `ComputerId` and record. The route kind is `desktop-host`. |
| Pinned SSH host key, sign-in gate and backoff | Pinned pairing keys, one link owner per computer, the same jittered backoff for unreachable routes. |
| Retained Windows relay and five-minute window | Host-owned runs with no fixed window. Unknown is still reported when the host itself restarted mid-run. |
| Owner markers and process start time checks | The host's own run table. External writers (Codex Desktop, Claude terminal) are still respected. |
| Versioned PowerShell and POSIX helper scripts | Native host code. No remote scripts are staged. |
| Desktop handoff via a scheduled task | A direct launch in the user session. |
| SFTP transfers and dev-only delta | The host file channel, with the same verified publish and the dev-only delta option. |

Saved SSH computers keep working with no change. Their computer screen offers "Install the desktop host". Pairing a saved computer keeps its ID, projects and chat bindings and adds the host route. SSH stays available as that computer's fallback. A run never moves between routes. A new run uses the route the user picked, and the UI labels it.

## Threading and persistence

Run the phone link, each engine process and each file transfer on their own coroutines, with ordered writers per link. Keep pairing keys in the OS key store: Windows DPAPI for the current user, or a file readable only by the user on Linux. Keep the paired phone list and per-run event logs under the user's app data folder, with size limits. Logs contain normalized events, not credentials.

## Screens

The Windows host has a tray icon and one settings window. The Linux service shows the same content as terminal output. Every screen follows the phone app's visual direction, Hebrew and English, light and dark.

| Screen | Content |
| --- | --- |
| Tray menu | Status line (Connected to a phone, Waiting, Public network warning, Update ready), active run count, Pair a phone, Open Mike host, Pause host, Quit. |
| Welcome | First start: what the host does, where it listens, and Pair a phone. |
| Pair a phone | QR code with an expiry timer, then the short code to compare with the phone, and Confirm or Cancel. Expired and reused codes show their own message. |
| Overview | This computer's name, routes (LAN, Tailscale) and network profile, paired phones, active runs and engine readiness at a glance. |
| Phones | Each paired phone with last seen, route and Revoke. A changed phone key shows a blocked state with Pair again. |
| Engines | Codex, Claude Code and Antigravity: installed version, sign-in, readiness, Install or Update, and the log of the last install. |
| Runs | Active and recent runs with chat, engine, project, phone state (attached or away), live waits for the phone and Stop. The host shows waits but never answers them. |
| Projects | Folders the phone may use, with Add and Remove. |
| Desktop tools | Per-phone switches for screenshots, window list and clipboard, all off by default. |
| Network | Listening interfaces, firewall rule state, the Public network warning and how to fix it. |
| Updates and about | Host version, update channel, Update when no run is active, logs and diagnostics export with secrets removed. |

## Features, constraints and unit tests

Serves P23 and the P14 computer flows. It also serves P02 (engine install and update on the computer), P05 (route choice), P07 (Stop and reconnect), P08 (computer child tasks) and P16 (files). Apply [07 desktop host](../07-constraints.md#desktop-host) and [07 computers over SSH](../07-constraints.md#computers-over-ssh) where the rules are shared.

| Unit test | Expected result |
| --- | --- |
| Pair with a valid, expired and reused QR secret, then with a changed host key | Only the valid secret pairs, and the user confirms the code. Expired or reused secrets fail. A changed key blocks the link. |
| Drop the link mid-stream, reconnect with an old cursor, then twice in a row | Each event is delivered once and in order. The run never restarts. |
| Engine asks for approval while the phone is away; phone returns after and before the budget | The host never answers. A late phone gets the live call. After the budget the engine gets "phone unavailable". |
| Stop while the link is down, then reconnect | The phone shows Stopping, and the host interrupts on reconnect or on its own Stop timeout. No new tool call is admitted. |
| Bind on a machine with LAN, Tailscale and a public interface, and with a Public Windows profile | Listens only on private ranges, and the Public profile shows a warning. |
| Revoke from either side during a run | The link closes. The run is stopped or left for the owner to inspect, and no further phone tool call is accepted. |
| Upgrade a saved SSH computer by pairing | Same `ComputerId`, projects and chat bindings. SSH is still listed as the fallback. |
