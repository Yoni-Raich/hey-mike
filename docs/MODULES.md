# Where to change code

Start in the module that owns the behavior. Look at its tests before editing a caller.
For the exact projects in your checkout, run `./gradlew -q :moduleMap --no-daemon`
or `.\gradlew.bat -q :moduleMap --no-daemon` on Windows.
Each row points to direct local dependencies declared in api, implementation,
compileOnly and runtimeOnly. Test and variant scopes, external libraries and
transitive dependencies are outside this view.

## From a request to an answer

On Android, `AgentViewModel` connects the screen to app state. Use
`ChatEngines` for engine choices, `ComputerChatHistory` for remote Claude
history and `UpdateController` for app updates. `AgentCoordinator`
in `:core` manages the run and uses `TurnEvents` to check event IDs.
For [run lifecycle](ARCHITECTURE.md#run-lifecycle) changes, see
`AssistantResponseBuffer` for text, `RunApprovals` for permissions and
`RunToolCalls` for tool jobs. These helpers stay inside `:core`.
Engine adapters translate provider events. Phone
actions pass through `:device-tools`. Stop closes access to new actions before
interrupting work in progress. A completed action can still have effects.

On Windows, `:desktop-app` builds the node and connects it to `:desktop`.
The UI talks to `MikeNode` through `:node-contract`. Keep engine processes,
credentials and database access behind that interface.

## Adding a feature

1. Start in the module that owns the behavior below. Put production code in
   its existing source set and package. Put tests beside the module under
   `src/test` or `src/androidTest`. Keep screens and platform permissions in
   the app that displays them.
2. For a feature shared by both apps, define the smallest shared behavior
   first. Keep Android and Windows APIs in adapters. Use common storage tests
   for both stores. Keep the desktop UI on the node contract.
3. Extend an existing package first. Create a module when you need a separate
   platform boundary, reusable contract or independently tested implementation.
   Give it one job and a caller. Avoid a general helpers module.
4. For a new module, register it in `settings.gradle.kts` and add its build file.
   For any dependency change, run `:moduleMap`, explain the direction in the
   PR, update the table and run `:checkModuleMap` plus the affected tests.
   A cycle needs a design change. Move the shared contract down or pass in
   the dependency from the app that wires the pieces together.

## Keeping the repository clean

- Follow the [experiment workflow](../CONTRIBUTING.md#run-an-experiment).
  Merge only the accepted scope.
  Close the worktree after preserving the work. See the
  [worktree guide](../.agents/skills/worktree-lifecycle/SKILL.md).
- Keep scripts in `tools/`, build output in managed build folders and scratch
  files outside the checkout. Keep agent development skills in `.agents/skills/`
  and shipped phone skills in `app/src/main/assets/agent_stack/skills/`.
- Update existing docs first. Use [PLAN](PLAN.md) for priorities,
  [ARCHITECTURE](ARCHITECTURE.md) for design decisions and
  [PROGRESS](../PROGRESS.md) for dated checks and gaps.

## Module ownership

Each row lists what the module uses directly. CI checks these rows against
Gradle. Keep one row per module and use a dash (—) for no local dependencies.
The check compares names and dependencies. Reviewers judge the responsibility.
Even with a matching table, the check rejects cycles, dependencies on the
two app entry points and production dependencies on test support. When
adding a test helper module, include it in `testModules` in the root build.

### Shared code and engines

| Module | Owns | Direct dependencies |
| --- | --- | --- |
| `:core` | Run lifecycle, Stop, approvals, engine events and chat sync contracts | :connect-protocol, :text-rules |
| `:text-rules` | Text both apps share: direction, redaction, and how a problem is told and kept | — |
| `:pulse-icons` | The icon drawings both apps share, without a UI toolkit | — |
| `:ui-logic` | Chat presentation and state mapping shared by both apps | :core, :remote, :text-rules |
| `:engine-codex` | Codex protocol, threads and turn events | :core |
| `:engine-claude` | Claude protocol, threads and turn events | :core |
| `:mcp-loopback` | Local tool calls between an engine and its host | :core |
| `:remote` | SSH, remote engine routing, reconnect and chat link transport | :core, :engine-claude, :engine-codex, :mcp-loopback, :text-rules |

### Android

| Module | Owns | Direct dependencies |
| --- | --- | --- |
| `:app` | Android screens, permission prompts, background jobs and wiring | :a11y, :adb, :automations, :connect-host, :core, :device-tools, :engine-claude, :engine-codex, :mcp-loopback, :overlay, :pulse-icons, :remote, :runtime, :ui-logic, :voice, :web, :workspace |
| `:workspace` | Android sessions, local files and workspace setup | :core |
| `:runtime` | Android engine processes and network proxy | :core |
| `:device-tools` | Phone action gateway, dispatch and permission checks | :adb, :core |
| `:a11y` | Android accessibility service, screen reads and gestures | :core |
| `:adb` | ADB pairing, discovery and transport | :core |
| `:overlay` | Floating controls and visible Stop | :core |
| `:voice` | Realtime audio and microphone state | :core |
| `:automations` | Android rules, triggers and scheduling | :core, :voice |
| `:web` | In-app browser, navigation and page actions | :core |

### Windows

| Module | Owns | Direct dependencies |
| --- | --- | --- |
| `:node-contract` | Windows UI contract for state and actions | — |
| `:node` | Local node, chat actions and engine coordination | :core, :node-contract, :remote, :ui-logic |
| `:desktop` | Desktop screens, keyboard and focus | :node-contract, :pulse-icons, :text-rules |
| `:desktop-app` | Windows startup, tray, sync server and wiring | :desktop, :node, :runtime-desktop, :store-jvm, :text-rules |
| `:runtime-desktop` | Windows engine processes and local secret protection | :core, :remote |
| `:store-jvm` | Desktop sessions, database and files | :core |

### Connect and sample

| Module | Owns | Direct dependencies |
| --- | --- | --- |
| `:connect-protocol` | Wire types for connected apps | — |
| `:connect-sdk` | API for apps that connect to Mike | :connect-protocol |
| `:connect-host` | Android discovery, grants and calls to connected apps | :connect-sdk, :core |
| `:connect-sdk-testing` | Test helpers for apps using the SDK | :connect-sdk |
| `:samples:connect-clock` | Example app using the SDK | :connect-sdk |

### Test support

| Module | Owns | Direct dependencies |
| --- | --- | --- |
| `:node-testkit` | Shared node test helpers | :node-contract |
| `:node-conformance` | Checks for implementations of the node contract | :core, :node-testkit |
| `:store-testkit` | Shared storage tests | :core |

## Example change across both apps

For a history sync bug, follow the data in this order.

1. Check `SharedMessage` and `ChatSyncStore` in `:core`. Check the cursor after
   an empty page, a retry and a page with old message IDs.
2. Compare `LocalSessionStore` with the JVM store. A local deletion must survive a retry.
3. Check `DesktopChatSync` on Android, `ChatLink` in `:remote` and
   `ChatSyncServer` on Windows. Check both direct and SSH routes.
4. Run the [sync tests](TESTING.md#useful-commands). Report live pairing separately.

See [the development plan](PLAN.md) for open decisions and
[architecture notes](ARCHITECTURE.md) for the reasons behind these boundaries.
