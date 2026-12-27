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

package dev.androidagent.desktop.app

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.snapshots.SnapshotStateSet
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.firstrun.FirstRunStep
import dev.androidagent.node.Delivery
import dev.androidagent.node.FileRef
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.SettingsPage
import dev.androidagent.node.UiRequest

/**
 * Everything that is only on the screen (ruling 4): the open panes and what each holds, the
 * list's filter and the row being renamed, the side area, the one open surface, the page, the
 * toasts. Snapshot state: a picture case or a test sets it directly, with no clicks. Change it
 * on the UI thread only (NodeClient's callbacks run there when its scope is the UI scope).
 *
 * Starts from [prefs]: the panes of `UiPrefs.openPanes` (at most three, each chat once), the
 * focused one, the list and side widths, the keys. [toPrefs] gives them back for saving.
 */
@Stable
class AppState(prefs: UiPrefs) {
    /** The preferences in use. Settings change them here; the shell saves [toPrefs]. */
    var prefs: UiPrefs by mutableStateOf(prefs)

    /** The keys, from `UiPrefs.keyBindings`. Settings → Keyboard replaces it. */
    var keyMap: KeyMap by mutableStateOf(KeyMap.fromPrefs(prefs.keyBindings))

    /** The chat panes, 0 to 3 ([MAX_PANES]); a chat is in one pane at most. */
    val panes: SnapshotStateList<PaneModel> =
        mutableStateListOf(*prefs.openPanes.distinct().take(MAX_PANES).map { PaneModel(it) }.toTypedArray())

    /** The index in [panes] of the focused pane; 0 when there are none. */
    var focusedPane: Int by mutableIntStateOf(prefs.focusedPane.coerceIn(0, (panes.size - 1).coerceAtLeast(0)))

    /** The docked list is shown (Ctrl+B). */
    var listVisible: Boolean by mutableStateOf(prefs.listVisible)

    /** The list is open as a drawer, in a narrow window. */
    var drawerOpen: Boolean by mutableStateOf(false)

    val list: ListModel = ListModel(width = prefs.listWidth)
    val side: SideModel = SideModel(open = prefs.sideOpen, width = prefs.sideWidth)

    /** The one open menu, popover, dialog, palette, key map or picker; null when none. */
    var surface: Surface? by mutableStateOf(null)

    var screen: Screen by mutableStateOf(Screen.Main)

    /** The in-app toasts, oldest first. The shell removes each when it expires. */
    val toasts: SnapshotStateList<ToastModel> = mutableStateListOf()

    /** The chats the focused pane showed, the latest first, each once (Ctrl+Tab). The shell keeps it. */
    val recent: SnapshotStateList<String> = mutableStateListOf()

    /**
     * `SeedDraft` requests of chats that exist, oldest first, waiting for the composer (task A7:
     * the shell leaves them to it). The composer of that chat puts the text in, removes the
     * request from here, and acknowledges it with `AcknowledgeRequest`.
     */
    val seedDrafts: SnapshotStateList<UiRequest.SeedDraft> = mutableStateListOf()

    /**
     * A key command that belongs to a group, offered by the shell's `KeyRouter` (pane keys such as
     * Ctrl+F, and the global keys the shell does not run itself). The group that runs it takes it
     * with [take]; an offer nobody takes is replaced by the next one.
     */
    var offered: OfferedCommand? by mutableStateOf(null)
        private set
    private var offers by mutableLongStateOf(0L)

    /** The focused pane, or null when no pane is open. */
    val focused: PaneModel? get() = panes.getOrNull(focusedPane)

    /** Another pane may open. */
    val canOpenPane: Boolean get() = panes.size < MAX_PANES

    /** The index of the pane that shows [chatId], or -1. */
    fun paneOf(chatId: String): Int = panes.indexOfFirst { it.chatId == chatId }

    /**
     * Show [chatId]. A chat is open in one pane only: when a pane shows it, that pane takes the
     * focus. Otherwise, with [newPane], it opens in a new pane after the focused one, which takes
     * the focus; a fourth pane is refused and nothing changes ([canOpenPane]). Without it, the
     * chat takes the focused pane's place (or the first pane, when none is open).
     */
    fun openChat(chatId: String, newPane: Boolean = false) {
        openChatIn(chatId, newPane)
        openedChat = chatId
        opened++
    }

