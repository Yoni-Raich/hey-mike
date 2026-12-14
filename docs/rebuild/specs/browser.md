# :browser

Own the chat-scoped internal WebView, CDP connection, page and frame identity, input, browser plans and URL policy. Depend on `:contracts` only. The app hosts the visible page and binds workspace and screen-dismissal ports. The browser contributes one tool family to `:tool-gateway`. Keep the current page owner and input ledger. Route local and remote approvals through the one broker. The current remote Claude upload timed out while the user saw no prompt. (`docs/ARCHITECTURE.md:1327-1574`, `PROGRESS.md:188-225`.)

## Public API

```kotlin
enum class PageOwner { AGENT, USER }
enum class PagePhase { OPENING, ACTIVE, RECONNECTING, BLOCKED, CLOSED }
data class PageKey(val chatId: ChatId, val pageId: String)
data class TargetRef(val page: PageKey, val frame: FrameId, val revision: Long, val id: String)
data class BrowserPage(
    val key: PageKey,
    val phase: PagePhase,
    val owner: PageOwner,
    val visible: Boolean,
    val desktop: Boolean,
    val problem: AppFailure?,
)

interface BrowserFeature {
    val pages: StateFlow<Map<PageKey, BrowserPage>>
    val tools: List<ToolContribution>
    suspend fun handle(intent: BrowserUserIntent): Outcome<BrowserPage>
    suspend fun hideForPhoneControl(chatId: ChatId): Outcome<Unit>
}

// Bound to the owning workspace. Only chat-owned, canonical files are returned.
interface BrowserUploadSource {
    suspend fun resolve(chatId: ChatId, files: List<ChatFileRef>): Outcome<List<UploadFile>>
}
```

`BrowserUserIntent` covers Show, Back to chat, Take control, Give back, layout and close/keep. It comes from the UI binding. The agent handler accepts typed navigate/back/reload, read/snapshot/screenshot, click/fill/select/press/scroll, check/wait, plan, eval and upload commands. Agent controls enter through `ToolContext`. (`web/src/main/kotlin/dev/androidagent/web/WebToolGateway.kt:52-109,239-334,563-603`, `web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:583-676`.)

## State, events and errors

| Event | Result |
| --- | --- |
| First open, Show or user Take control | Open or retrieve the chat's page. Keep one input owner. Manual ownership allows native touch and picker and holds agent input. Show a repair action when background hosting requires overlay permission. |
| Give back, leave chat or screen lease needs space | Return page to agent or hide it without losing navigation state. Dismiss an agent-owned page when required and wait for actual detachment. If the user retains a conflicting visible page, refuse the phone action with a clear reason. |
| Navigation or CDP disruption | Invalidate stale frame refs. Reattach to the same target where possible. On renderer exit, discard refs, report lost unsent input and offer a blank page with new IDs. Handle expected old-context loss, new windows in the current page, 204/empty responses and SPA history. Bound readiness using DOM-ready or network quiet. (`web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:349-355`.) |
| Covered, changed or restricted target | Refuse before input. Revalidate frame, element, visibility, outer-frame hit test and focus. Use visual viewport offsets, scale and IME insets. |
| Sensitive submit or eval | Get display-safe approval tied to the resolved action and current target. Revalidate immediately before dispatch. Redact eval output. |
| Lost receipt after possible input | Publish an uncertain receipt and the verified plan prefix. Keep a resume point for paused work. Require inspection before another write. Never replay the uncertain step on reconnect. |
| Stop, close or idle eviction | Cancel gestures with `ACTION_CANCEL` and clear wait/chooser callbacks. Eviction skips busy pages. If a run is stopped, any retained page needs a fresh permit for future input. |

Current page behavior is in `web/src/main/kotlin/dev/androidagent/web/BrowserSession.kt:155-187,232-281,318-351,846-921,1009-1067`, `web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:164-237,271-303,472-510,583-676`, `web/src/main/kotlin/dev/androidagent/web/WebViewInput.kt:54-59` and `web/src/main/kotlin/dev/androidagent/web/WebToolGateway.kt:199-225,408-469`.

## Upload

1. Resolve 1–10 files below the canonical chat root. Reject missing, directory, escaping or over-100-MiB files. Resolve the upload control and check chooser mode and destination.
2. Ask once through `ToolContext` with the site, target, names and sizes. Bind approval to run, page, frame, element and file identities. Recheck target and files after approval. Record admission immediately before sending input.
3. Arm one chooser with FileProvider URIs. Use a targeted gesture for a hidden input or a verified touch. Respond to the callback once. A user-held page with no arm uses the system picker. Other unarmed callbacks receive no files.
4. Disarm and clear callbacks on timeout, denial, Stop, page change or finish. Distinguish files passed to the input from a verified site upload. Submission is its own operation and can need a separate approval.

