# :automations

Own rule definitions, signals, scheduling, matching, guard decisions, action receipts and validation for both the native editor and the rule tool. Depend on `:contracts` only. The app binds Android callbacks, alarms, grants and storage. Submit approved work through the session port and send phone or workflow operations through the gateway. Keep the current evaluator and wake-up planner rules. Use execution time for cooldown and typed replies for approval. (`docs/ARCHITECTURE.md:3036-3229`, `docs/rebuild/04-problems.md:24-25`.)

## Public API

```kotlin
enum class RuleStatus { OFF, ON, BLOCKED }
enum class FirePhase {
    SKIPPED, DEFERRED, RESERVED, WAITING_APPROVAL, RUNNING, FIRED, FAILED, UNKNOWN
}
data class FireKey(val ruleId: RuleId, val occurrenceId: String)
data class RuleDecision(
    val key: FireKey,
    val revision: Long,
    val phase: FirePhase,
    val reason: RuleReason,
    val receipts: List<RuleReceipt>,
)

interface AutomationFeature {
    val overview: StateFlow<List<RuleOverview>>
    val tools: List<ToolContribution>
    suspend fun edit(intent: RuleEdit): Outcome<RuleOverview>
    suspend fun evaluateSample(rule: RuleId, sample: RuleSignal): Outcome<RuleDecision>
    suspend fun accept(signal: RuleSignal): Outcome<List<RuleDecision>>
    suspend fun rearm(reason: RearmReason): Outcome<WakeupPlan>
}
```

`RuleSignal` covers scheduled due slot, place enter/exit, filtered notification, power/network/Bluetooth/device change and named manual Run now. `RuleEdit` covers create/update, list/detail via `overview`, enable/disable, delete and place management. `RuleDecision` carries an explainable match or block and ordered safe receipts. UI and model share the same typed validator. A sample call evaluates with a synthetic context and never claims an occurrence, asks the user or launches work. (`core/src/main/kotlin/dev/androidagent/core/AutomationToolGateway.kt:561-666`, `core/src/main/kotlin/dev/androidagent/core/AutomationRule.kt:374-492`, `core/src/test/kotlin/dev/androidagent/core/AutomationEvaluatorTest.kt:320-327`.)

## States and events

| Event | Result |
| --- | --- |
| Save, enable or disable | Validate IDs, trigger/condition/action fields and revision. Validate unattended authority on a clean user surface before enabling new sensitive scope. Publish Off/On/Blocked with reason and relevant grant links. Rearm the earliest due enabled rule. |
| Boot, upgrade, clock/timezone change, signal permission change or user reopen | Recompute next wake-up. Show exact or approximate alarm and battery restriction status. Force-stop pauses delivery until Android permits it again. A missed slot is eligible only within its configured validity and when there is no existing reservation. |
| Eligible signal | Match triggers using event time. Under a short transaction apply cooldown and daily cap using execution time, verify enabled revision, and claim the occurrence exactly once. Record the decision before dispatch. Check current grant, target, validity and reachability again at dispatch. |
| No match, inaccessible signal, unavailable user or busy run | Publish Skipped with reason or Deferred only where the rule has a bounded retry window and retained event scope. Expire deferred entries. Treat unavailable/redacted network or Bluetooth identity as unknown, including under negation. |
| Dispatch a matched rule | Use the ordinary turn builder for a rule chat and typed action effects for a workflow, intent, notification, speech or a Yes/No prompt. Reserve each effect before dispatch and request sensitive action approval through `ToolContext`. Use a detached invocation scope for direct rule actions and `RunKey` for started chat turns. Each action rechecks its permits. For voice, pass a bounded context envelope, opening line, expiry and output restrictions to the voice port. It rechecks the live route and permits before speaking (`core/src/main/kotlin/dev/androidagent/core/AutomationVoiceRequest.kt:33-80`). |
| Denied, timed out, unavailable, stopped, or incomplete reply after possible dispatch | Keep separate outcomes. Preserve the completed prefix. End the rest on failure, expiry or Stop. Mark dispatched without a receipt Unknown and require inspection before repeating it. |

Evidence from `automations/src/main/kotlin/dev/androidagent/automations/AutomationHost.kt:184-249`, `automations/src/main/kotlin/dev/androidagent/automations/AutomationAlarms.kt:48-126`, `core/src/main/kotlin/dev/androidagent/core/AutomationEvaluator.kt:140-152`, `core/src/main/kotlin/dev/androidagent/core/AutomationRunner.kt:130-197` and `docs/rebuild/07-constraints.md:55-72`.

## Privacy, threading and persistence