    /**
     * Counts the calls of [openChat]. The shell moves the focus into the pane of [openedChat]
     * each time it changes (DESIGN §6, focus rule 2), whoever opened the chat.
     */
    var opened: Long by mutableLongStateOf(0L)
        private set

    /**
     * The chat of the last [openChat]. The shell focuses the pane that shows it, not the pane
     * focused when its effect runs: a surface that closes in the same frame gives the focus back
     * to where it came from first, which may be another pane (task W, A10).
     */
    var openedChat: String? by mutableStateOf(null)
        private set

    /**
     * The chat whose card should take the focus as soon as its dock shows it (Ctrl+Shift+A); the
     * dock clears it once its card has the focus. Null when none is wanted.
     */
    var focusCardOf: String? by mutableStateOf(null)

    /** Intents whose surface shows their refusal itself, while the test of each says it is still shown. UI thread only. */
    private val refusalsInPlace = object : LinkedHashMap<String, () -> Boolean>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, () -> Boolean>?): Boolean = size > MAX_IN_PLACE
    }

    /**
     * The surface that sends the intent [intentId] shows its refusal itself as long as [shown]
     * is true (the picker, first run, a blank chat's folder line). A refusal is then not shown a
     * second time as a toast or at the composer (task W, A7). Call it on the UI thread, before
     * or right after `perform`.
     */
    fun showsOwnRefusal(intentId: String, shown: () -> Boolean) {
        refusalsInPlace[intentId] = shown
    }

    /** The refusal of [intentId] is shown by the surface that sent it, which is still open. Forgets the intent. */
    fun refusalShownInPlace(intentId: String): Boolean = refusalsInPlace.remove(intentId)?.invoke() == true

    private fun openChatIn(chatId: String, newPane: Boolean) {
        val open = paneOf(chatId)
        if (panes.isNotEmpty()) focusedPane = focusedPane.coerceIn(panes.indices)
        when {
            open >= 0 -> focusedPane = open
            panes.isEmpty() -> {
                panes += PaneModel(chatId)
                focusedPane = 0
            }
            newPane -> {
                if (!canOpenPane) return
                val at = focusedPane + 1
                panes.add(at, PaneModel(chatId))
                shiftPaneSurfaces(from = at, by = 1)
                focusedPane = at
            }
            else -> {
                closePaneSurfaces(focusedPane)
                panes[focusedPane] = PaneModel(chatId)
            }
        }
    }

    /**
     * Close the pane at [index] (never the chat, never a run). Does nothing when one pane is left
     * or [index] is not a pane. The focus goes to the pane that takes its place (DESIGN §6, focus
     * rule 4); a surface of that pane closes, those of later panes follow them.
     */
    fun closePane(index: Int) {
        if (panes.size <= 1 || index !in panes.indices) return
        removePane(index)
    }

    /**
     * [chatId] is gone (deleted, here or elsewhere): its pane closes, even the last one; its
     * row menu, its dialogs and its rename close. Nothing else changes.
     */
    fun chatGone(chatId: String) {
        val index = paneOf(chatId)
        if (index >= 0) removePane(index)
        val open = surface
        if ((open is Surface.RowMenu && open.chatId == chatId) || (open is Surface.Dialog && open.kind.chatId == chatId)) surface = null
        if (list.renaming == chatId) {
            list.renaming = null
            list.renameText = TextFieldValue("")
        }
    }

    /** Offer [command] to the group that runs it, for the focused pane. */
    fun offer(command: Command) {
        offers++
        offered = OfferedCommand(command, focusedPane, offers)
    }

    /**
     * The offered command when it is [command] (and, when [pane] is given, for that pane); it is
     * then taken and [offered] is null. Null, and nothing changes, otherwise. A group calls it
     * from an effect keyed on [offered].
     */
    fun take(command: Command, pane: Int? = null): OfferedCommand? {
        val open = offered ?: return null
        if (open.command != command || (pane != null && open.pane != pane)) return null
        offered = null
        return open
    }

    /** Open [surface], closing the one that was open. */
    fun open(surface: Surface) {
        this.surface = surface
    }

    fun closeSurface() {
        surface = null
    }

    /** Show [toast]. */
    fun toast(toast: ToastModel) {
        toasts += toast
    }

    /** The preferences with this window's layout and keys in them, for saving. */
    fun toPrefs(): UiPrefs = prefs.copy(
        openPanes = panes.map { it.chatId },
        focusedPane = focusedPane,
        listVisible = listVisible,
        listWidth = list.width,
        sideOpen = side.open,
        sideWidth = side.width,
        keyBindings = keyMap.toPrefs(),
    )

    private fun removePane(index: Int) {
        closePaneSurfaces(index)
        panes.removeAt(index)
        shiftPaneSurfaces(from = index + 1, by = -1)
        focusedPane = when {
            panes.isEmpty() -> 0
            focusedPane > index -> focusedPane - 1
            else -> focusedPane.coerceAtMost(panes.size - 1)
        }
    }

    private fun closePaneSurfaces(index: Int) {
        if ((surface as? Surface.PaneSurface)?.pane == index) surface = null
    }

    /** Surfaces of panes at [from] or later move by [by], as their panes did. */
    private fun shiftPaneSurfaces(from: Int, by: Int) {
        val open = surface as? Surface.PaneSurface ?: return
        if (open.pane >= from) surface = open.atPane(open.pane + by)
    }

    companion object {
        const val MAX_PANES = UiPrefs.MAX_PANES

        /** The most intents [showsOwnRefusal] remembers; the oldest go first (an accepted one is never asked about). */
        private const val MAX_IN_PLACE = 64
    }
}

