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

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.SettingsSection
import dev.androidagent.desktop.components.KeyCap
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.primaryFill
import dev.androidagent.desktop.components.raisedSurface
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalReducedMotion
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeMotion
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.ChatState
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.EffortOption
import dev.androidagent.node.NodeState
import dev.androidagent.node.PickEffort
import dev.androidagent.node.PickModel
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SetPlanMode
import dev.androidagent.node.SignIn
import java.util.Locale

/** Whether a chat can be moved to an engine now, and if not, why (DESIGN §5.7, §8). */
enum class EngineAvailability { READY, SIGNED_OUT, MISSING, PREPARING, SIGNING_IN, SIGN_IN_FAILED, ERROR, UNKNOWN }

/** Where [state] stands: its runtime first, then its sign-in. A stage or a sign-in this build does not know, and an engine the node does not list, are UNKNOWN. */
fun engineAvailability(state: EngineState?): EngineAvailability {
    state ?: return EngineAvailability.UNKNOWN
    return when (state.runtime.stage) {
        RuntimeStage.MISSING -> EngineAvailability.MISSING
        RuntimeStage.PREPARING -> EngineAvailability.PREPARING
        RuntimeStage.ERROR -> EngineAvailability.ERROR
        RuntimeStage.UNKNOWN -> EngineAvailability.UNKNOWN
        RuntimeStage.READY, RuntimeStage.RUNNING -> when (state.signIn) {
            is SignIn.SignedIn -> EngineAvailability.READY
            SignIn.SignedOut -> EngineAvailability.SIGNED_OUT
            is SignIn.InProgress -> EngineAvailability.SIGNING_IN
            is SignIn.Failed -> EngineAvailability.SIGN_IN_FAILED
            SignIn.Unknown, SignIn.Unrecognized -> EngineAvailability.UNKNOWN
        }
    }
}

/** The second line of an engine row: the account and what is left (`personal · 18% left`), the version (`claude 1.0.0`), or why it cannot be picked. */
internal fun engineDetail(state: EngineState?, availability: EngineAvailability, strings: ChipsStrings, formats: Formats): String? = when (availability) {
    EngineAvailability.READY -> {
        val account = (state?.signIn as? SignIn.SignedIn)?.label
        val left = state?.usage?.firstOrNull { it.usedPercent != null }?.usedPercent?.let { strings.percentLeft(formats.percent((100.0 - it).coerceIn(0.0, 100.0) / 100.0)) }
        when (state?.kind) {
            Engine.CLAUDE -> state.runtime.version?.let { Bidi.ltr("claude $it", formats.language) } ?: account?.let { Bidi.auto(it, formats.language) }
            else -> listOfNotNull(account?.let { Bidi.auto(it, formats.language) }, left).joinToString(" · ").ifEmpty { null }
        }
    }
    EngineAvailability.SIGNED_OUT -> strings.signedOut
    EngineAvailability.MISSING -> strings.notInstalled
    EngineAvailability.PREPARING -> state?.runtime?.progress?.let { strings.preparing(formats.percent(it.toDouble().coerceIn(0.0, 1.0))) } ?: strings.preparingNoPercent
    EngineAvailability.SIGNING_IN -> strings.signingIn
    EngineAvailability.SIGN_IN_FAILED -> strings.signInFailed
    EngineAvailability.ERROR -> strings.notWorking
    EngineAvailability.UNKNOWN -> strings.notAvailable
}

/**
 * The model menu (DESIGN §5.7, mockup 07): two columns, 200 and 300, above the model chip.
 *
 * - Start column: Codex and Claude only (ruling 12), each with its state; the chosen one (the
 *   pending pick's engine, else the chat's) is checked. A row whose engine cannot run now says
 *   why in the needs colour; choosing it shows the reason on the end column and picks nothing.
 *   Below: `Engines and accounts…`, which opens Settings.
 * - End column: while the run is live, `For your next message`; when the engine shown is not the
 *   chat's own and the chat runs, the switch note. Then the models of the engine shown (the
 *   engine's default first), and under the chosen model its efforts from the catalog, none when it
 *   has none; then Plan mode with its key.
 * - Choosing a model sends `PickModel` and keeps the menu open, so the effort can follow; choosing
 *   an effort sends `PickEffort` and closes it. The marks follow the node's state only, so a pick
 *   that lands from anywhere moves them.
 * - Keys: Up and Down within a column, Left and Right between the columns (and along the
 *   efforts), Enter picks, Esc closes (the layer).
 */
