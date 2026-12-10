# T3 Code: lessons for Mike Desktop

Source: `github.com/pingdotgg/t3code`, shallow clone of `main` at `9e6c4996` (2026-12-07), in
`scratchpad/t3code-src`. Nothing was installed, built or run. Paths below are relative to that root.

Markers: **[read]** = seen in source or the repo's own docs (`docs/internals`, `docs/user`, which are
detailed and current). **[inferred]** = my reading or JVM-side advice, not in their code.

Layout differs from what the prompt assumed in one way: the desktop app is not a self-contained
client. It is an Electron shell around the *same* web UI (`apps/web`) plus a bundled copy of the Node
server (`apps/server`). Mobile (`apps/mobile`, React Native) is a pure remote client. Ten agent
providers are supported; Codex and Claude are first-class.

---

## 1. Architecture

**Conclusion: one server per machine owns everything (agents, files, state); every UI, including the
desktop window on the same PC, is a remote client over authenticated WebSocket RPC.** [read]

- **Processes.** Electron main → spawns the server as a child process (Electron binary with
  `ELECTRON_RUN_AS_NODE`), passes a bootstrap secret on fd 3 (stdin for WSL), waits for a
  "serverReady" line on a control fd, restarts on crash with 500 ms → 10 s backoff
  (`apps/desktop/src/backend/DesktopBackendManager.ts`). The renderer loads the web app and connects
  to that server like any browser would (`apps/desktop/src/backend/DesktopLocalEnvironmentAuth.ts`).
  The server spawns agent CLIs. Native helpers never load in Electron main
  (`docs/internals/01_architecture.md`).
- **Packages.** `packages/contracts` (typed wire schema, shared by all clients), `packages/client-runtime`
  (connection + state shared by web/desktop/mobile), `packages/provider-core` (adapter interface),
  `packages/effect-codex-app-server` (generated Codex app-server JSON-RPC client),
  `packages/provider-*` (others), `packages/ssh`, `packages/tailscale`. Effect-TS everywhere.
- **UI ↔ server.** HTTP + one WebSocket per environment; short-lived WS tickets minted over HTTP so
  long tokens never sit in socket URLs; every RPC checks its own scope
  (`apps/server/src/auth/RpcAuthorization.ts`). Subscriptions push deltas with a replay cursor.
- **State.** `~/.t3/userdata/statev2.sqlite` (`apps/server/src/config.ts:157`), plus `settings.json`
  and `keybindings.json` in the same folder. Orchestration is event-sourced: an orchestrator decides
  events without I/O; events, projections, command receipts and "outbox effects" commit in one SQLite
  transaction; an effect worker runs side effects (start turn, capture checkpoint) after commit
  (`apps/server/src/orchestration-v2/Orchestrator.ts`, `EventSink.ts`, `EffectWorker.ts`). Checkpoints
  are hidden Git refs. Client preferences live in the client; environment defaults live on the server.

Relevance [inferred]: this is the same split Mike needs for phone↔desktop (one owner per chat, others
are clients). The "intent committed ≠ side effect done" rule and server-held queue map well onto our
`AgentRuns` / coordinator.

## 2. Starting and supervising engines on Windows

**Conclusion: they never trust PATH, `.cmd` shims or `shell:true`. They resolve every CLI to a real
`.exe`, keep a pinned, checksummed managed Codex, run Claude through the Claude Agent SDK with their
own spawn hook, and kill trees with `taskkill /T /F`.** [read unless marked]

- **Codex binary.** `apps/server/src/provider/CodexInstallation.ts`: a managed install pinned per
  platform (`win32-x64`, `win32-arm64` … v0.166.0) with URL, SHA-256 and size; downloaded from
  GitHub releases into `<baseDir>/tools/codex/<version>/`, an `active.json` pointer, validation by
  running it, hourly update check against `registry.npmjs.org/@openai/codex/latest`. Running sessions
  hold a *lease* on their version directory, so pruning never deletes a binary in use. A user's own
  `codex` on PATH is used as-is and never updated. Compatibility ranges (broken / recommended
  versions) come from a remotely refreshed manifest, not constants
  (`apps/server/src/provider/providerCompatibility.ts`, `model-manifest.json`).
