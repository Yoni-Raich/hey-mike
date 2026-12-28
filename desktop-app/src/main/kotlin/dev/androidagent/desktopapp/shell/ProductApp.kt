/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 *
 * This file is part of Hey Mike, which is dual-licensed. You may use it under
 * the terms of the GNU Affero General Public License, version 3, as published
 * by the Free Software Foundation, or under a commercial license from the
 * copyright holder. See LICENSE, LICENSE-COMMERCIAL.md and NOTICE.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Affero General Public License
 * for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */

package dev.androidagent.desktopapp.shell

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.window.application
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.AwtPlatform
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.StopAllDialog
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.attention.NotificationPlanner
import dev.androidagent.desktop.env.AppControl
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.FileUiPrefsStore
import dev.androidagent.desktop.env.Platform
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktopapp.AppVersion
import dev.androidagent.desktopapp.LaunchArgs
import dev.androidagent.desktopapp.ProductStrings
import dev.androidagent.desktopapp.node.DesktopHosts
import dev.androidagent.desktopapp.node.DesktopNode
import dev.androidagent.desktopapp.node.NodeIdentity
import dev.androidagent.desktopapp.tray.AwtTray
import dev.androidagent.desktopapp.tray.TrayEntry
import dev.androidagent.desktopapp.tray.TrayNotifier
import dev.androidagent.desktopapp.tray.TrayPort
import dev.androidagent.desktopapp.update.DesktopUpdater
import dev.androidagent.desktopapp.update.MsiInstall
import dev.androidagent.desktopapp.update.UpdateSchedule
import dev.androidagent.desktopapp.windows.ClaudeTerminalSignIn
import dev.androidagent.desktopapp.windows.PowerShell
import dev.androidagent.desktopapp.windows.StartWithWindows
import dev.androidagent.desktopapp.windows.WinApi
import dev.androidagent.desktopapp.windows.WindowsSystemLook
import dev.androidagent.desktopapp.windows.WindowsUserRegistry
import dev.androidagent.node.CONTRACT_VERSION
import dev.androidagent.node.Engine
import dev.androidagent.node.MikeNode
import dev.androidagent.node.NodeCapability
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeKind
import dev.androidagent.node.NodePhase
import dev.androidagent.node.NodeState
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.local.NodeUpdater
import dev.androidagent.problems.ProblemKind
import dev.androidagent.remote.SecretBox
import dev.androidagent.runtime.desktop.ClaudeLocator
import dev.androidagent.runtime.desktop.SecretBoxes
import java.io.File
import java.io.IOException
import java.time.ZoneId
import java.util.logging.Level
import javax.swing.UIManager
import kotlin.system.exitProcess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The app: `main` after the self-check. [run] goes through the start in this order (ruling 19 for the failures):
 *
 * 1. The folders ([AppFolders.resolve]); a root Mike cannot use is a message box and exit 2.
 * 2. The native libraries' folders under the root (JNA, SQLite, Skiko), the system look for Swing.
 * 3. The log, and one line about this start.
 * 4. The [Lifecycle], its handlers and the log's last flush.
 * 5. One Mike per root ([SingleInstance]); a second start asks the first to show its window and exits 0.
 * 6. The environment ([WindowsEnvironment.create]: look, tray, notifier, preferences, platform, [ProductControl]) and the
 *    UI's state; the preferences are saved at stop.
 * 7. The window ([MainWindow]); inside it the node starts on the IO threads and the session watches its states.
 * 8. When the window is gone, [Lifecycle.stop] with 0.
 *
 * At stop the steps run newest first: the tray, the update schedule, the node, the window's place, the preferences,
 * the look, the instance lock, the log. When the stop comes from step 8 the window is already gone; `control.quit()`
 * asks it to close first and does not wait for it.
 */
object ProductApp {
    fun run(args: LaunchArgs, overrides: ProductOverrides = ProductOverrides.None) {
        exitProcess(start(args, ProductDeps.real(overrides)))
    }

