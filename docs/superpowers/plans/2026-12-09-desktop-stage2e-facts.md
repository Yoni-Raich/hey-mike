# Mike Desktop 2E: facts for the engineers

Date: 2026-12-09. Companion of `2026-12-09-desktop-stage2e-product.md`. Every
section names where it was read. Code below is copied from the commits named;
when the code and this file differ, the code wins and the engineer says so in
the report.

Commits read:

| Checkout | Branch | Commit | What it holds |
|---|---|---|---|
| `C:\Users\haim0\.t3\worktrees\hey-mike\t3-7edf0077-84df3d11dfc101bd` | `feat/mike-desktop-2b2` = `feat/mike-desktop` | `e5ec5a44` | `:runtime-desktop` finished, `:store-jvm`, `:core`, the engines |
| `C:\Users\haim0\.t3\worktrees\hey-mike\t3-01bdc78f-749e6ec15eb9ebaa` | `feat/mike-desktop-2c` | `abf32131` | `:node` to task 6, `:node-conformance` |
| `C:\Users\haim0\.t3\worktrees\hey-mike\t3-6c141dc1-3312fa0b596146cd` | `feat/mike-desktop-2d` | `7b53e85e` | `:desktop` to task A6, `:text-rules`, `:node-testkit` samples |

---

## §1 `NodePlatform` as task 6 of plan 2C wrote it

`node/src/main/kotlin/dev/androidagent/node/local/NodePlatform.kt` at `abf32131`:

```kotlin
/** Everything that differs between a phone and a computer. The node reads nothing else from its surroundings. */
class NodePlatform(
    val info: NodeInfo,
    /** Mike's own folder for the node's files: settings.json, permission.key, limit-recovery.json, the usage books. */
    val dataRoot: File,
    val sessions: SessionStore,
    val meta: ChatMetaStore,
    val engines: Map<EngineKind, NodeEngine>,
    val secrets: SecretBox,
    val memory: UserMemoryStore,
    val codexAccounts: CodexAccountVault? = null,
    /** Tools of the platform, beside the node's own (chat tools, memory, helpers, panels). */
    val tools: List<DeviceToolGateway> = emptyList(),
    val overlay: ControlOverlay = NoOverlay,
    val sendGrants: SendGrantStore = InMemorySendGrantStore(),
    val savedPanels: SavedPanelVault = InMemorySavedPanelVault(),
    val notifier: NodeNotifier = NodeNotifier.None,
    val updater: NodeUpdater = NodeUpdater.None,
    /** Called beside the node's own in-process timer, so a platform can wake its process. */
    val wake: (id: String, atMillis: Long?) -> Unit = { _, _ -> },
    val defaults: NodeSettings = NodeSettings(),
    val clock: () -> Long = System::currentTimeMillis,
    val context: CoroutineContext = Dispatchers.Default,
)

/** One engine of the platform: the engine, its runtime, and what prepares and forgets for it. */
class NodeEngine(
    val engine: AgentEngine,
    val runtime: StateFlow<RuntimeStatus>,
    /** Download or find what the engine needs. Long; the node runs it in its own scope. */
    val prepare: suspend () -> Unit,
    /** Remove what the platform keeps for a deleted chat. */
    val forgetChat: suspend (chatId: String) -> Unit = {},
)

/** Tells the user, outside Mike's window, that a chat needs them. */
interface NodeNotifier {
    fun needsYou(chatId: String, title: String, status: ChatStatus)
    object None : NodeNotifier { override fun needsYou(chatId: String, title: String, status: ChatStatus) = Unit }
}

/** The app's own update, where the platform has one. */
interface NodeUpdater {
    val state: StateFlow<AppUpdate>
    suspend fun check()
    suspend fun download()
    suspend fun install()
    /** [state] stays `AppUpdate()`; the node answers the three update intents UNSUPPORTED without calling it. */
    object None : NodeUpdater { /* … */ }
}

/** A platform with no floating controls. */
object NoOverlay : ControlOverlay { /* show, update, hide do nothing */ }
```

Imports: `AgentEngine`, `ChatMetaStore`, `CodexAccountVault`, `ControlOverlay`, `DeviceToolGateway`, `EngineKind`,
`InMemorySavedPanelVault`, `InMemorySendGrantStore`, `RuntimeStatus`, `SavedPanelVault`, `SendGrantStore`,
`SessionStore`, `UserMemoryStore` from `dev.androidagent.core`; `AppUpdate`, `ChatStatus`, `NodeInfo`,
`NodeSettings` from `dev.androidagent.node`; `SecretBox` from `dev.androidagent.remote`.

`node/build.gradle.kts`: `api(:node-contract)`, `api(:core)`, `api(:remote)`, `implementation(:ui-logic)`,
kotlinx-serialization-json 1.7.3. No Animal Sniffer.

## §2 What plan 2C still adds (from its plan text, not code yet)

- Task 8: `class LocalMikeNode(platform: NodePlatform) : LocalNode, AutoCloseable` with
  `suspend fun perform(intent: Intent, origin: Origin): IntentResult`, `internal suspend fun settled()`,
  `override fun close()` ("ends the scope; engines are closed, the store is not (the platform owns it)").
  `state` is `NodePhase.STARTING` until the first projection, then `READY`.
