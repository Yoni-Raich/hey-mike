
package dev.androidagent.desktop.gallery.cases

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.list.ChatList
import dev.androidagent.desktop.list.ListActions
import dev.androidagent.desktop.list.ListFilter
import dev.androidagent.desktop.list.ListSurfaces
import dev.androidagent.desktop.list.Rail
import dev.androidagent.desktop.list.listView
import dev.androidagent.desktop.testing.Arranged
import dev.androidagent.desktop.testing.appCase
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.node.NodeKind
import dev.androidagent.node.PairedNode
import dev.androidagent.node.DeleteChat
import dev.androidagent.node.IntentResult
import dev.androidagent.node.testkit.SampleIds
import dev.androidagent.node.testkit.SampleNodes
import kotlinx.coroutines.runBlocking
import java.nio.file.Files

/**
 * The pictures of the chat list (task B1, states L01 to L31, L35, L37), against mockup 04 (A to
 * D), 01 and 03. A case that shows the list alone draws [ChatList] at 320 wide (as wide in the narrow
 * picture) on the sidebar colour, with its menus in the overlay layer.
 */
object ListCases : CaseList {
    private fun sharedLibrary() = SampleNodes.empty().also { node ->
        node.setState { it.copy(sharedProjects = listOf(
            dev.androidagent.node.SharedProject("one", "garden-planner", pinned = true, onThisPc = true, threads = listOf(
                dev.androidagent.node.SharedThread("first", "Plan the winter beds", "CODEX", 10, true),
                dev.androidagent.node.SharedThread("second", "Update seed list", "CLAUDE", 9, false),
            )),
            dev.androidagent.node.SharedProject("two", "new-site", pinned = false, onThisPc = true),
            dev.androidagent.node.SharedProject("three", "server", pinned = true, onThisPc = false),
        )) }
    }

    private val tall = Frame.Part(DpSize(320.dp, 1640.dp), DpSize(320.dp, 1640.dp))
    private val half = Frame.Part(DpSize(420.dp, 900.dp), DpSize(320.dp, 900.dp))
    private val narrow = Frame.SizedWindow(DpSize(800.dp, 900.dp))

    /** The list alone, filling the frame on the sidebar colour, as the shell docks it, with its surfaces. */
    @Composable
    private fun Arranged.list() {
        val state by client.state.collectAsState()
        Box(Modifier.fillMaxSize().background(LocalMikeColors.current.sidebar)) {
            Row(Modifier.fillMaxSize()) {
                Rail(state, ui, env)
                ChatList(state, client, ui, env, Modifier.weight(1f))
            }
        }
        ListSurfaces(state, client, ui, env)
    }

