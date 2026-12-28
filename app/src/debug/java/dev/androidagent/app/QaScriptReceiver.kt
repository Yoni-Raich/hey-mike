package dev.androidagent.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import dev.androidagent.app.update.AppUpdateManager
import dev.androidagent.core.ChatSyncStore
import dev.androidagent.core.EngineKind
import dev.androidagent.core.NodeGrant
import dev.androidagent.core.Onboarding
import dev.androidagent.core.OnboardingProgress
import dev.androidagent.core.QueuedTurn
import dev.androidagent.core.SharedMessage
import dev.androidagent.core.SyncPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Prepares the separate test package for a scripted run. Refuses in any other package.
 * `op`: `script` with `on` (from the next process start), `ready` (skips the first-run
 * pages from the next start), `library` (300 synthetic chats, one of 500 messages, or `chats` and `big`; the chat list shows when it is done),
 * `ready` with `on` false brings the first-launch pages back, `look` with `text` "2.0 rtl" draws with that text size and direction from the next start (no `text` ends it),
 * `pair` with `text` (what the desktop's QR says), `enroll` with `text` "VIEW_CHATS,…" (what this phone shares), `links` answers how both links are
 * and `edit` with `chat` (a message id) and `text` corrects a finished message: the camera, and what an engine does later, for a run with two devices.
 * `notice` presses the button `text` on a notification this app shows now, with `chat` as the typed reply, `seconds` later (`--ei`); without `text` it answers which buttons there are.
 * `quiet` turns every notification channel of this app down to silent, for good, except the questions, which are silent already.
 * `update` with `text` (an APK in this app's `cache/updates`) runs the updater's checks on it with Android's own reader and never opens the installer; without
 * `text` it asks for the published release. `links` answers what it said.
 * `stopall` is the "Stop all" of the notification, `crash` ends the app with an uncaught error, `send` with `chat` and `text` (a `qa:` prompt, and only while scripts are on, so no model is ever asked),
 * `web` with `chat` opens the public address in `text` in that chat's page, or without it looks at the page once; `links` tells when it is done.
 * `unqueue` drops the `qa:` turns that earlier scripts left waiting.
 */
class QaScriptReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        resultCode = 0
        if (!isTestPackage(context.packageName)) { resultData = "refused: not the test package"; return }
        val app = context.applicationContext as AgentApplication
        when (intent.getStringExtra("op")) {
            "script" -> scriptFlag(app).let { if (intent.getBooleanExtra("on", true)) it.writeText("on") else it.delete() }
            "ready" -> ChatSettings(app.getSharedPreferences("ui", 0)).saveOnboarding(if (!intent.getBooleanExtra("on", true)) OnboardingProgress() else OnboardingProgress(
                welcomed = true, consentVersion = Onboarding.CONSENT_VERSION, consentAt = System.currentTimeMillis(), finished = true))
            "library" -> app.graph.scope.launch(Dispatchers.IO) {
                syntheticLibrary(System.currentTimeMillis(), intent.getIntExtra("chats", 300).coerceIn(1, 2_000),
                    intent.getIntExtra("big", 500).coerceIn(1, 5_000)).chunked(ChatSyncStore.PAGE_SIZE).forEach { app.graph.sessions.merge(SyncPage(0, it)) }
            }
            "send" -> {
                val chat = intent.getStringExtra("chat"); val text = intent.getStringExtra("text")
                if (chat == null || text?.startsWith("qa:") != true || !app.graph.scripted) { resultData = "refused: scripts only"; return }
                app.graph.scope.launch {
                    val turn = QueuedTurn(sessionId = chat, prompt = text)
                    // As the composer does: an idle chat sends, a running one queues.
                    runCatching { if (app.graph.coordinator.phaseOf(chat) == null) app.graph.stops.send(turn) else app.graph.stops.enqueue(turn) }
                        .onFailure { app.recordBackgroundError("qa send", it) }
                }
            }
            "unqueue" -> app.graph.scope.launch {
                app.graph.queue.awaitLoaded()
                app.graph.queue.turns.value.filter { it.prompt.startsWith("qa:") }.forEach { app.graph.queue.cancel(it.id) }
            }
            "web" -> {
                val chat = intent.getStringExtra("chat"); val address = intent.getStringExtra("text"); val answer = pairFile(app)
                if (chat == null || !app.graph.scripted) { resultData = "refused: scripts only"; return }
                answer.delete()
                app.graph.scope.launch {
                    val said = runCatching {
                        val session = app.graph.browserHost.session(app.graph.sessions.workspace(chat).path)
                        if (address != null) session.open(address) else session.waitFor(null, "body", null, false, 5_000)
                        "done"
                    }.getOrElse { "failed: ${it::class.simpleName}: ${it.message}" }
                    withContext(Dispatchers.IO) { answer.writeText(said) }
                }
            }
            "pair", "enroll" -> {
                val op = intent.getStringExtra("op"); val text = intent.getStringExtra("text").orEmpty(); val answer = pairFile(app)
                answer.delete()
                app.graph.scope.launch(Dispatchers.IO) {
                    val said = runCatching {
                        if (op == "pair") { app.graph.desktopChatSync.pair(text); "paired" }
                        else app.graph.nodeLink.enroll(app.graph.desktopChatSync.computers.value.single().pin,
                            text.split(',').filter { it.isNotEmpty() }.map(NodeGrant::valueOf).toSet()).let { if (it.accepted) "accepted" else "refused: ${it.detail}" }
                    }.getOrElse { "failed: ${it::class.simpleName}: ${it.message}" }
                    answer.writeText(said)
                }
            }
            "update" -> {
                val name = intent.getStringExtra("text"); val answer = pairFile(app)
                answer.delete()
                app.graph.scope.launch(Dispatchers.IO) {
                    val said = runCatching {
                        val updates = AppUpdateManager(app)
                        if (name == null) updates.checkForUpdates().let { "release ${it.latestVersionName}, newer ${it.isUpdateAvailable}" }
                        else updates.createInstallIntent(File(File(app.cacheDir, "updates"), File(name).name)).let { "accepted" }
                    }.getOrElse { "refused: ${it.message}" }
                    answer.writeText(said)
                }
            }
            "links" -> {
                val live = app.graph.nodeLink
                resultCode = 1
                resultData = "answer=" + pairFile(app).let { if (it.exists()) it.readText() else "" } +
                    "; sync=" + app.graph.desktopChatSync.computers.value.joinToString { "${it.name}/${it.status}/${it.health.problem}/waiting ${it.health.waiting}" } +
                    "; live=" + live.records.value.peers.joinToString { "${it.displayName}/confirmed ${it.confirmed}/on ${it.liveEnabled}/gives ${it.grants}/gets ${it.peerGrants}/${live.states.value[it.peerDeviceId]}" }
                return
            }
            "edit" -> {
                val id = intent.getStringExtra("chat"); val text = intent.getStringExtra("text")
                if (id == null || text == null) { resultData = "refused: no message"; return }
                app.graph.scope.launch(Dispatchers.IO) { app.graph.sessions.updateMessage(id, text, "complete") }
            }
            "look" -> lookFile(app).let { file -> intent.getStringExtra("text")?.let(file::writeText) ?: file.delete() }
            // An app may lower its own channels but never raise them again: from here on this test app makes no sound and no buzz.
            "quiet" -> context.getSystemService(NotificationManager::class.java).run {
                // Questions are silent by design. These two are not, and exist only after their first notice.
                (listOf(SessionNotifier.APPROVALS, SessionNotifier.FINISHED) + notificationChannels.filter { it.importance > NotificationManager.IMPORTANCE_LOW && it.id != QuestionNotifier.CHANNEL }.map { it.id })
                    .distinct().forEach { createNotificationChannel(NotificationChannel(it, getNotificationChannel(it)?.name ?: it, NotificationManager.IMPORTANCE_LOW)) }
                resultCode = 1; resultData = notificationChannels.joinToString { "${it.id}=${it.importance}" }; return
            }
            // The notification's own PendingIntent, so the shade (which holds other apps' notices) stays closed.
            "notice" -> {
                val shown = context.getSystemService(NotificationManager::class.java).activeNotifications
                    .flatMap { it.notification.actions?.toList().orEmpty() }
                val label = intent.getStringExtra("text")
                val action = shown.firstOrNull { it.title.toString() == label }
                if (action == null) { resultCode = 1; resultData = "buttons: " + shown.joinToString { it.title }; return }
                val typed = intent.getStringExtra("chat")
                val fill = Intent().also { result ->
                    if (typed != null) RemoteInput.addResultsToIntent(action.remoteInputs, result, Bundle().apply { action.remoteInputs.forEach { putCharSequence(it.resultKey, typed) } })
                }
                // With `seconds`, the press comes late: the question may be over by then.
                app.graph.scope.launch { delay(intent.getIntExtra("seconds", 0) * 1000L); action.actionIntent.send(app, 0, fill) }
            }
            // What "Stop all" on the notification sends.
            "stopall" -> context.startService(Intent(context, AgentService::class.java).setAction(AgentService.ACTION_STOP))
            // On its own thread, outside every catch: a real uncaught error, with a fake secret in its message.
            "crash" -> Thread({ throw IllegalStateException("QA crash, Authorization: Bearer qa-fake-secret-123456") }, "qa-crash").start()
            else -> { resultData = "unknown op"; return }
        }
        resultCode = 1
        resultData = "ok"
    }
}

