# :device

Own Android capability checks, self-ADB and device operation backends. Depend on `:contracts` only. The app binds Android services and the gateway receives this module's tool contributions. Model, voice, rules and panels use the same operation definitions. Keep screen policy, approvals and lease ownership in `:tool-gateway`. The existing design already prefers capability APIs and has typed observation and intent boundaries. It currently has backend-specific routing and send checks. (`docs/ARCHITECTURE.md:1904-2054,2384-2424`, `docs/rebuild/04-problems.md:51-53`.)

There is no new device action, Android grant or backend for memory. The `user_memory` tool belongs to the shared gateway.

## Public API

```kotlin
enum class ScreenAccess { OFF, ENABLED_UNBOUND, BOUND }
enum class AdbPhase {
    DISCONNECTED, DISCOVERING, PAIRING, CONNECTING, CONNECTED, REJECTED, FAILED
}
data class DeviceReadiness(
    val screen: ScreenAccess,
    val adb: AdbPhase,
    val overlayGranted: Boolean,
    val capabilityGrants: Map<DeviceCapability, GrantState>,
    val repair: List<DeviceRepair>,
)
data class NodeRef(val observationId: ObservationId, val nodeId: NodeId)

interface DeviceFeature {
    val readiness: StateFlow<DeviceReadiness>
    val tools: List<ToolContribution>
    suspend fun setup(intent: DeviceSetupIntent): Outcome<DeviceReadiness>
}

// Internal to the module. A handler reaches it through a live ToolContext.
internal interface ScreenBackend {
    suspend fun observe(query: ObservationQuery): Outcome<ScreenObservation>
    suspend fun apply(action: ScreenAction): Outcome<ScreenReceipt>
}
```

`DeviceSetupIntent` is a verified UI action for grant help, discover, guided or manual pair, select endpoint, connect, reconnect, disconnect or Forget. Guided capture requires bound Accessibility and overlay access, and passes the short-lived code only to the connection owner. `ScreenAction` covers coordinate and node input, text, key, scroll and bounded wait. `ScreenReceipt` distinguishes observed, changed, unverified and uncertain. The model-facing schema stays at the edge. (`adb/src/main/kotlin/dev/androidagent/adb/AndroidAdbTransport.kt:139-166,189-289,577-622`, `a11y/src/main/java/dev/androidagent/a11y/A11yDeviceTools.kt:506-679`, `docs/rebuild/05-product-spec.md:13-18,91-95`.)

## Flow and ownership

| Input or event | Result |
| --- | --- |
| App startup, permission result, service bind/unbind, route change | Recompute live readiness. Enabled but unbound gets a help path for restricted settings or a failed bind. A saved ADB port alone gives no Connected state. |
| Discover or reconnect | Probe a working connection before discovery, preserve it during discovery, use only self-loopback, report rejected identity and offer a new pair. If the user requests the authorized Wireless Debugging switch, recheck its grant first. |
| Open an app or setup destination | Choose a resolved launch intent or fallback, with bounded foreground verification when observable. If the Wireless Debugging destination is missing, try Developer Options or Settings. Use one readiness binding for the Settings registry, onboarding and allowed panel controls. |
| Observe, capture or target an element | Use one observation shape with package/window, hash, page cursor and scoped node handles. Require current observation plus node ID. Exclude Mike's windows, password fields and overlay bounds. Prefer an addressable node and its clickable ancestor. |
| Screen input or arbitrary shell | Request the gateway's visible-control admission before dispatch. Screen reads take the turn lease without glow. If a browser panel or floating surface conflicts, await its removal. Shell uses live self-ADB, a bounded timeout and redacted response. Refuse direct UI dump. |
| First backend refuses | Try a supported fallback only with a receipt proving input did not reach the platform. Safe intent or native dispatch works without screen access when supported. After possible dispatch, return the receipt and ask for verification. |
| Sensitive target or destructive change | Ask through `ToolContext` with a preview bound to the resolved target, user/profile and arguments. Re-resolve after approval. If sensitive input cannot be verified, use a safe draft or ask the user to act. |
| Stop, cancellation or timeout | Cancel pending operations, close active channels and release temporary resources. Report a completed mutation or uncertainty separately from cancellation. No automatic replay. |

