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

package dev.androidagent.desktop.chips

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.contentDirection
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.uilogic.containsRtl
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.CommandView
import dev.androidagent.node.Delivery
import dev.androidagent.node.SaveDraft
import dev.androidagent.node.SkillView
import dev.androidagent.node.Submit
import java.util.Locale

/** One row of the slash menu: a skill or a command, with the letters the query matched ([match], in the skill's label or the command's name). */
sealed interface SlashItem {
    val match: IntRange?

    data class Skill(val skill: SkillView, override val match: IntRange?) : SlashItem

    data class Command(val command: CommandView, override val match: IntRange?) : SlashItem
}

/**
 * What the slash menu lists for [query] (what follows the `/`, up to its first space): skills
 * first, then commands. In each, those whose name (or a skill's label) starts with the query come
 * first, then those that hold it, each group in the chat's own order; case does not count. An
 * empty query lists everything. Pure.
 */
fun slashMatches(skills: List<SkillView>, commands: List<CommandView>, query: String): List<SlashItem> {
    val q = query.trimStart().takeWhile { !it.isWhitespace() }.lowercase(Locale.ROOT)
    fun rangeIn(text: String): IntRange? {
        if (q.isEmpty()) return null
        val at = text.lowercase(Locale.ROOT).indexOf(q)
        return if (at < 0) null else at until at + q.length
    }
    fun starts(vararg texts: String) = texts.any { it.lowercase(Locale.ROOT).startsWith(q) }
    fun holds(vararg texts: String) = texts.any { it.lowercase(Locale.ROOT).contains(q) }

    val skillItems = skills.map { SlashItem.Skill(it, rangeIn(it.label)) }
    val commandItems = commands.map { SlashItem.Command(it, rangeIn(it.name)) }
    if (q.isEmpty()) return skillItems + commandItems
    val skillsFirst = skillItems.filter { starts(it.skill.label, it.skill.name) }
    val skillsThen = skillItems.filter { it !in skillsFirst && holds(it.skill.label, it.skill.name) }
    val commandsFirst = commandItems.filter { starts(it.command.name) }
    val commandsThen = commandItems.filter { it !in commandsFirst && holds(it.command.name) }
    return skillsFirst + skillsThen + commandsFirst + commandsThen
}

/** Why [item] cannot be picked now, or null: a skill that is off, an engine command while the chat cannot run them (`canRunEngineCommands`). */
internal fun slashBlock(item: SlashItem, chat: ChatState, strings: ChipsStrings): String? = when (item) {
    is SlashItem.Skill -> strings.skillOff.takeIf { !item.skill.enabled }
    is SlashItem.Command -> strings.engineCommandsOff.takeIf { !item.command.builtIn && !chat.composer.canRunEngineCommands }
}

/**
 * Open the slash menu of the pane at [paneIndex]. [fromField]: the user typed `/` at the start
 * of the field, and [query] is what followed it; closing puts `/` and the filter back.
 */
internal fun openSlash(pane: PaneModel, paneIndex: Int, ui: AppState, fromField: Boolean, query: String) {
    val model = chipsModel(pane)
    model.slashFromField = fromField
    model.slashQuery = TextFieldValue(query, TextRange(query.length))
    model.slashSelected = 0
    ui.open(Surface.SlashMenu(paneIndex))
}

/**
 * Close the slash menu. Opened from the field, the field keeps `/` and what was typed after it
 * (Esc keeps the text); opened from the chip, the field is left as it was.
 */
internal fun dismissSlash(pane: PaneModel, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val model = chipsModel(pane)
    if (model.slashFromField) writeField(pane, "/" + model.slashQuery.text, client, env)
    if (ui.surface is Surface.SlashMenu) ui.closeSurface()
}

/**
 * Pick [item]. A skill becomes the chip of the next message ([ChipsModel.skill]); the `/` text
 * leaves the field, and an empty field takes the skill's `defaultPrompt`. A command runs as the
 * contract says (`Submit`: a text that begins with `/` is a command when its name is in
 * `ChatState.commands`): one with no argument is sent at once when the chat can take a message;
 * otherwise `/name ` goes into the field for its argument. An item that cannot be picked does
 * nothing.
 */
