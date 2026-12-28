package dev.androidagent.app.ui

import dev.androidagent.app.ui.theme.AndroidAgentTheme
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Surface
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import dev.androidagent.core.ChatSession
import dev.androidagent.core.EngineKind
import dev.androidagent.core.AutomationAttention
import dev.androidagent.core.AutomationOverview
import dev.androidagent.core.AutomationSummary
import dev.androidagent.remote.ComputerConversation as CodexThread
import dev.androidagent.remote.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.io.File
import dev.androidagent.uilogic.PcProject

/** Synthetic chats only: UI evidence without a real account or personal history. */
class ChatLibraryUiTest {
    @get:Rule val compose = createComposeRule()
    private val now = System.currentTimeMillis()
    private val fixture = AgentUiState(
        isDrawerOpen = true,
        activeSessionId = "phone-0",
        sessions = List(257) { ChatSession("phone-$it", if (it == 0) "Plan the week" else "Phone chat $it", now, now - it * 60_000) },
        computers = listOf(RemoteComputer("pc", "Work PC", "", user = "test"), RemoteComputer("server", "Server", "", user = "test")),
        pcThreads = mapOf(
            "pc" to List(41) { CodexThread("pc-$it", "Review project $it", "C:\\projects\\project-$it", now - (it + 1) * 60_000) },
            "server" to listOf(CodexThread("server-chat", "Fix the upload", "/work/mobile-app", now - 90_000)),
        ),
        computerSetup = mapOf(
            "pc" to RemoteSetup.Ready(HostProbe("Work PC", "C:\\Users\\test", "x86_64", "", true), "test@example.com", RemoteRoute("", true)),
            "server" to RemoteSetup.Ready(HostProbe("Server", "/home/test", "x86_64", "", true), "test@example.com", RemoteRoute("", true)),
        ),
    )

    private fun show(actions: AgentUiActions = AgentUiActions(), state: AgentUiState = fixture) {
        compose.setContent { AndroidAgentTheme { Surface(modifier = Modifier.widthIn(max = 360.dp).fillMaxSize(), color = DrawerSurface, contentColor = MaterialTheme.colorScheme.onSurface) { ChatLibraryDrawer(state, actions, {}) } } }
    }

    @Test fun everythingIsAFlatRecentListAndAComputerShowsItsProjects() {
        show()
        compose.onNodeWithText("Everything").assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertIsDisplayed()
        compose.onNodeWithText("Review project 0").assertIsDisplayed()
        screenshot("library-everything")
        compose.onNodeWithContentDescription("Work PC, connected").performClick()
        compose.onNodeWithText("project-0", substring = false).assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertDoesNotExist()
        screenshot("library-computer")
    }