- **Codex process.** `codex app-server -c thread_unload_delay_secs=0 <user launch args>`
  (`provider/codexLaunchArgs.ts`). **One app-server is shared across threads** of an instance; a
  second `initialize` is rejected, and an initialize timeout retires the whole shared process so the
  next turn spawns a fresh one (`orchestration-v2/Adapters/CodexAdapterV2.ts` ~2365–2410). Steering
  uses `turn/steer`; stop uses `turn/interrupt`.
- **Claude.** Driven via `@anthropic-ai/claude-agent-sdk` with a custom `spawnClaudeCodeProcess`
  (`orchestration-v2/Adapters/ClaudeAdapterV2.ts` ~1938–1975). On Windows the SDK skips PATH/PATHEXT
  and cannot run shims, so `provider/Drivers/ClaudeExecutable.ts` resolves `claude.cmd` to the real
  file: npm's `node_modules/@anthropic-ai/claude-code/bin/claude.exe`, older `cli.js`, the WinGet
  package `claude.exe`, or the target parsed out of a pnpm launcher line. It also records the
  realpath at start, to detect that `claude update` replaced the binary under a live session.
  Updates go through `claude update` only when the install is provably native
  (`Drivers/ClaudeMaintenance.ts`); npm/mise installs use their package manager; ambiguous installs
  stay manual (`docs/internals/03_providers.md`).
- **PATH and shims.** `packages/shared/src/shell.ts`: own PATH+PATHEXT resolver with a 30 s
  success-only cache (misses never cached, so a fresh install is found at once); reads the *user's*
  PATH from `pwsh`/`powershell -NoProfile` (then with profile, for fnm) and appends known CLI dirs
  (`%APPDATA%\npm`, Volta, pnpm, scoop, `~/.local/bin`, `~/.bun/bin`); de-duplicates `Path`/`PATH`
  keys. `npmShimExecutable` parses npm cmd-shims to their `.exe` "so direct spawning keeps them in
  libuv's kill-on-close job". Only when a `.bat/.cmd` must run is a single escaped command line built
  for `shell:true`. Env vars set per instance are upper-cased on Windows so they win over inherited
  spellings (`packages/provider-core/src/server/instanceEnvironment.ts`).
- **Process trees and consoles.** `taskkill.exe /PID n /T /F` from System32, with a non-zero result
  treated as failure (`packages/provider-acp/src/server/AcpSessionRuntime.ts` ~1049). `detached` is
  *off* on Windows because it gives the child its own console and breaks stdio pipes through shims.
  `windowsHide: true` on every spawn (`grep windowsHide apps/server/src`). Spawns happen in **worker
  threads** because `CreateProcess` can block for seconds (antivirus), and a global lock wraps spawn
  because Windows makes stdio pipes inheritable during `CreateProcess`, so a concurrent child can
  hold another's output open (`apps/server/src/process/SpawnWorker.ts` lines 13–66). Git: prefer
  `mingw64/bin/git.exe` over the `cmd\git.exe` launcher (`preferGitForWindowsBinary`).
- **Sign-in.** They never touch credentials. Claude: run unmodified `claude auth login --<method>`,
  pipe the one-time code from claude.ai into its stdin, confirm with `claude auth status --json`
  (`provider/ClaudeAuth.ts`). Codex: a short-lived `codex app-server` drives `account/login/start`,
  shows device code or browser flow, waits for `account/login/completed` (`provider/CodexCliAuth.ts`);
  a friendly message maps "device code login is not enabled".
- **Config folders.** Multiple accounts = multiple *provider instances*, each with its own
  `CLAUDE_CONFIG_DIR` (never change `HOME`: it hides keychain credentials, `Drivers/ClaudeHome.ts`)
  or `CODEX_HOME` / "shadow home" (`Drivers/CodexHomeLayout.ts`). Threads can switch only between
  instances sharing the same config dir. Status probes must stay passive: never open a session that
  starts MCP servers or hooks (`docs/internals/03_providers.md`).