    /** [run] without the process exit: the exit code of a start that ended early, or 0 after the stop. */
    internal fun start(args: LaunchArgs, deps: ProductDeps): Int {
        // 1. The folders.
        val folders = try {
            deps.folders(args)
        } catch (e: IllegalStateException) {
            val strings = ProductStrings.En
            deps.errorBox(strings.cannotStartTitle, strings.rootProblem(e.message.orEmpty()), strings)
            return 2
        }
        // 2. The process.
        deps.prepareProcess(folders)
        // 3. The log.
        try {
            deps.installLog(folders.paths.logs)
        } catch (e: IOException) {
            val strings = ProductStrings.En
            deps.errorBox(strings.cannotStartTitle, strings.rootProblem(LOG_FAILED), strings)
            return 2
        }
        log.info(
            "Mike ${deps.version.name} (${deps.version.packageVersion}) starts on ${System.getProperty("os.name")} " +
                "${System.getProperty("os.version")}, Java ${System.getProperty("java.runtime.version")}, " +
                "background ${args.background}",
        )
        // 4. The lifecycle.
        val lifecycle = deps.lifecycle { _ ->
            CrashDialog.show(ProductStrings.En, folders.paths.logs) { folder -> AwtPlatform().showInFolder(folder.path) }
        }
        val problems = folders.problems(deps.version)
        lifecycle.onUncaught = { error, fatal ->
            problems.recordError(if (fatal) ProblemKind.CRASH else ProblemKind.BACKGROUND, if (fatal) "main thread" else "background thread", error)
        }
        lifecycle.install()
        lifecycle.onStop("log") { MikeLog.flush() }
        // 5. One Mike per root.
        val shell = WindowShell(args.background)
        val instance = deps.instance(folders)
        val first = try {
            instance.claim { shell.showFromOutside { lifecycle.stopping } }
        } catch (e: IOException) {
            log.log(Level.SEVERE, "The instance lock could not be taken", e)
            val strings = ProductStrings.En
            deps.errorBox(strings.cannotStartTitle, strings.rootProblem(LOCK_FAILED), strings)
            return 2
        }
        if (!first) {
            if (!args.background && !instance.askToShow()) {
                val strings = ProductStrings.En
                deps.errorBox(strings.cannotStartTitle, strings.noAnswer, strings)
            }
            return 0
        }
        lifecycle.onStop("instance") { instance.close() }
        // 6. The environment and the UI's state.
        val holder = NodeHolder(standInInfo(deps.version))
        val parts = deps.environment(
            ShellInputs(folders, lifecycle, shell) { platform ->
                ProductControl(
                    lifecycle = lifecycle,
                    folders = folders,
                    diagnostics = DiagnosticsBundle(
                        folders.paths.logs, folders.diagnostics, System.getProperty("user.home").orEmpty(),
                        { aboutLines(deps.version, folders, holder.current.value.state.value) },
                        System::currentTimeMillis, ZoneId.systemDefault(),
                        problems = { problems.report(emptyList()) },
                    ),
                    problemLog = problems,
                    about = { aboutLines(deps.version, folders, holder.current.value.state.value) },
                    terminal = deps.terminal,
                    claudeFound = { claudeFound(holder.current.value.state.value) },
                    platform = platform,
                    closeWindow = shell::close,
                )
            },
        )
        val env = parts.env
        val ui = AppState(env.prefs.load())
        shell.ui = ui
        lifecycle.onStop("prefs") {
            try {
                env.prefs.save(ui.toPrefs())
            } catch (e: IOException) {
                log.log(Level.WARNING, "The UI preferences could not be saved", e)
            }
        }
        // 7. The window, and in it the node.
        deps.window(ProductSession(args, folders, lifecycle, parts, ui, holder, shell, deps))
        // 8. The window is gone.
        lifecycle.stop(0)
        return 0
    }

    private fun standInInfo(version: AppVersion) =
        NodeInfo("", NodeKind.DESKTOP, version.name, CONTRACT_VERSION, setOf(NodeCapability.PROJECT_FOLDERS))

    /** Claude Code was found on this computer: the node reads its runtime READY or RUNNING. */
    private fun claudeFound(state: NodeState): Boolean =
        state.engines.firstOrNull { it.kind == Engine.CLAUDE }?.runtime?.stage.let { it == RuntimeStage.READY || it == RuntimeStage.RUNNING }

    private const val LOG_FAILED = "Mike could not write its log."
    private const val LOCK_FAILED = "Mike could not lock its folder."
    private val log = MikeLog.logger("mike.start")
}