@Composable
internal fun ModelMenu(
    node: NodeState,
    chat: ChatState,
    pane: PaneModel,
    client: NodeClient,
    ui: AppState,
    env: AppEnvironment,
) {
    val all = LocalStrings.current
    val strings = all.chips
    val colors = LocalMikeColors.current
    val formats = remember(all.language, env.zone) { Formats(all.language, env.zone) }
    val model = remember(pane) { chipsModel(pane) }
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // The engine shown resets when the menu closes, so the next opening follows the chat again.
    DisposableEffect(model) { onDispose { model.viewedEngine = null } }

    val selection = chat.selection
    val pending = selection.pending
    val chosenEngine = pending?.engine ?: selection.engine
    val chosenModel = if (pending != null) pending.model else selection.model
    val chosenEffort = if (pending != null) pending.effort else selection.effort
    val viewed = model.viewedEngine?.takeIf { it in offeredEngines } ?: chosenEngine.takeIf { it in offeredEngines } ?: offeredEngines.first()
    val states = offeredEngines.associateWith { engine -> node.engines.firstOrNull { it.kind == engine } }
    val availability = states.mapValues { engineAvailability(it.value) }
    val viewedReady = availability.getValue(viewed) == EngineAvailability.READY
    val live = chat.run.active
    val switching = viewed != selection.engine && (live || pending?.waitsForIdle == true)

    val stops = remember { Stops() }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    val leftKeys = offeredEngines.map { "engine:$it" } + SETTINGS
    val models = selection.catalog.filter { it.engine == viewed }
    val chosenView = selection.find(chosenEngine, chosenModel)
    val efforts: List<EffortOption> = if (viewed == chosenEngine && viewedReady) chosenView?.efforts.orEmpty() else emptyList()
    val effortKeys = efforts.map { "effort:${it.value}" }
    val rightKeys = if (!viewedReady) {
        emptyList()
    } else {
        listOf(DEFAULT) + models.map { "model:${it.id}" } + listOfNotNull(effortKeys.firstOrNull()?.let { EFFORTS }) + PLAN
    }

    fun focus(key: String?) {
        if (key != null) runCatching { stops.of(key).requestFocus() }
    }

    val currentEffort = effectiveEffort(chosenView, chosenEffort)
    fun rightHome(): String? = when {
        !viewedReady -> null
        viewed == chosenEngine && chosenModel == null -> DEFAULT
        viewed == chosenEngine && models.any { it.id == chosenModel } -> "model:$chosenModel"
        else -> rightKeys.firstOrNull()
    }
    fun effortHome(): String? = currentEffort?.let { "effort:$it" }?.takeIf { it in effortKeys } ?: effortKeys.firstOrNull()

    // The menu itself takes the focus, with no ring: the first arrow key goes to the chosen model
    // (or the engine shown), so a menu opened by a click shows no ring at rest.
    val root = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { root.requestFocus() } }

    fun onKey(event: KeyEvent): Boolean {
        if (event.type != KeyEventType.KeyDown) return false
        // Ctrl+M closes it again from inside, where the shell's pane keys do not reach.
        if (ui.keyMap.commandFor(event, KeyScope.PANE) == Command.MODEL_MENU) {
            ui.closeSurface()
            return true
        }
        val arrows = setOf(Key.DirectionDown, Key.DirectionUp, Key.DirectionLeft, Key.DirectionRight, Key.MoveHome, Key.MoveEnd)
        val at = focusedKey ?: run {
            if (event.key !in arrows) return false
            focus(rightHome() ?: "engine:$viewed")
            return true
        }
        val inEfforts = at in effortKeys
        val towardStart = (event.key == Key.DirectionLeft && !rtl) || (event.key == Key.DirectionRight && rtl)
        val towardEnd = (event.key == Key.DirectionRight && !rtl) || (event.key == Key.DirectionLeft && rtl)
        val column = if (at in leftKeys) leftKeys else rightKeys
        val place = column.indexOf(if (inEfforts) EFFORTS else at)
        when {
            event.key == Key.DirectionDown -> column.getOrNull(place + 1)?.let { focus(if (it == EFFORTS) effortHome() else it) }
            event.key == Key.DirectionUp -> column.getOrNull(place - 1)?.let { focus(if (it == EFFORTS) effortHome() else it) }
            event.key == Key.MoveHome -> focus(column.first())
            event.key == Key.MoveEnd -> focus(column.last().let { if (it == EFFORTS) effortHome() else it })
            towardStart && inEfforts && effortKeys.indexOf(at) > 0 -> focus(effortKeys[effortKeys.indexOf(at) - 1])
            towardEnd && inEfforts -> effortKeys.getOrNull(effortKeys.indexOf(at) + 1)?.let(::focus)
            towardStart && column === rightKeys -> focus("engine:$viewed")
            towardEnd && column === leftKeys -> focus(rightHome() ?: return true)
            else -> return false
        }
        return true
    }

    Row(
        Modifier
            .testTag(ChipsTags.modelMenu)
            .raisedSurface(RoundedCornerShape(MikeDimens.menuRadius))
            // The line between the columns runs the menu's whole height (mockup: the start column's border-inline-end).
            .drawBehind {
                val line = MikeDimens.border.toPx()
                val at = START_COLUMN.toPx() - line / 2
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - at else at
                drawLine(colors.lineRaised, Offset(x, 0f), Offset(x, size.height), line)
            }
            .onKeyEvent(::onKey)
            .focusRequester(root)
            .onFocusChanged { if (it.isFocused) focusedKey = null }
            .focusable(),
    ) {
        // The start column: the engines.
        Column(
            Modifier
                .width(START_COLUMN)
                .padding(MikeDimens.menuPadding)
                .selectableGroup(),
        ) {
            MenuSection(strings.engine)
            for (engine in offeredEngines) {
                val state = states.getValue(engine)
                val can = availability.getValue(engine)
                val ready = can == EngineAvailability.READY
                MenuRow(
                    title = AnnotatedString(engineName(engine, strings)),
                    onClick = { model.viewedEngine = engine.takeIf { it != chosenEngine } },
                    modifier = Modifier.testTag(ChipsTags.engineRow(engine.name.lowercase(Locale.ROOT))),
                    detail = engineDetail(state, can, strings, formats),
                    detailColor = if (ready || can == EngineAvailability.UNKNOWN) null else colors.needs,
                    titleColor = if (ready) null else colors.text2,
                    on = engine == chosenEngine,
                    tinted = engine == viewed,
                    requester = stops.of("engine:$engine"),
                    onFocused = { focusedKey = "engine:$engine" },
                    leading = { EngineMark(state, ready) },
                )
            }
            MenuGap()
            MenuRow(
                title = AnnotatedString(strings.enginesAndAccounts),
                onClick = {
                    ui.closeSurface()
                    ui.screen = Screen.Settings(SettingsSection.ENGINES)
                },
                modifier = Modifier.testTag(ChipsTags.enginesAndAccounts),
                titleColor = colors.text3,
                checkAt = CheckAt.NONE,
                requester = stops.of(SETTINGS),
                onFocused = { focusedKey = SETTINGS },
                leading = { Icon(MikeIcons.settings, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconRow)) },
            )
        }

        // The end column: what the engine shown offers.
        Column(Modifier.width(END_COLUMN).padding(MikeDimens.menuPadding)) {
            if (live) {
                Column(
                    Modifier
                        .testTag(ChipsTags.nextMessageNote)
                        .fillMaxWidth()
                        .padding(start = MikeDimens.menuItemPaddingHorizontal, end = MikeDimens.menuItemPaddingHorizontal, top = MikeDimens.space8, bottom = MikeDimens.space4),
                ) {
                    Text(strings.forNextMessage, style = MikeType.label, color = colors.text)
                    Text(strings.runningKeepsModel, style = MikeType.caption, color = colors.text3)
                }
            }
            if (switching && viewedReady) {
                Text(
                    strings.switchesAfter,
                    style = MikeType.caption,
                    color = colors.working,
                    modifier = Modifier
                        .testTag(ChipsTags.switchNote)
                        .padding(MikeDimens.space4)
                        .fillMaxWidth()
                        .background(colors.workingBg, RoundedCornerShape(MikeDimens.optionRowRadius))
                        .padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.space8),
                )
            }
            if (!viewedReady) {
                EngineExplain(viewed, availability.getValue(viewed), strings) {
                    ui.closeSurface()
                    ui.screen = Screen.Settings(SettingsSection.ENGINES)
                }
                return@Column
            }
            MenuSection(strings.model)
            Column(Modifier.selectableGroup()) {
                MenuRow(
                    title = AnnotatedString(strings.defaultModel),
                    onClick = { client.perform(PickModel(env.newId(), chat.chatId, viewed, null)) },
                    modifier = Modifier.testTag(ChipsTags.defaultModelRow),
                    detail = strings.defaultModelNote,
                    on = viewed == chosenEngine && chosenModel == null,
                    requester = stops.of(DEFAULT),
                    onFocused = { focusedKey = DEFAULT },
                )
                for (entry in models) {
                    MenuRow(
                        title = AnnotatedString(modelTitle(entry.id, entry.displayName)),
                        onClick = { client.perform(PickModel(env.newId(), chat.chatId, viewed, entry.id)) },
                        modifier = Modifier.testTag(ChipsTags.modelRow(entry.id)),
                        detail = entry.description.takeIf { it.isNotBlank() },
                        on = viewed == chosenEngine && entry.id == chosenModel,
                        requester = stops.of("model:${entry.id}"),
                        onFocused = { focusedKey = "model:${entry.id}" },
                    )
                }
            }
            if (models.isEmpty()) {
                Label(
                    if (selection.loading) strings.loadingModels else strings.noModels, MikeType.caption, colors.text3,
                    modifier = Modifier.padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.menuItemPaddingVertical),
                )
            }
            if (efforts.isNotEmpty()) {
                MenuSection(strings.effort)
                EffortRow(
                    efforts = efforts,
                    selected = currentEffort,
                    strings = strings,
                    stops = stops,
                    onFocused = { focusedKey = it },
                    onPick = { value ->
                        client.perform(PickEffort(env.newId(), chat.chatId, value))
                        ui.closeSurface()
                    },
                    modifier = Modifier.padding(start = MikeDimens.space8, end = MikeDimens.space8, top = MikeDimens.space2, bottom = MikeDimens.space8),
                )
            }
            MenuGap()
            MenuRow(
                title = AnnotatedString(strings.planMode),
                onClick = { client.perform(SetPlanMode(env.newId(), chat.chatId, !chat.planMode)) },
                modifier = Modifier.testTag(ChipsTags.planModeRow),
                on = chat.planMode,
                enabled = chat.composer.canPlan,
                reason = strings.planNotHere,
                requester = stops.of(PLAN),
                onFocused = { focusedKey = PLAN },
                trailing = { KeyCap(ui.keyMap.shown(Command.PLAN_MODE)) },
            )
        }
    }
}

