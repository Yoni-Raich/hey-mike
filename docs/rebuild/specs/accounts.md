# accounts

## Purpose

Own account selection and credential lifecycle, model catalogs and defaults, usage readings, quota recovery, five-hour window opt-in and account connection reads. Depend on `contracts`. Inject secure storage, provider ports, clock, due-work host and scoped session commands. App owns consent. Engine adapters own wire auth and usage facts. The session builder owns the final turn choice. (`core/src/main/kotlin/dev/androidagent/core/CodexAccountVault.kt:28-56,116-134`, `app/src/main/java/dev/androidagent/app/EngineChoices.kt:36-134`, `docs/ARCHITECTURE.md:2154-2210`.)

## Public API

```kotlin
data class UsageReading(
    val route: RouteKey,
    val source: UsageSource,
    val windows: List<QuotaWindow>,
    val observedAt: Instant,
    val resetCredits: ResetCredits? = null
)

interface Accounts {
    val view: StateFlow<AccountOverview>
    fun catalog(route: RouteKey): StateFlow<CatalogState>
    suspend fun resolve(query: ModelChoiceQuery): Outcome<ModelChoice>
    suspend fun login(action: LoginAction): Outcome<LoginProgress>
    suspend fun manage(action: AccountAction): Outcome<Unit>
    suspend fun refresh(query: RefreshQuery): Outcome<Unit>
    suspend fun recovery(action: LimitRecoveryAction): Outcome<RecoveryProgress>
    suspend fun claimDue(wake: DueWake): Outcome<List<ApprovedContinuation>>
}

interface EngineAccountAccess {
    suspend fun signIn(request: ProviderSignIn): Outcome<ProviderLoginProgress>
    suspend fun catalog(route: RouteKey): Outcome<ProviderCatalog>
    suspend fun usage(route: RouteKey): Outcome<UsageReading?>
    suspend fun signOut(account: AccountId): Outcome<Unit>
}
```

Declare `EngineAccountAccess` and its wire-neutral request and result types in `contracts`. Use a provider capability port for connector discovery and allowed read-only calls. Register `account_read` with the shared gateway. Expose policy metadata for new-chat engine, model/effort defaults and five-hour windows to settings. Bind Claude long context to the account settings store and let the Claude adapter declare capability support. Per-account authorization also controls remote Codex external auth. (`docs/rebuild/06-settings-and-ux.md:33-44`, `docs/ARCHITECTURE.md:668-709,3578-3587`.)

