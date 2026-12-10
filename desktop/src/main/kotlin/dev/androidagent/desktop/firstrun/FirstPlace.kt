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



package dev.androidagent.desktop.firstrun

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.components.focusRing
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.RadioRow
import dev.androidagent.desktop.components.SectionHeader
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.CreateChat
import dev.androidagent.node.Engine
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeState
import kotlinx.coroutines.launch

/** A path shown in a row is shortened in the middle to this many characters. */
private const val PATH_CHARS = 64

/**
 * Step 4 (DESIGN §4.5, mockup 11): `Where do you want to start?`, which engines are ready, the
 * recent folders (latest first), a folder picked with `Choose a folder…`, `General chat`, and the
 * design's two checkboxes, kept in the preferences (`closeToTray`, `startWithWindows`).
 *
 * `Start` sends `CreateChat` for the place chosen, on the node's default engine when it is ready,
 * else on the first ready one, else on the node's default; first run ends when the new chat is
 * in the state, and the chat opens. `Skip for now` ends first run with no chat. A refusal stays
 * on the step and shows the node's message.
 */
@Composable
internal fun FirstPlaceStep(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.firstRun
    val model = ui.firstRunScreen
    val scope = rememberCoroutineScope()
    val recent = node.recentFolders.sortedByDescending { it.lastUsedAt }.distinctBy { it.path }.take(RECENT_FOLDERS)
    val chosen = model.place ?: defaultPlace(node)

    fun choose() {
        scope.launch {
            val folder = env.platform.pickFolder(null) ?: return@launch
            model.chosenFolder = folder
            model.place = FirstPlace.Folder(folder)
        }
    }

    fun start() {
        if (model.starting) return
        val state = client.state.value
        val folder = ((model.place ?: defaultPlace(state)) as? FirstPlace.Folder)?.path
        val ready = readyEngines(state)
        val engine: Engine? = state.settings.defaultEngine.takeIf { it in ready } ?: ready.firstOrNull()
        model.starting = true
        model.placeRefusal = null
        val intent = CreateChat(env.newId(), engine, folder)
        // The step shows a refusal itself: no toast while first run is on the screen (task W, A7).
        ui.showsOwnRefusal(intent.id) { firstRunShown(client, ui) }
        client.perform(intent) { result ->
            when (result) {
                is IntentResult.Accepted -> {
                    val id = result.value
                    if (id != null) model.awaitingChat = id else leaveFirstRun(ui)
                }
                is IntentResult.Refused -> {
                    model.starting = false
                    model.placeRefusal = result.message
                }
                is IntentResult.Unrecognized -> model.starting = false
            }
        }
    }

    StepFrame(FirstRunStep.PLACE, FirstRunTags.place) {
        StepTitle(s.placeTitle, null)
        EngineLine(node, Modifier.padding(top = MikeDimens.space4, bottom = MikeDimens.space16))
        Column(
            Modifier.fillMaxWidth().selectableGroup().semantics { contentDescription = s.places },
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            // Mockup 11, step 4: the two places as tiles side by side; the recent folders follow as rows (task C4).
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
                PlaceTile(
                    selected = chosen is FirstPlace.Folder && recent.none { chosen == FirstPlace.Folder(it.path) },
                    onClick = ::choose,
                    icon = MikeIcons.folder,
                    title = s.chooseFolder,
                    note = s.chooseFolderNote,
                    modifier = Modifier.weight(1f).testTag(FirstRunTags.chooseFolder),
                )
                PlaceTile(
                    selected = chosen == FirstPlace.General,
                    onClick = { model.place = FirstPlace.General },
                    icon = MikeIcons.newChat,
                    title = strings.core.generalChat,
                    note = s.generalChatNote,
                    modifier = Modifier.weight(1f).testTag(FirstRunTags.general),
                )
            }
            val picked = model.chosenFolder?.takeIf { path -> recent.none { it.path == path } }
            if (picked != null) {
                RadioRow(
                    selected = chosen == FirstPlace.Folder(picked),
                    onClick = { model.place = FirstPlace.Folder(picked) },
                    text = folderName(picked),
                    detail = Bidi.path(Bidi.middle(picked, PATH_CHARS)),
                    modifier = Modifier.testTag(FirstRunTags.chosenFolder),
                )
            }
            if (recent.isNotEmpty()) SectionHeader(s.recentFolders)
            for (folder in recent) {
                RadioRow(
                    selected = chosen == FirstPlace.Folder(folder.path),
                    onClick = { model.place = FirstPlace.Folder(folder.path) },
                    text = folder.name,
                    detail = Bidi.path(Bidi.middle(folder.path, PATH_CHARS)),
                    modifier = Modifier.testTag(FirstRunTags.recent(folder.path)),
                )
            }
        }
        Column(Modifier.padding(top = MikeDimens.space16), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            TickRow(ui.prefs.closeToTray, { ui.prefs = ui.prefs.copy(closeToTray = it) }, s.keepInTray, FirstRunTags.keepInTray)
            TickRow(ui.prefs.startWithWindows, { ui.prefs = ui.prefs.copy(startWithWindows = it) }, s.startWithWindows, FirstRunTags.startWithWindows)
        }
        model.placeRefusal?.let {
            NodeLine(it, FirstRunTags.placeRefusal, Modifier.padding(top = MikeDimens.space12), color = colors.failed)
        }
        StepFooter(onBack = { model.step = FirstRunStep.ENGINES }) {
            QuietButton(s.skipForNow, { leaveFirstRun(ui) }, Modifier.testTag(FirstRunTags.skip))
            PrimaryButton(
                if (model.starting) strings.core.starting else s.start,
                ::start,
                Modifier.testTag(FirstRunTags.start),
                enabled = !model.starting,
            )
        }
    }
}

