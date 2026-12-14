# Spike 0a: Mike's engines on a desktop JVM

Date: 2026-12-07. Branch: `spike/0a-jvm-engines` (from `373d9676`). Throwaway
code; only the findings matter. Machine: Windows 11, JDK 21 (Android Studio
JBR), Codex CLI 0.174.0, Claude Code 2.1.337.

## Verdict

- **Codex: yes.** The unchanged `CodexEngine` ran from a plain JVM `main` on
  this PC. It connected to a local app-server, read the account, read the model
  catalog, opened a thread in a temporary folder and ran one real turn. The
  answer was `pong`; the turn finished with `completed`.
- **Claude: yes.** The unchanged `ClaudeCodeEngine` ran from the same `main`
  with the official `claude.exe`, the real `:mcp-loopback` server (empty tool
  list) and a cleaned environment. One real turn; the answer was `pong`.
- **Modules as JVM: yes.** `:engine-codex`, `:engine-claude`, `:mcp-loopback`
  and `:remote` build as `kotlin("jvm")` modules. Their tests and `:core:test`
  pass. The Android app builds against them (`:app:assembleDevDebug`) and
  `:app:lintDevDebug` passes.
- **Sign-in (3a): it can work as designed.** An app-server that uses the
  computer's own `~/.codex` takes an externally managed ChatGPT token and keeps
  it in memory only; no `auth.json` is written. Recommendation below.

Quota used: 1 Codex turn and 1 Claude turn (limit was 3 each).

## 1. Modules as JVM

### What was run

```
JAVA_HOME=C:\Program Files\Android\Android Studio\jbr
gradlew.bat :core:test :engine-codex:test :engine-claude:test :mcp-loopback:test :remote:test --no-daemon
BUILD SUCCESSFUL in 2m 45s   (cold, no daemon)
```

| Module | Tests | Failed | Skipped |
|---|---|---|---|
| `:core` | 1078 | 0 | 0 |
| `:engine-codex` | 74 | 0 | 0 |
| `:engine-claude` | 128 | 0 | 0 |
| `:mcp-loopback` | 15 | 0 | 0 |
| `:remote` | 196 | 0 | 7 |

The 7 skips in `:remote` are existing `assumeTrue` guards (no Antigravity
executable, Linux-only and Windows-only host tests, live SSH tests). They are
not caused by the change. I did not compare against a pre-change run.

The app against the converted modules:

```
gradlew.bat :app:assembleDevDebug --no-daemon
BUILD SUCCESSFUL in 2m 16s   (265 tasks, 39 executed; runtime already staged)
app/build/outputs/apk/dev/debug/app-dev-debug.apk  (371 MB)

gradlew.bat :app:lintDevDebug --no-daemon
BUILD SUCCESSFUL in 1m 44s   (no new lint errors)
```

The APK was built, not installed: no device was attached. That proves the app
compiles and packages against the JVM modules, not that it runs.

Build trouble on the way, not caused by the change:

- The first `assembleDevDebug` hung for an hour inside `prepareCodexRuntime`
  (`tools/prepare_runtime.py`) with no output, and the background job was
  stopped at its limit. Run by hand with `python -u`, the same script finished
  in under 5 minutes. Most likely a stalled download: `download_package` calls
  `urllib.request.urlopen(url)` with no timeout, so a dead connection waits
  forever. Worth a `timeout=` and a retry in that script.
- The first `lintDevDebug` failed to download `profileinstaller-1.3.0.aar` from
  `dl.google.com`; the retry passed. A network hiccup.

### Changes stage 1 needs

Required:

