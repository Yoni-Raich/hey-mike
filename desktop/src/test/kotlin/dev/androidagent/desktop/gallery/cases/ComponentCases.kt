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

package dev.androidagent.desktop.gallery.cases

import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.components.Anchored
import dev.androidagent.desktop.components.Checkbox
import dev.androidagent.desktop.components.Choice
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.ChipStyle
import dev.androidagent.desktop.components.ChipTone
import dev.androidagent.desktop.components.DangerButton
import dev.androidagent.desktop.components.DialogAction
import dev.androidagent.desktop.components.DialogFrame
import dev.androidagent.desktop.components.DialogText
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.FieldIcon
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.Menu
import dev.androidagent.desktop.components.MenuDivider
import dev.androidagent.desktop.components.MenuHeader
import dev.androidagent.desktop.components.MenuItem
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.OverlayHost
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.RadioRow
import dev.androidagent.desktop.components.RoundButton
import dev.androidagent.desktop.components.RoundButtonStyle
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.SectionHeader
import dev.androidagent.desktop.components.SegmentedControl
import dev.androidagent.desktop.components.Select
import dev.androidagent.desktop.components.SettingRow
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.components.Tabs
import dev.androidagent.desktop.components.ToastModel
import dev.androidagent.desktop.components.ToastStack
import dev.androidagent.desktop.components.Toggle
import dev.androidagent.desktop.components.Tooltip
import dev.androidagent.desktop.components.glyphName
import dev.androidagent.desktop.components.overlayAnchor
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.CaseScope
import dev.androidagent.desktop.gallery.Frame
import dev.androidagent.desktop.gallery.ScreenCase
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatStatus

/** The shared components of task A5, each in every state, and the overlay layer. They name no state of the inventory. */
object ComponentCases : CaseList {
    private val sheet = Frame.Part(wide = DpSize(960.dp, 640.dp), narrow = DpSize(400.dp, 900.dp))
    private val overlay = Frame.Part(wide = DpSize(960.dp, 560.dp), narrow = DpSize(400.dp, 700.dp))

