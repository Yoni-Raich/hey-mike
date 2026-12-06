# :workflows

Own one typed phone plan model, runner, workflow library, and app knowledge store. Depend on `:contracts` only. The app binds storage, current device observations through the gateway, and user preference records. Keep the current typed runner, selectors and verified step receipts. Translate live plans and the old literal recipes into the same form before executing them. The existing literal format and parameterized library use separate runners. (`core/src/main/kotlin/dev/androidagent/core/WorkflowToolGateway.kt:138-165,888-919`, `core/src/main/kotlin/dev/androidagent/core/WorkflowRunner.kt:114-158`, `docs/rebuild/04-problems.md:60`.)

## Public API

```kotlin
data class WorkflowDefinition(
    val id: WorkflowId,
    val packageName: String,
    val revision: Long,
    val parameters: List<WorkflowParameter>,
    val steps: List<WorkflowStep>,
    val outputs: List<OutputSpec>,
)
enum class StepPhase {
    PENDING, WAITING, DISPATCHED, VERIFIED, DONE_UNVERIFIED, SKIPPED, FAILED, UNKNOWN
}
data class WorkflowCheckpoint(
    val executionId: WorkflowExecutionId,
    val run: RunKey,
    val workflow: WorkflowId,
    val revision: Long,
    val nextStep: StepId?,
    val receipts: List<StepReceipt>,
)

interface WorkflowFeature {
    val tools: List<ToolContribution>
    suspend fun check(definition: WorkflowDefinition, inputs: ParameterValues): Outcome<PlanCheck>
    suspend fun find(query: WorkflowQuery): Outcome<List<WorkflowSummary>>
    suspend fun save(definition: WorkflowDefinition): Outcome<WorkflowSummary>
    suspend fun recall(packageName: String): Outcome<List<CapabilityNote>>
    suspend fun remember(note: CapabilityNote): Outcome<CapabilityNote>
}
```

Run and resume enter through a registered handler and `ToolContext`. The app binds the library commands to validated system or user intents. A definition can specify stable step IDs, tap/type/scroll/key, wait/observe, open app/intent or nested call, selector and package, pre/post checks, optionality, approvals, captures, timeout, total budget and failure screenshot. `PlanCheck` validates and describes the plan without effects. `StepReceipt` carries observation, verification, committed or unknown effect and a safe resume point. (`core/src/main/kotlin/dev/androidagent/core/WorkflowDefinition.kt:58-82,377-470,605-726`, `core/src/main/kotlin/dev/androidagent/core/WorkflowRunner.kt:114-158,1133-1162,1217-1325`, `docs/rebuild/03-inventory.md:159-166`.)

## States and events

| Event | Result |
| --- | --- |
| Describe, import, save or dry-run | Parse and validate every step, parameter and output reference. Canonicalize supported literal recipes. Report unsupported steps and keep the source record. Describe/dry-run does not acquire the phone or initiate a prompt. |
| Run live plan or saved definition | Resolve version, inputs, package and run permit. Observe current state, preferring native capabilities and verified intents. Dynamically classify nested calls from final arguments using gateway descriptors. Acquire screen control only for steps that need it. |
| Resolve target or satisfy precheck | Pair node and observation IDs. Use a fresh bounded read and stable selectors. Skip a fulfilled goal when the definition allows it. Refuse ambiguous or stale targets. Recheck the package and target after user prompts. |
| Approval, nested call or write | All steps reenter the shared pipeline with the parent scope and a stable per-execution step request ID. Bind approval to the operation and final target. Mark the ledger before dispatch and verify the actual effect. |
| Stop, timeout, verification failure or layout change | End without sending later steps. Report the completed prefix, unverified or unknown writes and current observation when approved and still allowed. Only skip a failed optional step if it is safe to continue. Never take another screenshot after Stop. |
| Resume | Validate definition revision, inputs, checkpoint and previous outputs. Obtain current permit and fresh observation. Skip completed steps. If prior write is uncertain, require inspection before a new write. Never resume automatically from an untrusted or changed checkpoint. |

Current workflow behavior is in `core/src/main/kotlin/dev/androidagent/core/WorkflowRunner.kt:141-285,306-491,752-810,959-1029,1217-1325`, `core/src/main/kotlin/dev/androidagent/core/WorkflowCallRegistry.kt:44-103,149-198` and `core/src/test/kotlin/dev/androidagent/core/WorkflowCallTest.kt:406-439,476-524`.

## Threading, errors and data