/** The mark at the start of an engine row: a ring of the share of its first usage window still left, or the engines icon. */
@Composable
private fun EngineMark(state: EngineState?, ready: Boolean) {
    val colors = LocalMikeColors.current
    val used = state?.usage?.firstOrNull { it.usedPercent != null }?.usedPercent
    if (ready && used != null) {
        val left = ((100.0 - used) / 100.0).coerceIn(0.0, 1.0).toFloat()
        Ring(left, if (left <= 0.2f) colors.needs else colors.accent, track = colors.lineStrong, modifier = Modifier.size(MikeDimens.iconRow))
    } else {
        Icon(MikeIcons.engines, contentDescription = null, tint = if (ready) colors.text2 else colors.text3, modifier = Modifier.size(MikeDimens.iconRow))
    }
}

/** Why the engine shown cannot be picked (mockup 07-C), with the way to Settings. */
@Composable
private fun EngineExplain(engine: Engine, availability: EngineAvailability, strings: ChipsStrings, onSettings: () -> Unit) {
    val colors = LocalMikeColors.current
    val name = engineName(engine, strings)
    val title = when (availability) {
        EngineAvailability.MISSING -> strings.notInstalledTitle(name)
        EngineAvailability.SIGNED_OUT, EngineAvailability.SIGN_IN_FAILED -> strings.signedOutTitle(name)
        EngineAvailability.PREPARING, EngineAvailability.SIGNING_IN -> strings.preparingTitle(name)
        EngineAvailability.READY, EngineAvailability.ERROR, EngineAvailability.UNKNOWN -> strings.unavailableTitle(name)
    }
    Column(
        Modifier
            .testTag(ChipsTags.engineExplain)
            .fillMaxWidth()
            .padding(start = MikeDimens.space12, end = MikeDimens.space12, top = MikeDimens.space12, bottom = MikeDimens.space8),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Text(title, style = MikeType.listTitle, color = colors.text)
        Text(strings.setUpInSettings, style = MikeType.caption, color = colors.text2)
        SecondaryButton(strings.openEnginesAndAccounts, onSettings, small = true, icon = MikeIcons.settings)
    }
}