| File | Change |
|---|---|
| `engine-codex/build.gradle.kts`, `engine-claude/…`, `mcp-loopback/…`, `remote/…` | `com.android.library` + `kotlin("android")` → `kotlin("jvm")`, JVM target 17. Drop the `android {}` block. |
| same | Drop `kotlinx-coroutines-android` and `androidx.core:core-ktx`. Nothing in these modules uses them (no `Dispatchers.Main`, no `androidx` import). `kotlinx-coroutines-core` comes through `:core` (`api`). |
| `engine-codex/src/main/AndroidManifest.xml`, `engine-claude/src/main/AndroidManifest.xml` | Delete (empty manifests). |
| `CodexEngine.kt:69` | `android.util.Log.w("CodexEngine", it)` → `java.util.logging.Logger.getLogger("CodexEngine").warning(it)`. On Android, JUL goes to logcat, so the phone keeps its log line. Better in stage 1: inject the sink from `:app` and default to a no-op or JUL. |
| `RemoteHub.kt:1021` | Same, with logger `MikeSsh` and `.info(...)`. |
| `remote/src/main/kotlin/.../KeystoreSecretBox.kt` | Moved to `app/src/main/java/dev/androidagent/remote/KeystoreSecretBox.kt`, same package, so `AgentApplication.kt` and `ConnectedAppsController.kt` need no import change. `SecretBox` already was an interface in `RemoteStore.kt`, so no new interface was needed. |
| `remote/consumer-rules.pro` | A JVM module cannot carry consumer ProGuard rules. Moved to `app/jsch-rules.pro` and added to `proguardFiles(...)` of the release build type in `app/build.gradle.kts`. Today `isMinifyEnabled = false`, so the rules have no effect yet; they must still live in `:app` for the day minify is turned on. |
| `.github/workflows/android.yml` | CI calls `:engine-codex:testDebugUnitTest`, `:engine-claude:testDebugUnitTest`, `:mcp-loopback:testDebugUnitTest`, `:remote:testDebugUnitTest`. These tasks do not exist on a JVM module and the build would fail with "task not found". Changed to `:<module>:test`. |

Nice to have:

- `:app` gets `kotlinx-coroutines-android` today only transitively. After the
  change it still gets it through `:workspace`, `:runtime`, `:voice` and other
  Android modules, so `Dispatchers.Main` keeps working. `:app` should declare
  it itself so that no future module change removes it silently.
- Move `KeystoreSecretBox` to an `app` package (`dev.androidagent.app`) in stage
  1; it only kept `dev.androidagent.remote` here to keep the diff small.
- `ClaudeCodeEngine.kt:1162` prints a version mismatch with
  `System.err.println`; route it through the same diagnostic sink.
- Test sources in `:engine-codex` are under `src/test/kotlin` while main is
  under `src/main/java`; the Kotlin JVM plugin reads both, nothing to do.

Surprises: none in the conversion itself. It took four build files, two log
calls, one file move and one rules file. The only trap is CI task names.

## 2. Codex from a JVM `main`

Throwaway module `:spike-desktop` (`spike-desktop/src/main/kotlin/dev/androidagent/spike/SpikeMain.kt`).
`DesktopRuntimeHost` is about 25 lines: `ProcessBuilder(codex app-server
--listen stdio://)`, optional `CODEX_HOME`, `CLAUDECODE`/`CLAUDE_CODE_*`/`ANTHROPIC_*`
removed. The engine got a desktop `EngineProfile` (`sandbox = "read-only"`,
`approvalPolicy = "never"`).

```
gradlew.bat :spike-desktop:installDist        (~30 s)
set JAVA_OPTS=-Dspike.work=<tmp> -Dspike.codex=<codex.exe>
spike-desktop\build\install\spike-desktop\bin\spike-desktop.bat codex-user gpt-5.6-luna
```

Run with the installed CLI 0.174.0 and the user's own `~/.codex` (trimmed;
the e-mail is replaced):

```
start [app-server, --listen, stdio://] CODEX_HOME=<default ~/.codex>
connect ok (434ms)
account: AccountStatus(signedIn=true, label=<user e-mail>) (1575ms)
models (2): gpt-6-luna/medium, gpt-5.6-luna/medium (16ms)
openSession -> 01a25144-4531-… in …\run-user174\chat (926ms)
startTurn -> 01a25144-4914-… (125ms)
event TurnStarted(…)
codex stderr: … rmcp … AuthRequired … api.ahrefs.com …      (the user's own MCP servers from ~/.codex)
codex stderr: … rmcp … AuthRequired … mcp.context7.com …
event MessageCompleted(text=pong, …, phase=final_answer)
event UsageChanged(usage=TokenUsage(total=17940, input=17935, output=5, …, contextWindow=258400))
event UsageChanged(limits=[UsageLimit(name=Codex · primary, usedPercent=8.0, windowMinutes=43200)])
event TurnFinished(status=completed, error=null, …)
turn ended (3972ms)        whole run: 8.7 s wall
```

