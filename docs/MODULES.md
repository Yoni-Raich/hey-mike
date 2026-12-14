# Where to change code

Start in the module that owns the behavior. Look at its tests before editing a caller.
For the exact projects in your checkout, run `./gradlew -q :moduleMap --no-daemon`
or `.\gradlew.bat -q :moduleMap --no-daemon` on Windows.
Each row points to direct local dependencies declared in api, implementation,
compileOnly and runtimeOnly. Test and variant scopes, external libraries and
transitive dependencies are outside this view.

## From a request to an answer

On Android, `AgentViewModel` connects the screen to app state. `AgentCoordinator`
in `:core` manages the run. Engine adapters translate provider events. Phone
actions pass through `:device-tools`. Stop closes access to new actions before
interrupting work in progress. A completed action can still have effects.

On Windows, `:desktop-app` builds the node and connects it to `:desktop`.
The UI talks to `MikeNode` through `:node-contract`. Keep engine processes,
credentials and database access behind that interface.

| Change | Start here | Check next |
| --- | --- | --- |
| Android UI, permissions and wiring | `:app` | Compose screens and lifecycle |
| Run state, events and shared data types | `:core` | Coordinator tests and both callers |
| Chat rows, labels and direction | `:ui-logic`, `:text-rules` | Hebrew, English and mixed input |
| Engine protocols | `:engine-codex`, `:engine-claude` | Event mapping and cancellation |
| SSH, engine routing and remote sessions | `:remote` | Reconnect and host identity |
| Local tool bridge | `:mcp-loopback` | Tool access and cancellation |
| Android runtime and Windows processes | `:runtime`, `:runtime-desktop` | Runtime pins and process shutdown |
| Phone actions | `:device-tools`, `:a11y`, `:adb` | Gateway, accessibility and ADB permissions |
| Floating controls, audio and rules | `:overlay`, `:voice`, `:automations` | Stop, audio focus and rule triggers |
| In-app browser | `:web` | Navigation, page visibility and URL policy |
| Phone and computer storage | `:workspace`, `:store-jvm` | Shared cases in `:store-testkit` |
| Desktop UI and Windows app | `:desktop`, `:desktop-app` | Keyboard, tray and shutdown |
| Desktop state and actions | `:node-contract`, `:node` | `:node-testkit` and `:node-conformance` |
| Connect services | `:connect-protocol`, `:connect-sdk`, `:connect-host` | `:connect-sdk-testing` and `:samples:connect-clock` |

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