/** One Mike per root, as [ProductApp] uses it ([SingleInstance] in the product). */
interface InstanceGuard {
    fun claim(onShow: () -> Unit): Boolean
    fun askToShow(): Boolean
    fun close()
}

/** A started node and how to close it (`DesktopNode` in the product). [close] blocks; never on the UI thread. */
interface RunningNode {
    val node: MikeNode
    val manageChatSync: (() -> Unit)? get() = null
    val requestPhoneChat: ((String) -> Boolean)? get() = null
    val pairedPhone: kotlinx.coroutines.flow.StateFlow<Boolean>? get() = null
    val syncHealth: kotlinx.coroutines.flow.StateFlow<dev.androidagent.problems.SyncHealth>? get() = null
    /** The live link to the paired phone, or null where the node has none (tests, the fake engines). */
    val deviceLink: DesktopDeviceLink? get() = null
    fun close()
}

/** What step 6 makes: the environment, and the tray parts the shell needs beside it. */
class ShellParts(
    val env: AppEnvironment,
    val tray: TrayPort,
    val notifier: TrayNotifier?,
    val lightTaskbar: StateFlow<Boolean>,
    /** Asks the computer to stay awake, or lets go ([KeepAwake]); called on the UI thread. */
    val keepAwake: (Boolean) -> Boolean = { true },
)

/** What step 6 is made from. [control] makes the product's [AppControl] on the platform of the environment. */
class ShellInputs(
    val folders: AppFolders,
    val lifecycle: Lifecycle,
    val shell: WindowShell,
    val control: (Platform) -> AppControl,
)

/**
 * Everything [ProductApp.start] does to the world, so a test runs the start with fakes. [real] is the product's.
 */