The same flow without a turn, with a private empty `CODEX_HOME`, ran on both
the installed 0.174.0 and the pinned 0.172.0 Windows package (downloaded from
the GitHub release; its sha256 matched `WindowsHost.PACKAGE_SHA256["x86_64"]`):

```
0.172.0  connect ok (528ms)  account: signedIn=false  models (11): gpt-6.2-sol/low, … gpt-5.5/medium  openSession ok (610ms)
0.174.0  connect ok (529ms)  account: signedIn=false  models (11): same list                          openSession ok (898ms)
```

Protocol difference between 0.172 and 0.174: none that mattered. Every call
the engine made (`initialize`, `account/read`, `model/list`, `thread/start`,
`turn/start`, `account/rateLimits/read` and the notifications) worked
unchanged. I did not diff the full schemas: the standalone 0.172 package has no
`generate-json-schema`, only the CLI has it. One behaviour seen on 0.174 only
(not tried on 0.172): `account/login/start` with `chatgptAuthTokens` now does a
"workspace routing discovery" call; with a bad token it fails with 401 and
`account/read` then returns a JSON-RPC error (-32603) instead of "signed out".

Observations that matter for stage 2:

- The signed-in catalog had 2 models, the signed-out one 11. The catalog
  depends on the account (or on the user's config); the desktop must read it
  after sign-in, not cache a signed-out list.
- A `CODEX_HOME` under `%TEMP%` makes Codex print `Refusing to create helper
  binaries under temporary dir`. A desktop's private home belongs under
  `%LOCALAPPDATA%\HeyMike\…`, never under `%TEMP%`.
- An app-server writes a lot into its `CODEX_HOME` even with no sign-in and no
  turn: `state_5.sqlite`, `logs_2.sqlite`, `goals_1`, `memories_1`, `queue_1`,
  `skills/.system/*`, `.sandbox/*.log`, `installation_id`, `.tmp/…`.
- The user's `~/.codex` after the real turn (top-level file times only; no
  file was opened): changed `logs_2.sqlite*`, `state_5.sqlite-*`,
  `goals_1`/`memories_1`/`queue_1` `-shm`, `models_cache.json`,
  `thread-writer-locks/`; new `thread_history_1.sqlite-shm/-wal`.
  **`auth.json` did not change.** This is exactly what the Codex CLI does on
  every run, so the desktop's chats appear in the user's own Codex history.
- Version skew: the PC path today runs the pinned 0.172.0 against the same
  `~/.codex` that the user's CLI (0.174.0) has already migrated. Not tested
  here (I did not run 0.172 against `~/.codex`, to avoid touching its state
  with an older binary). Worth one check in stage 2: either pin a desktop
  version and accept the skew, or use the newer of pinned and installed.

## 3. Claude from a JVM `main`

`DesktopClaudeHost` is about 20 lines: `ProcessBuilder(claude.exe + args)`,
removes `CLAUDECODE`, `CLAUDE_CODE_*`, `ANTHROPIC_*`, adds the engine's extra
env. `HOME` is not changed, so `claude` uses the user's own sign-in and config
directory. The engine's `homeDirectory` points at a Mike folder, not the
user's home (see the finding below). Tool servers are the real
`LoopbackMcpServer` with no tools.