    override val all: List<ScreenCase> = listOf(
        ScreenCase(
            "components/buttons", emptyList(),
            listOf(
                "Primary, secondary, quiet and danger buttons at rest, hovered, pressed, disabled; small ones; one with a key cap.",
                "Primary hover blends 8 % of on-primary into its fill, pressed 16 %: the three differ.",
                "A row of Hebrew labels in the English window: each reads in its own direction; a disabled button with a reason.",
                "The focused button (second row of primary) has the 2 dp focus ring 2 dp outside it.",
                "Icon buttons at rest, hovered, selected and disabled; round buttons primary, outlined, disabled.",
            ),
            sheet,
        ) { Buttons() },
        ScreenCase(
            "components/chips", emptyList(),
            listOf(
                "Outlined chips: rest, open (tint), hovered, accent, full, needs, disabled, one with an expand chevron.",
                "Filter chips: off with a line outline, on with the selected fill and no outline; the focused one has the ring.",
                "A plain label chip takes no focus and has no hover.",
            ),
            sheet,
        ) { Chips() },
        ScreenCase(
            "components/fields", emptyList(),
            listOf(
                "Empty fields show the placeholder in text-3; the focused field has the line-focus border and the ring.",
                "English text reads left to right and Hebrew text right to left, each aligned by its own direction.",
                "A disabled field is faded; the search field has its icon at the start edge; a three-line field grows.",
                "A field with its error under it in failed 12/16; the composer-sized and the palette-sized field.",
                "The caret of the focused empty field stands 2 dp from the placeholder's first letter.",
            ),
            sheet,
        ) { Fields() },
        ScreenCase(
            "components/glyphs", emptyList(),
            listOf(
                "Every chat status with its glyph and the screen-reader name it exposes.",
                "Failed and done draw nothing once seen; idle draws nothing; unknown is a plain dot.",
                "Starting is the Working arc standing still; the working and stopping arcs stand at the top.",
            ),
            sheet,
        ) { Glyphs() },
        ScreenCase(
            "components/keycaps", emptyList(),
            listOf(
                "Key caps read Ctrl K, Ctrl Shift P, F2, Esc left to right,.",
                "A key cap inside a primary and a secondary button takes the button's text colour.",
            ),
            sheet,
        ) { KeyCaps() },
        ScreenCase(
            "components/switches", emptyList(),
            listOf(
                "Toggles on (accent, knob at the end edge) and off; small ones; disabled ones faded; the first has the ring.",
                "Checkboxes on and off; radio rows selected (accent border, tint) and not, with a detail line and a note.",
                "A closed select is a chip with the chosen value and a chevron.",
            ),
            sheet,
        ) { Switches() },
        ScreenCase(
            "components/tabs", emptyList(),
            listOf(
                "Tabs: the selected one in text colour with the accent underline, the others in text-3; a line under the row.",
                "Segmented controls: the chosen segment in primary; a disabled segment (with a reason) in text-faint; icons in the first.",
            ),
            sheet,
        ) { TabsSheet() },
        ScreenCase(
            "components/lists", emptyList(),
            listOf(
                "Setting rows with a note and a control at the end edge, a line under each.",
                "A scroll area whose content is taller shows the thin scrollbar 2 in from the end edge.",
            ),
            sheet,
        ) { Lists() },
        ScreenCase(
            "components/menu", emptyList(),
            listOf(
                "A menu open below its chip, start edges aligned, inside the window.",
                "A checked item with the check at the start, an unchecked one with the empty slot, a disabled one faded.",
                "A danger item in failed colour, a noted item with its note and an item with its key at the end edge.",
                "Dividers in line-raised, seen also on the dark raised ground; a header before the model item.",
                "One highlight: the first enabled item, which has the focus.",
            ),
            overlay,
        ) { MenuSheet() },
        ScreenCase(
            "components/select-open", emptyList(),
            listOf("An open select: its chip in the open tint, the menu of its options below it, a check on the chosen one."),
            overlay,
        ) { SelectOpen() },
        ScreenCase(
            "components/dialog", emptyList(),
            listOf(
                "A dialog centred over the scrim: 440 wide (narrower in the narrow window), raised, radius 16, title-lg, text-2 body.",
                "Cancel then the primary button at the trailing edge; the focus ring on the primary.",
            ),
            overlay,
        ) { Dialog(destructive = false) },
        ScreenCase(
            "components/dialog-destructive", emptyList(),
            listOf(
                "A destructive dialog: Cancel drawn as the primary button and holding the focus ring.",
                "The destructive action in failed text with a failed outline, at the trailing edge.",
            ),
            overlay,
        ) { Dialog(destructive = true) },
        ScreenCase(
            "components/dialog-select", emptyList(),
            listOf(
                "A select inside a dialog, open: its menu is drawn above the dialog and its scrim, below its chip.",
                "The dialog's buttons stay under the menu's outside layer: a click there closes only the menu.",
            ),
            overlay,
        ) { DialogWithSelect() },
        ScreenCase(
            "components/toasts", emptyList(),
            listOf(
                "Three toasts stacked at the bottom centre, 20 above the bottom edge, the newest lowest.",
                "Chat deleted shows its Undo, as DESIGN §4.8 writes it.",
                "Each is raised, 40 high, radius 12; an action word in accent SemiBold where there is one.",
            ),
            overlay,
        ) { Toasts() },
        ScreenCase(
            "components/tooltip", emptyList(),
            listOf(
                "A tooltip under an icon button at the window's end edge, with its text and a key cap.",
                "Centred on the button would cross the window edge, so it moves inside, 8 from the edge.",
                "Only one tooltip shows at a time: the newest.",
            ),
            overlay,
        ) { TooltipSheet() },
    )
}

