# tool-gateway

## Purpose

Own the only agent tool admission and dispatch path. Use one catalog, approval and answer broker, screen lease, live admission fence and receipt model. A tool module contributes its schema, policy and handler. An engine adapter projects the catalog and translates replies. Depend on `contracts`. Inject platform capabilities, trust stores, visibility, ledger and run facts in `app`. (`AGENTS.md:16-18`, `docs/rebuild/04-problems.md:7-16,46-53`.)

## Public API

Declare `ToolContribution`, `ToolContext`, `OperationPolicy` and shared review types in `contracts`. Implement `ReviewBroker` and `ToolGateway` in this module.

```kotlin
enum class PhoneFootprint { NONE, CALL, SCREEN }

data class OperationPolicy(
    val footprint: PhoneFootprint,
    val visibility: VisibilityNeed,
    val capabilities: Set<CapabilityId>,
    val requiredAuthority: AuthorityRule,
    val declaredEffect: EffectKind
)

interface ToolContribution {
    val definition: ToolDefinition
    fun classify(input: ValidatedToolInput): Outcome<OperationPolicy>
    suspend fun handle(input: ValidatedToolInput, context: ToolContext): ToolReply
}

interface ToolContext {
    val scope: InvocationScope
    val callId: CallId
    suspend fun awaitUser(review: ReviewDraft): Outcome<UserAnswer>
    suspend fun beginEffect(target: VerifiedTarget): Outcome<EffectTicket>
    suspend fun finishEffect(ticket: EffectTicket, result: VerifiedEffect)
    suspend fun invokeNested(input: NestedToolInput): ToolReply
}

interface ReviewBroker {
    val waits: StateFlow<List<ReviewView>>
    suspend fun await(request: CheckedReview): Outcome<UserAnswer>
    fun resolve(answer: TrustedAnswer): Outcome<Unit>
    fun revoke(scope: RevokedRunScope)
}

interface ToolGateway : ToolDispatch {
    fun catalog(route: RouteKey, scope: InvocationScope): ToolCatalog
    fun revoke(scope: RevokedRunScope)
}
```

`beginEffect` is the final admission. The handler prepares target and output first, stages the durable receipt, rechecks scope and starts I/O immediately after the claim. Effect ports consume a one-use ticket. Validate the target/revision as close to the actual input as its backend allows. On fence loss after staging, record definite non-dispatch when established. A crash in that gap is conservatively unknown. Use a stable call ID plus step ID for workflows and generated panels. Do not expose a reusable shell, file or device handle through `ToolContext`.

