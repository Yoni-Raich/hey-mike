# :panels

Own a single validated schema, panel lifetime and state, trusted action identities, and a shared render model for chat, floating panels, notifications and widgets. Depend on `:contracts` only. The app binds rendering, timers/alarms, settings controls, secure storage and platform action entry points. Tool calls use `:tool-gateway`. Current code has shared schema and state types, but surfaces still recreate action labels and availability. (`core/src/main/kotlin/dev/androidagent/core/AgentPanel.kt:55-130,338-361`, `core/src/main/kotlin/dev/androidagent/core/PanelFace.kt:28-70`, `docs/rebuild/04-problems.md:43-44`.)

## Public API

```kotlin
enum class PanelPhase { FORM, REVIEW, ACTIVE, BLOCKED, EXPIRED, RETIRED }
data class PanelActionRef(val panelId: PanelId, val revision: Long, val actionId: ActionId)
data class PanelView(
    val id: PanelId,
    val revision: Long,
    val phase: PanelPhase,
    val placement: PanelPlacement,
    val content: List<PanelRow>,
    val actions: List<PanelActionView>,
    val problem: AppFailure?,
)

interface PanelFeature {
    val views: StateFlow<Map<PanelId, PanelView>>
    val tools: List<ToolContribution>
    suspend fun submit(wait: WaitId, intent: FormUserIntent): Outcome<PanelReceipt>
    suspend fun review(intent: SavedPanelReview): Outcome<PanelReceipt>
    suspend fun act(ref: PanelActionRef, input: PanelUserInput): Outcome<PanelReceipt>
    suspend fun advanceTime(now: Instant): Outcome<PanelSchedule>
}
```

Forms accept submitted values, typed replacement, dismiss or close. The caller submits to the common wait broker by `WaitId` through this feature's validated form binding. Saved review covers approve/decline, approve change/keep, show, remove and remove-all confirmation. `PanelUserInput` is a verified UI event and may supply a bounded slider value or inline text allowed by the saved definition. Device actions and live reads use catalog descriptors and gateway dispatch. The user only authorizes the resolved action and approved panel revision. Use the gateway detached scope for approved device actions and live reads without a current chat run. An Ask Mike button submits an ordinary chat turn. (`core/src/main/kotlin/dev/androidagent/core/AgentPanel.kt:291-361`, `core/src/main/kotlin/dev/androidagent/core/SavedPanels.kt:304-405,423-526,753-805`.)

## Schema and states

| Input or event | Result |
| --- | --- |
| Create chat panel | Validate text/status, typed and masked fields, choice, toggle, settings live control, slider and buttons. Show inline action results. Await the form outcome through the common broker. Close with typed stop/cancel/expiry when the run or tool wait ends, and keep a read-only receipt if useful. |
| Propose detached, saved or changed panel | Check allowed surface and turn/timed/pinned lifetime, state, limits and action capabilities. Preview content, changes, lifetime and grants. Keep current approved version while requiring review for new or expanded scope. A revoked or stale review cannot activate the proposal. |
| User executes action | Resolve the saved revision and action ID again. Apply a local operation to the panel only, or perform an allowed device call, Ask Mike turn, safe destination or bounded action group. Route nested effects through normal policy and stop at first failure. Report missing permission with a direct repair action. |
| Slider or live binding | Validate fixed operation shape and resolve bounded value. Commit on release. Default to zero decimals for whole steps. Use explicit precision for new fractional steps and retain the old saved panel's inferred precision. (`core/src/main/kotlin/dev/androidagent/core/AgentPanel.kt:722-734`.) Recheck read grant each time a visible, due binding refreshes. |
| Timer, reset or countdown due | Apply a pure state update for checklist/counter/timer/countdown/progress/note. Maintain one next due wake-up per feature. Durably claim the occurrence before an alert. Ticks can update display without repeated notifications. |
| Removal, expiry, grant loss or screen conflicts | Revoke old action IDs and clear waits/jobs. Hide conflicting floating content before screen control. Use a retired widget placeholder on deletion until the launcher removes the widget. No duplicate widget pin. |

Current panel behavior is in `docs/ARCHITECTURE.md:136-667`, `core/src/main/kotlin/dev/androidagent/core/SavedPanels.kt:304-401,507-563,753-805`, `core/src/main/kotlin/dev/androidagent/core/PanelPlacement.kt:94-217`, `core/src/main/kotlin/dev/androidagent/core/AgentPanel.kt:722-734` and `app/src/main/java/dev/androidagent/app/panels/SavedPanelWidget.kt:71-124,137-170`.