/** A key command offered to a group ([AppState.offer]): the [pane] focused when it was pressed, and a [serial] that tells two presses apart. */
data class OfferedCommand(val command: Command, val pane: Int, val serial: Long)

/** Where the focus is in a pane (task W, A14): its composer's field, its dock, its messages, or elsewhere (another pane, the list, the side area, a surface, or the pane's other controls). */
enum class PaneFocus { COMPOSER, DOCK, MESSAGES, ELSEWHERE }

/**
 * An earlier message being edited in a pane's composer: the [files] it keeps, and the chat's draft that waits
 * [aside] meanwhile. [sending]: the node was asked, and nothing changes until it answers.
 */
@Immutable
data class EditedMessage(val messageId: String, val files: List<FileRef>, val aside: String = "", val sending: Boolean = false)

/** One chat pane and what only the screen knows of it (ruling 4). */
@Stable
class PaneModel(val chatId: String) {
    /**
     * The composer's field: the one way to give it the focus (Ctrl+L, a card's Esc, F6 and the
     * start through the pane region). The composer attaches it to its field.
     */
    val composerFocus: FocusRequester = FocusRequester()

    /** Where the focus is in this pane now. The composer, the dock and the messages keep it with [noteFocus]. */
    var focusIn: PaneFocus by mutableStateOf(PaneFocus.ELSEWHERE)
        private set

    /** [part] has the focus ([has]) or lost it; losing it leaves [focusIn] alone when another part took it already. */
    fun noteFocus(part: PaneFocus, has: Boolean) {
        if (has) focusIn = part else if (focusIn == part) focusIn = PaneFocus.ELSEWHERE
    }

    /** Puts the focus in the composer's field; false when the field is not on the screen. UI thread only. */
    fun focusComposer(): Boolean = runCatching { composerFocus.requestFocus() }.isSuccess

    /** Its share of the width among the panes shown side by side (the splitter between panes); 1 each at first. */
    var weight: Float by mutableFloatStateOf(1f)

    /** The composer's text and selection. Drafts reach the node through `SaveDraft`; the text of an [editing] is not one. */
    var composer: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** The earlier message the composer holds in place of the draft, or null. */
    var editing: EditedMessage? by mutableStateOf(null)

    /** The message whose "Continue in a new chat" the node has not answered yet, or null. */
    var continuingFrom: String? by mutableStateOf(null)