    @Test fun backClosesTheOpenDrawerAndStaysInTheApp() {
        val open = mutableListOf<Boolean>()
        lateinit var back: androidx.activity.OnBackPressedDispatcher
        compose.setContent {
            back = checkNotNull(androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            AndroidAgentScreen(fixture, AgentUiActions(onDrawerChanged = { open += it }))
        }
        compose.onNodeWithText("Plan the week").assertIsDisplayed()
        compose.runOnUiThread { back.onBackPressed() }
        compose.waitUntil(5_000) { open.lastOrNull() == false }
    }

    @Test fun aProjectsNewChatGoesToThatProject() {
        var destination: Pair<String, String>? = null
        show(AgentUiActions(onNewChatInProject = { computer, path -> destination = computer to path }))
        compose.onNodeWithContentDescription("Server, connected").performClick()
        compose.onNodeWithText("Fix the upload").assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertDoesNotExist()
        compose.onNodeWithContentDescription("New chat in mobile-app").performClick()
        compose.runOnIdle { assertEquals("server" to "/work/mobile-app", destination) }
    }

    @Test fun searchNarrowsTheChosenComputer() {
        show()
        compose.onNodeWithContentDescription("Work PC, connected").performClick()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithContentDescription("Search chats or projects").performTextInput("project 10")
        compose.onNodeWithText("Review project 10", substring = false).assertIsDisplayed()
        compose.onNodeWithText("project-3", substring = false).assertDoesNotExist()
    }

    @Test fun theRailKeepsSettingsAndAutomationsReachable() {
        var openedAutomations = false
        val rule = AutomationSummary("fixture", "Daily check", "Check", "Every day", AutomationSummary.Status.BLOCKED, AutomationAttention.NONE, "Needs notification access")
        show(AgentUiActions(onOpenAutomations = { openedAutomations = true }), fixture.copy(
            automations = AutomationsStatus(overview = AutomationOverview.EMPTY.copy(summaries = listOf(rule), enabled = 1, blocked = 1)),
        ))
        compose.onNodeWithText("New chat").assertIsDisplayed()
        compose.onNodeWithContentDescription("Close chats").assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings, needs attention").assertIsDisplayed()
        screenshot("library-rail")
        compose.onNodeWithContentDescription("Automations, 1 needs you").performClick()
        compose.runOnIdle { assertEquals(true, openedAutomations) }
    }

    @Test fun withoutComputersTheLibraryOffersToAddOne() {
        var opened = false
        show(
            AgentUiActions(onOpenComputers = { opened = true }),
            fixture.copy(computers = emptyList(), pcThreads = emptyMap(), computerSetup = emptyMap()),
        )
        compose.onNodeWithText("New chat").assertIsDisplayed()
        compose.onNodeWithText("Add a computer").assertIsDisplayed()
        screenshot("library-add-computer")
        compose.onNodeWithText("Add a computer").performClick()
        compose.runOnIdle { assertEquals(true, opened) }
    }

    @Test fun withAComputerTheAddCardGivesWayToTheRail() {
        show()
        compose.onNodeWithText("Add a computer").assertDoesNotExist()
        compose.onNodeWithContentDescription("Manage computers").assertIsDisplayed()
    }

    @Test fun claudeConversationOpensWithItsComputerAndEngine() {
        var opened: Triple<String, String, EngineKind>? = null
        show(AgentUiActions(onOpenPcThread = { computer, id, engine -> opened = Triple(computer, id, engine) }),
            fixture.copy(pcThreads = mapOf("pc" to listOf(CodexThread("native-claude", "Claude session", "C:\\projects\\app", now, engine = EngineKind.CLAUDE)))))
        compose.onNodeWithText("Claude session").performClick()
        compose.runOnIdle { assertEquals(Triple("pc", "native-claude", EngineKind.CLAUDE), opened) }
    }

    private fun pinnedFixture(): AgentUiState {
        val project = PcProject("pc", fixture.pcThreads.getValue("pc").first().cwd, emptyList())
        val thread = fixture.pcThreads.getValue("server").single()
        return fixture.copy(pins = setOf(project.key, "this-phone:chat-phone-0", "server:thread-${thread.key}"))
    }

    @Test fun pinnedTabsSeparateProjectsFromIndividuallyPinnedChats() {
        show(state = pinnedFixture())
        compose.onNodeWithContentDescription("Pinned").performClick()
        compose.onNodeWithContentDescription("Pinned projects").assertIsSelected()
        compose.onNodeWithText("1 pinned project").assertIsDisplayed()
        compose.onNodeWithText("project-0 · Work PC").assertIsDisplayed()
        compose.onNodeWithText("Review project 0").assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertDoesNotExist()
        compose.onNodeWithText("Fix the upload").assertDoesNotExist()
        screenshot("library-pinned-projects")

        compose.onNodeWithContentDescription("Pinned chats").performClick()
        compose.onNodeWithContentDescription("Pinned chats").assertIsSelected()
        compose.onNodeWithContentDescription("Pinned projects").assertIsNotSelected()
        compose.onNodeWithText("2 pinned chats").assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertIsDisplayed()
        compose.onNodeWithText("Fix the upload").assertIsDisplayed()
        compose.onNodeWithText("project-0 · Work PC").assertDoesNotExist()
        compose.onNodeWithText("Review project 0").assertDoesNotExist()
        screenshot("library-pinned-chats")

        compose.onNodeWithContentDescription("All devices").performClick()
        compose.onNodeWithContentDescription("Pinned chats").assertDoesNotExist()
        compose.onNodeWithContentDescription("Pinned").performClick()
        compose.onNodeWithContentDescription("Pinned chats").assertIsSelected()
    }

    @Test fun pinnedSearchOnlyShowsMatchesInTheSelectedTab() {
        show(state = pinnedFixture())
        compose.onNodeWithContentDescription("Pinned").performClick()
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNodeWithContentDescription("Search chats or projects").performTextInput("Plan")
        compose.onNodeWithText("Nothing matches").assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertDoesNotExist()
        compose.onNodeWithContentDescription("Pinned chats").performClick()
        compose.onNodeWithText("Plan the week").assertIsDisplayed()
        compose.onNodeWithText("Fix the upload").assertDoesNotExist()
        compose.onNodeWithContentDescription("Search chats or projects").performTextReplacement("Review")
        compose.onNodeWithText("Nothing matches").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pinned projects").performClick()
        compose.onNodeWithText("project-0 · Work PC").assertIsDisplayed()
        compose.onNodeWithText("Review project 0").assertIsDisplayed()
    }

    @Test fun unpinImmediatelyUpdatesEachTabAndItsEmptyState() {
        val state = mutableStateOf(pinnedFixture().let { it.copy(pins = it.pins.filterNot { key -> key.startsWith("server:") }.toSet()) })
        compose.setContent {
            AndroidAgentTheme {
                ChatLibraryDrawer(state.value, AgentUiActions(onTogglePin = { key ->
                    state.value = state.value.copy(pins = state.value.pins - key)
                }), {})
            }
        }
        compose.onNodeWithContentDescription("Pinned").performClick()
        compose.onNodeWithText("project-0 · Work PC").performTouchInput { longClick() }
        compose.onNodeWithText("Unpin").performClick()
        compose.onNodeWithText("No pinned projects").assertIsDisplayed()
        compose.onNodeWithText("0 pinned projects").assertIsDisplayed()
        compose.onNodeWithText("Plan the week").assertDoesNotExist()
        screenshot("library-pinned-projects-empty")

        compose.onNodeWithContentDescription("Pinned chats").performClick()
        compose.onNodeWithText("Plan the week").performTouchInput { longClick() }
        compose.onNodeWithText("Unpin").performClick()
        compose.onNodeWithText("Plan the week").assertDoesNotExist()
        compose.onNodeWithText("No pinned chats").assertIsDisplayed()
        compose.onNodeWithText("0 pinned chats").assertIsDisplayed()
        screenshot("library-pinned-chats-empty")
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val output = File(context.getExternalFilesDir(null), "ui-review").apply { mkdirs() }
        File(output, "$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
