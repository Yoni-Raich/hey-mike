# app

## Purpose

Package the independent app and compose the module implementations. Own Android lifecycle, consent, navigation, activity/service/receiver registration, permissions handover, and hosts for overlays, notifications, widgets and assistant. This is the only module that depends on feature implementations. Keep wiring in one binding file per feature, with global assembly limited to registration and lifecycle. (`app/src/main/java/dev/androidagent/app/AgentApplication.kt:68-134,238-296`, `app/src/main/AndroidManifest.xml:69-177`, [04](../04-problems.md).)

## Public API

```kotlin
data class AppSurfaceAction(
    val source: AndroidSurface,
    val id: SurfaceActionId,
    val revision: Long
)

interface AppEntry {
    suspend fun open(request: VerifiedEntry): Outcome<RouteRef>
    suspend fun dispatch(action: AppSurfaceAction): Outcome<Unit>
    fun stopAll(source: TrustedStopSource): StopTicket
}

interface ConsentController {
    val status: StateFlow<ConsentStatus>
    suspend fun accept(record: ReviewedConsent): Outcome<Unit>
    suspend fun withdraw(request: TrustedConsentAction): Outcome<Unit>
}

interface RunSurfaceHost {
    fun render(projection: RunSurfaceProjection)
    suspend fun showControl(request: LiveControlRequest): Outcome<VisibleControl>
    suspend fun restorePreviousTask()
}
```

