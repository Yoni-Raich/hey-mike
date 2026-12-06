# settings

## Purpose

Own one typed settings and destination registry. Depend on `contracts`. Features contribute definitions and bindings via `app`. Generate settings groups, editor selection, setup links and permitted panel shortcuts from those definitions. Values, OS state, secrets and trust decisions stay with their feature owners. Evidence for the old routing duplication and panel allowlist is in `app/src/main/java/dev/androidagent/app/ui/AgentSettings.kt:135-195,531-594` and [04](../04-problems.md).

## Public API

Declare contribution types, setting bindings and shared destination IDs in `contracts`. Implement the registry in `settings`.

```kotlin
data class SettingDefinition<T : Any>(
    val id: SettingId,
    val group: SettingGroup,
    val owner: OwnerId,
    val scope: SettingScope,
    val type: SettingType<T>,
    val default: T,
    val editor: EditorKind,
    val strings: SettingStrings,
    val entryPoints: Set<EntryPoint>,
    val availability: (SettingContext) -> SettingAvailability,
    val validate: (T, SettingContext) -> Outcome<T>
)

interface SettingBinding<T : Any> {
    val definition: SettingDefinition<T>
    fun observe(scope: ScopeRef): Flow<SettingState<T>>
    suspend fun write(intent: SettingWrite<T>): Outcome<Unit>
}

data class DestinationDefinition(
    val id: DestinationId,
    val group: SettingGroup,
    val owner: OwnerId,
    val scope: SettingScope,
    val strings: SettingStrings,
    val entryPoints: Set<EntryPoint>,
    val requiredTrust: ReviewRequirement
)

interface SettingsRegistry {
    val groups: List<SettingGroupView>
    fun open(request: SettingsOpen): Outcome<SettingsTarget>
}
```

`app` assembles registrations once, validates uniqueness/type/editor compatibility and freezes them before navigation. Erase generics only at the UI binding boundary with a type-checked editor adapter. A destination registration binds a feature screen and its scope verifier separately from saved values. `SettingsOpen` carries source (screen, panel, setup, notification) and validated scope. Keep app-owned security changes outside panel action payloads.

Register Memory as an app-wide Settings screen, with the profile store behind the enabled, nightly learning and local hour bindings. The page binds typed Save, Revert draft, Clear, Update now and Restore actions. Require confirmation for Clear and Restore. Keep the profile and backups in [storage](storage.md). HEAD opens Memory from Settings > How Mike works and leaves it outside the panel allowlist. (`app/src/main/java/dev/androidagent/app/ui/AgentSettings.kt:331-339,549,565-578`, `app/src/main/java/dev/androidagent/app/ui/MemorySettings.kt:99-147,233-247,323-380`.)

## States, events and storage

| Event | Behavior |
| --- | --- |
| Open group or detail | Resolve stable ID, source and scope. Show current value and availability or a reason and recovery action. |
| Change editable value | Validate type, scope, model/catalog rules and authorization at the owner. Show pending; commit then display saved value. On failure keep last value and show inline error. |
| Return from Android Settings | Query OS grant and bound/active capability. Refresh dependent controls with the live observation. |
| Panel requests shared control | Only explicitly allowed destinations. Model picker limited to the chat. Account login, secret fields and grant review remain app-owned trusted screens. |
| Catalog changes or item is removed | Preserve a saved choice while loading. Show reason, repair or nearest valid route when unavailable. |
| Change memory schedule | The master and nightly switches default on. The local hour defaults to 03:00 and accepts 0–23. Rearm or cancel after a committed setting change. With memory off, pause automatic use and leave profile edits available. With only nightly learning off, keep Update now available when idle. Show inexact timing and the existing exact-alarm repair link when needed. |
| Open Usage | Read reset banks with window status and reading age. Use the active Codex account or the current Antigravity computer. Keep expiry and any unclaimable status in the shared read display. |

Use the five rebuild groups and eight definitions for 11 effective values in [06](../06-settings-and-ux.md#registry-definitions). The default and chat approval picks are separate. The model/effort editor houses separate Codex and Claude defaults. Account and computer forms, ADB setup, consent, usage, send grants, files and saved panels are linked records and setup pages. Keep the native add-computer destination. Reuse one scoped editor with the same validation in Settings, composer, onboarding and supported panels. Memory values live in the profile's `state.json`. Reset banks are read data from the accounts owner. (`core/src/main/kotlin/dev/androidagent/core/UserMemoryStore.kt:37-53,86-104,128-145`, `app/src/main/java/dev/androidagent/app/ui/MemorySettings.kt:105-139,258-334`, `app/src/main/java/dev/androidagent/app/ui/AgentSettings.kt:1315-1319`, `core/src/main/kotlin/dev/androidagent/core/AccountUsageBook.kt:27-44,55-79`.)

Keep registration pure and editing asynchronous. Collect stores by visible scope and cancel observers on route change. No feature values, credentials or OS results live in this module's storage. Registry errors include Duplicate, Unknown, Forbidden source, Wrong scope and Editor mismatch. Owner errors pass through the common safe error contract.

## Features, constraints and unit tests

P01–P03, P05–P06, P09–P14, P16, P18–P22. Apply [07](../07-constraints.md) for live capability, trusted user review, private data and shared UI rules.

| Unit test | Expected result |
| --- | --- |
| Register duplicate IDs, incompatible editor and missing owner | Registry compilation fails before drawing. |
| Open one setting from Settings, composer and a permitted panel | Same editor and rules, correct scope. Unlisted panel destination is denied. |
| Change a chat approval and reject a default write | Chat edit leaves default intact. Failed default write keeps old value. |
| Lose ADB/overlay capability while system Settings is open | Returning reloads live status and exposes the right repair action. |
| Persist a model pick and refresh to unknown or pending | Saved pick stays. Pending and unavailable states show separate reasons. |
| Add a sample feature definition | Hub, group, row, validation and deep link derive from the one contribution. |
| Open Memory from Settings, a panel and an invalid scope | Only the trusted Settings route opens the editor. A scoped backup action cannot restore a different record. |
| Submit an invalid memory hour or an oversize profile | Keep the last saved values and explain the invalid input. Revert changes only the draft. Clear and Restore need their own confirmation. |
| Toggle memory and nightly learning, then return from Android alarm settings | Off disarms learning and keeps edits available. Nightly off leaves manual update available while idle. Recheck the grant and show the current schedule and repair state. |
| Open Usage for a saved account or computer | Show that scope's latest permitted reading. Keep every reset display read-only. |