```
spike-desktop.bat claude          (-Dspike.claude=C:\Users\haim0\.local\bin\claude.exe)

claude start (stripped 12 vars: [CLAUDECODE, CLAUDE_CODE_CHILD_NOTES_DIR, CLAUDE_CODE_CHILD_SESSION,
  CLAUDE_CODE_ENTRYPOINT, CLAUDE_CODE_EXECPATH, CLAUDE_CODE_EXPERIMENTAL_AGENT_TEAMS, CLAUDE_CODE_MESSAGING_SOCKET,
  CLAUDE_CODE_MESSAGING_TOKEN, CLAUDE_CODE_SESSION_ATTENDED, CLAUDE_CODE_SESSION_ID,
  CLAUDE_CODE_STARTER_READS_FOLDER_SETTINGS, CLAUDE_CODE_TASK_LIST_ID]) args=[auth, status, --json]
account: AccountStatus(signedIn=true, label=<user e-mail>) (283ms)
models (13): sonnet, opus, fable, haiku, claude-fable-5-1, claude-haiku-4-5-20251001, claude-sonnet-5, … (828ms)
openSession -> b04b2170-… (61ms)
claude start … extraEnv=[ENABLE_TOOL_SEARCH, MCP_TOOL_TIMEOUT, MCP_TIMEOUT] args=[-p, --input-format, stream-json, …,
  --session-id, b04b2170-…, --model, sonnet, --tools, Read,Edit,Write,Glob,Skill, --strict-mcp-config, …]
startTurn -> 27b92c0f-… (1643ms)
event TurnStarted(…)
ClaudeCodeEngine: claude 2.1.337 is running, expected 2.1.293
event MessageCompleted(text=pong, …, phase=final_answer)
event UsageChanged(limits=[5-hour 8%, weekly 68%])
event TurnFinished(status=completed, error=null, …)
whole run: 5.5 s wall
```

Findings:

- The installed `claude` is 2.1.337; `ClaudeProtocol.PINNED_VERSION` is
  2.1.293. The stream-json shapes the engine reads still worked. On the
  desktop the user's `claude` updates itself, so the engine will always see
  versions newer than the pin; the mismatch must stay a warning, and the
  parser tests are the real guard.
- **`ClaudeProcessHost.homeDirectory` means two things today.** On the phone it
  is both claude's private `HOME` and Mike's folder: the engine writes
  `mike-chats/<thread>/system-prompt.md` and the MCP config (with the loopback
  bearer token) under it, and reads skills from `<homeDirectory>/.claude/skills`.
  On the desktop, claude's `HOME` is the user's real home, and Mike must not
  write into it. The spike points `homeDirectory` at a Mike folder and leaves
  claude's `HOME` alone; that works for chats, but the skill catalog then reads
  the wrong folder. Stage 2: split the contract into "Mike's working folder"
  and "where claude's user skills are" (`~/.claude/skills` on the desktop).