/** What the last `pair` or `enroll` came to. */
private fun pairFile(context: Context) = java.io.File(context.noBackupFilesDir, "qa-pair.txt")

/** The big chat of [syntheticLibrary], to open by id. */
internal val BIG_CHAT: String = syntheticId("chat", 0)
private fun syntheticId(kind: String, number: Int) = UUID.nameUUIDFromBytes("qa-$kind-$number".toByteArray()).toString()

/** [chats] invented chats: the newest has [big] messages, the others six each. Same ids every time, so adding it twice changes nothing. */
internal fun syntheticLibrary(now: Long, chats: Int = 300, big: Int = 500): List<SharedMessage> {
    val answers = listOf(
        "Done. The test passes and nothing else changed.",
        ScriptedEngine.longText(3),
        "סיימתי. הבדיקה עברה, והקובץ `report.txt` מעודכן.",
        "1. Read the file\n2. Changed **one** line\n3. Ran the test",
    )
    return (0 until chats).flatMap { chat ->
        val count = if (chat == 0) big else 6
        val last = now - chat * 3_600_000L
        val title = if (chat == 0) "QA big chat" else if (chat % 4 == 0) "בדיקה מספר $chat" else "QA chat $chat"
        (0 until count).map { index ->
            SharedMessage(syntheticId("chat", chat), title, EngineKind.CODEX.name, last - count * 1_000L, syntheticId("message-$chat", index),
                if (index % 2 == 0) "user" else "assistant",
                if (index % 2 == 0) "Question ${index / 2 + 1}: please check part $index" else answers[(chat + index / 2) % answers.size],
                last - (count - index) * 1_000L)
        }
    }
}