internal fun pickSlash(item: SlashItem, chat: ChatState, pane: PaneModel, client: NodeClient, ui: AppState, env: AppEnvironment, strings: ChipsStrings) {
    if (slashBlock(item, chat, strings) != null) return
    val model = chipsModel(pane)
    val rest = model.slashQuery.text.trimStart().dropWhile { !it.isWhitespace() }.trim()
    val left = if (model.slashFromField) "" else pane.composer.text
    when (item) {
        is SlashItem.Skill -> {
            model.skill = item.skill.name
            val prompt = item.skill.defaultPrompt
            val text = when {
                left.isNotBlank() -> left
                rest.isNotEmpty() -> rest
                prompt != null -> prompt
                else -> ""
            }
            if (text != pane.composer.text) writeField(pane, text, client, env)
        }
        is SlashItem.Command -> {
            val command = item.command
            if (command.argumentHint.isBlank() && rest.isEmpty() && chat.composer.canSubmit) {
                client.perform(Submit(env.newId(), chat.chatId, "/" + command.name, Delivery.AUTO))
                if (model.slashFromField) setField(pane, "", env)
            } else {
                writeField(pane, "/" + command.name + " " + rest, client, env)
            }
        }
    }
    if (ui.surface is Surface.SlashMenu) ui.closeSurface()
}

/** Puts [text] in the field as typing would: the caret at its end, `typedSince` raised, and the draft saved. The text of an edit is no draft. */
private fun writeField(pane: PaneModel, text: String, client: NodeClient, env: AppEnvironment) {
    if (text == pane.composer.text) return
    setField(pane, text, env)
    if (pane.editing == null) client.perform(SaveDraft(env.newId(), pane.chatId, text))
}

private fun setField(pane: PaneModel, text: String, env: AppEnvironment) {
    chipsModel(pane).seenText = text
    pane.composer = TextFieldValue(text, TextRange(text.length))
    pane.typed(env.clock())
}

/**
 * The slash menu (DESIGN §4.2, §11 `SlashMenu`): above the `/ Skills` chip, a filter line that
 * starts with `/` and takes the keys, then the skills and the commands that match, the matched
 * letters in `accent`. Up and Down move the highlight, Enter picks, Backspace on an empty filter
 * typed from the field takes the `/` away and closes; Esc closes and keeps the text (the layer
 * calls [dismissSlash]). An empty list says `No skills or commands`.
 */