- Phone chat arguments are phone policy: a fixed `--tools` list
  (`Read,Edit,Write,Glob,Skill`), `--strict-mcp-config` (the user's own MCP
  servers are off), `--setting-sources user` and Mike's system prompt. On the
  desktop, a chat in the user's project should look like the computer path
  (`computerChatArgs`: claude's own tools, settings, skills and MCP servers,
  Mike's text appended). That path is already in the engine for SSH
  computers; the desktop needs it with a local process instead of SSH.
- `claude` writes its transcript into the user's own config directory, as it
  does when the user runs it. That is claude's normal behaviour, not Mike
  touching those files.

## 4. Sign-in on the desktop (design section 3a)

### What the code does today

- On the phone, Mike's Codex runs with an app-private `CODEX_HOME` and signs in
  there (device code). Saved accounts live in the account vault.
- For a computer, `RemoteHub` starts the pinned app-server as the user on that
  PC, with the PC's default `~/.codex` (config, MCP servers, skills). Before any
  call it runs `CodexEngine.ensureExternalAuth`, which sends
  `account/login/start {type: chatgptAuthTokens, accessToken, chatgptAccountId}`.
  The tokens come from `PhoneAccountTokens`, which reads the phone's own
  `auth.json` in the phone's private `CODEX_HOME`. When the app-server needs a
  new token it sends `account/chatgptAuthTokens/refresh`; the engine answers
  with a token the phone refreshed through its own app-server
  (`account/read {refreshToken: true}`).

### What the app-server offers (0.174.0 schema, `codex app-server generate-json-schema`)

- `AuthMode.chatgptAuthTokens`: "ChatGPT auth tokens are supplied by an
  external host app and are only stored in memory. Token refresh must be
  handled by the external host app." Marked `[UNSTABLE] FOR OPENAI INTERNAL USE
  ONLY - DO NOT USE`. The phone already depends on it for computers, so this is
  not a new risk, but it is one to name: OpenAI may change it without notice.
- `AuthMode.chatgpt`: tokens persisted and refreshed by Codex (`auth.json`).
- `CODEX_HOME` moves everything (config, auth, state, skills). `-c key=value`
  overrides single config values. There is no flag to take auth from one home
  and config from another.

### Experiment

Private empty `CODEX_HOME`, installed 0.174.0, fake JWT (no real account):

```
account/read before:  {"account": null, "requiresOpenaiAuth": true}
login chatgptAuthTokens: {"type": "chatgptAuthTokens"}
  -> server asks account/chatgptAuthTokens/refresh (reason unauthorized)
  -> account/login/completed success=false "workspace routing discovery unauthorized (401)"
auth.json exists: False    (also after the process exited)
```

With the real turn in section 2 (managed mode, user's `~/.codex`),
`auth.json`'s time did not change either.

### Options

**A. Two app-servers: a private token source and a chat server on `~/.codex` (the design's plan).**
Mike signs in inside its own `CODEX_HOME` under `%LOCALAPPDATA%\HeyMike\codex-home`
(device code, as on the phone) and keeps its accounts in a desktop
`CodexAccountVault`. Chats run on a second app-server with the default
`~/.codex`, fed by `chatgptAuthTokens`. This is exactly the phone→PC path
today with the phone replaced by a local private app-server, so `RemoteHub`'s
`ensureExternalAuth` and `PhoneAccountTokens` can be reused almost as they are.
Pro: the user's CLI login is never touched (memory-only tokens, shown above);
the user's config, MCP servers and skills apply; Mike can use a different
account than the CLI. Con: two processes; depends on the "internal" auth
mode; the chat server writes its state and history into `~/.codex` (as the
CLI does). Must never call `account/logout` or `account/login/start` with any
other type on the `~/.codex` server: in managed mode that would change the
user's CLI login.

**B. The computer's existing CLI login (the design's fallback).** One
app-server on `~/.codex`, no Mike sign-in. Proven in this spike (section 2).
Pro: simplest; nothing to sign in. Con: no account vault and no account
switching on the desktop; Mike's "Sign out" must be hidden, because it would
sign the user's CLI out; whatever account the CLI uses is what Mike uses.

**C. A private `CODEX_HOME` for everything.** Mike signs in there and points
chats at it. The user's CLI is safe, but the user's config, MCP servers and
skills are not used unless Mike copies or mirrors `config.toml` and skills,
which the design does not want and which drifts.

### Recommendation

**A**, with **B** as the behaviour when Mike has no account of its own: if the
desktop vault is empty, run chats on the CLI login and hide sign-out; once the
user signs in to Mike, feed that account's token. A is the code Mike already
runs for computers, and the experiment shows the token stays in memory. Before
building it, one check this spike could not do without a real second account:
run the two-server setup end to end (private home signed in by the user,
token passed to a `~/.codex` server, one turn, then a forced refresh).

## Build and environment that worked

- `JAVA_HOME=C:\Program Files\Android\Android Studio\jbr` (JDK 21). The default
  `java` 26 was not used.
- `gradlew.bat … --no-daemon`. Module tests: 2 min 45 s cold.
  `:spike-desktop:installDist`: about 30 s. `:app:assembleDevDebug` 2 min 16 s with the runtime staged
  (staging itself under 5 min when the downloads do not stall); `:app:lintDevDebug`
  1 min 44 s.
- Running the demo: `JAVA_OPTS=-Dspike.work=… -Dspike.codex=…` or
  `-Dspike.claude=…`, then `spike-desktop\build\install\spike-desktop\bin\spike-desktop.bat <mode>`.
- The ASCII checkout path was needed for the Android build only; the JVM
  modules do not care.

## Not done or not verified

- No phone run of the converted modules (no device attached; not needed for
  the spike). Stage 1's gate needs one.
- I did not run the full gate (`test assembleDevRelease
  assembleDevDebugAndroidTest :voice:lintDebug`, `tools.test_prepare_runtime`).
  Done: the five modules' tests, `:app:assembleDevDebug`, `:app:lintDevDebug`.
  `:app:testDevDebugUnitTest` was not run.
- Two-app-server sign-in (option A) not run end to end; see above.
- Pinned 0.172.0 not run against `~/.codex` (version skew question open).
- `:remote` as a JVM module compiles and tests, but nothing in it was run
  against a real SSH computer in this spike.
- The 7 skipped `:remote` tests were not compared with a run before the change.