Current paths are in `a11y/src/main/java/dev/androidagent/a11y/A11yAvailability.kt:29-62`, `a11y/src/main/java/dev/androidagent/a11y/A11yDeviceTools.kt:374-384,506-679,713-735,802-821`, `adb/src/main/kotlin/dev/androidagent/adb/AndroidAdbTransport.kt:96-109,313-334,405-493,516-577` and `device-tools/src/main/kotlin/dev/androidagent/devicetools/AndroidDeviceTools.kt:248-294,511-520,714-729`.

## Capability groups

| Group | Supported operations and checks |
| --- | --- |
| Contacts and calendar | Permission status, read/search/list/get, contact or event draft/create, calendar list and approved event delete. Verify scope and inputs. |
| Communications | Draft SMS/email, dial, approved SMS/call, eligible notification list/actions and allowed SMS/call log reads. Use opaque current notification/action keys and the active profile. |
| Apps and settings | Discover, inspect and launch apps, resolve structured intents, request supported permissions and open matching special access. Guard schemes, actions and extras. Use the current system settings and special-access key sets as parity inputs (`device-tools/src/main/kotlin/dev/androidagent/devicetools/CapabilityPolicy.kt:260-282`). |
| Controls | Status, torch, audio/ringer/DND, brightness/timeout/rotation, clipboard, location, media state/controls, usage and allowlisted settings reads/writes. Verify read-back when available. |
| Files and media | Permission status, media list/search/info/open/share, scoped workspace text and SAF folder list/import/export. Use the app's injected file port. The visible `install_apk` operation uses a validated staged local APK and live self-ADB. Honor the OS installer policy and replace flag. It is separate from transfer and from the app update UI. (`device-tools/src/main/kotlin/dev/androidagent/devicetools/AndroidDeviceTools.kt:731-747,1030-1036`, `adb/src/main/kotlin/dev/androidagent/adb/AndroidAdbTransport.kt:636-642`.) |

Current catalog and rules are in `device-tools/src/main/kotlin/dev/androidagent/devicetools/AndroidCapabilityTools.kt:181-300,307-371`, `device-tools/src/main/kotlin/dev/androidagent/devicetools/CapabilityPolicy.kt:66-188,227-260`, `device-tools/src/main/kotlin/dev/androidagent/devicetools/SystemControls.kt:52-83,172-236` and `device-tools/src/main/kotlin/dev/androidagent/devicetools/AndroidFolders.kt:38-77,155-172`.

## Threading, errors and data

- Serialize pairing/connection changes with operation generation checks. Bind accessibility window calls, overlay bounds and activity requests to Main. Move blocking ADB, resolver, providers and files to IO. Use a cancellation-safe finally block to remove UI-dump files, restore rotation and temporary IME, and close screenshot buffers. (`adb/src/main/kotlin/dev/androidagent/adb/AndroidAdbTransport.kt:644-701`, `device-tools/src/main/kotlin/dev/androidagent/devicetools/AndroidDeviceTools.kt:248-294,574-640`, `a11y/src/main/java/dev/androidagent/a11y/Screenshotter.kt:140-148,180-204,249-253`.)
- Distinguish missing permission, service unavailable, restricted help, invalid argument, stale node, covered target, policy denial, pairing rejected, timed out, unverified and outcome unknown. Return a typed repair action for user-resolvable failures. Report Android/OEM install denials without retry loops or bypass. (`AGENTS.md:23-29`, `a11y/src/main/java/dev/androidagent/a11y/A11yDeviceTools.kt:662-706`, `device-tools/src/test/kotlin/dev/androidagent/devicetools/CapabilityToolsTest.kt:92-201`.)
- Keep the pairing identity and known port in protected app-private storage, with explicit Forget. Persist OS-backed folder grants by URI and check liveness before use. Keep screen handles, pairing code, overlays and live connections in memory. Do not save raw screenshots, trees or personal fields in diagnostic logs. (`adb/src/main/kotlin/dev/androidagent/adb/AndroidAdbTransport.kt:493-502,592-621,705-748`, `device-tools/src/main/kotlin/dev/androidagent/devicetools/AndroidFolders.kt:38-77`, `docs/PERMISSIONS_AND_PRIVACY.md:69-95`.)

