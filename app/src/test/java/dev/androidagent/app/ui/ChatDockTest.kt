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

package dev.androidagent.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.graphics.Paint
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import dev.androidagent.app.ui.theme.AndroidAgentTheme
import dev.androidagent.core.AccountStatus
import dev.androidagent.core.ChatMessage
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineEvent
import dev.androidagent.core.EngineKind
import dev.androidagent.core.Onboarding
import dev.androidagent.core.OnboardingProgress
import dev.androidagent.core.PanelFace
import dev.androidagent.core.PanelSurface
import dev.androidagent.core.RunPhase
import dev.androidagent.core.RunState
import dev.androidagent.core.Tone
import dev.androidagent.core.UserQuestion
import dev.androidagent.remote.RemoteBinding
import dev.androidagent.remote.RemoteComputer
import dev.androidagent.uilogic.ChatWords
import java.io.File
import java.time.Duration
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer

/**
 * What stands at the foot of a chat, on a real phone's size with its keyboard up. The field must
 * never be pushed out by a question or an approval. Set MIKE_SHOTS to a folder for pictures.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], application = android.app.Application::class, qualifiers = "w411dp-h911dp-420dpi")
class ChatDockTest {
    private val question = UserQuestion("q", "גרסה 1357 מוכנה בטלפון, והיא מתקנת את \"עצור\" ואת ההמתנה בין שיחות. ההתקנה מפעילה את Mike מחדש ותעצור את השיחה \"ממשקים לעבודה משותפת\", שעובדת עכשיו על App Hub. מתי להתקין?",
        listOf("כשהשיחה ההיא תסיים", "עכשיו, גם אם היא נעצרת", "אל תתקין עדיין"))
    private val approval = EngineEvent.Approval("a", "send", buildJsonObject {
        put("command", "git push origin feature/a-long-branch-name && ./gradlew assembleRelease publish --no-daemon ".repeat(6))
        put("reason", "Publishes the build that was checked. ".repeat(6))
    })
    private val running = RunState(RunPhase.THINKING, "chat", "Working", startedAt = 1)
    private fun state(run: RunState = running, children: List<ChildAgentItem> = emptyList(), draft: String = "") = AgentUiState(
        sessions = listOf(ChatSession("chat", "איסוף הסשן ושיחות תתי הסוכנים", 0, 0, engine = EngineKind.CLAUDE)),
        activeSessionId = "chat", activeSessionTitle = "איסוף הסשן ושיחות תתי הסוכנים", activeEngine = EngineKind.CLAUDE,
        messages = children.map { ChatMessage(it.id, "chat", "subagent", it.title, 0) } + listOf(ChatMessage("u", "chat", "user", "כן כן! תרוץ עד ש 1.0.0 מושלם!", 1),
            ChatMessage("m", "chat", "assistant", "בודק את הגרסה החדשה לפני ההתקנה. הבדיקות עברו, והקובץ כבר בטלפון.", 2)),
        computers = listOf(RemoteComputer("pc", "Pc", "10.0.0.2", user = "me")),
        remoteBindings = mapOf("chat" to RemoteBinding("pc", "C:\\work\\Android-agent-use", "thread", engine = EngineKind.CLAUDE)),
        runState = run, runs = mapOf("chat" to run), childAgents = children,
        composerSeeds = if (draft.isEmpty()) emptyMap() else mapOf("chat" to draft),
        accountStatus = AccountStatus(true, "Fixture"),
        onboarding = OnboardingProgress(welcomed = true, consentVersion = Onboarding.CONSENT_VERSION, finished = true),
    )

    private fun child(id: String, title: String, status: String, startedAt: Long? = null) =
        ChildAgentItem(id, "chat", "chat-$id", title, title, status, "Reading the second file", "Pc · Mike", startedAt = startedAt)

    // One test: Compose keeps its frame clock in a static that does not survive Robolectric's reset between tests.
    @Test fun theFieldStaysInViewAboveTheKeyboard() {
        val asks = running.copy(question = question)
        val problems = mutableListOf<String?>()
        scene("question-keyboard", state(asks)) { problems += it.fieldProblem("question") }
        scene("question", state(asks), keyboard = 0) { problems += it.fieldProblem("question without keyboard") }
        scene("question-large-font", state(asks), font = 1.5f) { problems += it.fieldProblem("question at 1.5") }
        scene("question-long-draft", state(asks, draft = "שורה של תשובה\n".repeat(6).trim())) { problems += it.fieldProblem("question with a long draft") }
        scene("approval-keyboard", state(running.copy(approval = approval))) { problems += it.fieldProblem("approval") }
        scene("approval-large-font", state(running.copy(approval = approval)), font = 1.5f) {
            problems += it.fieldProblem("approval at 1.5")
            problems += it.unseen("Deny")
            problems += it.unseen("Allow")
        }
        scene("approval", state(running.copy(approval = approval)), keyboard = 0) { problems += it.fieldProblem("approval without keyboard") }

        val one = listOf(child("a", "בדיקת הקבצים במחשב", "running", startedAt = System.currentTimeMillis() - 125_000))
        val several = one + child("b", "Read the release notes", "queued") + child("c", "Compare the two builds", "waiting_for_user")
        val ended = listOf(child("a", "בדיקת הקבצים במחשב", "completed"), child("b", "Read the release notes", "failed"))
        scene("subagent-one", state(children = one)) { problems += it.fieldProblem("one subagent"); problems += it.row("Running subagents: בדיקת הקבצים במחשב, Working") }
        scene("subagent-several", state(children = several), keyboard = 0) { problems += it.row("Running subagents: 3 subagents, 1 needs you · 1 working · 1 waiting") }
        scene("subagent-ended", state(children = ended), keyboard = 0) { problems += it.row(null) }
        scene("subagent-slash", state(children = one, draft = "/")) { problems += it.row(null) }
        scene("subagent-question", state(asks, one)) { problems += it.fieldProblem("question with a subagent"); problems += it.row(null) }

        val talk = state(RunState(), draft = "תבדוק את הגרסה, ותכתוב לי מה השתנה בה").let {
            it.copy(messages = listOf(ChatMessage("u", "chat", "user", "כן כן! תרוץ עד ש 1.0.0 מושלם!", 1),
                ChatMessage("m", "chat", "assistant", "הגרסה מוכנה. הבדיקות עברו, והקובץ כבר בטלפון.", 2),
                ChatMessage("u2", "chat", "user", "תבדוק את הגרסה", 3),
                ChatMessage("m2", "chat", "assistant", "הכול עבר, חוץ מבדיקה אחת שמחכה לך.", 4)),
                editing = mapOf("chat" to EditedMessage("u2", "", emptyList())))
        }
        val file = PendingAttachment("f", "notes-from-the-meeting.pdf", sentPath = "/files/notes.pdf")
        scene("edit-keyboard", talk) { problems += it.fieldProblem("edit"); problems += it.unseen(ChatWords.EDITING); problems += it.unseen("\u200Fתבדוק את הגרסה"); problems += it.unseen(ChatWords.EDITING_NOTE) }
        scene("edit", talk, keyboard = 0) { problems += it.fieldProblem("edit without keyboard"); problems += it.unseen(ChatWords.EDITING_NOTE) }
        scene("edit-large-font", talk, font = 1.5f) { problems += it.fieldProblem("edit at 1.5"); problems += it.unseen(ChatWords.EDITING_NOTE) }
        scene("edit-files", talk.copy(attachments = listOf(file))) { problems += it.fieldProblem("edit with a file"); problems += it.unseen("notes-from-the-meeting.pdf") }
        val limit = "You’ve hit your usage limit. Upgrade to Pro (https://chatgpt.com/explore/pro), visit https://chatgpt.com/settings/usage to purchase more credits or try again at Dec 27th, 2026 1:58 AM."
        val calm = state(RunState())
        scene("error-limit", calm.copy(errorMessage = limit), keyboard = 0) { problems += it.unseen("Usage limit reached"); problems += it.closable("limit") }
        scene("error-limit-no-time", calm.copy(errorMessage = "You've hit your usage limit."), keyboard = 0) { problems += it.closable("limit without a time") }
        scene("error-long", calm.copy(errorMessage = "Could not send the file to the computer: the folder on the computer is read only, so nothing was copied and the message was not sent.")) {
            problems += it.closable("long error"); problems += it.fieldProblem("long error")
        }
        scene("error-network-large-font", calm.copy(errorMessage = "java.net.UnknownHostException: Unable to resolve host \"chatgpt.com\""), font = 1.5f) {
            problems += it.closable("network error at 1.5"); problems += it.unseen("Try again"); problems += it.unseen(ChatWords.DETAILS)
        }
        // A popup is not in the window's picture, so the menu is drawn on the page itself.
        scene("message-menu", talk, keyboard = 0, page = {
            AndroidAgentTheme { Surface(Modifier.padding(60.dp)) { Column(Modifier.width(260.dp)) { MessageMenu({}, {}, {}, {}) } } }
        }) { problems += it.unseen(ChatWords.EDIT_EARLIER); problems += it.unseen(ChatWords.CONTINUE_FROM) }
        // Another chat has the screen: this one says which, and offers to take it.
        val waits = running.copy(status = "Waiting for the phone", waitingFor = "other")
        val busy = state(waits).let { it.copy(sessions = it.sessions + ChatSession("other", "סידור כל הרשימות והתזכורות מהשבועות האחרונים של הבית", 0, 0, engine = EngineKind.CLAUDE)) }
        val holder = ChatWords.screenUsedBy("סידור כל הרשימות והתזכורות מהשבועות האחרונים של הבית")
        scene("screen-in-use", busy, keyboard = 0) { problems += it.unseen("Waiting for the phone"); problems += it.unseen(holder); problems += it.unseen(ChatWords.USE_SCREEN) }
        scene("screen-in-use-large-font", busy, font = 1.5f) { problems += it.unseen(ChatWords.USE_SCREEN); problems += it.fieldProblem("screen in use at 1.5") }
        scene("screen-free", state(running), keyboard = 0) { problems += if (it.unseen(ChatWords.USE_SCREEN) == null) "a free screen offers to be taken" else null }
        // The cards read the app's panels, which a fixture app does not have, so they are drawn alone.
        liveCards("live-card", listOf(bus()), 0) { problems += it.unseen("קו 100"); problems += it.unseen(BUS_STEP); problems += it.unseen("09:49") }
        liveCards("live-card-stale", listOf(bus(stale = true)), 0) { problems += it.unseen("Not up to date") }
        liveCards("live-card-keyboard", listOf(bus()), 371) { problems += if (it.unseen(BUS_STEP) == null) "the card stays open over the keyboard" else null }
        liveCards("live-card-large-font", listOf(bus()), 0, font = 1.5f) { problems += it.unseen(BUS_STEP); problems += it.unseen("09:49") }
        assertTrue(problems.filterNotNull().joinToString("\n"), problems.filterNotNull().isEmpty())
    }

    private fun bus(stale: Boolean = false): PanelFace {
        val now = System.currentTimeMillis()
        return PanelFace("p", "קו 100", PanelSurface.CHAT, listOfNotNull(
            if (stale) PanelFace.Row.Reading("האוטובוס מגיע", "09:25", Tone.NEUTRAL)
            else PanelFace.Row.Clock("until0", "האוטובוס מגיע", now + 312_500, 312_500, done = false, own = false),
            PanelFace.Row.Reading("עכשיו", BUS_STEP, Tone.NEUTRAL),
            PanelFace.Row.Reading("במשרד", "09:49", Tone.NEUTRAL),
            PanelFace.Row.Note("The app did not answer. Last read 09:20.", Tone.WARN).takeIf { stale },
        ), updatedAtMs = now, stale = stale)
    }

    private fun liveCards(name: String, faces: List<PanelFace>, keyboard: Int, font: Float = 1f, check: (Screen) -> Unit) =
        scene(name, state(), keyboard = keyboard, font = font, page = {
            AndroidAgentTheme { Surface(Modifier.padding(top = 60.dp)) { Column(Modifier.padding(12.dp)) { faces.forEach { LivePanelCard(it, emptyList(), emptyMap()) } } } }
        }, check = check)

    private inner class Screen(val nodes: List<SemanticsNode>, val density: Float, val bottom: Float) {
        fun unseen(text: String): String? {
            val node = nodes.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true } ?: return "no $text"
            return "$text is cut".takeIf { node.boundsInRoot.height < node.size.height - 1 || node.boundsInRoot.bottom > bottom }
        }

        /** The error can be closed: its button is whole and big enough to touch. */
        fun closable(name: String): String? {
            val icon = nodes.firstOrNull { n -> n.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("Dismiss error") == true }
                ?: return "$name: no close button"
            val button = generateSequence(icon) { it.parent }.first { SemanticsActions.OnClick in it.config }
            return "$name: the close button is ${button.boundsInRoot.width / density} dp wide".takeIf { button.boundsInRoot.width < 40 * density }
        }

        /** The subagents row says [expected] and touches the field; null: there is no row. */
        fun row(expected: String?): String? {
            fun said(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull { it.startsWith("Running subagents") }
            val row = nodes.firstOrNull { said(it) != null }
            if (row == null || expected == null) return "row: ${row?.let(::said)}, not $expected".takeIf { row != null || expected != null }
            val field = nodes.first { it.config.contains(SemanticsActions.SetText) }
            return when {
                said(row) != expected -> "row says ${said(row)}, not $expected"
                row.boundsInRoot.height < 48 * density - 1 -> "the row is ${row.boundsInRoot.height / density} dp high"
                field.boundsInRoot.top - row.boundsInRoot.bottom !in 0f..32 * density -> "the row is not on the field"
                else -> null
            }
        }

        fun fieldProblem(name: String): String? {
            val field = nodes.firstOrNull { it.config.contains(SemanticsActions.SetText) } ?: return "$name: no field"
            val shown: Rect = field.boundsInRoot
            println("$name: field ${shown.top / density}..${shown.bottom / density} of ${bottom / density} dp, whole ${field.size.height / density}")
            return when {
                shown.height < 16 * density || shown.height < field.size.height - 1 -> "$name: the field shows ${shown.height / density} of ${field.size.height / density} dp"
                shown.bottom > bottom -> "$name: the keyboard covers the field"
                else -> null
            }
        }
    }

    private fun scene(name: String, state: AgentUiState, keyboard: Int = 371, font: Float = 1f,
        page: (@Composable () -> Unit)? = null, check: (Screen) -> Unit) {
        Robolectric.buildActivity(ComponentActivity::class.java).use { controller ->
            ShadowChoreographer.setPaused(true)
            ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
            val activity = controller.setup().get()
            activity.enableEdgeToEdge()
            val ui = mutableStateOf(state)
            activity.setContent {
                val density = LocalDensity.current
                CompositionLocalProvider(LocalDensity provides Density(density.density, font)) {
                    page?.invoke() ?: AndroidAgentScreen(ui.value, AgentUiActions())
                }
            }
            val looper = shadowOf(android.os.Looper.getMainLooper())
            val root = activity.window.decorView
            val density = activity.resources.displayMetrics.density
            fun frames(count: Int) = repeat(count) { looper.idleFor(Duration.ofMillis(16)) }
            frames(10)
            root.dispatchApplyWindowInsets(WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, (48 * density).toInt(), 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, (24 * density).toInt()))
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, (keyboard * density).toInt()))
                .setVisible(WindowInsets.Type.ime(), keyboard > 0).build())
            frames(60)
            // The clock is paused, so only a draw lays the screen out for the new insets. The list then moves to its place.
            repeat(4) { root.draw(Canvas(Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888))); frames(10) }
            draw(name, root, (keyboard * density).toInt())
            val compose = root.find { it is RootForTest } as RootForTest
            val nodes = generateSequence(listOf(compose.semanticsOwner.unmergedRootSemanticsNode)) { level ->
                level.flatMap { it.children }.takeIf { it.isNotEmpty() }
            }.flatten().toList()
            check(Screen(nodes, density, root.height - maxOf(keyboard, 24) * density))
        }
        finishComposeFrames()
    }

    private fun View.find(test: (View) -> Boolean): View? = if (test(this)) this
        else (this as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { group.getChildAt(it).find(test) } }

    private fun draw(name: String, root: View, keyboard: Int) {
        val picture = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        root.draw(canvas)
        val folder = System.getenv("MIKE_SHOTS")?.let(::File) ?: return
        if (keyboard > 0) canvas.drawRect(0f, (root.height - keyboard).toFloat(), root.width.toFloat(), root.height.toFloat(), Paint().apply { color = 0xFF3A3A3A.toInt() })
        folder.mkdirs()
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

private const val BUS_STEP = "לעלות על קו 100 בתחנה מחלף הדוגמה/יציאה לכביש 1"