- Check Android profile and notification user before package or payload. Drop Mike, ongoing and summary notices, then check package membership in enabled rules. All-app scope needs explicit user consent. Match locally, send only fields the rule names, and retain no unrelated history. The explicit live notification reader applies its own profile fence. (`automations/src/main/kotlin/dev/androidagent/automations/AutomationNotificationListener.kt:78-104`, `automations/src/main/kotlin/dev/androidagent/automations/PersonalNotificationPolicy.kt:10-21`, `docs/PERMISSIONS_AND_PRIVACY.md:33-60`.)
- Use injected event and execution clocks. Serialize claims and guard updates in the store transaction; leave the transaction before approval or dispatch. Use a bounded background scope for evaluation and expire events rather than running them late. Use app-bound alarms and lifecycle/permission adapters, never background-start voice or UI against OS rules. (`automations/src/main/kotlin/dev/androidagent/automations/AutomationHost.kt:186-249`, `core/src/main/kotlin/dev/androidagent/core/AutomationRunner.kt:130-156`, `docs/rebuild/07-constraints.md:33,59-61`.)
- Persist versioned rules, places and rule-chat links, due slots, cooldown history, caps and action receipts. Use a stable due-slot ID across edits and rearm of the same rule. Keep a separate revision check for authority. Retain the minimum permitted deferred fields only until expiry. Keep grants authenticated and invalidate older authority on revoke. Rule edits and user place defaults share scoped records via app-bound ports. (`core/src/main/kotlin/dev/androidagent/core/AutomationJournal.kt:49-103,120-150`, `docs/rebuild/03-inventory.md:219-220,234,243`, `docs/rebuild/06-settings-and-ux.md:56-58`, `docs/rebuild/07-constraints.md:63-70`.)
- Start with no rules or places. A valid new rule defaults to enabled, with a one-minute cooldown, 20 runs/day and 30-minute validity. New saved place radius defaults to 150 m. Show missing grants and unknown signals separately from an off rule. (`docs/rebuild/06-settings-and-ux.md:58`, `core/src/main/kotlin/dev/androidagent/core/AutomationRule.kt:435-487`.)

The memory digest skips rule chats, both by the rule chat IDs this module owns and by their title prefix. That is an input filter for the memory job only. (`core/src/main/kotlin/dev/androidagent/core/UserMemoryConsolidator.kt:108-125`, `app/src/main/java/dev/androidagent/app/UserMemoryConsolidationKeeper.kt:231-234`.)

## Product and constraints

Serves P18 standing rules, P17 workflow invocation, P12 prompts, P13 announcements and P07 Stop. Apply 07 next-due scheduling, eligibility under real network/Bluetooth state, profile-first notification filtering, protected grants, foreground limits and no replay. Rule editing may reuse the settings renderer but rule definitions and revision validation belong here. (`docs/rebuild/05-product-spec.md:111-127,167-181`, `docs/rebuild/07-constraints.md:19-36,55-72,132-141`.)

## Unit tests

| Given | Expect | Current test to port or extend |
| --- | --- | --- |
| Many rules, a duplicate alarm, process restart, time/timezone change or deleted revision | One next alarm, durable one-time slot consumption, stale work refuses, no replay on reopen. | `core/src/test/kotlin/dev/androidagent/core/AutomationWakeupsTest.kt:45-68`, `core/src/test/kotlin/dev/androidagent/core/AutomationEvaluatorTest.kt:362-404` |
| Two queued events in one cooldown with earlier event timestamps | Event time still matches the trigger, but only one execution-time reservation is admitted. Verify cap across midnight. | `core/src/test/kotlin/dev/androidagent/core/AutomationEvaluatorTest.kt:240-268`, `docs/rebuild/04-problems.md:24` |
| Missing Wi-Fi identity, bonded-only watch, allowed headset or place enter/exit | Unknown remains ineligible, exact connected identity wins, location transitions publish once. | `core/src/test/kotlin/dev/androidagent/core/AutomationDeviceStatesTest.kt:30-96`, `core/src/test/kotlin/dev/androidagent/core/AutomationPlacesTest.kt:39-62` |
| Work profile, summary, unrelated package or explicit all-app permission | Never read rejected payloads. Only named fields can leave phone for the permitted rule. | `automations/src/test/kotlin/dev/androidagent/automations/PersonalNotificationPolicyTest.kt:33-58,73-93`, `core/src/test/kotlin/dev/androidagent/core/AutomationEvaluatorTest.kt:89-150` |
| Rule sample, scoped edit, denial/timeout/unavailable answer, expiry or Stop after write | Sample has no side effect. Invalid edit preserves old state. Every non-approval blocks dispatch with its own result. Preserve the committed prefix and fence the unresolved tail. | `core/src/test/kotlin/dev/androidagent/core/AutomationLibraryTest.kt:168-197`, `core/src/test/kotlin/dev/androidagent/core/AutomationRunnerTest.kt:142-248,292-319` |
| Build a memory digest with a rule chat present | The rule chat is left out. Covered by `core/src/test/kotlin/dev/androidagent/core/UserMemoryConsolidatorTest.kt:37-146`. |

## Corrections

- Defined the voice action handoff and its live output restrictions.