## Product and constraints

Serves P01 device setup, P09 screen control, P10 self-ADB, P11 native operations, P12 sensitive prompts, and Android file grants and APK install in P16. Apply 07 rules for profile isolation, resolved intents and active-profile launch, overlay above Settings, live ADB, OEM restrictions, prompt and screen safety, Unicode, atomic file access and physical-only Accessibility evidence. Use `NEW_TASK` plus `CLEAR_TASK` for the explicit structured-intent path that needs fresh extras. In the Unicode IME path, validate the package-scoped input and probe actions and require the platform sender permission (`app/src/main/java/dev/androidagent/app/ime/AgentInputMethodService.kt:55-67,127-138,157-158`). For screen capture use Android 14+ target-window capture when available and hide/restore overlays for display fallback. (`docs/rebuild/05-product-spec.md:13-18,83-117,157-163`, `docs/rebuild/07-constraints.md:19-53,55-72,120-130`, `41243c9c`, `3b7dc829`.)

## Unit tests

| Given | Expect | Current test to port or extend |
| --- | --- | --- |
| Enabled but unbound service, revoked overlay or dead ADB | Readiness reports the failed capability, safe work remains available, and a screen write refuses before input when visible control is absent. | `device-tools/src/test/kotlin/dev/androidagent/devicetools/CapabilityToolsTest.kt:44-68` |
| Real pairing dialog, malformed/out-of-range values, Wi-Fi return, stale result after Forget | Read values only from the intended Settings dialog, preserve the working endpoint, reject stale completions, clear identity. | `a11y/src/test/java/dev/androidagent/a11y/PairingScanTest.kt:50-104`, `adb/src/test/kotlin/dev/androidagent/adb/AdbReconnectPolicyTest.kt:35-64` |
| Filtered/paged observation, clickable parent, old observation, password field or unchanged hint | Stable ordering and reference validation, proper target, masked data and truthful text verification. | `a11y/src/test/java/dev/androidagent/a11y/NodeTraversalTest.kt:59-116,212-247`, `a11y/src/test/java/dev/androidagent/a11y/TextValueVerificationTest.kt:29-61` |
| Same sensitive operation from both backends, changed target while waiting and Stop after dispatch | Same approval requirement, no stale action, no fallback after possible input, no late dispatch after Stop. | `a11y/src/test/java/dev/androidagent/a11y/SendGuardTest.kt:64-94`, `device-tools/src/test/kotlin/dev/androidagent/devicetools/DeepControlTest.kt:132-181` |
| Scoped intent, denied permission, unsupported key, staged APK and revoked folder grant | Typed refusal before mutations, safe resolved drafts, grant-specific repair, no folder escape or accidental overwrite. | `device-tools/src/test/kotlin/dev/androidagent/devicetools/CapabilityToolsTest.kt:173-219,245-404`, `device-tools/src/test/kotlin/dev/androidagent/devicetools/FolderAccessTest.kt:75-112` |
| Cancellation during dump, Unicode entry, screenshot or shell | Restore rotation, IME and overlay. Release the buffer and channel. Bound and redact output. Check the actual service and OEM behavior on ARM64. | `device-tools/src/test/kotlin/dev/androidagent/devicetools/AndroidDeviceToolsTest.kt:51-86,123-145,178-242`, `AGENTS.md:20-29` |

## Corrections

- Preserved the Settings keys, protected IME probe, and separate self-ADB APK install path.