- **Crash leftovers.** On Linux they record each provider PID + start time and kill survivors of a
  previous server at startup (`process/providerProcesses.ts`); no equivalent on Windows.

JVM notes [inferred, verify]: `ProcessBuilder` can launch `.cmd` via CreateProcess but with the
"BatBadBut" quoting risk, so copy their rule: resolve to `.exe`. Use `ProcessHandle.descendants()`
or `taskkill /T /F` for trees; confirm the JDK passes `CREATE_NO_WINDOW` for children of a `javaw`
GUI process; Java has no libuv job object, so a Windows Job Object (via JNA) is the equivalent of
"children die with the app".

## 3. Desktop UX worth adopting

**Conclusion: the strongest ideas are the thread lifecycle (Active / Working / Settled / Snoozed),
server-held queue with a one-key "steer now", approvals and questions docked in the composer, and a
right-side tab panel so the main chat never leaves the screen.** [read from `docs/user/*` and
`apps/web/src/components`]

- **Window layout.** Left sidebar (resizable; drag past minimum to hide, hover left edge to restore),
  centre chat, **right panel with tabs**: Browser, Terminal, Files, Diff, Pull request, Side chat,
  Device; `mod+W` closes a tab, `mod+Shift+T` reopens. Subagents and linked threads open as right
  tabs so the main thread stays visible (`docs/user/thread-sidebar.md`, `RightPanelTabs.tsx`).
- **Sidebar.** Sections **Pinned → Active → Working → Snoozed → Settled**. Running threads collapse into
  *Working* and jump back to the top of Active when they finish, fail or need input, so "needs me"
  floats up. **Settle** = done for now (any new message reopens); **Snooze** = hide until a time,
  wakes early on approval/question/error; **Archive** = out of search. Auto-settle after 7 idle days.
  Every hide action gets a 5 s Undo toast (`mod+Z`). Drag files onto a row to attach to that thread.
  Project grouping is an opt-in "Labs" mode. Why it works: with many parallel chats the list is
  sorted by *who needs attention*, not by project.
- **Composer.** Live Markdown; up to 100 attachments; pastes ≥32 KiB become a text attachment;
  uploads start on attach and send waits for them. Model picker (`mod+Shift+M`) is two-pane
  (providers left, models right, effort levels to the right of a model); separate menus for effort
  (`mod+Shift+E`), permission mode (`mod+Shift+A`: Supervised / Auto-accept edits / Auto / Full access,
  only modes the engine enforces natively), host (`mod+Shift+H`). `/` commands, `$` skills, `#` PRs,
  `@` threads, context chips. **Prompt stash** `mod+S`; ArrowUp recalls earlier prompts;
  `mod+Enter` in a new thread sends it in the background and opens a fresh draft.
- **Running turn.** Tool calls render as grouped, expandable summaries (command, status, exit code;
  live tail of output) with "Open diff" per file; per-client setting *Show all / Hide successful /
  Hide all / Zen* (Zen shows only prompt + final reply); approvals, questions and errors always show
  (`docs/user/activity-log.md`, `chat/WorkLog.tsx`, `TimelineWorkGroupRows`). Elapsed timer; a
  "Starting" state only from real engine signals, never timers (`docs/internals/03_providers.md`).
  Diff pane sources: this turn / uncommitted / branch / commits; select lines to send review comments
  back as chips (`docs/user/diffs.md`).
- **Approvals.** Shown in the composer area. Two primary buttons, **Decline** and **Approve**; a "more"
  menu with **Always allow this session** and **Cancel**; engine-provided option labels pass through
  unchanged (`chat/ComposerPendingApprovalActions.tsx`). Subagent approvals surface in the parent with
  the subagent's name. On Claude, typing a reply while an approval is pending declines it *with that
  text as feedback*.
- **Questions.** Panel replaces the composer: one question at a time with progress, keys **1–9** pick
  an option, single-select auto-advances after 200 ms, free-text "other" answer, Dismiss; text
  direction detected per question (RTL aware) (`chat/ComposerPendingUserInputPanel.tsx`).