internal class ProductDeps(
    val version: AppVersion,
    val folders: (LaunchArgs) -> AppFolders,
    val errorBox: (title: String, body: String, strings: ProductStrings) -> Unit,
    val prepareProcess: (AppFolders) -> Unit,
    val installLog: (logs: File) -> Unit,
    val lifecycle: (crashNotice: (Throwable) -> Unit) -> Lifecycle,
    val instance: (AppFolders) -> InstanceGuard,
    val environment: (ShellInputs) -> ShellParts,
    val window: (ProductSession) -> Unit,
    val updater: (AppFolders, CoroutineScope, install: (File, String) -> Unit) -> NodeUpdater,
    val startNode: (AppFolders, NodeUpdater) -> RunningNode,
    val terminal: (Engine) -> Boolean = { false },
    val extraTrayEntries: List<TrayEntry> = emptyList(),
) {
    companion object {
        fun real(overrides: ProductOverrides): ProductDeps {
            val version = AppVersion.current()
            return ProductDeps(
                version = version,
                folders = { AppFolders.resolve(it) },
                errorBox = ErrorBox::show,
                prepareProcess = ::prepareProcess,
                installLog = { MikeLog.install(it) },
                lifecycle = { notice -> Lifecycle(crashNotice = notice) },
                instance = singleInstance(),
                environment = ::windowsEnvironment,
                window = { session -> application(exitProcessOnExit = false) { MainWindow(session) } },
                updater = { folders, scope, install ->
                    overrides.updater?.invoke(folders, scope)
                        ?: if (AppFolders.launcher() == null && overrides.install == null) NodeUpdater.None
                        else DesktopUpdater(version, folders.updates, scope, overrides.install ?: install)
                },
                startNode = nodeStarter(overrides, version),
                terminal = overrides.terminalSignIn ?: { engine -> engine == Engine.CLAUDE && ClaudeTerminalSignIn(ClaudeLocator()).open() },
                extraTrayEntries = overrides.extraTrayEntries,
            )
        }

        /** [SingleInstance] on `folders.desktop`, handing the foreground right with `AllowSetForegroundWindow`. */
        fun singleInstance(): (AppFolders) -> InstanceGuard = { folders ->
            val guard = SingleInstance(folders.desktop) { pid -> WinApi.allowSetForegroundWindow(pid) }
            object : InstanceGuard {
                override fun claim(onShow: () -> Unit): Boolean = guard.claim(onShow)
                override fun askToShow(): Boolean = guard.askToShow()
                override fun close() = guard.close()
            }
        }

        /** `DesktopNode.start` on the overrides' hosts and engines, or the product's. Blocks: never on the UI thread. */
        fun nodeStarter(
            overrides: ProductOverrides,
            version: AppVersion,
            secrets: () -> SecretBox = SecretBoxes::forThisComputer,
            computerName: () -> String = { System.getenv("COMPUTERNAME").orEmpty() },
        ): (AppFolders, NodeUpdater) -> RunningNode = { folders, updater ->
            val hosts = overrides.hosts?.invoke(folders.paths) ?: DesktopHosts.forWindows(folders.paths)
            val factory = overrides.factory
            // Made before the node so the node can show paired devices; the node's own name is read when asked.
            val started = java.util.concurrent.atomic.AtomicReference<DesktopNode?>(null)
            val devices = DesktopDeviceLink(
                folder = folders.desktop,
                box = secrets(),
                nodeId = NodeIdentity.of(hosts.paths.node),
                version = version.name,
                nodeName = {
                    started.get()?.node?.state?.value?.settings?.nodeName.orEmpty().ifBlank { computerName() }
                },
                ask = DeviceAccessDialogs::ask,
                changeAccessDialog = DeviceAccessDialogs::changeAccess,
                confirmUnpair = DeviceAccessDialogs::confirmUnpair,
            )
            val desktop = try {
                if (factory != null) {
                    DesktopNode.start(hosts, version, secrets(), updater, computerName(), factory, pairedNodes = devices.pairedNodes, problems = folders.problems(version))
                } else {
                    DesktopNode.start(hosts, version, secrets(), updater, computerName(), pairedNodes = devices.pairedNodes, problems = folders.problems(version))
                }
            } catch (failure: Throwable) {
                devices.close()
                throw failure
            }
            started.set(desktop)
            devices.codex = desktop.desktop.platform.engines[dev.androidagent.core.EngineKind.CODEX]?.engine as? dev.androidagent.node.local.CodexPair
            val link = try {
                ChatSyncServer(
                    folders.desktop,
                    secrets(),
                    desktop.desktop.store,
                    liveNodeServer = devices.attach(desktop.node),
                    onDisconnectPhone = devices::dropAllPeers,
                    enrollment = devices::enrollment,
                    showLibrary = desktop.node::showPhoneLibrary,
                    onProblem = { folders.problems(version).recordError(dev.androidagent.problems.ProblemKind.SYNC, "chat sync", it) },
                )
            } catch (failure: Throwable) {
                runCatching { devices.close() }
                runCatching { desktop.close() }
                throw failure
            }
            devices.forgetSyncPairing = link::forgetPhone
            overrides.onLink(link)
            object : RunningNode {
                override val node: MikeNode = desktop.node
                override val manageChatSync = link::manage
                override val requestPhoneChat = link::requestOpen
                override val pairedPhone = link.paired
                override val syncHealth = link.health
                override val deviceLink = devices
                override fun close() { try { link.close(); devices.close() } finally { desktop.close() } }
            }
        }

        internal fun sqliteResource(arch: String) = "/org/sqlite/native/Windows/$arch/sqlitejdbc.dll"
        internal fun jnaResource(arch: String) = "/com/sun/jna/win32-${arch.replace('_', '-')}/jnidispatch.dll"

        /** Every native library (JNA, sqlite-jdbc, Skiko) unpacks under `<root>\runtime`, never the shared temp folder. */
        private fun prepareProcess(folders: AppFolders) {
            for ((property, folder) in listOf("jna.tmpdir" to folders.jna, "org.sqlite.tmpdir" to folders.sqlite, "skiko.data.path" to folders.skiko)) {
                folder.mkdirs()
                System.setProperty(property, folder.path)
            }
            KeptLibrary.windowsArch?.let { arch ->
                KeptLibrary.of(sqliteResource(arch), folders.sqlite, "sqlitejdbc.dll")?.let { System.setProperty("org.sqlite.lib.path", it.parent) }
                KeptLibrary.of(jnaResource(arch), folders.jna, "jnidispatch.dll")?.let { System.setProperty("jna.boot.library.path", it.parent) }
            }
            try {
                UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
            } catch (e: Exception) {
                log.log(Level.WARNING, "The system look for Swing could not be set", e)
            }
        }

        private fun windowsEnvironment(inputs: ShellInputs): ShellParts {
            val lookScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val look = WindowsSystemLook(WindowsUserRegistry(), lookScope)
            inputs.lifecycle.onStop("look") {
                look.close()
                lookScope.cancel()
            }
            val tray = AwtTray()
            val notifier = TrayNotifier(tray, System::currentTimeMillis) { chatId -> inputs.shell.openChat(chatId) }
            tray.onMessageClick = notifier::messageClicked
            val platform = AwtPlatform { inputs.shell.window }
            val env = WindowsEnvironment.create(
                platform = platform,
                look = look,
                notifier = notifier,
                prefs = FileUiPrefsStore(inputs.folders.uiPrefs),
                tempDir = inputs.folders.pastes,
                control = inputs.control(platform),
            )
            return ShellParts(env, tray, notifier, look.lightTaskbar, WinApi::keepSystemAwake)
        }

        private val log = MikeLog.logger("mike.start")
    }
}