    override val all: List<ScreenCase> = listOf(
        appCase(
            "list/grouped", listOf("L01", "L03", "L27"),
            listOf(
                "Mockup 01 / 04-A: the list docked at 320 beside the open chat; the rail (All on, Pinned, Projects, This PC, Add, Settings at its foot), Everything with the count and ⋯, the search button with Ctrl K, the New chat card.",
                "Sections Needs you (amber, 12) · Working (blue, 4) · Pinned (the reading list, pinned here) · Today; each chat once.",
                "The open chat's row (Plan the vegetable beds) has the selected fill.",
            ),
            arrange = {
                node.setChat(SampleIds.IDLE) { it.copy(summary = it.summary!!.copy(pinned = true, pinOrder = 1)) }
                ui.openChat(SampleIds.DONE)
            },
        ),
        appCase(
            "list/by-project", listOf("L02"),
            listOf(
                "Mockup 04-B: grouped by project; Needs you and Working stay on top, then one section per folder (old-site, count 1) and General chats last with its count.",
            ),
            frame = tall,
            arrange = { ui.prefs = ui.prefs.copy(groupByProject = true) },
            content = { list() },
        ),
        appCase(
            "list/time-sections", listOf("L04", "L24", "L25", "L26"),
            listOf(
                "Today, Yesterday, This week, Earlier at the bottom (edge samples: gift ideas yesterday, the bike brake this week, winter tyres earlier); times Yesterday, Thu, 5 Nov.",
                "The long title is shortened in the middle: its head and its end both show.",
                "A chat the agent has not named shows the start of its request; the blank chat says New chat · not started.",
                "Hebrew and mixed titles read in their own direction and align with the layout's start.",
            ),
            node = SampleNodes::edgeCases,
            frame = Frame.Part(DpSize(320.dp, 2600.dp), DpSize(320.dp, 2600.dp)),
            content = { list() },
        ),
        appCase(
            "list/filters", listOf("L05"),
            listOf(
                "The rail's Projects is on and the heading reads garden-planner; under the New chat card in amber: 11 more need you in other filters.",
                "Only that folder's chats are listed (the build-scripts approval).",
            ),
            frame = half,
            arrange = { ui.listView.filter = ListFilter.Project(SampleNodes.busy().state.value.chats.first { it.id == SampleIds.APPROVAL }.folder!!.path) },
            content = { list() },
        ),
        appCase(
            "list/projects-view", listOf("L05"),
            listOf(
                "The rail's Projects is on and the heading reads Projects; each project has a header with an arrow, its count and a plus.",
                "The chats that need the user or work are on top of their own project; General chats is the last group.",
            ),
            frame = half,
            arrange = { ui.listView.filter = ListFilter.Projects },
            content = { list() },
        ),
        appCase(
            "list/this-pc", listOf("L05"),
            listOf("The rail's This PC is on and the heading reads This PC; its projects with their chats, the first one closed to its header."),
            frame = half,
            arrange = {
                ui.listView.filter = ListFilter.ThisPc
                ui.listView.closedProjects = setOf(dev.androidagent.desktop.list.projectSections(SampleNodes.busy().state.value.chats, ListFilter.ThisPc).first().key.id)
            },
            content = { list() },
        ),
        appCase(
            "list/shared-pc", listOf("L05"),
            listOf("The PC shows an empty folder and a project with two native conversations. The server stays out."),
            frame = half, node = ::sharedLibrary, arrange = { ui.listView.filter = ListFilter.ThisPc }, content = { list() },
        ),
        appCase(
            "list/shared-pins", listOf("L05"),
            listOf("Two pinned projects and one pinned Codex conversation, even before importing any Mike chats."),
            frame = half, node = ::sharedLibrary, arrange = { ui.listView.filter = ListFilter.Pinned }, content = { list() },
        ),
        appCase(
            "list/no-projects", listOf("L05"),
            listOf("Projects with no project at all: what to turn on on the phone, Open folder, then General chats."),
            frame = half, node = { SampleNodes.busy().also { n ->
                n.setState { it.copy(recentFolders = emptyList()) }
                n.state.value.chats.forEach { c -> n.setChat(c.id) { it.copy(summary = it.summary?.copy(folder = null)) } }
            } },
            arrange = { ui.listView.filter = ListFilter.Projects },
            content = { list() },
        ),
        appCase(
            "list/projects-menu", listOf("L05"),
            listOf("The projects menu at its rail button: old-site, recipe-box, garden-planner with counts, then General chats; none checked under All."),
            frame = half,
            arrange = { ui.open(Surface.ProjectsMenu) },
            content = { list() },
        ),
        appCase(
            "list/rows-every-state", listOf("L06", "L07", "L08", "L09", "L10", "L11", "L12", "L13", "L14", "L16", "L17", "L18", "L19", "L21", "L22", "L23"),
            listOf(
                "Mockup 04-A: every glyph shape and its words; amber lines for needs (Wants to run rm -r build/old, Asks: …, Waiting for your answer, Codex limit reached · resets 15:35, Stop not confirmed, 2 messages held · Resume), red Failed: … with the title bold.",
                "Working: Starting…, Running <Hebrew step>, Stopping… in amber, Continues at 14:40; elapsed times 0:00, 1:00, 3:00.",
                "Compare three phone plans: A subagent asks: … · 2 subagents.",
                "Today: Done · 45 min in teal with a bold title, Stopped grey, previews in text-3, the old-site row with the quiet Folder missing mark.",
                "Commands and times are isolated left to right.",
            ),
            frame = tall,
            content = { list() },
        ),
        appCase(
            "list/rows-thinking-and-seen-failure", listOf("L15", "L20", "L22"),
            listOf(
                "A run with no step yet says Thinking in blue.",
                "A seen failure: no glyph, Failed in red, then the preview in text-3.",
                "Show subagents is on: Read plan A and Read plan B sit under their parent, indented 20.",
            ),
            frame = tall,
            arrange = {
                node.setChat(SampleIds.WORKING) { it.copy(summary = it.summary!!.copy(statusDetail = null)) }
                node.setChat(SampleIds.FAILED) { it.copy(summary = it.summary!!.copy(unread = false, preview = "The booking site refused the request.")) }
                ui.prefs = ui.prefs.copy(showHelpers = true)
            },
            content = { list() },
        ),
        appCase(
            "list/row-looks", listOf("L27"),
            listOf(
                "Mockup 04-C on one sheet: Plan the vegetable beds selected (open in the focused pane, selected fill); Sort the inbox rules open in another pane (2 dp bar at the start edge);",
                "Book club reading list under the pointer (hover fill, pin and ⋯ in place of the time); Holiday budget with the keyboard focus ring.",
            ),
            frame = tall,
            arrange = {
                ui.openChat(SampleIds.STOPPED)
                ui.openChat(SampleIds.DONE, newPane = true)
                ui.listView.hovered = SampleIds.IDLE
                ui.list.focusedChatId = SampleIds.LOADING
            },
            content = { list() },
        ),
        appCase(
            "list/row-menu", listOf("L28"),
            listOf(
                "Mockup 04-C: the row menu beside the reading-list row: Open Enter · Open in new pane Ctrl Enter | Rename F2 · Pin P · Mark unread U · Copy chat ID | Delete Del in red.",
            ),
            frame = Frame.Part(DpSize(420.dp, 1640.dp), DpSize(320.dp, 1640.dp)),
            arrange = { ui.open(Surface.RowMenu(SampleIds.IDLE)) },
            content = { list() },
        ),
        appCase(
            "list/row-menu-working", listOf("L28"),
            listOf(
                "The working chat's menu: Open folder in Explorer, Stop, and Delete faded (its reason is the tooltip).",
            ),
            frame = Frame.Part(DpSize(420.dp, 1640.dp), DpSize(320.dp, 1640.dp)),
            arrange = { ui.open(Surface.RowMenu(SampleIds.WORKING)) },
            content = { list() },
        ),
        appCase(
            "list/rename", listOf("L29"),
            listOf("F2 on Book club reading list: the title is a field holding the title, all of it selected; the time is hidden."),
            frame = Frame.Part(DpSize(420.dp, 1640.dp), DpSize(320.dp, 1640.dp)),
            arrange = {
                ui.list.renaming = SampleIds.IDLE
                ui.list.renameText = TextFieldValue("Book club reading list", TextRange(0, 22))
            },
            content = { list() },
        ),
        appCase(
            "list/list-menu", listOf("L30"),
            listOf("Mockup 04-B: the list menu under ⋯ (its button lit): Group by project checked, Show subagents, | Mark all read."),
            frame = half,
            arrange = {
                ui.prefs = ui.prefs.copy(groupByProject = true)
                ui.open(Surface.ListMenu)
            },
            content = { list() },
        ),
        appCase(
            "list/empty", listOf("L31"),
            listOf("Mockup 04-D: No chats yet with a note. The drawer also offers New chat and Open folder."),
            node = SampleNodes::empty,
            frame = half,
            content = { list() },
        ),
        appCase(
            "list/delete-refused", listOf("L35"),
            listOf("Deleting the working chat is refused by the node: its sentence is a toast at the bottom centre of the chat area, as the node wrote it."),
            arrange = {
                val result = runBlocking { node.perform(DeleteChat(env.newId(), SampleIds.WORKING)) }
                if (result is IntentResult.Refused) ui.toast(ToastModel(env.newId(), result.message))
            },
        ),
        appCase(
            "list/files-dropped", listOf("L37"),
            listOf("A file dropped on the reading-list row: the chat opens in the pane, its row selected; the file goes to its composer (StageFiles)."),
            arrange = {
                val file = Files.createTempFile(env.tempDir.toPath(), "notes", ".txt").toFile().apply { writeText("notes") }
                ListActions(client, ui, env).onFilesDropped(SampleIds.IDLE, listOf(file.absolutePath))
            },
        ),
        appCase(
            "list/rail-devices", listOf("L01", "G07"),
            listOf("The rail with two paired nodes: Pixel (a phone, a `done` dot) and Lab server (not reachable, a grey dot), then Add; a long name ends in …."),
            arrange = {
                node.setState { it.copy(nodes = listOf(PairedNode("p1", "Pixel", NodeKind.PHONE, true), PairedNode("s1", "Lab server", NodeKind.SERVER, false))) }
                ui.openChat(SampleIds.WORKING)
            },
        ),
        appCase(
            "list/drawer", listOf("L01"),
            listOf("Narrow window: the list as a 320 drawer over the pane, same rail, heading and sections; rows fit without clipping."),
            frame = narrow,
            arrange = {
                ui.openChat(SampleIds.WORKING)
                ui.drawerOpen = true
            },
        ),
    )
}
