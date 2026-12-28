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



package dev.androidagent.desktop.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import dev.androidagent.desktop.app.Chord
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyMap
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.ChipTone
import dev.androidagent.desktop.components.FieldIcon
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.SettingRow
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType

/**
 * Keyboard (DESIGN §4.6, §6): every command with its chord, grouped by where it works, with a
 * search. A click on a chord waits for the next key press ([SettingsModel.capturing]) and binds
 * it; a chord another command uses where this one works is refused with that command's name; Esc
 * while waiting leaves the chord as it was. `Reset` per row and `Reset all`. The map lives in
 * `AppState.keyMap`, which the shell saves with the preferences.
 *
 * A chord the shell's global keys already use (Ctrl+K, Ctrl+N …) reaches the shell before this
 * page and runs there; see "Wanted in shared code" in the task report.
 */
@Composable
internal fun KeyboardPage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val model = ctx.model
    val keys = ctx.ui.keyMap
    Column(Modifier.fillMaxWidth().onPreviewKeyEvent { capture(ctx, it) }) {
        Text(s.keyboardNote, style = MikeType.note, color = colors.text3)
        Row(
            Modifier.fillMaxWidth().padding(top = MikeDimens.space12, bottom = MikeDimens.space4),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12),
        ) {
            MikeTextField(
                value = model.keySearch,
                onValueChange = { model.keySearch = it },
                placeholder = s.searchKeys,
                modifier = Modifier.weight(1f).testTag(SettingsTags.keySearch),
                leading = { FieldIcon(MikeIcons.search) },
            )
            SecondaryButton(s.resetAll, {
                ctx.ui.keyMap = KeyMap.Default
                model.keyRefusal = null
                model.capturing = null
            }, Modifier.testTag(SettingsTags.resetAllKeys), enabled = keys != KeyMap.Default, small = true)
        }
        val query = model.keySearch.text.trim()
        var any = false
        for (scope in KeyScope.entries) {
            val commands = Command.entries.filter { it.scope == scope && matches(s, keys, it, query) }
            if (commands.isEmpty()) continue
            any = true
            PageSection(scopeName(s, scope))
            for (command in commands) KeyRow(ctx, command)
        }
        if (!any) Text(s.noKeyMatches, style = MikeType.body, color = colors.text2, modifier = Modifier.padding(top = MikeDimens.space12))
    }
}

private fun matches(s: SettingsStrings, keys: KeyMap, command: Command, query: String): Boolean =
    query.isEmpty() || s.commandName(command).contains(query, ignoreCase = true) || keys.chord(command).text.contains(query, ignoreCase = true)

internal fun scopeName(s: SettingsStrings, scope: KeyScope): String = when (scope) {
    KeyScope.GLOBAL -> s.scopeGlobal
    KeyScope.PANE -> s.scopePane
    KeyScope.COMPOSER -> s.scopeComposer
    KeyScope.MESSAGES -> s.scopeMessages
    KeyScope.CARD -> s.scopeCard
    KeyScope.LIST -> s.scopeList
}

/** The modifier keys alone: pressing one only starts a chord. */
private val modifierKeys = setOf(Key.CtrlLeft, Key.CtrlRight, Key.ShiftLeft, Key.ShiftRight, Key.AltLeft, Key.AltRight, Key.MetaLeft, Key.MetaRight)

/** While a chord waits for a key: Esc leaves it, a modifier alone waits on, a key binds or is refused. Every key is taken. */
private fun capture(ctx: SettingsContext, event: KeyEvent): Boolean {
    val model = ctx.model
    val command = model.capturing ?: return false
    if (event.type != KeyEventType.KeyDown) return true
    if (event.key == Key.Escape && !event.isCtrlPressed && !event.isShiftPressed && !event.isAltPressed) {
        model.capturing = null
        return true
    }
    if (event.key in modifierKeys) return true
    val chord = Chord.of(event) ?: return true
    val keys = ctx.ui.keyMap
    val holder = keys.holderOf(chord, command)
    if (holder != null) {
        model.keyRefusal = KeyRefusal(command, chord.text, holder)
    } else {
        ctx.ui.keyMap = keys.rebind(command, chord)
        model.keyRefusal = null
    }
    model.capturing = null
    return true
}

@Composable
private fun KeyRow(ctx: SettingsContext, command: Command) {
    val s = LocalStrings.current.settings
    val model = ctx.model
    val keys = ctx.ui.keyMap
    val chord = keys.chord(command)
    val waiting = model.capturing == command
    val name = s.commandName(command)
    SettingRow(name) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            var had by remember { mutableStateOf(false) }
            Chip(
                text = if (waiting) s.pressKeys else keysOf(chord.text),
                onClick = {
                    model.keyRefusal = null
                    model.capturing = if (waiting) null else command
                },
                modifier = Modifier
                    .testTag(SettingsTags.chord(command))
                    .semantics { contentDescription = name }
                    .onFocusChanged {
                        // Leaving a chord that waits stops the wait; the first report (not focused) does not.
                        if (had && !it.isFocused && model.capturing == command) model.capturing = null
                        had = it.isFocused
                    },
                selected = waiting,
                tone = if (waiting) ChipTone.ACCENT else ChipTone.NEUTRAL,
                leading = MikeIcons.keyboard,
            )
            QuietButton(s.reset, {
                ctx.ui.keyMap = keys.rebind(command, command.default)
                if (model.keyRefusal?.command == command) model.keyRefusal = null
            }, Modifier.testTag(SettingsTags.resetKey(command)).semantics { contentDescription = "${s.reset} $name" }, enabled = chord != command.default && keys.holderOf(command.default, command) == null, small = true)
        }
    }
    val refusal = model.keyRefusal
    if (refusal != null && refusal.command == command) {
        Label(
            s.chordInUse(refusal.chord, s.commandName(refusal.holder)), MikeType.caption, LocalMikeColors.current.failed,
            Modifier.testTag(SettingsTags.keyRefusal(command)).padding(top = MikeDimens.space4, bottom = MikeDimens.space8), maxLines = 3,
        )
    }
}
