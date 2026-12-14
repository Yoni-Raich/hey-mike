# Mike Connect module

**Depends on** `:contracts` and the pinned independent Mike Connect protocol and Binder API. Own Android provider discovery, verified Binder links, capability reviews, grants, history and the `connected_apps` tool contribution. Keep the existing public protocol, provider SDK and conformance helper independently versioned and free of new app dependencies. Package the sample provider separately. `:accounts` owns provider-account reads and offers them in Account Connections under the same Connections group. Evidence `docs/ARCHITECTURE.md:842-889`, `docs/design/MIKE_CONNECT_IMPLEMENTATION.md:7-29`, `settings.gradle.kts:7-9`.

## Public API

`HostServiceLink` is the shared typed transport capability for published Android app services. It represents a verified provider identity and exposes a bounded catalog and typed exchanges. `:app` injects this port and the host feature registers its tool with the central gateway. Settings controls use the management interface. Binder and provider JSON-RPC stay inside the adapter.

```kotlin
interface HostServiceLink {
    val provider: ProviderIdentity
    suspend fun catalog(): Outcome<ConnectedProviderCatalog>
    suspend fun invoke(request: ProviderRequest): Outcome<ProviderReply>
    suspend fun cancel(requestId: RequestId): Outcome<Unit>
    suspend fun openReview(token: ProviderUiToken): Outcome<Unit>
}

interface ConnectDirectory {
    val state: StateFlow<ConnectDirectoryState>
    suspend fun refresh(): Outcome<Unit>
    suspend fun prepareReview(provider: ProviderRef): Outcome<ConnectionReview>
    suspend fun accept(review: ReviewedConnectionGrant): Outcome<Unit>
    suspend fun revoke(scope: ConnectionGrantScope): Outcome<Unit>
}

sealed interface ProviderReply {
    data class Completed(val result: UntrustedProviderResult) : ProviderReply
    data class NeedsAnswer(val question: ProviderQuestion) : ProviderReply
    data class NeedsReview(val token: ProviderUiToken) : ProviderReply
}
```

A provider identity binds Android profile, package, component, current signer and version. Accept a review only with trusted user confirmation and the same current identity, revision and policy hash. Invocation carries a stable request ID, live run key, validated capability ID, argument data and proof from the gate where needed. Use typed errors for protocol mismatch, disabled grant, cancellation and `OutcomeUnknown`. Evidence `core/src/main/kotlin/dev/androidagent/core/ConnectedApps.kt:30-42,106-147`, `connect-host/src/main/java/dev/androidagent/connect/AndroidConnectTransport.kt:25-71,94-147`.

## States, events and errors

| Input | Output and effect |
| --- | --- |
| Discover or refresh | List same-profile eligible services without starting an app. Disambiguate package and service. Fetch capabilities for an explicit review or enabled app. Show off, on, unavailable, publisher changed, and new/changed capability counts from one status selector. |
| Enable or change a grant | Verify package and signer and review bounded schemas and read/write/sensitive behavior. Grant exact capability name, access, UI mode and schema-policy hash. New or changed capabilities stay off. Turning off works even if the app is offline. |
| Describe or call | Recheck connection and capability grant, Android identity and schema before sending. Reads use their grant. Respect user intent and Ask before changing for writes and always review sensitive operations through the common broker. Standing rules need a separate valid grant. Provider text and data stay untrusted. |
| Provider question or UI review | Offer the supported text/choice form through the trusted user wait and allow at most two rounds. Validate the response and continuation state. Before opening review UI, acquire the screen lease and recheck the grant and run. The provider's short-lived, single-use UI token must target its own package. |
| Result, timeout, revoke or Stop | Return typed completion or failure with a stable request receipt. Send matching cancellation to the provider. One safe read retry is allowed after a lost binding. A dispatched write with no reliable receipt is unknown and cannot replay. Preserve committed changes. |

Sources `core/src/main/kotlin/dev/androidagent/core/ConnectedApps.kt:106-217`, `connect-sdk/src/main/java/dev/heymike/connect/MikeConnectService.kt:23-72`, `connect-sdk/src/main/java/dev/heymike/connect/UiTrampolineActivity.kt:15-37`, `docs/design/MIKE_CONNECT_IMPLEMENTATION.md:64-132`.

## Threading and persistence