Use immutable scoped actions with opaque IDs, checked against latest records. Protect exported entry points by required platform permission, verified caller or trusted system callback. Treat shared content as input and route through attachment/file validation before preview. A public intent can open a safe surface or stage a draft. Use an app-issued, expiring continuation ID for internal voice and rule commands and bind it to the scope before dispatch. Check permission or system provenance again at the host. See the current routes in [03](../03-inventory.md#intent-action-audit). (`app/src/main/AndroidManifest.xml:79-173`, [07](../07-constraints.md).)

Bind one [memory profile](storage.md), pass its quoted context to the engine and Voice adapters, and register `user_memory` through the tool gateway. Register the Memory destination and bind its owner actions and consolidation keeper. Reuse foreground-service, boot and exact-alarm access. (`app/src/main/java/dev/androidagent/app/AgentApplication.kt:102-111,134-137,154-160,215-231,529-535,590-598`, `app/src/main/java/dev/androidagent/app/ui/AgentSettings.kt:331-339,549`, `app/src/main/AndroidManifest.xml:11-13,128-138`, `automations/src/main/AndroidManifest.xml:10-12`.)

## States and events

| Entry or lifecycle | Host behavior |
| --- | --- |
| Setup and user consent | Record accepted version/time after the three confirmations. Offer runtime, sign-in, screen bind, Floating Stop, notifications and ADB readiness from feature states. Share setup/repair destinations. On withdrawal fence all work, disarm or hold opted-in work per policy, sign out active phone accounts and return to consent. |
| App update | Pick the feed for this app's package and release track. Show runtime's candidate status and launch the Android installer on user intent after runtime verifies the candidate. |
| Activity, tile, share or assistant | Resolve stable-ID route and scope. Assistant uses separate transparent task and independent Android gates for bounded screen text and a screenshot on typed Send. Apply the chat-choice and scoped image rules in P13. Check consent before allowing submission. Restore the previous task on dismissal where applicable. |
| Active chat or voice | Use the applicable foreground service and channel. Track active work and eligible Android start sources. Only start mic under a permitted voice session. Stop/update service when activity changes and release bounded wake resources on failure, Stop or task removal. |
| Floating card and overlay | Prefer bound Accessibility overlay over Settings with permitted system fallback. Await visible surface and dismiss conflicting panels for screen work. Rebuild on config changes. Use the live interaction for review actions. Aggregate actions say Stop all. Chat Stop names the current chat scope. |
| Notifications | One active row per chat and separately keyed review actions. Derive approval, question and form notices from the live interaction and remove notices when it closes. Show finished notifications per product policy. Use silent approval/question/panel defaults, version and prune channel IDs. A short action opens trusted review when it cannot convey the required detail. |
| Widgets and saved panel hosts | Use shared rendered panel/usage state. Show banked reset counts on the saved Codex and computer Antigravity rows, including in each spoken summary. Track saved-panel widget IDs and prevent duplicate pins. A deleted panel leaves a retired placeholder. |
| Alarm or recovery receiver | Validate cause and due slot, pass the wake to its owner. Recompute at boot/update/clock/timezone and grant changes. Handle Android delay and foreground eligibility explicitly. |
| Memory due or requested now | Rearm on app start, memory setting changes, boot and package replacement. Use an exact alarm where allowed, otherwise an inexact alarm. The private alarm receiver checks its action and requests a due run. The Settings action requests a forced run through the same private service. The exported boot receiver accepts the two system actions and only rearms. |

Current lifecycle examples include `app/src/main/java/dev/androidagent/app/AgentService.kt:42-112`, `app/src/main/java/dev/androidagent/app/SessionNotifier.kt:65-88,164-193,324-340` and `docs/ARCHITECTURE.md:2955-3006,4211-4220`. Live interactions and reset rows come from `core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:130-151,184-188`, `app/src/main/java/dev/androidagent/app/QuestionNotifier.kt:42-55,90-99` and `app/src/main/java/dev/androidagent/app/widget/UsageWidget.kt:100-109,145-180`. Memory scheduling is in `app/src/main/java/dev/androidagent/app/UserMemoryConsolidationKeeper.kt:95-124,248-307` and `app/src/main/java/dev/androidagent/app/AgentApplication.kt:593-598`.

## Errors, threading and persistence

Android views and intent launches are main thread work. Use resource-scoped lifecycle collectors and an app supervisor for approved active/background work. Build large render data off main and diff before applying. Surface missing OS grant, stale item, blocked Android service start, installer refusal, unknown route or lost provider using safe typed state. Keep aggregate render state derived from owner flows. App persists only shell-owned records such as consent, navigation/entry bookkeeping, channel migrations and widget bindings. Use feature stores for chat, account, tool and other records.

Run consolidation through one keeper at a time, using a signed-in phone engine with a fallback. The private, non-sticky `specialUse` service owns its job and silent low-priority notice. Use generic notice text. If Android refuses the alarm receiver's service start, try the bounded async fallback. A refused manual start currently logs the failure. Consolidation updates its own status and creates no drawer chat. Keep the profile in this app's private data area. (`app/src/main/java/dev/androidagent/app/AgentApplication.kt:102-105`, `app/src/main/java/dev/androidagent/app/UserMemoryConsolidationKeeper.kt:75-93,107-184,187-229,291-352`, `PROGRESS.md:77-88`.)

Use the temporary application IDs with their own authorities and data during the side-by-side period, and the current IDs, signers and component names for the final in-place update ([Component names](../10-build-plan.md#stable-android-component-names)). Keep cloud backup off, and exclude sign-ins and device-bound secrets from device transfer ([Migration and device transfer](storage.md#migration-and-device-transfer)). Enforce native packaging, installer identity checks and stable/dev gating. Use one version source. Check exact signed APK on ARM64. Use test-safe `install -r` instrumentation only in the named test path with explicit device target. Live Accessibility requires a normal app session. (`app/build.gradle.kts:9-29`, `app/src/main/AndroidManifest.xml:69,113,173`, `AGENTS.md:8-12,20-37`.)

## Features, constraints and unit tests

P01–P02, P03, P06–P07, P09–P10, P12–P13, P16, P18–P22. Use [07](../07-constraints.md) for identity, lifecycle, trusted entry, privacy and release rules. The signed-phone gate still needs live wait surfaces, memory alarms under Doze and restore UI. Use synthetic memory in those checks. (`PROGRESS.md:17-19,112-121`, [09](../09-parity-test-plan.md).)

| Unit test | Expected result |
| --- | --- |
| Resolve planned component authorities and update track for each flavor | Under the temporary ID, no collision with current Mike. Under the final ID, every system-bound component keeps its current name. Stable excludes development trust, delta, QA receiver and draw timing. Only Dev Debug exposes the Connect test-call form. |
| Drive consent accept, app role launch and withdrawal | Review must be valid. Stop fence precedes account and consent cleanup. |
| Send a stale, spoofed or repeated action from a widget or notification | Action fails closed. Verified action resolves only its own request ID. |
| Feed multiple runs, retained waits, Stop and foreground/start denial | Correct grouped rows, distinct live reviews and the same Stop scope on every surface. A stale action cannot accept a reply. |
| End a voice run or remove task during reconnect | Audio, focus and wake resources release and no new effects enter. |
| Repeat identical widget/notification model and delete a pinned panel | Skip unchanged render, reject duplicate pin and show retired item. Confirm reset counts match the account or computer and its spoken summary. |
| Deliver duplicate alarms across boot and time changes | One valid due-slot claim and correct next schedule. |
| Simulate memory start, exact/inexact alarm, boot, package replacement and foreground refusal | Rearm with current settings. Ignore invalid receiver actions. Serialize manual and due jobs, bound the alarm fallback and release the service on finish. Use a synthetic profile and confirm the notice has no memory text and no drawer chat appears. |

## Corrections

- Added ownership of Assistant context admission and signed stable/debug entry checks.