    /** The chat's draft: the composer's text, or what waits aside while an earlier message is edited. */
    val draftText: String get() = editing?.aside ?: composer.text

    /** The draft becomes [text]. An edit in the field stays as it is. */
    fun setDraft(text: String) {
        val edit = editing
        if (edit != null) editing = edit.copy(aside = text) else put(text)
    }

    /** [edit] takes the field with [words]; the draft waits aside, also when another message was being edited. */
    fun startEdit(edit: EditedMessage, words: String) {
        editing = edit.copy(aside = draftText)
        put(words)
    }

    /** The field holds the draft again. */
    fun endEdit() {
        val edit = editing ?: return
        put(edit.aside)
        editing = null
    }

    private fun put(text: String) {
        composer = TextFieldValue(text, TextRange(text.length))
    }

    /** The user changed the draft at [now]. Never the same mark twice, even when the clock stands still. */
    fun typed(now: Long) {
        if (editing == null) typedSince = maxOf(now, typedSince + 1)
    }

    /** When the user last typed in the composer (`AppEnvironment.clock`), 0 before; a refused `Submit` brings its text back only if nothing was typed since. */
    var typedSince: Long by mutableStateOf(0L)

    /** The find bar, when open. */
    var find: FindModel? by mutableStateOf(null)

    /** The ids of the activity groups and messages the user expanded. */
    val expanded: SnapshotStateSet<String> = SnapshotStateSet()

    /** "Show all" is on for the card. */
    var showAllCard: Boolean by mutableStateOf(false)

    /** The `QueuedItem.id` being edited in the dock, or null. */
    var editingQueued: String? by mutableStateOf(null)

    /** The last refusal of an intent of this pane, shown at the composer until dismissed. */
    var refusal: RefusalNote? by mutableStateOf(null)

    /** When Esc was pressed once in an empty composer (`AppEnvironment.clock`); a second Esc soon after stops the chat. */
    var escArmedAt: Long? by mutableStateOf(null)

    /** The Steer / Queue choice the user made in the composer; null follows the preference (DESIGN §5.2). */
    var delivery: Delivery? by mutableStateOf(null)

    /** Files are dragged over the pane: its drop zone shows (DESIGN §4.2, §5.8). */
    var dropping: Boolean by mutableStateOf(false)

    /** Ctrl is held while the composer's field has the focus: the note says what Ctrl+Enter does instead (DESIGN §5.2). */
    var ctrlHeld: Boolean by mutableStateOf(false)
}

/** The find bar of a pane: what is searched, and which match is current (0 is the first). */
@Stable
class FindModel(query: TextFieldValue = TextFieldValue("")) {
    var query: TextFieldValue by mutableStateOf(query)
    var current: Int by mutableIntStateOf(0)
}

/** A refusal to show: the node's [message] is English and shown as it is (constraints). */
data class RefusalNote(val intentId: String, val code: RefusalCode, val message: String)

/** The chat list: its filter, the focused row, the row being renamed, the expanded helpers, its width. */
@Stable
class ListModel(width: Int = UiPrefs.DEFAULT_LIST_WIDTH) {
    var filter: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** The chat whose row has the keyboard focus, or null. */
    var focusedChatId: String? by mutableStateOf(null)

    /** The chat whose row is being renamed, or null; [renameText] holds the new title. */
    var renaming: String? by mutableStateOf(null)
    var renameText: TextFieldValue by mutableStateOf(TextFieldValue(""))

    /** Chats whose helpers are shown under them. */
    val expandedHelpers: SnapshotStateSet<String> = SnapshotStateSet()

    /** Width of the docked list in dp. */
    var width: Int by mutableIntStateOf(width)
}

/** The tabs of the side area (DESIGN §4.3). */
enum class SideTab { ACTIVITY, FILES, DETAILS, SUBAGENTS }

/** The side area: open or not, its tab, its width, the selected step of the Activity tab. */
@Stable
class SideModel(open: Boolean = false, width: Int = UiPrefs.DEFAULT_SIDE_WIDTH) {
    var open: Boolean by mutableStateOf(open)
    var tab: SideTab by mutableStateOf(SideTab.ACTIVITY)
    var width: Int by mutableIntStateOf(width)