`user_memory` takes `operation` (`read`, `remember`, `forget` or `replace`) and, as needed, `fact`, `section`, `query` or `content`. It needs a live run but no screen lease and no device backend. With memory off, `remember` and `replace` are refused with a reason, and `read` and `forget` still work. A fact is limited to 400 characters and a duplicate is dropped. (`core/src/main/kotlin/dev/androidagent/core/UserMemoryToolGateway.kt:44-102,124-187,192-241`, [P22](../05-product-spec.md#p22-personal-memory-across-chats).)

## States and rules

| State or event | Behavior |
| --- | --- |
| Received | Verify invocation generation, caller and operation ID. A run scope requires a live chat. A detached scope requires a trusted app entry for the approved panel revision or eligible rule occurrence. Validate bounded schema and operation arguments. Reject unsupported route, invalid or revoked calls. |
| Waiting | Add a keyed wait for a lease, question, approval or panel. A review names the display-safe target and scope and binds its reply to the exact action/revision. Signed or trusted user-source checks apply per surface. |
| Granted | Resolve one answer. Recheck liveness, consent, privileges, route, target/revision and visibility before dispatch. Late or repeated answers fail closed. Full access applies only to eligible operation policies in a live chat scope. |
| Screen leased | Hold the lease to turn exit for chat screen reads or input. Borrow for other phone calls. For a detached scope, hold it for the bounded action sequence. Promote safely for nested screen access by the same owner. Resume waiters only after rechecking the fence. |
| Visible | Await a Stop surface before guarded mutation. Ask for missing capabilities. Ordinary resolved launch and read-only calls follow their declared visibility rules. |
| Admitted | Set a durable potentially-dispatched receipt. Keep the old operation ID through disconnect or restore. Never dispatch it again on duplicate. |
| Settled | Report refused/non-dispatched, dispatched without verified read-back, verified applied or unknown from actual evidence. Write a redacted record and send one engine reply. |
| Revoked | Reject new claims immediately. Close waiters, cancel local I/O, interrupt external work through the session owner and release screen only after local input quiesces. |

The broker handles both engine-native requests and local tool requests. This module contributes `ask_user` with choices, free text, skip and one scoped reply. A remote Claude call to upload opens the same phone review as a local Codex call. Caller/target policy, review rendering, choosing a reply and native reply encoding stay at their own boundaries. Required review for a sensitive action applies under Full access. Typed sends, call placement, browser submits/uploads, grants, system actions and Connect writes follow one operation policy. Saved rules and panels require separate scoped grants. Stop all fences detached scopes as well as chat runs. Revocation, expiry and owner deletion close the matching detached scope. Agent turns lack authority to mint or accept those grants. (`docs/ARCHITECTURE.md:2230-2306`, `docs/rebuild/05-product-spec.md:111-118`, `docs/rebuild/07-constraints.md:48,62-65`.)

The broker claims a review answer before it sends, so only one reply wins. A stale or second answer gets a clear refusal, and a failed send frees the claim only while the request is live. (`core/src/main/kotlin/dev/androidagent/core/AgentCoordinator.kt:643-683,1030-1085`.)

## Errors, threading and persistence

Return typed stale, invalid, unsupported, denied, timed-out, stopped, missing grant, busy, failed, or unknown with an effect status. No raw protocol content enters approval cards. Serialize claims and synchronous revocation in a short critical section shared with run admission. Do not hold it during a coroutine wait, OS action or storage transaction. Lease jobs and answers are cancellable and triggers post facts outside locks.

Persist seal-checked chat policy, send grants and effect receipts through injected stores. Missing or invalid seals fall back to Ask or Deny by policy. Review waits are live and revoked on owner loss. On replay, return the recorded receipt or unknown result without issuing the write again. Keep approval scope, disposition, timing and IDs in the local trace with sensitive targets redacted. (`core/src/main/kotlin/dev/androidagent/core/DeviceLease.kt:32-57`, `app/src/main/java/dev/androidagent/app/KeystorePermissionStore.kt:90-125`, `docs/ARCHITECTURE.md:1904-1938,2012-2054,2828-2930`.)

## Features, constraints and unit tests

P04, P05, P07–P12, P14–P22. Apply 07's one gateway, lease, review, secure grants, side-effect receipts and schema rules (`docs/rebuild/07-constraints.md:41-48,62-71,77-86,113-118,125,137`).

| Unit test | Expected result |
| --- | --- |
| Load duplicate tools, malformed arrays and unsupported operations | Fail catalog validation or refuse before handler. Catalog diff agrees across adapters. |
| Race Stop at lease wait, review wait and immediately before admission | Revoked call has no effect. A pre-admitted call retains its real receipt. |
| Hold screen in one run, start another phone call and an independent remote call | Phone waiter is visible and cancellable, remote proceeds, owner releases on quiescence. |
| Change target, form or grant during approval | Deny stale action and do not reuse the answer. |
| Send two requests from two engine routes while app is backgrounded | Distinct review IDs. Correct response goes to exact owner. Fixture includes remote Claude upload. |
| Run Full access, child, rule and panel calls against grant/write policy | Only eligible prompts skip. Child scope never expands. Trusted-user grant rejects agent/obscured provenance. A saved-panel action can run after the originating turn ends, while Stop all or revocation fences a pending tap. |
| Reopen after may-have-dispatched write with no terminal result | Receipt is unknown. Duplicate ID cannot invoke the backend. |
| Call `user_memory` with each operation, a missing argument, an over-length fact, memory off and after revoke, from every route including Voice | Valid calls change only the profile. Bad input fails with a reason. Off refuses writes. A revoked run cannot call it. No screen lease is taken. Port `core/src/test/kotlin/dev/androidagent/core/UserMemoryToolGatewayTest.kt:48-142`. |

## Corrections

- Settled receipts distinguish missing read-back from an unknown dispatch outcome.
