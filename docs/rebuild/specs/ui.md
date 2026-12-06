# ui

## Purpose

Render the new app with one design system, small screen state holders and typed intents. Depend on `contracts`. `app` binds feature view snapshots and commands to caller-owned screen ports. Keep Android entry point lifecycle in `app`, provider data and domain policy in feature owners. (`app/src/main/java/dev/androidagent/app/ui/AgentUiModels.kt:98-171,359,488-494`, `docs/rebuild/04-problems.md:39-53`.)

## Public API

```kotlin
interface ScreenModel<State : Any, Intent : Any> {
    val state: StateFlow<State>
    fun accept(intent: Intent)
}

data class ChatScreenState(
    val chat: ChatId,
    val timeline: List<TimelineRow>,
    val composer: ComposerView,
    val run: RunView?,
    val reviews: List<ReviewView>
)

sealed interface ChatIntent {
    data class Submit(val input: ComposerInput) : ChatIntent
    data object StopChat : ChatIntent
    data class Jump(val item: MessageId) : ChatIntent
    data class OpenSettings(val destination: DestinationId) : ChatIntent
}

interface DestinationContent<State : Any, Intent : Any> {
    val id: DestinationId
    @Composable
    fun Render(state: State, send: (Intent) -> Unit)
}
```

Each feature gets its own state/intent pair. The app route selects the destination instance and supplies a scoped model. State exposes content, status and action availability, not engine or storage payloads. Render the same labels and action IDs in app, floating, assistant, notification and widget variants. Large Android system surfaces use native controls where needed. (`docs/rebuild/06-settings-and-ux.md:67-152`, `app/src/main/java/dev/androidagent/app/ui/AgentControls.kt:112-157`.)

## Screens, states and events

| Surface | Render and intents |
| --- | --- |
| Setup and permissions | Required, optional, preparing, ready, denied, restricted and repair states from owners. Shared destinations open the same setup and grant instructions. |
| Chat and library | Loading, empty, usable and scoped error. Stream ordered message and tool segments, fold details, copy/reader/media, safe links, pin/filter/search/project navigation and per-chat draft. One scroll coordinator yields to manual scroll. |
| Composer | Whole chips, attachment add/remove, engine/model/effort/context, skill and slash selection, plan, steer or queue. Keep unsupported controls disabled with explanation. Retry a failed action only where the owner permits. |
| Accounts, computers and settings | Render registry groups and typed editors with validation, pending, success/last saved and failure. Account/host setup uses safe secrets inputs and live availability. |
| Files and media | Use system camera, photo/file pickers and share flow. Show workspace records, remote preview on demand, image/video controls and a common transfer progress view. |
| Phone, browser and voice | Render tool wait/control, active screen owner, page state, permissions, mic and speaking/listening facts. Use the one run projection for Stop, with exact scope. |
| Reviews, questions and panels | Display-safe shared fields, typed choices, ownership and target. Support dismiss, timeout, stop, failed delivery and saved action/result states. Never decode wire methods or raw JSON. |
| Errors and recovery | Explain safe error and source, show available repair/retry/dismiss. Keep pending stop, applied effects and unknown outcomes distinct. |

Use the complete Material 3 roles and typography in 06. Apply content-based direction to text and per-line handling where mixed-language rows require it. Keep labeled, focusable 48 dp actions and support font scaling and TalkBack. Numeric panels use explicit precision. Use stable row keys, memoize groups and stop idle animation. (`app/src/main/java/dev/androidagent/app/ui/AndroidAgentScreen.kt:183-246`, `docs/rebuild/06-settings-and-ux.md:92-152`, `docs/rebuild/07-constraints.md:125-129`.)

Screens include the Memory editor (switches, hour, editor, backups, Update now and alarm repair), banked-reset rows on usage surfaces, the one live wait per run and a child's known or unknown outcome. (`app/src/main/java/dev/androidagent/app/ui/MemorySettings.kt:180-247,258-380`, `app/src/main/java/dev/androidagent/app/ui/UsageMeter.kt:220-249`, `core/src/main/kotlin/dev/androidagent/core/AgentRuns.kt:130-151`.)

## Errors, threading and persistence

Keep projection and reducers deterministic. Collect with lifecycle on main; do expensive formatting, image loading and projections off main where safe. Coalesce rendered snapshots, preserving the ordered source facts. Keep only ephemeral selection, focus and scroll state in UI. Durable drafts, settings, positions that are part of product records, secrecy and effects belong to their owners. Preserve typed loading, missing grant, stale, denied and unknown status. Ask trusted Android hosts to open system flows where needed.

Disable Update now while an update runs. Keep Save off until the draft is valid. Confirm Clear and Restore. Notices never show profile text. Show reset expiry and the reading age, and label a stale or not-yet-claimable reset.

## Features, constraints and unit tests

User presentation for P01–P23. Apply 07's consistent status, shared UX, accessibility and rendering performance constraints (`docs/rebuild/07-constraints.md:30-35,48,63,125-129,137`).

| Unit test | Expected result |
| --- | --- |
| Project one series of run snapshots into chat, overlay, widget and notification models | Same status meaning, valid actions, correct scope. Unknown outcome never appears as confirmed Stop. |
| Render streamed and final segments with multiple tool activities | Stable order and keys. Final text replaces the streamed segment once. |
| Replay scroll deltas and manual drag | One auto-follow writer yields, Jump to latest restores following. |
| Project narrow/large-text layout state and mixed Hebrew/English rows | Whole chips and readable action labels. Use companion Compose fixture for hit targets and direction. |
| Send a retry, review and settings action with stale IDs | State holder forwards only the scoped typed operation. Owner error remains visible and actionable. |
| Project a missing panel grant or deleted notification target | Exact reason shown with eligible recovery route, no generic success. |
| Open Memory busy, off, dirty and over limit, confirm Clear and Restore, and render reset rows that are empty, saved and not claimable | Each state shows its label and allowed actions. No row is drawn without a bank. Port `app/src/test/java/dev/androidagent/app/ui/MemorySettingsTest.kt:30-56`. |