    /** The message id of the step shown in full, or null. */
    var selectedStep: String? by mutableStateOf(null)
}

/** The page the window shows. */
sealed interface Screen {
    data object Main : Screen
    /**
     * First run (DESIGN §4.5), on [step]. A node whose terms are not accepted shows it from its
     * first step (`MikeApp`); from `I agree` on it stays until the place step is done or skipped.
     */
    data class FirstRun(val step: FirstRunStep = FirstRunStep.WELCOME) : Screen
    data class Settings(val page: SettingsSection = SettingsSection.GENERAL) : Screen
}

/** The pages of Settings (DESIGN §4.6, ruling 13), Advanced last (plan 2E). */
enum class SettingsSection {
    GENERAL, CHATS, ENGINES, MEMORY, USAGE, KEYBOARD, DEVICES, PRIVACY, ABOUT, ADVANCED;

    companion object {
        /** The page a node's `OpenSettings(page)` names (ruling 13); General for any other. */
        fun fromRequest(page: String): SettingsSection = when (page) {
            SettingsPage.GENERAL -> GENERAL
            SettingsPage.ENGINES, SettingsPage.ACCOUNTS -> ENGINES
            SettingsPage.MEMORY -> MEMORY
            SettingsPage.DEVICES -> DEVICES
            SettingsPage.ABOUT -> ABOUT
            else -> GENERAL
        }
    }
}

/** The one thing open above the shell at a time (ruling 3); see [AppState.surface]. */
sealed interface Surface {
    /** A surface that belongs to the pane at index [pane]. */
    sealed interface PaneSurface : Surface {
        val pane: Int
        fun atPane(pane: Int): PaneSurface
    }

    /** The context menu of the list row of [chatId]. */
    data class RowMenu(val chatId: String) : Surface

    /** The list's own menu (grouping, helpers). */
    data object ListMenu : Surface

    data class PaneMenu(override val pane: Int) : PaneSurface {
        override fun atPane(pane: Int) = copy(pane = pane)
    }

    data class ModelMenu(override val pane: Int) : PaneSurface {
        override fun atPane(pane: Int) = copy(pane = pane)
    }

    data class PermissionMenu(override val pane: Int) : PaneSurface {
        override fun atPane(pane: Int) = copy(pane = pane)
    }

    data class SlashMenu(override val pane: Int) : PaneSurface {
        override fun atPane(pane: Int) = copy(pane = pane)
    }

    /** The composer's `+` menu: Attach files… and Paste from clipboard (DESIGN §4.2). */
    data class ComposerMenu(override val pane: Int) : PaneSurface {
        override fun atPane(pane: Int) = copy(pane = pane)
    }

    /** The list's projects filter, a menu under its chip. */
    data object ProjectsMenu : Surface

    /** The usage popover of the list footer. */
    data object UsagePopover : Surface

    /** The command palette (Ctrl+K), with its input and the selected result. */
    @Stable
    class Palette(query: TextFieldValue = TextFieldValue(""), newPane: Boolean = false) : Surface {
        var query: TextFieldValue by mutableStateOf(query)
        var selected: Int by mutableIntStateOf(0)

        /** Opened by Ctrl+\: the pick opens in a new pane. */
        val newPane: Boolean = newPane
    }

    /** The keyboard map sheet (F1). */
    data object KeyMapSheet : Surface

    /** New chat, the place picker (Ctrl+N). */
    data object NewChat : Surface

    /** A dialog; [kind] says which. */
    data class Dialog(val kind: DialogKind) : Surface
}

/**
 * What a dialog is about. Open, so a group adds its own kinds in its own files. A kind about one
 * chat names it in [chatId], so the dialog closes when that chat is gone.
 */
interface DialogKind {
    val chatId: String? get() = null
}

/** Delete [chatId]? (ruling 11: then `DeleteChat` at once and the toast `Chat deleted`.) */
data class DeleteChatDialog(override val chatId: String) : DialogKind

/** Stop all working chats? (Ctrl+Shift+.) */
data object StopAllDialog : DialogKind

/** Quit while chats work? (Ctrl+Q) */
data object QuitDialog : DialogKind