- **Queue vs steer.** Per-client default "Queue" or "Steer"; `mod+Enter` does the opposite one-off.
  Queued messages are held **on the server** and shown at the end of the thread with *Send now /
  Edit / Remove*; `Ctrl+Enter` (empty composer) sends the oldest queued item now; `Alt+Up` edits the
  last queued one. Stop or restart *pauses* the queue; "Resume" in an empty composer continues.
  Claude steers wait until current tool calls finish (`docs/user/composer.md`).
- **Shortcuts / palette.** `mod+K` palette searches threads across all machines by title, branch, PR
  and message text, plus actions (`>` prefix on iPad). Keybindings are a JSON array with VS Code-style
  `when` clauses (`turnRunning`, `composerFocus`, `terminalFocus`…), editable in Settings, last rule
  wins (`docs/user/keybindings.md`, `apps/server/src/keybindings.ts`). `mod+1..9` jump to threads.
  Quit is **hold `Ctrl+Q` 1.2 s or double-press** to avoid killing running agents.
- **Notifications.** Desktop notification + dock badge for "needs input" and "completed", suppressed
  when the window is focused on that thread, when snoozed or archived; each request notifies once; a
  5 s grace avoids double pings (`ThreadNotificationCoordinator.logic.ts`). Optional window-title
  prefix "Working / Needs approval / Needs your input".
- **First run.** Welcome page: Codex, Claude listed first; **Set up** walks Install (vendor installer,
  "Show command") → Sign in (**Open** button, nothing opens by itself) → paste code if shown.
  "Set up all" installs in parallel then signs in one by one. Only one ready agent needed to start.
  It also imports recent Claude/Codex sessions from disk (best effort, last 200 messages)
  (`docs/user/welcome-page.md`).
- **Settings.** Sections: General, Chat, Threads, Providers (one card per instance: config dir, launch
  args, env vars with "Sensitive" flag, custom models, Update now), Environments, Sharing & access,
  Keybindings, Appearance, Tools (MCP), Voice, Diffs, Maintenance, Labs, About, Archive.
- **App updates.** electron-updater over GitHub, Stable/Nightly track; one sidebar **Update** button
  updates engines + servers + app together, hover previews what, confirm shows skipped machines and
  how many threads will pause; restart countdown with **Later**; **Continue threads after restarts**
  resumes interrupted turns (gives up after 3 crash loops). Engines: running chats keep their old CLI
  until they end (`docs/user/updating.md`, `apps/desktop/src/updates/`).

## 4. Pairing and remote access

**Conclusion: identity is "an environment issues its own scoped sessions"; transport is plain
HTTPS + WebSocket to the host (LAN, Tailscale, SSH tunnel, or their Cloudflare tunnel); pairing is a
one-time 12-char code in a URL fragment, exchanged for a DPoP-bound session.** [read]

- **Pairing.** Code alphabet `23456789ABCDEFGHJKLMNPQRSTUVWXYZ`, length 12
  (`packages/contracts/src/auth.ts:293`), one-time, 5 min default TTL
  (`apps/server/src/auth/PairingGrantStore.ts:326`). URL `https://host/pair#token=CODE` plus app link
  `t3code://pair`, shown as a terminal/QR (`apps/server/src/cli/pair.ts`). Secret in the fragment so it
  never reaches a hosted origin, then stripped from history (`apps/web/src/hostedPairing.ts`).
- **Auth.** Session tokens bound to a client key via DPoP (`auth/dpop.ts`); scopes narrow only
  (`orchestration:read`, `terminal:operate`, `filesystem:write`…); per-RPC scope checks; sessions
  unused 30 days must re-pair; HTTPS-paired tokens never downgrade to HTTP; a route is verified to
  answer as the expected environment ID before credentials are sent (`docs/internals/04_environment-auth.md`,
  `05_remote.md`). Revocation lives in *Settings → Sharing & access*.
- **Routes.** A host has several routes (LAN, Tailscale, SSH, relay); client tries in priority order
  and returns to faster routes at home. Desktop-managed SSH downloads the runtime to `~/.t3/runtime`
  and forwards ports (`packages/ssh/src/tunnel.ts`; stops a remote server only if it started it).