/**
 * One start of the app, as the window sees it. [startNode] runs on an IO thread; [watch] and [closeRequested] on the
 * UI thread. [schedule] is written once by [startNode] and read by [watch] (volatile); [placement] is written on the
 * UI thread and read by the stop step (volatile); the tray and attention parts are made and used on the UI thread.
 */
class ProductSession internal constructor(
    val args: LaunchArgs,
    val folders: AppFolders,
    val lifecycle: Lifecycle,
    val parts: ShellParts,
    val ui: AppState,
    val holder: NodeHolder,
    val shell: WindowShell,
    private val deps: ProductDeps,
) {
    val env: AppEnvironment get() = parts.env
    internal val places = WindowPlaceStore(folders.window)

    @Volatile internal var placement: Placement? = null

    @Volatile private var schedule: UpdateSchedule? = null
    private val updateGate = UpdateGate(start = { schedule?.start() }, stop = { schedule?.stop() })

    private val quitFlow = QuitFlow(env.control, ui, shell::bringToFront)
    private val closeButton = CloseButton(
        ui, { MikeStrings.English }, parts.tray, hide = shell::hide,
        trayShown = { parts.tray.supported && parts.tray.iconShown },
    )
    private var tray: TrayBinding? = null
    private var attention: AttentionDriver? = null
    private var tasks: StartupTasks? = null
    private var failureShown = false
    private var readyLogged = false
    private val awake = KeepAwake(parts.keepAwake)

    /**
     * Starts the real node: the updater, `DesktopNode.start`, then the node is shown; a failure shows the failed
     * stand-in with [problemOf]'s sentence. Blocks; call it on an IO thread.
     */
    fun startNode() {
        if (lifecycle.stopping) return
        try {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val updater = deps.updater(folders, scope, ::install)
            val running = deps.startNode(folders, updater)
            // Bounded, so a slow close cannot cost the window's place and the preferences, which run after it.
            lifecycle.onStop("node") { BoundedStep("node", DesktopNode.CLOSE_BOUND_MILLIS).run { running.close() } }
            val updates = UpdateSchedule(updater, scope)
            lifecycle.onStop("updates") {
                updates.stop()
                scope.cancel()
            }
            schedule = updates
            if (lifecycle.stopping) {
                // The stop began meanwhile, perhaps before the steps above were added: close here (close is idempotent).
                updates.stop()
                scope.cancel()
                running.close()
                return
            }
            env.manageChatSync = running.manageChatSync
            env.requestPhoneChat = running.requestPhoneChat
            env.pairedPhone = running.pairedPhone
            env.syncHealth = running.syncHealth
            running.deviceLink?.let { devices ->
                env.usePhoneCodex = devices::usePhone
                env.toggleLiveLink = devices::setLive
                env.unpairPeer = devices::unpair
                env.stopRemoteWork = devices::stopRemoteWork
                env.changeAccess = devices::changeAccess
                // The phone always dials in, so this computer offers no Reconnect.
            }
            holder.ready(running.node)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e is VirtualMachineError) throw e
            holder.failed(problemOf(e, folders.paths.root))
        }
    }

    /** Follows the node's states on the UI thread until [scope] ends. */
    suspend fun watch(scope: CoroutineScope) {
        val startup = StartupTasks(
            perform = { intent ->
                scope.launch {
                    try {
                        holder.current.value.perform(intent)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        log.log(Level.WARNING, "A start-up intent failed", e)
                    }
                }
            },
            newId = env.newId,
        )
        tasks = startup
        // The tray's icon follows the taskbar's theme between states too.
        scope.launch { parts.lightTaskbar.collect { tray?.refresh() } }
        // Start with Windows: at start and at each change of the preference, only from an installed launcher.
        if (AppFolders.launcher() != null) {
            val sync = StartWithWindowsSync(StartWithWindows(WindowsUserRegistry(), AppFolders::launcher), log)
            scope.launch {
                snapshotFlow { ui.prefs.startWithWindows }.distinctUntilChanged().collect { want ->
                    withContext(Dispatchers.IO) { sync.apply(want) }
                }
            }
        }
        holder.current.collectLatest { node -> node.state.collect(::onState) }
    }

    /** One node state, on the UI thread. */
    internal fun onState(state: NodeState) {
        tasks?.onState(state)
        if (state.phase == NodePhase.FAILED && !failureShown) {
            // A start with Windows has no window and no tray yet: show the window once, or the failure is only in the log.
            failureShown = true
            log.warning("The node failed to start; the window is shown")
            shell.bringToFront()
        }
        if (state.phase != NodePhase.READY) return
        awake.onState(state)
        if (!readyLogged) {
            readyLogged = true
            log.info("The node is ready: phase ${state.phase}, ${state.chats.size} chats, consent ${state.consent.accepted}")
        }
        updateGate.onState(state)
        val binding = tray ?: TrayBinding(
            parts.tray, parts.lightTaskbar, ShellTrayActions(this), deps.extraTrayEntries, clock = env.clock,
        ).also {
            tray = it
            lifecycle.onStop("tray") { it.close() }
        }
        val driver = attention ?: AttentionDriver(
            NotificationPlanner(MikeStrings.English, env.zone),
            env.notifier,
            visibleChats = shell::visibleChats,
            inFront = shell::inFront,
            prefs = { ui.prefs.notifications },
            clock = env.clock,
        ).also { attention = it }
        binding.update(state, ui)
        driver.onState(state)
    }

    /** The window's close button, on the UI thread. */
    fun closeRequested(state: NodeState) {
        closeButton.onClose { quitFlow.requestQuit(state) }
    }

    internal fun requestQuit() = quitFlow.requestQuit(holder.current.value.state.value)

    /** Saves the window's place; a failure is logged. Any thread. */
    internal fun savePlacement() {
        val place = placement ?: return
        try {
            places.save(place)
        } catch (e: IOException) {
            log.log(Level.WARNING, "The window's place could not be saved", e)
        }
    }

    /**
     * The updater's install step (it runs in the updater's scope): the install script, which waits for this process,
     * checks the installer against [sha256] once more, runs it, and starts Mike again either way; then Mike stops.
     */
    private fun install(msi: File, sha256: String) {
        PowerShell.start(MsiInstall.script(msi, ProcessHandle.current().pid(), AppFolders.launcher(), sha256, args.root), System.getenv())
        lifecycle.stop(0)
    }

    private companion object {
        val log = MikeLog.logger("mike.session")
    }
}

/** The tray's entries acted out on the window ([TrayBinding] calls them on the UI thread). */
private class ShellTrayActions(private val session: ProductSession) : TrayActions {
    private val shell get() = session.shell
    private val ui get() = session.ui

    override fun toggleWindow() = shell.toggle()

    override fun showWindow() = shell.bringToFront()

    override fun openChat(chatId: String) = shell.openChat(chatId)

    override fun stopAll() {
        shell.bringToFront()
        ui.open(Surface.Dialog(StopAllDialog))
    }

    override fun pauseNotifications() = pauseFor(session.env.clock() + PAUSE_MILLIS)

    override fun resumeNotifications() = pauseFor(null)

    /** The one home of the pause: `NotificationPrefs.pausedUntil` in the UI's preferences (the planner reads it too). */
    private fun pauseFor(until: Long?) {
        ui.prefs = ui.prefs.copy(notifications = ui.prefs.notifications.copy(pausedUntil = until))
    }

    override fun openSettings() {
        shell.bringToFront()
        ui.screen = Screen.Settings()
    }

    override fun quit() = session.requestQuit()

    private companion object {
        const val PAUSE_MILLIS = 60 * 60_000L
    }
}