A blocking form is the live gate only when no approval or question is waiting in its run. A form on a stopped or ended run keeps its content but cannot answer. Saved panels and widgets keep their own lifetime and grant rules. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:587-639`.)

## Threading, errors and data

- Serialize changes by panel and revision. Persist state changes and due receipts before publish. Release locks for user review, Android calls and app callbacks. Re-check revision/grant after resume. Use a fakeable clock for TTL, resets, timers and read cadence. App bindings do window work on Main and defer RemoteViews and bitmap preparation. Diff the render model by stable IDs. (`core/src/main/kotlin/dev/androidagent/core/SavedPanels.kt:224-295,507-563`, `app/src/main/java/dev/androidagent/app/panels/SavedPanelSurfaces.kt:100-164,191-216`, `app/src/main/java/dev/androidagent/app/panels/SavedPanelWidget.kt:124-170`.)
- Persist sealed saved specs, approved action scopes, allowlists, revision and bounded state. Bind/recheck widget IDs by approved panel. Invalid, replayed, revoked or expired authority cannot revive an action. Treat displayed state and model strings as quoted data. Keep secret form values out of app receipts, visible chat history and diagnostics. Native add-computer credentials stay inside the app's computer setup port. Disclose the engine transcript risk before a user sends a secret field to a model. (`app/src/main/java/dev/androidagent/app/panels/KeystoreSavedPanelVault.kt:56-103`, `docs/ARCHITECTURE.md:147-162`, `core/src/main/kotlin/dev/androidagent/core/PanelState.kt:770-810`, `docs/rebuild/07-constraints.md:63-72`.)
- Use opaque, verified IDs for Android intents. A stale revision or forged ID cannot select a different action. Only a genuine surface event may supply data allowed by the saved schema. Distinguish invalid definition/field, expired or stopped form, blocked surface or permission, changed grant/revision and unknown effect. Render one `PanelView` on all surfaces with the native control subset each supports. (`app/src/main/java/dev/androidagent/app/panels/SavedPanelSurfaces.kt:445-507,539-611`, `docs/rebuild/07-constraints.md:34,63-72,120-130`.)

## Product and constraints

Serves P19 panels, P12 waits and approvals, P01 setup controls, and allowed P11 actions. Apply 07 protected grants and same-UID proof, intent provenance, scoped writes, signed state replay defense, widget lifecycle, overlay/notification limits, bidi and accessible controls. Pending chat forms remain readable if shown in history. Lock-screen notifications expose only approved, minimal content and route sensitive actions to review. (`docs/rebuild/05-product-spec.md:111-117,183-189`, `docs/rebuild/06-settings-and-ux.md:87-103,136-153`, `docs/rebuild/07-constraints.md:29-35,55-72,120-130`.)

## Unit tests

| Given | Expect | Current test to port or extend |
| --- | --- | --- |
| One spec across four surfaces, invalid detached action, user input out of bounds | Same actions and status with supported surface limits. Refuse unsupported combinations before publish. | `core/src/test/kotlin/dev/androidagent/core/PanelPlacementTest.kt:58-157`, `core/src/test/kotlin/dev/androidagent/core/PanelStateTest.kt:68-183` |
| Foreground/reopened form, background reply, timeout and Stop racing with submit | Values resolve once against the right wait. Late submit has no effect and retained receipt is read-only. | `app/src/test/java/dev/androidagent/app/ui/ExpiredPanelNoteTest.kt:13-34`, `docs/ARCHITECTURE.md:164-207` |
| Saved revision changed, grant revoked, tampered record and restored older authentic record | Keep approved version pending review. Recheck action and grant on tap; reject tamper/replay; never revive removed panel. | `core/src/test/kotlin/dev/androidagent/core/PanelHostTest.kt:180-237`, `core/src/test/kotlin/dev/androidagent/core/PanelAppsHostTest.kt:279-359` |
| Checklist, counter, slider, timer, reset, restart, widget repin/remove | Restore bounded state. Timer/reset alerts once, slider precision is stable, a duplicate pin refuses, deleted widget retires. | `core/src/test/kotlin/dev/androidagent/core/PanelStateTest.kt:193-271,435-478`, `core/src/test/kotlin/dev/androidagent/core/PanelAppsHostTest.kt:123-147,371-389`, `app/src/test/java/dev/androidagent/app/panels/SavedPanelWidgetPinTest.kt:11-23` |
| Tap on Ask Mike, device action or multi-step button after the source turn ends | One due dispatch, normal policy checks each step, Ask never overtakes a current turn, failures retain completed effects. | `core/src/test/kotlin/dev/androidagent/core/PanelAppsHostTest.kt:158-222,416-552` |
| Show a blocking form behind an approval, answer a stale form and stop its source | Input opens only when the form is live. The stale or stopped form cannot answer. Saved panel actions are unchanged. |

## Corrections

- Preserved saved slider precision while specifying validation for new fractional controls.