- Task 13: `class CodexPair(account: AgentEngine, chat: AgentEngine, signIn: suspend (refresh: Boolean,
  previousAccountId: String?) -> ExternalChatgptTokens, supply: suspend (ExternalChatgptTokens, refresh:
  suspend (String?) -> ExternalChatgptTokens) -> Unit) : AgentEngine` with `suspend fun accountChanged()`;
  `object NodeInstructions { fun codex(nodeName: String): String; fun claude(nodeName: String): String }`.
  Both public, package `dev.androidagent.node.local`.
- Task 14: `CheckForUpdate`, `DownloadUpdate`, `InstallUpdate` go to `platform.updater`; `NodeState.update`
  follows `updater.state`.
- The wiring plan 2C hands to 2E ("What plan 2E passes to `NodePlatform`", plan 2C lines 815–851):

```kotlin
val paths = DesktopPaths.forUser()
val store = JvmSessionStore(paths.node)                                   // sessions and meta
val accountHost = DesktopCodexHost(paths, installer, codexHome = paths.codexHome, inherited)
val chatHost    = DesktopCodexHost(paths, installer, codexHome = null,            inherited)
val accountEngine = CodexEngine(accountHost, EngineProfile(developerInstructions = ""))
val chatEngine = CodexEngine(chatHost, EngineProfile(
    developerInstructions = NodeInstructions.codex(nodeName),
    sandbox = "workspace-write", approvalPolicy = "on-request",
    permissionPerChat = true,
    dynamicInstructions = { memory.promptBlock() }))
val codex = CodexPair(accountEngine, chatEngine,
    PhoneAccountTokens(accountEngine, File(paths.codexHome, "auth.json"))::current,
    chatEngine::ensureExternalAuth)
val claudeHost = DesktopClaudeHost(paths, locator, inherited)
val claude = ClaudeCodeEngine(claudeHost, toolServers = <a factory that fails: the computer path uses stdio>,
    maxLiveChats = 4, computer = DesktopClaudeComputer(claudeHost, NodeInstructions.claude(nodeName)))
NodePlatform(
    info = NodeInfo(id = <saved once under paths.node>, kind = desktop, appVersion, contractVersion, capabilities = setOf(PROJECT_FOLDERS)),
    dataRoot = paths.node, sessions = store, meta = store,
    engines = mapOf(
        CODEX  to NodeEngine(codex,  chatHost.status,   prepare = { chatHost.prepare() }),
        CLAUDE to NodeEngine(claude, claudeHost.status, prepare = { claudeHost.prepare() }, forgetChat = claudeHost::forgetChat)),
    secrets = SecretBoxes.forThisComputer(),
    memory = UserMemoryStore(File(paths.node, "memory")),
    codexAccounts = CodexAccountVault(paths.codexHome, paths.codexAccounts),
)
```

Corrections 2E makes to that snippet (plan 2E, ruling 8): `ClaudeCodeEngine` also gets
`userMemory = memory::promptBlock`, as the phone's `AgentGraph` passes it (`AgentApplication.kt:151-161`);
`NodeSettings` defaults get the computer's name; `DesktopClaudeComputer` reads the node name on each call
(the name can change while Mike runs).

Other signatures read at `abf32131`:

- `class CodexEngine(runtime: RuntimeHost, profile: EngineProfile = PHONE_PROFILE, diagnosticSink: (String) -> Unit = { java.util.logging.Logger.getLogger("CodexEngine").warning(it) }, compactWaitMs: Long = COMPACT_WAIT_MS, accountReadBridge: Boolean = false)` (`engine-codex/.../CodexEngine.kt:97`).
- `data class EngineProfile(developerInstructions: String, sandbox: String = "danger-full-access", approvalPolicy: String = "never", inlineImages: Boolean = false, disableAccountApps: Boolean = false, dynamicInstructions: () -> String? = { null }, permissionPerChat: Boolean = false)` (`:43`).
- `data class ExternalChatgptTokens(val accessToken: String, val accountId: String, val planType: String? = null)` (`:93`, package `dev.androidagent.enginecodex`). Its `toString` holds the token: never log it.
- `suspend fun CodexEngine.ensureExternalAuth(tokens: ExternalChatgptTokens, refresh: suspend (String?) -> ExternalChatgptTokens)` (`:675`).
- `class PhoneAccountTokens(phone: CodexEngine, authFile: File)` with `suspend fun current(refresh: Boolean = false, previousAccountId: String? = null): ExternalChatgptTokens` (`remote/.../PhoneAccountTokens.kt:14`).
- `class ClaudeCodeEngine(host: ClaudeProcessHost, toolServers: McpToolServerFactory, interruptGraceMs: Long = 3_000, maxLiveChats: Int = 2, clock: () -> ZonedDateTime = …, computer: ClaudeComputer? = null, authRetryDelayMs: Long = 2_000, catalogClock: () -> Long = …, userMemory: () -> String? = { null }, …)` (`engine-claude/.../ClaudeCodeEngine.kt:108`; read the whole parameter list before use).
- `fun interface McpToolServerFactory { fun create(serverName: String, tools: () -> List<ToolDefinition>, call: suspend (name: String, arguments: JsonObject) -> ToolResult): McpToolServer }` (`engine-claude/.../McpToolServer.kt:54`).
- `class UserMemoryStore(root: File, now: () -> Long = System::currentTimeMillis)`, `fun promptBlock(): String?`.
- `class CodexAccountVault(codexHome: File, directory: File, clock: () -> Long = System::currentTimeMillis)`.
- `class JvmSessionStore(root: File) : SessionStore, ChatMetaStore, AutoCloseable` — it takes a `FileLock` on its root: a second process cannot open the same store (the second constructor throws).