/** A source that says it is hovered, or pressed, from the first frame. */
@Composable
private fun forced(hover: Boolean = false, press: Boolean = false): MutableInteractionSource {
    val source = remember { MutableInteractionSource() }
    LaunchedEffect(Unit) {
        // The control starts collecting in its own first effects: wait a frame so it hears this.
        withFrameNanos { }
        if (hover) source.emit(HoverInteraction.Enter())
        if (press) source.emit(PressInteraction.Press(Offset.Zero))
    }
    return source
}

/** A modifier that takes the focus once the picture is first drawn. */
@Composable
private fun focusedNow(): Modifier {
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { requester.requestFocus() }
    return Modifier.focusRequester(requester)
}

@Composable
private fun Caption(text: String) {
    Text(Bidi.ltr(text), style = MikeType.caption, color = LocalMikeColors.current.text3)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Line(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caption(label)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
    }
}

/**
 * A sheet of states. Pictures are drawn with reduced motion (`renderShot`), so a hover or a press
 * forced after the first frame shows done, not at the start of its 120 ms change.
 */
@Composable
private fun Sheet(content: @Composable () -> Unit) {
    OverlayHost {
        Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
    }
}

@Composable
private fun CaseScope.Buttons() = Sheet {
    val save = "Save"
    val core = LocalStrings.current.core
    Line("primary: rest, hover, pressed, focused, disabled") {
        PrimaryButton(save, {})
        PrimaryButton(save, {}, interactionSource = forced(hover = true))
        PrimaryButton(save, {}, interactionSource = forced(press = true))
        PrimaryButton(save, {}, modifier = focusedNow())
        PrimaryButton(save, {}, enabled = false)
    }
    Line("secondary, quiet, danger: rest, hover, pressed, disabled") {
        SecondaryButton(core.cancel, {})
        SecondaryButton(core.cancel, {}, interactionSource = forced(hover = true))
        SecondaryButton(core.cancel, {}, interactionSource = forced(press = true))
        SecondaryButton(core.cancel, {}, enabled = false)
        QuietButton(core.later, {})
        QuietButton(core.later, {}, interactionSource = forced(hover = true))
        QuietButton(core.later, {}, enabled = false)
        DangerButton(core.quit, {})
        DangerButton(core.quit, {}, interactionSource = forced(hover = true))
        DangerButton(core.quit, {}, enabled = false)
    }
    Line("small, with icon, with key") {
        PrimaryButton(core.send, {}, small = true)
        SecondaryButton(core.copyDetails, {}, small = true, icon = MikeIcons.refresh)
        QuietButton(core.open, {}, small = true, icon = MikeIcons.forward)
        PrimaryButton(core.allow, {}, key = "Ctrl Enter")
    }
    Line("icon: rest, hover, selected, disabled, small; round: primary, outlined, disabled") {
        IconButton(MikeIcons.more, "More", {})
        IconButton(MikeIcons.sideArea, "Side area", {}, interactionSource = forced(hover = true))
        IconButton(MikeIcons.search, "Search", {}, selected = true)
        IconButton(MikeIcons.delete, core.delete, {}, enabled = false)
        IconButton(MikeIcons.chevronEnd, core.open, {}, size = 28.dp)
        RoundButton(MikeIcons.send, core.send, {})
        RoundButton(MikeIcons.stop, core.stop, {}, style = RoundButtonStyle.OUTLINED)
        RoundButton(MikeIcons.send, core.send, {}, enabled = false)
    }
    Line("each label in its own direction: Hebrew content in the English window") {
        PrimaryButton("שמירה", {})
        SecondaryButton("ביטול?", {})
        Chip("תכנון", {}, tone = ChipTone.ACCENT)
        QuietButton("פתיחה", {}, icon = MikeIcons.chevronEnd)
        SecondaryButton(core.steer, {}, enabled = false, reason = "The engine cannot steer this run")
    }
}