- **T3 Connect** (cloud relay, `infra/relay`, `apps/server/src/cloud/CloudLink.ts`): relay only mints
  DPoP-bound bootstrap credentials; data flows directly to a Cloudflare tunnel hostname. Optional
  "require approval for new devices".
- **Linked environments** (machine ↔ machine, beta): one server signs in to the other's `/mcp` as an
  OAuth client; links are one-way, carry an access ceiling, expire after 30 days idle
  (`apps/server/src/peer/PeerLinks.ts`). Linked threads are read through the *same* thread stream,
  read-only (`peer/PeerThreadRelay.ts`). A thread can **move** to another machine with unpushed
  commits and uncommitted edits; the source copy becomes read-only (`peer/handoff/ThreadHandoff.ts`).
- **Offline.** One reconnect owner per environment with jittered capped backoff; foreground/network
  events *probe* the socket before replacing it; cached projections stay readable but never claim
  live; reconnect never auto-replays mutations (`packages/client-runtime/src/connection/supervisor.ts`,
  `docs/internals/09_connection-runtime.md`). Servers learn if they are often offline (`alwaysOn`) so
  clients don't wait on laptops. Mobile queues messages and attachments offline; settle/snooze
  queue locally and the server wins on conflict.

## 5. What not to copy

- **Electron + bundled Node server + web UI.** Their desktop process tree (main, server, process
  launcher, spawn workers, recovery worker) exists because Node blocks on spawn. Compose/JVM runs the
  core in-process; keep it. [inferred]
- **Giant adapters.** `CodexAdapterV2.ts` is 10.3k lines, `ClaudeAdapterV2.ts` 17k; `ChatView.tsx`
  4.7k, `Sidebar.tsx` 4k. Sign of accumulated edge cases; design smaller seams from the start. [read]
- **Ten providers, ACP registry, Cursor/Kiro/Pi…; source-control integrations for 8 forges; devices,
  browser streaming, voice TTS model zoo, workflows, guest links, cloud relay with billing tiers.**
  Product breadth we don't need.
- **Shared Codex app-server across threads.** Efficient, but one hung process stalls every thread and
  forces global retirement logic. Per-chat or small-pool app-servers are simpler for us. [inferred]
- **Event-sourcing with bounded replay** that cannot rebuild projections and must keep old events
  decodable forever: heavy. A simpler persisted state + idempotent commands is enough unless we need
  multi-client sync history. [inferred]
- **Git-centric model** (worktrees, hidden-ref checkpoints, PR auto-settle): fits a coding IDE, less
  so a phone-first agent.
- **Their auth stack** (DPoP + scopes + OAuth MCP + relay JWTs) is right for internet exposure; for
  direct phone↔desktop pairing a pinned key pair from a QR (Noise/TLS with pinned certs) is smaller.
  Do adopt: one-time short code, fragment-only secrets, scoped sessions, revocation list. [inferred]
- **Effect-TS idioms** don't translate; port behaviour, not structure.

## 6. Licence

**Conclusion: porting small pieces is fine; keep the MIT notice wherever you copy substantial code,
and never use their names or logos.** [read LICENSE, TRADEMARK.md; legal reading inferred, not legal
advice]

- MIT (© 2026 T3 Tools Inc.) requires only that "the above copyright notice and this permission
  notice shall be included in all copies or substantial portions of the Software". MIT is compatible
  with AGPL-3.0 and with a dual (AGPL + commercial) licence, because MIT allows sublicensing.
- What to do: for any file containing translated logic (e.g. the shim resolver, PATH merge, notify
  gate), add a header "Portions derived from T3 Code, © 2026 T3 Tools Inc., MIT" and ship the full MIT
  text in a `THIRD_PARTY_NOTICES` file in both AGPL and commercial distributions.
- Behaviour, UX patterns and ideas (sidebar sections, queue/steer keys) are not covered by
  copyright; re-implementing them from this description needs no notice.
- `TRADEMARK.md`: the MIT grant excludes "T3 Code", "T3 Connect", logos, icons and trade dress. Don't
  reuse their icons/assets or name.