- Use one cancellable child job per execution and injected clocks for waits and budgets. Do IO and library work off Main. Run one step at a time with current permit, wait and screen protection. Nested calls share their run's lease. Workflow lookup or validation never reserves the screen. Apply total and per-step bounds. User waits can pause active work timing and have their own deadline. Avoid holding a storage lock or blocking the dispatch entry while awaiting approval. (`core/src/main/kotlin/dev/androidagent/core/WorkflowRunner.kt:114-158,306-388`, `core/src/test/kotlin/dev/androidagent/core/WorkflowRunnerTest.kt:881-922`, `core/src/test/kotlin/dev/androidagent/core/WorkflowToolGatewayTest.kt:91-103`.)
- Persist versioned definitions, legacy import metadata, scoped checkpoint/reservation/receipt records, and bounded app knowledge by package and selector. Persist only approved resumable data. Never store raw screen trees, screenshots or secret parameter values as diagnostic evidence. Retain captured outputs as scoped refs when possible. (`core/src/main/kotlin/dev/androidagent/core/WorkflowLibrary.kt:43-105`, `core/src/main/kotlin/dev/androidagent/core/KnowledgeStore.kt:58-145`, `docs/rebuild/07-constraints.md:63-72`.)
- Treat app cards, selector/intent hints, quick-actions, default app and named places as untrusted recall. Seed the supported templates, confirm user-default changes where required and share the named-place record through the app binding. Never treat recalled content as permission or a verified current target. Report invalid definition/input, missing or ambiguous workflow, package mismatch, unavailable operation, denied/stopped, unverified, stale checkpoint and unknown effect separately. (`app/src/main/assets/agent_stack/skills/app-cards/SKILL.md:10-33`, `app/src/main/assets/agent_stack/skills/quick-actions/SKILL.md:18-36`, `app/src/main/assets/agent_stack/skills/user-preferences/SKILL.md:16-35`, `docs/ARCHITECTURE.md:2527-2601`.)

Workflow and app knowledge stores still own plans and capability notes. Personal facts that hold across chats go through the `user_memory` tool instead. Workflow behavior and IDs are unchanged. (`app/src/main/assets/agent_stack/AGENTS.md:65`.)

## Product and constraints

Serves P17 phone plans, saved workflows and knowledge, P09/P11 device steps, P12 confirmation and P18 rule execution. Apply 07 same device gateway, fresh observation, Unicode, sensitivity checks, untrusted data, stable receipts and no replay after possible dispatch. Share the capability catalog with panels and automations. The library owns workflow definitions and resumes. Panels keep their own validated panel-spec local steps and use the gateway for external effects. (`docs/rebuild/05-product-spec.md:83-89,97-117,167-189`, `docs/rebuild/07-constraints.md:37-53,55-72,120-130`.)

## Unit tests

| Given | Expect | Current test to port or extend |
| --- | --- | --- |
| Live plan, saved definition and legacy recipe with same steps | One normalized runner and per-step validation. Incompatible legacy elements list the reason. Describe and dry-run have no effects. | `core/src/test/kotlin/dev/androidagent/core/WorkflowToolGatewayTest.kt:218-265,299-359`, `core/src/test/kotlin/dev/androidagent/core/ActPlanTest.kt:154-210` |
| Typed arguments/output substitution or a forbidden nested operation | Preserve types and classify resolved operation. No child dispatch when invalid or outside caller scope. | `core/src/test/kotlin/dev/androidagent/core/WorkflowCallTest.kt:187-218,298-359,378-439` |
| Optional absent target, moved row, matching label, stale node, or changed package | Respect optional steps and current screen. Use current node/observation only. Refuse unrelated target before input. | `core/src/test/kotlin/dev/androidagent/core/WorkflowRunnerTest.kt:382-457,594-669,759-775`, `core/src/test/kotlin/dev/androidagent/core/WorkflowToolGatewayTest.kt:103-146` |
| Stop or failure after first write, outdated checkpoint or permitted resume | Leave completed receipts, no later effects, no blind replay. Carry outputs with the same definition and scope. | `core/src/test/kotlin/dev/androidagent/core/WorkflowRunnerTest.kt:775-922`, `core/src/test/kotlin/dev/androidagent/core/WorkflowCallTest.kt:439-524` |
| Existing app note, stale verification, oversized/corrupt data or wrong package | Replace only the matching note, bound output, label age, isolate packages and preserve corrupt input for recovery. | `core/src/test/kotlin/dev/androidagent/core/KnowledgeStoreTest.kt:53-103,169-241` |