Current upload behavior is in `web/src/main/kotlin/dev/androidagent/web/UploadFiles.kt:28-63`, `web/src/main/kotlin/dev/androidagent/web/BrowserSession.kt:354-404`, `web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:385-435` and `PROGRESS.md:188-225`.

## Threading and data

- Keep WebView, chooser and touch work on Main. Resolve DNS, canonical files and blocking CDP I/O off Main. Serialize page operations, but do not hold browser locks during approval, UI attachment or callbacks that can reenter. On resumption reacquire the owner and revalidate the operation. (`web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:183-237,627-684`, `web/src/main/kotlin/dev/androidagent/web/BrowserSession.kt:318-384`.)
- Keep CDP target, frame refs, live pages, layout choice, ownership and armed chooser in memory. Start a new chat's browser in mobile layout. Persist mutation reservations and redacted timings/receipts through app-bound ports. Leave page text, script bodies, form data and URL query values out of diagnostics. (`web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:109-168,437-467`, `web/src/main/kotlin/dev/androidagent/web/BrowserTimings.kt:17-82`, `docs/rebuild/06-settings-and-ux.md:61`, `docs/rebuild/07-constraints.md:55-72`.)
- Apply URL policy on navigation, resources, service workers and before reads/actions. Reject private, local and disallowed addresses, including literal and NAT64 cases. Close a blocked page before yielding content. Refuse mixed content, general file/content access, third-party cookies, site permissions, unsolicited popups and automatic downloads. (`web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:304-370`.) Keep an explicit release gap for redirects, DNS rebinding and WebSockets until network-level tests prove enforcement. (`web/src/main/kotlin/dev/androidagent/web/AndroidBrowserHost.kt:334-346,520-537`, `docs/ARCHITECTURE.md:1531-1567`.)

## Product and constraints

Serves P15 browser, P12 approval, P07 Stop and P16 scoped upload. Apply the six browser rules in 07 plus action IDs, live approval, private data and canonical paths. Report browser permissions, target stale, blocked/covered, user-owned, invalid arguments, denied/stopped/expired, timeout and uncertainty as distinct outcomes. (`docs/rebuild/05-product-spec.md:111-117,149-163`, `docs/rebuild/07-constraints.md:55-72,109-118`.)

## Unit tests

| Given | Expect | Current test to port or extend |
| --- | --- | --- |
| Page A, page B, pool full or screen lease request | Page identity and layout stay scoped. Busy pages stay. Visible controls detach before phone input or return an explicit refusal. | `web/src/test/kotlin/dev/androidagent/web/AndroidBrowserHostTest.kt:46-135,171-203` |
| Nested frame, zoom, sticky overlay, smooth scroll, hidden wrapper, old reference | Correct touch and cursor space, blocked cover stays blocked, stale frame references refuse. Renderer loss invalidates all refs and preserves the reason. | `web/src/test/kotlin/dev/androidagent/web/BrowserIntegrationTest.kt:270-311,510-524,555-581,673-686` |
| Form target or focus changes during approval | No click/key with a stale grant. Safe GET link stays navigable. Stop and denial dispatch nothing. | `web/src/test/kotlin/dev/androidagent/web/BrowserIntegrationTest.kt:442-488,531-555,644-664,728-736` |
| Upload escaped file, multiple files to single chooser, repeated callback, old run | No unauthorized file leaves the chat. The chooser resolves once and Stop clears the arm. A simulated remote caller's request reaches the same broker and receives its answer. | `web/src/test/kotlin/dev/androidagent/web/BrowserUploadTest.kt:37-56,87-115` |
| Slow page, Back, connection loss before or after the first mutation | Bounded settle, normal SPA navigation, read failure distinct from uncertain write, no replay. | `web/src/test/kotlin/dev/androidagent/web/BrowserIntegrationTest.kt:155-201,605-635,664-673` |
| Private/NAT64 addresses, blocked child frame, cancelled pointer | Deny before observation, and reset the input stream on cancellation. Use separate network-integration evidence for redirect/rebinding/WebSocket protection. | `web/src/test/kotlin/dev/androidagent/web/WebUrlPolicyTest.kt:18-41`, `web/src/test/kotlin/dev/androidagent/web/BrowserIntegrationTest.kt:623-635,736` |

## Corrections

- Added WebView platform restrictions and renderer-loss recovery from P15.