@Composable
private fun CaseScope.Chips() = Sheet {
    val core = LocalStrings.current.core
    Line("outlined: rest, open, hover, accent, full, needs, disabled, menu") {
        Chip("GPT-5.5", {}, leading = MikeIcons.engines)
        Chip("GPT-5.5", {}, leading = MikeIcons.engines, selected = true)
        Chip(core.askFirst, {}, leading = MikeIcons.permission, interactionSource = forced(hover = true))
        Chip("Plan", {}, tone = ChipTone.ACCENT)
        Chip(core.fullAccess, {}, leading = MikeIcons.permission, tone = ChipTone.FULL)
        Chip("Limit", {}, leading = MikeIcons.clock, tone = ChipTone.NEEDS)
        Chip("Skills", {}, enabled = false)
        Chip("hey-mike", {}, leading = MikeIcons.folder, trailing = MikeIcons.expand)
    }
    Line("filter: off, on, focused, hover; label") {
        Chip("All", {}, style = ChipStyle.FILTER, selected = true)
        Chip("Projects", {}, style = ChipStyle.FILTER, trailing = MikeIcons.expand)
        Chip(core.pinned, {}, style = ChipStyle.FILTER, modifier = focusedNow())
        Chip(core.pinned, {}, style = ChipStyle.FILTER, interactionSource = forced(hover = true))
        Chip("Label only", null)
    }
}