## §3 `:runtime-desktop` (finished, `e5ec5a44`)

Package `dev.androidagent.runtime.desktop`. JNA `net.java.dev.jna:jna` and `jna-platform` **5.19.1**.

```kotlin
class DesktopPaths(val root: File) {
    val node: File            // <root>\node
    val codexScratch: File    // <root>\node\scratch\codex
    val claudeScratch: File   // <root>\node\scratch\claude
    fun claudeChat(chatId: String): File  // <root>\node\claude-chats\<chatId>
    val codexHome: File       // <root>\codex-home
    val codexAccounts: File   // <root>\codex-accounts
    val codexRuntime: File    // <root>\runtime\codex
    val logs: File            // <root>\logs
    companion object {
        fun forUser(env: Map<String, String> = System.getenv(), tempDir: String = System.getProperty("java.io.tmpdir")): DesktopPaths
        fun requireChatId(chatId: String): String
        fun requireFileName(name: String): String
    }
}
object EngineProcesses {
    val isWindows: Boolean
    fun start(command: List<String>, directory: File, environment: Map<String, String>): Process   // Job Object, no console
    fun stop(processes: Collection<Process>, graceMillis: Long = 2_000)
}
class DpapiSecretBox(purpose: String = "HeyMike.SecretBox.v1") : SecretBox
object SecretBoxes { fun forThisComputer(): SecretBox }
class CodexPackagePin(val version: String, val sha256ByArch: Map<String, String>, val url: (arch: String) -> String) {
    companion object { val WINDOWS: CodexPackagePin; fun hostArch(osArch: String = System.getProperty("os.arch")): String }
}
class CodexPackageInstaller(runtimeRoot: File, pin: CodexPackagePin = CodexPackagePin.WINDOWS, arch: String = CodexPackagePin.hostArch()) {
    val version: String; val executable: File; fun isInstalled(): Boolean
    suspend fun ensureInstalled(progress: (Float?) -> Unit = {}): File
}
object DesktopEnvironment {
    fun codex(inherited: Map<String, String>, codexHome: File?): Map<String, String>
    fun claude(inherited: Map<String, String>, extraEnv: Map<String, String>): Map<String, String>
}
class DesktopCodexHost(paths: DesktopPaths, installer: CodexPackageInstaller, codexHome: File? = null,
                       inherited: () -> Map<String, String> = System::getenv) : RuntimeHost
data class ClaudeInstall(val executable: File, val version: String)
class ClaudeLocator(env: () -> Map<String, String> = System::getenv, windows: Boolean = EngineProcesses.isWindows,
                    version: (File) -> String? = …) {
    fun candidates(): List<File>; fun locate(): ClaudeInstall?; fun versionOf(executable: File): String?
}
class DesktopClaudeHost(paths: DesktopPaths, locator: ClaudeLocator = ClaudeLocator(),
                        inherited: () -> Map<String, String> = System::getenv) : ClaudeProcessHost {
    suspend fun startChat(chatId: String, cwd: String, files: Map<String, String>, env: Map<String, String>,
                          args: (paths: Map<String, String>) -> List<String>): Process
    fun forgetChat(chatId: String)     // blocking; throws IOException while a process of the chat holds a file
}
```

`:core` interfaces they implement (`core/.../Contracts.kt`):

```kotlin
interface RuntimeHost { val status: StateFlow<RuntimeStatus>; val homeDirectory: File
    suspend fun prepare(); suspend fun startAppServer(): Process; suspend fun stop() }
interface ClaudeProcessHost { val runtimeIdentity: String get() = ""; val status: StateFlow<RuntimeStatus>; val homeDirectory: File
    suspend fun prepare(); suspend fun start(args: List<String>, workingDirectory: File, extraEnv: Map<String, String> = emptyMap()): Process
    suspend fun stopAll(); suspend fun extendTranscript(workingDirectory: String, sessionId: String, records: List<String>): Boolean = false }
```

Host behaviour the product relies on (plan 2B-2 rulings 5 and 6): every engine process is in a Windows Job
Object with `KILL_ON_JOB_CLOSE`, so when Mike's JVM dies in any way, Windows ends every engine tree. The
account host (`codexHome = paths.codexHome`) is Mike's own sign-in; the chat host (`codexHome = null`) runs
on the user's own Codex home and config. Status messages: Codex `"Codex <version>"`, `"Codex is not
downloaded yet"`, `"Downloading Codex"`, `"Codex stopped (exit <n>)"`; Claude `"Claude Code <v>"`,
`"Claude Code is not installed on this computer."`, `"Claude Code <v> is too old. …"`. None holds a path.

## §4 `:desktop` seams (task A6, `7b53e85e`) and what phase A7/B adds

Package `dev.androidagent.desktop`. Main code depends on `:node-contract` and `:text-rules` only.