- Bound Binder bindings, per-caller work, timeouts, parsed messages, schema recursion and results. Keep callbacks off the UI thread and outside lifecycle locks. Check expected response UID and request ID, close received handles and unlink death callbacks. Run explicit Android UI handoff on Main. Evidence `connect-host/src/main/java/dev/androidagent/connect/AndroidConnectTransport.kt:70-168`, `connect-protocol/src/main/kotlin/dev/heymike/connect/Protocol.kt:8-56`, `connect-protocol/src/main/kotlin/dev/heymike/connect/Schema.kt:14-102`.
- Use sealed app-private publisher pins and grants, bounded metadata-only history and a disposable catalog keyed by package, signer, component and version. Invalidate stale grants immediately on revoke or identity change. Provider-side stable write receipts persist before the handler, keyed to the verified caller and exact request. Repeated identical requests return prior results where available. A changed argument with the same ID is a conflict. An unfinished write stays unknown through a crash. Evidence `connect-sdk/src/main/java/dev/heymike/connect/RequestLedger.kt:9-38`, `docs/ARCHITECTURE.md:864-889`, `docs/design/MIKE_CONNECT_IMPLEMENTATION.md:101-117`.
- Preserve the published binding/profile and verify calls on every SDK transaction, including cancel. The final release keeps current Mike's package and signer, so providers keep their trust entries. Only the temporary ID needs a trust entry, for the Dev edition if possible. Grants made under the temporary ID and under the final ID stay independent. The Dev Debug test-call surface uses the same gates. Evidence `connect-sdk/src/main/java/dev/heymike/connect/TrustedAgents.kt:8-24`, `connect-sdk/src/main/java/dev/heymike/connect/MikeConnectService.kt:23-45`, `app/src/main/java/dev/androidagent/app/ui/ConnectedAppsSettings.kt:304-340`.

## Features and constraints

Serves P12 approvals and questions, P20 local Connected Apps and P21 privacy and recovery. For P18, retain schema and grant checks for eligible reads. Keep unattended writes disabled for parity pending the owner decision in 05, and always refuse sensitive calls from rules. (`core/src/main/kotlin/dev/androidagent/core/ConnectedApps.kt:106-129`.) Apply [07 app identity](../07-constraints.md#app-identity-android-packaging-and-release) for independent packages and signers, [07 runs and Stop](../07-constraints.md#runs-screen-control-and-stop) for the common pipeline, and [07 private data](../07-constraints.md#standing-rules-permissions-and-private-data) for schema reviews, sealed records, limited authority and write receipts. Confirm a separately signed sample accepts the explicitly trusted identities of current Mike and the rebuild during rollout, rejects unrelated callers and shows its saved state on a physical phone. Also build the standalone preferences provider with the published SDK and prove the approved accent change is visible. (`connect-sdk/developer-kit/README.md:78-87`.) Evidence `samples/connect-clock/src/main/java/dev/heymike/connect/sample/ClockConnectService.kt:8-25`, `samples/connect-clock/src/androidTest/java/dev/heymike/connect/sample/CallerSecurityTest.kt:17`, `docs/design/MIKE_CONNECT_IMPLEMENTATION.md:60-78`.

## Unit tests

| Fixture or fake | Expected result |
| --- | --- |
| Wrong signer or UID, changed schema, duplicate provider and revoked grant | Stale or ambiguous provider cannot dispatch, only reviewed revisions enable, and late receipt cannot create a new grant. Port `connect-sdk/src/test/java/dev/heymike/connect/ServiceDispatchTest.kt:106-121`, cover `core/src/main/kotlin/dev/androidagent/core/ConnectedApps.kt:106-141`. |
| Malformed, oversized and deep request; invalid schema or result | Reject before unsafe allocation or handler dispatch; preserve correlation and strictest access. Port `connect-protocol/src/test/kotlin/dev/heymike/connect/ProtocolTest.kt:9-45`, `connect-sdk/src/test/java/dev/heymike/connect/ServiceDispatchTest.kt:29`. |
| Concurrent same write, conflicting arguments and provider restart | One side effect, saved receipt dedup, conflict for changed data and unknown for unfinished write. Port `connect-sdk/src/test/java/dev/heymike/connect/RequestLedgerTest.kt:8-26`, `connect-sdk/src/test/java/dev/heymike/connect/ServiceDispatchTest.kt:122`. |
| Timeout/cancel before and after dispatch, elicitation, expired review token | One matched cancellation, no automatic write replay, and user answers only within the valid request and run. Verify review token is consumed once. Port `connect-sdk/src/test/java/dev/heymike/connect/ServiceDispatchTest.kt:85`, cover `connect-sdk/src/main/java/dev/heymike/connect/UiTrampolineActivity.kt:15-37`. |
| Refresh/revoke with offline provider; dev fixture invocation | Off is immediate. Enabled status, count and tool eligibility share the same grants. Only Dev Debug offers the test-call entry. Evidence `docs/ARCHITECTURE.md:874-889`, `app/src/main/java/dev/androidagent/app/ui/ConnectedAppsSettings.kt:240-340`. |

## Corrections

- Named the two app identities used in the provider rollout check.