@Composable
private fun CaseScope.Fields() = Sheet {
    val width = Modifier.width(if (wide) 320.dp else 360.dp)
    Line("empty, focused, English, Hebrew") {
        MikeTextField(TextFieldValue(""), {}, "Name the chat", width)
        MikeTextField(TextFieldValue(""), {}, "Search chats and actions", width.then(focusedNow()), leading = { FieldIcon(MikeIcons.search) })
        MikeTextField(TextFieldValue("Release v0.9.0"), {}, "", width)
        MikeTextField(TextFieldValue("שחרור גרסה 0.9.0"), {}, "", width)
    }
    Line("disabled, multi-line") {
        MikeTextField(TextFieldValue("hey-mike"), {}, "", width, enabled = false)
        MikeTextField(
            TextFieldValue("First line\nSecond line\nThird line"),
            {}, "", width, singleLine = false, minLines = 3,
        )
        MikeTextField(
            TextFieldValue("git push"), {}, "", width,
            error = "Mike could not send this. Try again.",
        )
    }
    Line("composer-sized (radius 20, 56, padding 12/16, body-lg); palette-sized (48, no border)") {
        MikeTextField(
            TextFieldValue(""), {}, "Message, or type / for skills and commands",
            Modifier.width(if (wide) 560.dp else 360.dp),
            singleLine = false, maxLines = 6, textStyle = MikeType.bodyLg,
            shape = RoundedCornerShape(MikeDimens.composerRadius), minHeight = MikeDimens.composerMinField,
            contentPadding = PaddingValues(
                start = MikeDimens.composerPaddingStart, end = MikeDimens.composerPaddingEnd,
                top = MikeDimens.composerPaddingTop, bottom = MikeDimens.composerPaddingBottom,
            ),
        )
        MikeTextField(
            TextFieldValue(""), {}, "Search chats and actions",
            Modifier.width(if (wide) 560.dp else 360.dp),
            minHeight = MikeDimens.paletteInput, bordered = false, fill = LocalMikeColors.current.raised,
            textStyle = MikeType.bodyLg, leading = { FieldIcon(MikeIcons.search) }, trailing = { KeyCap("Esc") },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CaseScope.Glyphs() = Sheet {
    val core = LocalStrings.current.core
    Caption("each glyph with the name it gives a screen reader; (seen) and idle draw nothing")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val cases = ChatStatus.entries.map { it to true } + listOf(ChatStatus.FAILED to false, ChatStatus.DONE to false)
        cases.forEach { (status, unread) ->
            Row(Modifier.width(if (wide) 280.dp else 170.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatusGlyph(status, unread = unread)
                Text(glyphName(status, core) + if (unread) "" else " (" + "seen" + ")", style = MikeType.caption, color = LocalMikeColors.current.text2)
            }
        }
    }
}

@Composable
private fun CaseScope.KeyCaps() = Sheet {
    val core = LocalStrings.current.core
    Line("alone") {
        KeyCap("Ctrl K")
        KeyCap("Ctrl Shift P")
        KeyCap("F2")
        KeyCap("Esc")
    }
    Line("in a button, beside text") {
        PrimaryButton(core.allow, {}, key = "Y")
        SecondaryButton(core.deny, {}, key = "N")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Command palette", style = MikeType.body, color = LocalMikeColors.current.text)
            KeyCap("Ctrl K")
        }
    }
}

@Composable
private fun CaseScope.Switches() = Sheet {
    val core = LocalStrings.current.core
    val notify = "Needs you"
    Line("toggle: on (focused), off, small on, small off, disabled on, disabled off") {
        Toggle(true, {}, notify, modifier = focusedNow())
        Toggle(false, {}, notify)
        Toggle(true, {}, notify, small = true)
        Toggle(false, {}, notify, small = true)
        Toggle(true, {}, notify, enabled = false)
        Toggle(false, {}, notify, enabled = false)
    }
    Line("checkbox: on, off, disabled") {
        Checkbox(true, {}, "Show subagents")
        Checkbox(false, {}, "Group by project")
        Checkbox(true, {}, "Start with Windows", enabled = false)
    }
    Column(Modifier.width(if (wide) 420.dp else 360.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Caption("radio rows: selected, not, disabled")
        RadioRow(true, {}, "hey-mike", detail = Bidi.ltr("C:\\Users\\dev\\hey-mike"), note = "3")
        RadioRow(false, {}, core.generalChat, detail = "No folder. Ask, plan, write.")
        RadioRow(false, {}, "Other folder…", enabled = false)
    }
    Line("select, closed") {
        Select("Theme", listOf("System", "Dark", "Light"), 0, {}, open = false, onOpenChange = {}, anchorTag = "select")
    }
}

@Composable
private fun CaseScope.TabsSheet() = Sheet {
    val core = LocalStrings.current.core
    Column(Modifier.width(if (wide) 360.dp else 360.dp)) {
        Caption("tabs, the second selected")
        Tabs(listOf(Choice(core.activity), Choice(core.files), Choice(core.details)), 1, {})
    }
    Line("segmented: steer / queue with icons, theme, a disabled segment") {
        SegmentedControl(listOf(Choice(core.steer, MikeIcons.steer), Choice(core.queue, MikeIcons.queue)), 0, {}, tag = "seg-a")
        SegmentedControl(listOf(Choice("System"), Choice("Dark"), Choice("Light")), 2, {}, tag = "seg-b")
        SegmentedControl(
            listOf(Choice(core.steer, MikeIcons.steer, enabled = false, reason = "Codex cannot steer this run"), Choice(core.queue, MikeIcons.queue)),
            1, {}, tag = "seg-c",
        )
    }
}

@Composable
private fun CaseScope.Lists() = Sheet {
    val core = LocalStrings.current.core
    val colors = LocalMikeColors.current
    Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        SectionHeader(core.needsYou, color = colors.needs, count = 2)
        SectionHeader(core.working, color = colors.working, count = 1)
        SectionHeader(core.today)
    }
    Column(Modifier.fillMaxWidth()) {
        SettingRow("Needs you", note = "Approvals, questions, usage limits.") {
            Toggle(true, {}, "Needs you")
        }
        SettingRow("Close button", note = "Chats keep running while the window is closed.") {
            SegmentedControl(listOf(Choice("Keep in tray"), Choice(core.quit)), 0, {})
        }
    }
    Divider()
    Caption("scroll area, content taller than the box")
    ScrollArea(Modifier.fillMaxWidth().height(140.dp)) {
        repeat(12) { Text("Line ${it + 1} of the list", style = MikeType.body, color = colors.text, modifier = Modifier.padding(vertical = 2.dp)) }
    }
}

@Composable
private fun CaseScope.MenuSheet() = OverlayHost {
    val core = LocalStrings.current.core
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Chip("Chat list", {}, selected = true, trailing = MikeIcons.expand, modifier = Modifier.overlayAnchor("menu-anchor"))
        Anchored("menu-anchor", onDismiss = {}) {
            Menu(
                listOf(
                    MenuItem("Group by project", {}, checked = true),
                    MenuItem("Show subagents", {}, checked = false),
                    MenuItem(core.openInNewPane, {}, checked = false, enabled = false),
                    MenuDivider,
                    MenuItem(core.rename, {}, key = "F2"),
                    MenuItem("hey-mike", {}, note = "3"),
                    MenuDivider,
                    MenuHeader("Model"),
                    MenuItem("GPT-5.5", {}, detail = "Best for long coding work"),
                    MenuDivider,
                    MenuItem(core.delete, {}, key = "Del", danger = true),
                ),
                onDismiss = {},
            )
        }
    }
}

@Composable
private fun CaseScope.SelectOpen() = OverlayHost {
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Select("Theme", listOf("System", "Dark", "Light"), 1, {}, open = true, onOpenChange = {}, anchorTag = "select")
    }
}