```kotlin
// env/AppEnvironment.kt
class AppEnvironment(
    val clock: () -> Long = System::currentTimeMillis,
    val zone: ZoneId = ZoneId.systemDefault(),
    val newId: () -> String = { UUID.randomUUID().toString() },
    val platform: Platform, val look: SystemLook, val notifier: Notifier, val prefs: UiPrefsStore, val tempDir: File,
)
fun AppEnvironment.language(prefs: UiPrefs): Language     // prefs.language ?: look.language
fun AppEnvironment.strings(prefs: UiPrefs): MikeStrings
fun AppEnvironment.themeMode(prefs: UiPrefs): ThemeMode  // SYSTEM reads look.dark.value

// env/Platform.kt
interface Platform {
    suspend fun pickFolder(start: String?): String?
    suspend fun pickFiles(): List<String>
    fun showInFolder(path: String)
    fun openLink(url: String): Boolean        // only isOpenableLink(url)
    fun copyText(text: String)
}
fun isOpenableLink(url: String): Boolean        // absolute http/https with a host, no white space or control char

// env/SystemLook.kt
interface SystemLook { val dark: StateFlow<Boolean>; val textScale: StateFlow<Float>; val reducedMotion: StateFlow<Boolean>; val language: Language }

// env/Notifier.kt
interface Notifier { fun show(note: Notification); fun clear(chatId: String) }
data class Notification(val chatId: String?, val title: String, val body: String)

// env/UiPrefs.kt
@Serializable data class UiPrefs(language: Language? = null, theme: ThemeChoice = SYSTEM, zoom: Float = 1f,
    messageTextSize: Int = 15, enterSteers: Boolean = true, sendWithCtrlEnter: Boolean = false, showWork: ShowWork = ALL_STEPS,
    closeToTray: Boolean = true, startWithWindows: Boolean = false, notifications: NotificationPrefs = NotificationPrefs(),
    groupByProject, showHelpers, listWidth = 288, sideWidth = 360, listVisible = true, sideOpen = false,
    openPanes: List<String> = emptyList(), focusedPane: Int = 0, keyBindings: Map<String, String> = …)
data class NotificationPrefs(needsYou: Boolean, finished: Boolean, failed: Boolean)   // read the file for defaults
interface UiPrefsStore { fun load(): UiPrefs; fun save(prefs: UiPrefs) }
class FileUiPrefsStore(file: File) : UiPrefsStore   // save throws IOException; load never throws

// app/AppState.kt
sealed interface Screen { data object Main; data object FirstRun; data class Settings(val page: SettingsSection = GENERAL) }
enum class SettingsSection { GENERAL, CHATS, ENGINES, MEMORY, USAGE, KEYBOARD, DEVICES, PRIVACY, ABOUT; companion object { fun fromRequest(page: String): SettingsSection } }
interface DialogKind { val chatId: String? }       // open; built-ins DeleteChatDialog(chatId), StopAllDialog, QuitDialog
class AppState(prefs: UiPrefs) { var prefs; var keyMap; val panes; var focusedPane; var screen: Screen; var surface: Surface?; val toasts; fun toPrefs(): UiPrefs; fun open(surface: Surface); fun openChat(chatId: String, newPane: Boolean = false) /* … */ }

// app/NodeClient.kt
class NodeClient(val node: MikeNode, scope: CoroutineScope, env: AppEnvironment)   // scope must be the UI (Swing) scope
```

Added by tasks in work (their plan text; read the merged code before use):

- A7: `@Composable fun MikeApp(client: NodeClient, ui: AppState, env: AppEnvironment, mode: ThemeMode, language: Language)`;
  `AwtPlatform` (main: folder and file chooser, `Desktop.browse` after `isOpenableLink`, `explorer /select,` for
  show in folder, clipboard); the screen is first run while `consent.accepted` is false, the node phase screen
  while `phase != READY`; `runSample` with `-Psample=live|busy|empty|firstRun|starting|failed|edge|signedOut`.
- B2: the node phase screens: `STARTING` lists each engine's runtime stage; `FAILED` shows `problem`
  left-to-right with `Copy details`.
- B10: first run; the Claude card shows `Sign in inside Claude Code, then check again.` with `Check again`;
  "the button that opens a terminal is plan 2E's".
- B11: Settings; General stores `startWithWindows` and `closeToTray` ("plan 2E acts on it"); About shows the
  version and the update state with `Check for updates`, `Download`, `Restart to update`, `Try again`, and
  third-party notices.
