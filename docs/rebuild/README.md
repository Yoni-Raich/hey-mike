# Hey Mike rebuild

Use this handoff to rebuild Mike on a side branch of the same repository. The rebuilt app first runs next to current Mike under a temporary application ID, then ships as an in-place update over current Mike with the same application IDs, the same signer, a higher versionCode and a mandatory migration of existing data. The source baseline is commit `21ef985b` on `origin/dev`. Keep current Mike shipping until the new app passes parity on a real phone using the exact signed release APK, an upgrade over current Mike passes, and the owner approves the switch. (`app/build.gradle.kts:9-29`, `AGENTS.md:37`, [Release goal](05-product-spec.md#release-goal), [Switch decision](09-parity-test-plan.md#switch-decision).)

The working branch is `rebuild/next`, created from `origin/dev` at `83a708d8`. The imported specs describe `21ef985b`. Before porting the runtime or ADB pairing, review the changes between those two commits. See the commit rules in [AGENTS.md](../../AGENTS.md#workflow).

## Reading order

Open the [chat workspace demo](prototypes/chat-workspace.html) to review the library, search, new chat, model settings and run status as one flow. A wide window shows the library beside the chat and adds the desktop host overview. The demo uses sample chats and connections. Changes last until reload.

The [mid-run input demo](prototypes/active-chat.html#during-run) opens with a draft while Mike is working. Try applying it to the current task or sending it next. The button labels are under review.

For the first chat design review, open the [Figma prototype](https://www.figma.com/proto/ooc4bWEszc8xNvvuR4MTyh/Hey-Mike-Active-chat?node-id=1-295&starting-point-node-id=1%3A295) or open the [offline HTML demo](prototypes/active-chat.html) in a browser. It covers sending, streaming, answering and stopping. This is a design draft for feedback.

| Read | What it gives you |
| --- | --- |
| [01. History](01-history.md) | The commit timeline, feature changes, churn and removed experiments. Use it to trace how a behavior arrived or why it went away. |
| [02. Lessons from history](02-lessons-from-history.md) | Failures and working fixes across Android, engines, SSH, the browser, security, UI and releases. |
| [03. Inventory](03-inventory.md) | What exists at the source baseline, including screens, app settings, model tools, Android entry points, saved records and integrations. |
| [04. Problems](04-problems.md) | Where current code duplicates features, keeps competing state or makes UI, settings and tests hard to change. |
| [05. Product spec](05-product-spec.md) | The P01–P23 feature requirements, what the user sees and the proposals to drop or defer. |
| [06. Settings and UX](06-settings-and-ux.md) | The settings registry, screen routes, shared components, run labels, Hebrew/RTL behavior and accessibility. |
| [07. Constraints](07-constraints.md) | The platform, packaging, privacy, safety and testing rules that the implementation must meet. |
| [08. Architecture](08-architecture.md) | Module ownership, dependency rules, the run model, tool dispatch and constraint owners. Read this before the module specs. |
| [Module specs](#module-specs) | Public contracts, failure paths and tests for each module. Use the relevant files when building a work package. |
| [09. Parity test plan](09-parity-test-plan.md) | The P01–P23 checks, fixtures, physical phone procedure and evidence needed for the switch. |
| [10. Build plan](10-build-plan.md) | The order of work, dependencies, port choices and the checks that close the big risks early. |

Use 03 for current behavior, 05 for what must ship, 07 for rules that must hold, and 09 for proof. Follow the same P01–P23 ID from the product spec into its parity checks. Treat any item marked **Assumption** as a design choice still to be proved or confirmed.

### Module specs

| File | What it gives you |
| --- | --- |
| [App](specs/app.md) | App wiring, Android entry points, services, notifications, updates and shutdown. |
| [Contracts](specs/contracts.md) | Shared IDs, typed results and the public interfaces used by modules. |
| [Session](specs/session.md) | Chat threads, the run reducer, queue, engine handoff, children and Stop. |
| [Tool gateway](specs/tool-gateway.md) | Tool registration, scoped access, approvals and the first-reply claim, the screen lease, action receipts and the `user_memory` tool. |
| [Accounts](specs/accounts.md) | Sign-in, account isolation, catalog and usage reads, reset banks, and recovery at limits. |
| [Storage](specs/storage.md) | Sessions and durable records, migrations, workspace files, the memory profile and safe file moves. |
| [Settings](specs/settings.md) | Typed setting definitions, owner bindings, editors and allowed entry points. |
| [UI](specs/ui.md) | Compose screens, shared components, status labels and accessible navigation. |
| [Codex](specs/engine-codex.md) | App-server protocol, tools, native history, skills and realtime voice handoff. |
| [Claude](specs/engine-claude.md) | Stream JSON, MCP, CLI sign-in, native history and background turn handling. |
| [Antigravity](specs/engine-antigravity.md) | Computer-only ACP, model and quota reads, peer reuse and tool schema limits. |
| [Runtime](specs/runtime.md) | Native packaging, process launch and isolation, verified updates and the HTTPS tunnel. |
| [Transports](specs/transports.md) | Local process and computer links, SSH trust, relays, SFTP and Desktop handoff. |
| [Desktop host](specs/desktop-host.md) | The Mike app on the computer: pairing, pinned keys, host-owned runs, files and the SSH fallback. |
| [Connect](specs/connect.md) | Android provider discovery and trust, SDK compatibility, and per-capability calls. |
| [Device](specs/device.md) | Native Android actions, Accessibility and Wireless ADB. |
| [Browser](specs/browser.md) | Per-chat WebView, page ownership, allowed destinations, input and uploads. |
| [Voice](specs/voice.md) | Realtime connection, microphone and playback, routing, transcripts and cleanup. |
| [Automations](specs/automations.md) | Standing rules, event sources, alarms, action limits and history. |
| [Panels](specs/panels.md) | Agent forms, saved panels, widgets, notices and scoped panel actions. |
| [Workflows](specs/workflows.md) | Live plans, saved workflows, app knowledge and verified resume points. |

## Key decisions

- Build on a long-lived side branch of `Yoni-Raich/hey-mike`, in its own Gradle root inside the repository, while `dev` keeps shipping current Mike. Use the temporary IDs `dev.heymike.next` and `dev.heymike.next.dev` only for the side-by-side period, which starts with fresh sign-in and data. Ship the final release as an in-place update over `dev.androidagent.app` and `dev.androidagent.app.dev` with the same signer and a higher versionCode. Migrate every current store, and keep the fully-qualified names of system-bound components. ([App identity](10-build-plan.md#app-identity-and-repo), [Migration and device transfer](specs/storage.md#migration-and-device-transfer).)
- A move to a new phone through Android device-to-device transfer brings memory, sessions, history, settings, computers, workflows and automations. Sign-ins and device-bound secrets stay behind, and the app asks the user to sign in again. **Assumption:** device transfer works for this sideloaded app. An early two-phone check proves it, and an in-app export is the fallback. ([07 private data](07-constraints.md#standing-rules-permissions-and-private-data).)
- Add a desktop host app that owns the computer link and runs the computer engines locally. SSH stays as a fallback route. ([P23](05-product-spec.md#p23-desktop-host-for-computers), [Desktop host](specs/desktop-host.md).)
- Use one run model, one tool gateway and approval broker, one Settings registry and shared UI components. Chats can run in parallel. One run holds the screen at a time. Each run shows one live wait, in order approval, question, then blocking form, and only the first reply to it is sent. Stop closes admission for new actions before signaling the engine. (`core/src/main/kotlin/dev/androidagent/core/Contracts.kt:587-639`, `AGENTS.md:16-17`, [Run and session state](08-architecture.md#run-and-session-state), [Tools, approvals and Stop](08-architecture.md#tools-approvals-and-stop).)
- Keep engine protocols behind adapters. Prove the native runner and its access limits early on signed ARM64. Keep Mike Connect compatible at the wire level and verify the package and signer for each edition. ([Engines and transports](08-architecture.md#engines-and-transports), [Early work](10-build-plan.md#a-start-the-repo-and-test-the-hardest-assumptions).)
- Keep one personal memory profile on the phone, owned by the new app. Every engine gets it as quoted background, the `user_memory` tool edits it, and a tool-less nightly run learns from recent chats. ([P22](05-product-spec.md#p22-personal-memory-across-chats), `core/src/main/kotlin/dev/androidagent/core/UserMemoryStore.kt:76-96`.)
- Record parity per route and build. Remote Claude upload approval, Antigravity quota on a phone and Linux quota fetch still need the live checks listed in 09. So do live waits on every surface, a real computer outage inside the relay window, a populated Antigravity reset bank, and the nightly memory wake under Doze. (`PROGRESS.md:3-19,42-55,92-148,182-186,218-225`, [Parity test plan](09-parity-test-plan.md).)

## Open questions for the owner

- Approve the labels for the temporary-ID app, and whether its Dev edition needs a Connect trust entry. ([App identity](10-build-plan.md#app-identity-and-repo).)
- Decide whether to keep cloud backup off. The proposal keeps it off and allows only device-to-device transfer. Also decide whether to raise minSdk to 31, because on an Android 11 source phone `allowBackup=false` turns off device transfer as well. ([Migration and device transfer](specs/storage.md#migration-and-device-transfer).)
- Decide whether to add a cloud relay for the desktop host outside the LAN and Tailscale. It costs money to run and routes traffic through a third party. ([Desktop host](specs/desktop-host.md#network-route).)
- Choose how the desktop host installer is signed and which update channel it uses. ([Desktop host](specs/desktop-host.md).)
- Confirm the Linux host scope. The proposal starts with a headless user service on Ubuntu LTS. ([Desktop host](specs/desktop-host.md#runtime-shape).)
- Confirm the memory defaults: memory and nightly learning on at 03:00 local time. (`core/src/main/kotlin/dev/androidagent/core/UserMemoryStore.kt:37-53`, [P22](05-product-spec.md#p22-personal-memory-across-chats).)
- Approve proposed removals and behavior changes, including the optional WebSocket voice path, richer Connect payloads, unattended provider writes, the saved-chat read grant and an explicit new-chat permission default. ([Product spec](05-product-spec.md).)
- Choose the phones, Android versions, computer routes and provider apps required for the switch. Approve any change to the required parity scope before sign-off. ([Run the gate](09-parity-test-plan.md#run-the-gate), [Switch decision](09-parity-test-plan.md#switch-decision).)

## Review log

Reviewed commit `3a6143a1` and all 31 rebuild files. The checks below used source and history. Live results remain in the cited repository records.

- Checked app and sample manifests, Compose screens, preference stores, tool catalogs, state types and Android actions. Added the Assistant screenshot flow, WebView restrictions and renderer recovery, protected IME probe, Settings destinations and the two APK install paths.
- Corrected history and lessons on vault storage, Accessibility tests, alarm timing, voice, Claude context and slider precision. Aligned module ownership for route identity, Stop, native authority and action receipts.
- Linked each of the 41 current tool names to a parity area. Checked all 21 product areas against 67 planned cases and five shared checks. Added coverage for live Antigravity tool registration, rule voice restrictions and Dev Debug entry points.
- Checked local links, cited paths, line ranges and commit hashes. No Gradle, phone or ADB checks ran in this pass.
- 2026-11-29: Rebased all files on `21ef985b`. Folded in the run gates and first-reply claim, SSH sign-in and relay recovery, Codex and Antigravity reset banks, and personal memory (P22). Linked 42 tool names and checked 22 product areas against 71 planned cases. Remapped citations of changed files and checked links, paths, line ranges and hashes. No Gradle, phone or ADB checks ran.
- 2026-11-29, owner decisions: The final release is an in-place update over current Mike, and a temporary ID is used only side by side. The work stays in the same repository on a side branch with its own Gradle root. Migration of every store is mandatory. Device transfer moves everything except sign-ins and device-bound secrets. A desktop host (P23) is added with SSH as the fallback. Added the per-store migration and transfer table, the component-name list, the migration and desktop host work packages, and the upgrade, transfer and host parity cases. Added the current device-transfer leak of the Codex sign-in to 04. Remapped citations and checked links, paths, line ranges and hashes. No Gradle, phone or ADB checks ran.