The optional reset bank is part of the same usage read. It holds a count and known credit details, including expiry in epoch seconds. Treat the bank as a provider observation. Its age follows the usage cache, and it grants no authority to redeem a credit. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:309-327,358-365`, `PROGRESS.md:23-34,51-55`.)

## States and events

| Area | States and events |
| --- | --- |
| Sign-in | Signed out, code pending, signing in, signed in, reauth or failed. Cancel, expire, reopen official page, enter code when supported, resolve or sign out. Save Codex accounts and allow switch/removal. Keep phone Claude and each computer's readiness distinct. |
| Catalog | Loading, ready, unavailable or failed with last known result. Keep the prior pick while loading. Validate model, reasoning/context and fallback after a useful refresh. Compute effective default versus explicit chat choice. |
| Usage | Live, cached/stale or unknown with source and read time. Keep Codex readings by vault account ID and Antigravity windows and bank by computer ID. Refresh Antigravity on open, completion or request, and purge its cache on host deletion. Claude usage comes from actual observations. Show the current bank count and known expiries in chat and Settings, counts in the Codex account switcher and usage widget, and hide empty banks. |
| Limit recovery | Stopped, switching, waiting, continuing, failed or dismissed. Instance is tied to originating run and chat. Store ordered eligible targets and continue-at-reset choice. Claim a due slot once, check live generation, and ask session to start the continuation. |
| Window starter | Off, no eligible account, scheduled, approximate, busy, running or failed. Separate opt-in schedule from limit recovery. Explain it sends a small model request, support Start now, and cancel/disarm on opt-out. A side start records windows and the optional bank under that account without switching the active account. With the starter off, a non-live account shows its last saved bank. |
| Account reads | Disabled, available, needs sign-in, unavailable, denied or read result. Discovery scoped to signed-in engine and eligible chat. Check grants and catalog again at dispatch. Use an isolated ephemeral thread for Codex reads. |

Evidence for these paths is in `core/src/main/kotlin/dev/androidagent/core/UsageLimitRecovery.kt:68-123,280-321,413-480`, `app/src/main/java/dev/androidagent/app/UsageWindowKeeper.kt:130-197,222-235`, `engine-codex/src/main/java/dev/androidagent/enginecodex/CodexAccountReads.kt:42-77`, `app/src/main/java/dev/androidagent/app/AgentViewModel.kt:1633-1648,1868-1872,1892-1915` and `PROGRESS.md:29-55,150-186`.

## Errors, threading and persistence

Coalesce catalog and OAuth refresh by route/account, with one pre-work auth retry when supported. Keep vault operations serialized for account switching and token refresh, with stable account handles per turn. Switch requires verified rebinding and must never cross account boundaries. Keep saved refresh credentials off remote hosts. Never mutate an unrelated active turn. Treat provider reads, connectivity, sign-in, invalid model/effort and stale grant as scoped failures. Do not make a synthetic Claude or Antigravity turn to fetch usage. Publish only safe state to app hosts.

Store credential records under isolated app-private and Keystore-backed owners. Save catalog/usage age, account/host keys, connector grants and due/recovery claims through typed stores. One nearest-due alarm broker handles the separately opted-in policies. Shared stop fencing prevents a due or late task from starting. Never restore credentials or unattended grants from another APK. (`docs/rebuild/07-constraints.md:43,59,64-71,81,85,92`, `core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:28-119`.)

Read legacy usage files without a `bank` field. For Codex, an omitted bank preserves the prior bank and an explicit empty bank clears it. A bank-only update needs an existing record and preserves its window data and timestamp. An initial record needs windows. A successful Antigravity window reading without bank entries records an empty bank for that computer in `antigravity-usage.json`. A failed usage read leaves the old reading in place. Drop expired credits when projecting a reading. (`core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:55-116,172-220`, `core/src/main/kotlin/dev/androidagent/core/Contracts.kt:316-327`, `remote/src/main/kotlin/dev/androidagent/remote/RemoteHub.kt:128-134`, `app/src/main/java/dev/androidagent/app/AgentApplication.kt:187-196`, `app/src/main/java/dev/androidagent/app/AgentViewModel.kt:1633-1648`.)

## Features, constraints and unit tests

P01–P02, P04–P06, P12–P14, P20–P21. Apply 07 consent/private storage, due dedup, provider discovery, live Claude usage, selected-account SSH and safe state requirements (`docs/rebuild/07-constraints.md:48,59,64-71,81-86,92,125,137`).

P06 bank data is display-only. Keep account recovery and window starter actions independent of any credit. The recorded Dev Debug 1238 cache check covered a populated Codex bank and an empty Antigravity bank. Physical UI and a populated live Antigravity reply are open checks. (`PROGRESS.md:38-55`.)

| Unit test | Expected result |
| --- | --- |
| Add, cancel, expire, switch and remove fixture accounts | State and credential scope stay with the intended account. Changed user/grant blocks old dispatch. |
| Load, fail then refresh a catalog with a removed model | Saved pick survives loading and failure. Successful refresh exposes reason and a supported fallback or repair. |
| Parse usage across five route types and delete one host | Correct source/read age, no unscoped cache or synthetic fetch, removed host reading disappears. |
| Load a legacy cache and apply live Codex bank updates | Old windows still load. Omitted/empty/bank-only updates preserve, clear or update the intended bank. Expired credits drop out of the view. Port `core/src/test/kotlin/dev/androidagent/core/AccountUsageBookTest.kt:49-100`, `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexEngineTest.kt:64-79`. |
| Read a side Codex account with window start off and on, then read two Antigravity hosts | Off keeps the last bank. On records the side reading without changing the live account. Each host keeps its own bank, and successful absence clears only that host. Port `engine-codex/src/test/kotlin/dev/androidagent/enginecodex/CodexWindowStarterTest.kt:18-37`, `core/src/test/kotlin/dev/androidagent/core/AccountUsageBookTest.kt:227-259`, `remote/src/test/kotlin/dev/androidagent/remote/AntigravityUsageTest.kt:172-186`. |
| Refresh one Claude OAuth credential concurrently | One refresh. At most one retry before work. In-flight work gets a scoped failure if auth expires. |
| Claim due recovery on two wakes, then Stop before dispatch | One claim, no revoked continuation, restore handles pending/unknown outcome safely. |
| Toggle window starter with exact alarm missing | Off disarms while leaving limit plan intact. On reports approximate until grant; Start now uses opted-in eligible accounts. |
| Revoke a connector during account read setup | Late dispatch is denied, unsupported mutations never enter the request. |