/** `Codex is ready · signed in` for each ready engine, or that none is signed in yet. */
@Composable
private fun EngineLine(node: NodeState, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val ready = readyEngines(node)
    Column(modifier.testTag(FirstRunTags.engineLine)) {
        if (ready.isEmpty()) {
            Text(strings.firstRun.noEngineYet, style = MikeType.body, color = colors.text2)
        }
        for (engine in ready) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText)) {
                Icon(MikeIcons.check, contentDescription = null, tint = colors.done, modifier = Modifier.size(MikeDimens.iconRow))
                val name = if (engine == Engine.CODEX) strings.firstRun.codex else strings.firstRun.claude
                Text(strings.firstRun.readySignedIn(name), style = MikeType.body, color = colors.text2)
            }
        }
    }
}

/**
 * A place of mockup 11's step 4: a tile at least 120 high, an icon, the place in SemiBold and a
 * quiet note under it; `accent` border when chosen. A radio button to a screen reader.
 */
@Composable
private fun PlaceTile(selected: Boolean, onClick: () -> Unit, icon: ImageVector, title: String, note: String, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    Column(
        modifier
            .defaultMinSize(minHeight = TILE_HEIGHT)
            .clip(shape)
            .focusRing(shape)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .background(if (selected) colors.tint else colors.surface, shape)
            .border(MikeDimens.border, if (selected) colors.accent else colors.line, shape)
            .padding(MikeDimens.space16),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        Icon(icon, contentDescription = null, tint = if (selected) colors.accent else colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
        Text(title, style = MikeType.body.copy(fontWeight = FontWeight.SemiBold), color = colors.text, modifier = Modifier.padding(top = MikeDimens.space4))
        Text(note, style = MikeType.caption, color = colors.text3)
    }
}

private val TILE_HEIGHT = 120.dp

/** The last part of [path], as the row's name. */
private fun folderName(path: String): String =
    path.trimEnd('\\', '/').substringAfterLast('\\').substringAfterLast('/').ifEmpty { path }