@Composable
internal fun SlashMenu(chat: ChatState, pane: PaneModel, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val strings = LocalStrings.current.chips
    val colors = LocalMikeColors.current
    val model = remember(pane) { chipsModel(pane) }
    val focus = remember { FocusRequester() }
    // A command is not a message: it cannot take the place of one.
    val items = slashMatches(chat.skills, if (pane.editing == null) chat.commands else emptyList(), model.slashQuery.text)
    val reachable = items.indices.filter { slashBlock(items[it], chat, strings) == null }
    val selected = model.slashSelected.takeIf { it in reachable } ?: reachable.firstOrNull() ?: -1
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    fun move(by: Int) {
        if (reachable.isEmpty()) return
        val at = reachable.indexOf(selected)
        model.slashSelected = reachable[((if (at < 0) 0 else at + by) % reachable.size + reachable.size) % reachable.size]
    }

    Column(
        Modifier
            .testTag(ChipsTags.slashMenu)
            .width(SLASH_MENU)
            .raisedSurface(RoundedCornerShape(MikeDimens.menuRadius)),
    ) {
        FilterLine(
            value = model.slashQuery,
            onValueChange = {
                if (it.text != model.slashQuery.text) model.slashSelected = 0
                model.slashQuery = it
            },
            placeholder = strings.searchSkillsAndCommands,
            modifier = Modifier
                .testTag(ChipsTags.slashInput)
                .fillMaxWidth()
                .focusRequester(focus)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || event.isCtrlPressed || event.isAltPressed) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionDown -> move(1)
                        Key.DirectionUp -> move(-1)
                        Key.Enter, Key.NumPadEnter -> items.getOrNull(selected)?.let { pickSlash(it, chat, pane, client, ui, env, strings) }
                        Key.Backspace -> {
                            if (model.slashQuery.text.isNotEmpty() || !model.slashFromField) return@onPreviewKeyEvent false
                            // The `/` itself goes: the field is as before it was typed, and the menu closes.
                            model.slashFromField = false
                            writeField(pane, pane.composer.text.removePrefix("/"), client, env)
                            ui.closeSurface()
                        }
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                },
        )
        Divider(onRaised = true)
        if (items.isEmpty()) {
            Label(
                strings.noSkillsOrCommands, MikeType.body, colors.text3,
                modifier = Modifier
                    .testTag(ChipsTags.slashEmpty)
                    .padding(horizontal = MikeDimens.space16, vertical = MikeDimens.space12),
            )
            return@Column
        }
        ScrollArea(Modifier.fillMaxWidth().heightIn(max = SLASH_LIST_MAX)) {
            Column(Modifier.fillMaxWidth().padding(MikeDimens.menuPadding)) {
                var shownSkills = false
                var shownCommands = false
                items.forEachIndexed { index, item ->
                    val block = slashBlock(item, chat, strings)
                    when (item) {
                        is SlashItem.Skill -> {
                            if (!shownSkills) MenuSection(strings.skills)
                            shownSkills = true
                            MenuRow(
                                title = marked(item.skill.label, item.match, colors.accent),
                                onClick = { pickSlash(item, chat, pane, client, ui, env, strings) },
                                modifier = Modifier.testTag(ChipsTags.slashItem(index)),
                                detail = item.skill.summary.takeIf { it.isNotBlank() },
                                on = index == selected,
                                checkAt = CheckAt.NONE,
                                enabled = block == null,
                                reason = block,
                                leading = { MikeIcon(MikeIcons.thought, contentDescription = null, tint = colors.accent, modifier = Modifier.size(MikeDimens.iconRow)) },
                            )
                        }
                        is SlashItem.Command -> {
                            if (!shownCommands) MenuSection(strings.commands)
                            shownCommands = true
                            val name = "/" + item.command.name
                            val hint = item.command.argumentHint.takeIf { it.isNotBlank() }
                            MenuRow(
                                title = marked(name, item.match?.let { it.first + 1..it.last + 1 }, colors.accent),
                                onClick = { pickSlash(item, chat, pane, client, ui, env, strings) },
                                modifier = Modifier.testTag(ChipsTags.slashItem(index)),
                                detail = item.command.description.takeIf { it.isNotBlank() },
                                on = index == selected,
                                checkAt = CheckAt.NONE,
                                enabled = block == null,
                                reason = block,
                                leading = { MikeIcon(MikeIcons.terminal, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow)) },
                                trailing = hint?.let { { Label(Bidi.ltr(it), MikeType.caption, colors.text3) } },
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * The slash menu's filter line (like the palette's input, DESIGN §4.7): 48 high on the menu's own
 * ground, a `/` in `text-3`, then the filter, 14/20, in its own direction, the [placeholder] in
 * `text-3` while empty. No border and no ring of its own: the menu around it is the focused
 * surface, and the caret shows where the keys go.
 */
@Composable
private fun FilterLine(value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, placeholder: String, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.semantics { contentDescription = placeholder },
        textStyle = MikeType.body.merge(contentDirection(value.text)).copy(color = colors.text),
        cursorBrush = SolidColor(colors.text),
        singleLine = true,
        decorationBox = { inner ->
            Row(
                Modifier.heightIn(min = MikeDimens.paletteInput).padding(horizontal = MikeDimens.space16),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
            ) {
                Text("/", style = MikeType.bodyLg, color = colors.text3)
                Box(Modifier.weight(1f), contentAlignment = if (containsRtl(value.text)) AbsoluteAlignment.CenterRight else if (value.text.isEmpty()) Alignment.CenterStart else AbsoluteAlignment.CenterLeft) {
                    if (value.text.isEmpty()) {
                        Text(placeholder, style = MikeType.body, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth())
                    }
                    inner()
                }
            }
        },
    )
}

/** Not in the design: as wide as the permission menu's neighbour, room for a command and its description. */
private val SLASH_MENU = MikeDimens.slashMenu

/** Not in the design: the list scrolls past this height (about seven rows with their second lines). */
private val SLASH_LIST_MAX = MikeDimens.slashListMax