/**
 * The efforts of the chosen model (mockup 07 `.seg`): a `bubble` track, the current one in
 * `primary`. Each segment is a radio button to a screen reader and a stop for the keyboard.
 */
@Composable
private fun EffortRow(
    efforts: List<EffortOption>,
    selected: String?,
    strings: ChipsStrings,
    stops: Stops,
    onFocused: (String) -> Unit,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalMikeColors.current
    val reduced = LocalReducedMotion.current
    Row(
        modifier
            .testTag(ChipsTags.efforts)
            .background(colors.bubble, RoundedCornerShape(MikeDimens.segmentGroupRadius))
            .padding(MikeDimens.segmentGroupPadding)
            .selectableGroup(),
    ) {
        for (option in efforts) {
            val on = option.value == selected
            val key = "effort:${option.value}"
            val shape = RoundedCornerShape(MikeDimens.segmentRadius)
            val source = remember { MutableInteractionSource() }
            val primary by primaryFill(source)
            val fill by animateColorAsState(if (on) primary else Color.Transparent, tween(MikeMotion.duration(MikeMotion.segment, reduced), easing = MikeMotion.standard))
            val wash by washColor(source, base = Color.Transparent)
            Row(
                Modifier
                    .testTag(ChipsTags.effort(option.value))
                    .height(MikeDimens.segment)
                    .focusRequester(stops.of(key))
                    .onFocusChanged { if (it.isFocused || it.hasFocus) onFocused(key) }
                    .control(shape, true, Modifier.selectable(on, source, null, true, Role.RadioButton) { onPick(option.value) })
                    .background(fill, shape)
                    .background(if (on) Color.Transparent else wash, shape)
                    .padding(start = MikeDimens.segmentPaddingStart, end = MikeDimens.segmentPaddingEnd),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(effortLabel(option.value, strings), MikeType.labelSm, if (on) colors.onPrimary else colors.text2)
            }
        }
    }
}

/** The focus stops of a menu, by key, each with its own requester. */
internal class Stops {
    private val map = HashMap<String, FocusRequester>()
    fun of(key: String): FocusRequester = map.getOrPut(key) { FocusRequester() }
}

/** The two columns of DESIGN §5.7: 200 and 300. Not in `MikeDimens` yet (see the task B8 report). */
private val START_COLUMN = MikeDimens.modelMenuStart
private val END_COLUMN = MikeDimens.modelMenuEnd
private const val SETTINGS = "settings"
private const val DEFAULT = "default"
private const val EFFORTS = "efforts"
private const val PLAN = "plan"