- B12: the quit dialog (`Quit Mike? 2 chats are working.` → `StopAll`, then "the quit callback of the
  environment"); the restart-to-update dialog (`Restart` → `InstallUpdate`).
- B13: `fun windowTitle(node: NodeState, strings: MikeStrings): String`;
  `class NotificationPlanner(strings: MikeStrings) { fun plan(before: NodeState, after: NodeState, visibleChats: Set<String>, inFront: Boolean, now: Long): List<Notification> }`;
  `class TrayModel(node: NodeState, strings: MikeStrings) { val tooltip: String; val needYou: Int; val working: Int; val items: List<TrayItem> }`
  (items: the needy chats by title, `New chat`, `Stop all` when something works, `Settings`, `Quit`); the
  string `Mike is still running in the tray` and its "shown once" preference.
- A2 report: the Windows text scale goes in as the `fontScale` of the outer `Density`, not as `MikeTheme`'s `scale`.

## §5 Claude sign-in (compliance)

- Compliance (`docs/superpowers/specs/2026-09-30-claude-subscription-design.md` rule 3): the user signs in
  inside `claude` (`claude auth login`); Mike never reads, copies, backs up, logs or uploads anything under
  `CLAUDE_CONFIG_DIR`; sign-in state comes only from `claude auth status`.
- `ClaudeProtocol.AUTH_STATUS_ARGS = ["auth","status","--json"]`, `AUTH_LOGIN_ARGS = ["auth","login","--claudeai"]`,
  `AUTH_LOGOUT_ARGS = ["auth","logout"]` (`engine-claude/.../ClaudeProtocol.kt:263-265`). `PINNED_VERSION = "2.1.293"`.
- `ClaudeCodeEngine.account()` on a computer runs `host.prepare()` and then `claude auth status --json`
  (cached while signed in). The node's `RefreshAccount(CLAUDE)` reads it again.
- The engine's own `login()` (relay of the link and a pasted code) exists and is compliant, but the desktop
  design (§4.5) signs in in a terminal; plan 2E ruling 9 keeps the terminal only.
- `ClaudeComputer` (`engine-claude/.../ClaudeComputer.kt`, with the two members task 4 of 2C added):

```kotlin
interface ClaudeComputer {
    val instructions: String
    val permissionMode: String
    val askUser: Boolean
    fun permissionMode(fullAccess: Boolean): String = permissionMode
    fun askUser(fullAccess: Boolean): Boolean = askUser
    val notReady: String
    suspend fun startChat(chatId: String, cwd: String, files: Map<String, String>, env: Map<String, String>,
                          args: (paths: Map<String, String>) -> List<String>): Process
}
```

## §6 Compose Multiplatform 1.8.2: packaging, window, tray

Checked on 2026-12-09 in Context7 (`/jetbrains/kotlin-multiplatform-dev-docs`, topics
`compose-native-distribution.md`, `compose-desktop-tray.md`, `compose-desktop-top-level-windows-management.md`;
`/jetbrains/compose-multiplatform`, files `PlatformSettings.kt`, `WindowExceptionHandlerFactory.desktop.kt`,
`ComposeWindowTest.kt`, the JetIssues example):

- **Windows settings DSL** (`WindowsPlatformSettings`, defaults in brackets): `console` (false), `dirChooser`
  (**true**), `perUserInstall` (false), `shortcut` (false), `menu` (false; true when `menuGroup` is set),
  `menuGroup` (null), `upgradeUuid` (null), `msiPackageVersion`, `exePackageVersion`, `iconFile` (an `.ico`).
- **Version format for `msi`/`exe`:** `MAJOR.MINOR.BUILD`; MAJOR 0..255, MINOR 0..255, BUILD 0..65535, all
  non-negative integers. `packageVersion` applies to all packages; `windows { msiPackageVersion }` overrides it.
- `nativeDistributions { modules("java.sql") }` adds JDK modules (or `includeAllModules = true`); the task
  `suggestRuntimeModules` lists what the app's jars use.
- `appResourcesRootDir.set(dir)`: files under `common/`, `windows/`, `windows-x64/` are installed with the app.
- `buildTypes.release.proguard { … }` configures ProGuard for the `…Release…` tasks only. JDK 25+ needs
  ProGuard 7.8.0, the default only from Compose 1.12.0. Plan 2E uses the non-release tasks
  (`createDistributable`, `packageMsi`, `runDistributable`), which do not run ProGuard.
- Tasks: `run`, `createDistributable`, `runDistributable`, `packageMsi`, `packageDistributionForCurrentOS`.
  Output: `build/compose/binaries/main/{app,msi}/`.
- **Tray composable:** `Tray(icon: Painter, state, tooltip, onAction, menu)`; `onAction` fires on a **double**
  click on Windows; the menu opens on a right click. `TrayState.sendNotification(Notification)` has no
  buttons and no per-message click. The design wants a single left click to show or hide the window, so
  plan 2E uses AWT `SystemTray`/`TrayIcon` directly, not the composable.
- **Close to tray:** keep the `Window` in composition with `visible = false`; `application {}` keeps running
  while a `Window` is in composition.
- **Exit:** with `application(exitProcessOnExit = false) { … }`, code after the block runs when the last
  window leaves; the app then calls `exitProcess`.
- **Exceptions in a window:** `LocalWindowExceptionHandlerFactory` (experimental API) provides a
  `WindowExceptionHandlerFactory`; the default shows a `JOptionPane` and closes the window, then rethrows.
  `ComposeWindow.exceptionHandler = WindowExceptionHandler { … }` sets one per window.

Not proven by documentation, to be proven in task E1 or by QA, and written in their reports:
- That Compose 1.8.2 downloads WiX by itself for `packageMsi` (believed: a `downloadWix` task).
- Where a per-user MSI installs (believed `%LOCALAPPDATA%\<packageName>`). Ruling 5 of the plan makes the
  package name differ from the data root's name whatever the answer.
- That the jpackage launcher sets the system property `jpackage.app-path` to the launcher `.exe`.
- That clicking a balloon of `TrayIcon.displayMessage` on Windows 11 fires the icon's `ActionListener`.

Settled by task E1 (2026-12-08, packaging JDK `C:\Program Files\Java\jdk-26`, commit `f424ea47`):
- **WiX comes by itself.** The plugin's root-project tasks `downloadWix` and `unzipWix` put WiX 3.11 into
  `<checkout>\build\wix311` (104 MB, under the ignored `build/`); nothing is installed. `createDistributable`
  took 40 s (first run, WiX included), `packageMsi` 82 s, `releaseMsi` after it 17 s.
- **A per-user MSI installs into `%LOCALAPPDATA%\Mike`** (MSI `Directory` table: `INSTALLDIR` = `Mike` under
  `LocalAppDataFolder`; no `ALLUSERS`; summary Word Count 10 = compressed, no elevation). The Start-menu entry
  goes into `Programs\<menuGroup>`; with no `menuGroup` jpackage names that folder `Unknown`, so the build sets
  `menuGroup = "Hey Mike"`. A desktop shortcut `Mike` is made.
- **`jpackage.app-path` is set** to the launcher: `…\app\Mike\Mike.exe`. The launcher `Mike.exe` starts a
  second `Mike.exe` that holds the JVM and the window; the first stays as a small parent while the app runs.
- Sizes: the distributable folder 192,392,865 bytes in 229 files; the MSI 120,595,020 bytes.

## §7 Windows APIs and values

All registry access is `HKEY_CURRENT_USER` only. jna-platform: `com.sun.jna.platform.win32.Advapi32Util`
(`registryGetIntValue`, `registryGetStringValue`, `registryValueExists`, `registryKeyExists`,
`registrySetStringValue`, `registryDeleteValue`, `registryCreateKey`, `registryDeleteKey`), `WinReg.HKEY_CURRENT_USER`.
Check each signature in the JNA 5.19.1 javadoc before use. Calls that jna-platform does not map are declared
in one private interface (`WinApi.kt`), as `WindowsJobs.kt` of `:runtime-desktop` does.

| What | Where | Meaning |
|---|---|---|
| App theme | `Software\Microsoft\Windows\CurrentVersion\Themes\Personalize`, DWORD `AppsUseLightTheme` | 0 dark, 1 light; missing → light |
| Taskbar theme | same key, DWORD `SystemUsesLightTheme` | 0 dark taskbar (white tray icon), 1 light (dark icon); missing → dark |
| Text scale | `Software\Microsoft\Accessibility`, DWORD `TextScaleFactor` | 100..225 percent; missing → 100 |
| Animations | `SystemParametersInfoW(SPI_GETCLIENTAREAANIMATION = 0x1042, 0, BOOL*, 0)` | FALSE → reduced motion |
| Display language | `kernel32!GetUserDefaultUILanguage(): WORD` | primary language `langId and 0x3FF`; `0x0D` = Hebrew |
| Start with Windows | `Software\Microsoft\Windows\CurrentVersion\Run`, REG_SZ value `HeyMike` | `"<exe>" --background` |
| Title bar dark | `dwmapi!DwmSetWindowAttribute(hwnd, 20 /*DWMWA_USE_IMMERSIVE_DARK_MODE*/, &BOOL, 4)` | Windows 10 20H1+ and 11 |
| Caption colour | `DwmSetWindowAttribute(hwnd, 35 /*DWMWA_CAPTION_COLOR*/, &COLORREF, 4)` | Windows 11 (build 22000+); fails harmlessly before |
| Caption text | `DwmSetWindowAttribute(hwnd, 36 /*DWMWA_TEXT_COLOR*/, &COLORREF, 4)` | Windows 11 |
| COLORREF | `0x00BBGGRR` | `#0F0F0E` → `0x000E0F0F`; `#EBE9E3` → `0x00E3E9EB` |
| Foreground right | `user32!AllowSetForegroundWindow(DWORD pid): BOOL` | the second instance gives the first the right to come to front |
| HWND of a window | `com.sun.jna.Native.getComponentPointer(window)` → `WinDef.HWND(pointer)` | the window must be displayable |
| PowerShell | `<GetSystemDirectory>\WindowsPowerShell\v1.0\powershell.exe` | never one found on `PATH` |
| `-EncodedCommand` | Base64 of the script's UTF-16LE bytes | no quoting problem; not subject to the script execution policy |
| MSI install | `msiexec.exe /i "<msi>" /passive /norestart` | per-user MSI, no administrator |

Tokens used for the title bar (DESIGN §10.1): `chrome` dark `#0F0F0E`, light `#EBE9E3`; `text` dark `#F2F2F2`,
light `#141414`.

JNA's native library: JNA extracts `jnidispatch.dll` from its jar into `jna.tmpdir` (default `%TEMP%`) unless
`jna.boot.library.path` names a folder that holds it (JNA overview, Context7 `/java-native-access/jna`).
Plan 2E sets `jna.tmpdir` to `<root>\runtime\jna` at the top of `main`, before any JNA class loads.

Java Access Bridge: AWT reads the system properties `javax.accessibility.assistive_technologies`
(`com.sun.java.accessibility.AccessBridge`) and `javax.accessibility.screen_magnifier_present` (`true`) before
the user's `.accessibility.properties`; set as JVM arguments they enable the bridge for Mike's runtime only.
The runtime must hold the module `jdk.accessibility`. Proven only by a screen-reader run (user checklist U14).

## §8 This machine (read 2026-12-09)

- `C:\Program Files\Android\Android Studio\jbr`: JetBrains Runtime **21.0.10**, has `jlink.exe`, **no
  `jpackage.exe`**. It is the `JAVA_HOME` every build uses.
- `C:\Program Files\Java\jdk-26` (Oracle JDK 26, `C:\Program Files\Java\latest` points to it): has `jlink.exe`
  and **`jpackage.exe`**. The default `java` on `PATH` is 26. It is Oracle's build: its `LICENSE` and
  `legal\java.base\LICENSE` are the **Oracle No-Fee Terms and Conditions**, not GPL v2 with the Classpath
  Exception, so a runtime image jlinked from it carries Oracle's terms (task E1; see §12).
- No WiX toolset under `C:\Program Files (x86)`.
- Gradle 8.9 (wrapper). The main checkout is under a Hebrew path: never build or package there.
- CI (`.github/workflows/android.yml`): one job `check`, `ubuntu-latest`, Temurin 17, one Gradle line (copied
  in the plan's task E14).

## §9 Mike's folders on a computer

Roadmap ruling 4 and `DesktopPaths`; 2E adds the rows marked **2E** (all under the same root, created on
first use):

| Path under `<root>` | Owner | What |
|---|---|---|
| `node\mike.db`, `node\chats\<id>\` | `JvmSessionStore` | the store, private chat folders |
| `node\settings.json`, `permission.key`, `limit-recovery.json`, `*-usage.json` | `:node` | node files (`dataRoot = paths.node`) |
| `node\memory\` | `UserMemoryStore` | the memory profile |
| `node\node-id` | **2E** | the node id, one UUID line |
| `node\claude-chats\<id>\`, `node\scratch\` | `DesktopClaudeHost`, hosts | Mike's files for a Claude chat; working folders |
| `codex-home\`, `codex-accounts\` | account host, `CodexAccountVault` | Mike's own Codex sign-in |
| `runtime\codex\<version>\` | `CodexPackageInstaller` | the pinned Codex |
| `runtime\jna\`, `runtime\sqlite\`, `runtime\skiko\` | **2E** | the native libraries of JNA, sqlite-jdbc and Skiko, never the shared temp folder |
| `logs\mike-<n>.log` | **2E** | the log, 2 MB × 5 files |
| `desktop\ui-prefs.json`, `desktop\window.json` | **2E** | UI preferences (`FileUiPrefsStore`), the window's place |
| `desktop\instance.lock`, `desktop\instance.json` | **2E** | one instance per root |
| `desktop\pastes\` | **2E** | paste files: a long paste before it is staged (`AppEnvironment.tempDir`) |
| `updates\` | **2E** | a downloaded installer and its checksum |
| `diagnostics\` | **2E** | diagnostics bundles the user asked for |

There is no file `desktop\tray-notice-shown` (an early plan had one): the "shown once" flag of the tray
balloon is `UiPrefs.trayNoticeShown`, and the tray's pause is `NotificationPrefs.pausedUntil`; both are saved
with the preferences in `desktop\ui-prefs.json`.

The root is `%LOCALAPPDATA%\HeyMike`, or the folder `--root` names (QA and tests only by convention).
The installed program is elsewhere (`packageName` "Mike"; ruling 5). Uninstalling never removes the root.

## §10 What the log must never hold

The redaction rules of `Redactor` (task E2, widened by its review), applied to every log record and again to
every file of a diagnostics bundle. Each is case-insensitive where it names a word. A rule keeps the name and
puts `<redacted>` for the value. Over-redaction is accepted; a leak is not. Every pattern is linear on any
input (a test runs a 1 MB line).

| # | What it removes | Example it catches |
|---|---|---|
| 1 | The credential after `Authorization` or `Bearer`: the scheme word (`Bearer`, `Basic`, `token`, `Digest`, `Negotiate`) stays, the token after it goes; quotes and escaped quotes around the separator are allowed. The word stands alone (`authorization_code` is row 5's) | `Authorization: Bearer abc…` leaves `Authorization: Bearer <redacted>` |
| 2 | A JWT: `eyJ…` three dot-separated parts of 8 or more characters | ChatGPT access and id tokens |
| 3 | `sk-` and `sk-ant-` keys of 16 or more characters | OpenAI and Anthropic API keys |
| 4 | GitHub tokens `gh[pousr]_` plus 20 or more characters | `ghp_…` |
| 5 | JSON string fields named `access_token`, `refresh_token`, `id_token`, `api_key`, `password`, `secret`, `client_secret`, `code`, `user_code`, `device_code`, `authorization_code` (either spelling with or without `_`); an escaped quote does not end the value; also inside a JSON string (`{\"access_token\":\"…\"}`); any other JSON string field whose name reads as a secret or holds `token` | `"access_token": "…"` |
| 6 | `accessToken=`, `refreshToken=`, `idToken=`, `apiKey=`, `password=`, `secret=` | Kotlin `toString` of `ExternalChatgptTokens` |
| 7 | Query strings and fragments: `code`, `token`, `access_token`, `refresh_token`, `id_token`, `state`, `code_verifier` after `?`, `&` or `#` | `…?code=…&state=…` |
| 8 | Environment dumps: `ANTHROPIC_*`, `CLAUDE_CODE_OAUTH_TOKEN`, `OPENAI_API_KEY`, `CODEX_*TOKEN` | `ANTHROPIC_API_KEY=…` |
| 9 | A private key block (`-----BEGIN … PRIVATE KEY-----` to `END`, or to the end of the text): the body goes, the armour lines stay | a PEM key |
| 10 | The value of `X-Api-Key` / `Api-Key`, the whole rest of a `Cookie` / `Set-Cookie` line | request headers |
| 11 | The password in a URL | `https://user:pass@host` becomes `https://user:<redacted>@host` |
| 12 | A sign-in code in plain text (`code: ABCD-1234`); a value with no letter, such as an exit code, stays | the device-code line |
| 13 | Whatever follows `\.codex`, `\.claude`, `codex-home` or `codex-accounts` in a path (either slash) | `~\.codex\auth.json` |
| 14 | Any `name=value` or `name: value` whose name reads as a secret (ends in token, secret, password, passwd, pwd, apikey, credential(s), usercode, devicecode, authcode, privatekey, cookie, codeverifier, sessionkey, accesskey, auth; or holds secret or password) | `MY_SERVICE_SECRET=…` |

A diagnostics bundle also replaces the user's profile path (`%USERPROFILE%`, any letter case, both slash
directions, doubled slashes as in JSON) with `~`. If a pattern itself fails, the text becomes
`<unredactable text>`. Known limits: a secret split across two log calls is not joined; a bare token with no
telling name or shape is missed; there is no e-mail rule.

## §11 The update check

- Endpoint (the phone's, `app/.../update/AppUpdateManager.kt:77-79`):
  `https://api.github.com/repos/Yoni-Raich/hey-mike/releases/latest`, headers
  `Accept: application/vnd.github.v3+json`, `User-Agent: HeyMike-Desktop/<versionName>`. Timeouts: 10 s connect,
  15 s read.
- Fields read: `tag_name` (`v<version>`), `html_url` (release notes), `assets[].name`,
  `assets[].browser_download_url`, `assets[].size`. Nothing else.
- Assets the desktop looks for: `hey-mike-desktop-<version>.msi` and `hey-mike-desktop-<version>.msi.sha256`
  (text: 64 hex characters, then optional white space and the file name).
- Downloads only over `https://` from `github.com`, `*.github.com`, `githubusercontent.com`,
  `*.githubusercontent.com`, following at most 5 redirects, each checked (the phone's rule, `:121-127`).
- Version order: the first three dot-separated numbers of the tag (after `v`) against those of the current
  `versionName`; newer only when strictly greater. `0.18.0` > `0.17.0-dev.codex171-1232`; `0.17.0` is not
  newer than `0.17.0-dev…`.

## §12 What ships in the desktop app, and its licence

From the module build files at the commits above (task E1 lists the real runtime classpath and fills the
gaps):

| Component | Licence | Text in the repository |
|---|---|---|
| Kotlin stdlib, kotlinx-coroutines, kotlinx-serialization | Apache 2.0 | `third_party/licenses/apache-2.0.txt` (new) |
| Compose Multiplatform, Skiko, Material 3, Material Icons Extended 1.7.3 | Apache 2.0 | same |
| Skia (inside Skiko) | BSD-3-Clause | `third_party/licenses/skia-BSD-3-Clause.txt` (new) |
| JetBrains Markdown 0.7.18 | Apache 2.0 | apache text |
| JNA 5.19.1 | Apache 2.0 (dual with LGPL 2.1; Mike uses it under Apache 2.0) | apache text |
| sqlite-jdbc 3.54.1.0 (SQLite: public domain) | Apache 2.0 | apache text + a line for SQLite |
| JSch (`com.github.mwiede:jsch` 2.28.7, through `:remote`) | BSD-style (JSch licence) | `third_party/licenses/jsch-BSD.txt` (new) |
| Bouncy Castle (if on the runtime classpath) | MIT | `third_party/licenses/bouncy-castle-1.86-MIT.txt` (exists) |
| Heebo, JetBrains Mono | SIL OFL 1.1 | `desktop/src/main/resources/fonts/OFL-*.txt` (exist) |
| The Java runtime jpackage bundles | GPL v2 with the Classpath Exception for an OpenJDK build; the Oracle No-Fee Terms for an Oracle JDK build such as this machine's JDK 26 (§8) | the runtime's own `legal\` folder |
| Codex app-server | Apache 2.0, downloaded at run time, not bundled | `third_party/licenses/openai-codex-app-server-0.159.2-Apache-2.0.txt` (exists) |
| Claude Code | not bundled, not downloaded | — |

## §13 What was checked, and how

- The three plans, the roadmap, the product design and `DESIGN.md`: read whole.
- Ledgers: `grep 2E` in the three `progress.md`; `task-6-report.md` (2C) and `task-A6-report.md` (2D) whole.
- Code: `git show HEAD:<path>` in the 2C and 2D checkouts; plain reads in the 2B-2 checkout. Nothing was built.
- Compose: Context7, three queries listed in §6. JNA: Context7 `/java-native-access/jna` (loading the native
  library, registry helpers). Windows constants (§7): from the Win32 headers as the author knows them; each
  task that uses one cites the Microsoft documentation page in its report.
- This machine: directory listings of the JDKs (§8).