@Composable
private fun CaseScope.Dialog(destructive: Boolean) = OverlayHost {
    val core = LocalStrings.current.core
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Text("The window under the dialog", style = MikeType.bodyLg, color = LocalMikeColors.current.text)
        if (destructive) {
            DialogFrame(
                title = "Quit Mike?",
                onDismiss = {},
                primary = DialogAction(core.quit, {}),
                secondary = DialogAction(core.cancel, {}),
                destructive = true,
            ) { DialogText("2 chats are working. Quitting stops them; steps that already ran stay done.") }
        } else {
            DialogFrame(
                title = "Move the chat to this computer?",
                onDismiss = {},
                primary = DialogAction("Move here", {}),
                secondary = DialogAction(core.cancel, {}),
            ) {
                DialogText("The phone keeps the chat and stops running it.")
                DialogText("Files in the chat's folder come over when you open them.")
            }
        }
    }
}

@Composable
private fun CaseScope.DialogWithSelect() = OverlayHost {
    val core = LocalStrings.current.core
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Text("The window under the dialog", style = MikeType.bodyLg, color = LocalMikeColors.current.text)
        DialogFrame(
            title = "Add a computer",
            onDismiss = {},
            primary = DialogAction("Add", {}),
            secondary = DialogAction(core.cancel, {}),
        ) {
            DialogText("Choose how Mike reaches it.")
            Select(
                "Connection", listOf("SSH", "This network", "Paired phone"), 0, {},
                open = true, onOpenChange = {}, anchorTag = "dialog-select",
            )
        }
    }
}

@Composable
private fun CaseScope.Toasts() = OverlayHost {
    val core = LocalStrings.current.core
    Box(Modifier.fillMaxSize()) {
        Text("A pane", style = MikeType.bodyLg, color = LocalMikeColors.current.text, modifier = Modifier.padding(24.dp))
        ToastStack(
            listOf(
                ToastModel("1", core.copied),
                ToastModel("2", "Chat deleted", action = "Undo"),
                ToastModel("3", "Update ready", action = "Restart"),
            ),
            onAction = {},
            modifier = Modifier.matchParentSize(),
        )
    }
}

@Composable
private fun CaseScope.TooltipSheet() = OverlayHost {
    Box(Modifier.fillMaxSize().padding(24.dp)) {
        Tooltip("Open the side area", key = "Ctrl J", shown = true, modifier = Modifier.align(Alignment.TopEnd)) {
            IconButton(MikeIcons.sideArea, "Side area", {})
        }
    }
}
