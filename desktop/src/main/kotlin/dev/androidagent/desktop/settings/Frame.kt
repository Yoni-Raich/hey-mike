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

import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.runtime.withFrameNanos
import dev.androidagent.desktop.app.LocalKeyRouter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.androidagent.desktop.components.LocalTabbing
import dev.androidagent.desktop.components.focusRing
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.Screen
import dev.androidagent.desktop.app.Surface
import dev.androidagent.desktop.components.Choice
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.components.SegmentedControl
import dev.androidagent.desktop.components.Select
import dev.androidagent.desktop.components.SettingRow
import dev.androidagent.desktop.components.Toggle
import dev.androidagent.desktop.components.control
import dev.androidagent.desktop.components.washColor
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.UiPrefs
import dev.androidagent.desktop.env.themeMode
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import androidx.compose.material3.LocalContentColor
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.NodeInfo
import dev.androidagent.node.NodeState

/*
 * The frame of Settings (DESIGN §4.6, mockup 12): the page list on the start side and the page
 * on the other; below 900 wide the list is a row of pages over the page. A page is one entry of
 * [settingsPages] and one composable in this package: plan 2E adds "Advanced" by adding a
 * `SettingsTab` value, one entry and one file.
 */

/** The page list's width (DESIGN §4.6: left nav 220). Not in `MikeDimens`; see the report. */
internal val NAV_WIDTH: Dp = 220.dp

/** The page's widest column (DESIGN §4.6: content max 720). Not in `MikeDimens`; see the report. */
internal val CONTENT_MAX: Dp = 720.dp

/** Below this width the page list becomes a row over the page (the narrow window of DESIGN §3.3). */
internal val NARROW_BELOW: Dp = 900.dp

/** The zoom steps of the Text size setting, in percent (80 to 200 %, the range of `MikeScales`). */
internal val TEXT_SIZES: List<Int> = (80..200 step 10).toList()


/** One page of Settings: its tab, its icon in the list, its name, and its content. */
internal class SettingsPageEntry(
    val tab: SettingsTab,
    val icon: ImageVector,
    val title: (SettingsStrings) -> String,
    val content: @Composable (SettingsContext) -> Unit,
)

/** The pages, in the order of the list (DESIGN §4.6, ruling 13). */
internal val settingsPages: List<SettingsPageEntry> = listOf(
    SettingsPageEntry(SettingsTab.GENERAL, MikeIcons.settings, { it.general }) { GeneralPage(it) },
    SettingsPageEntry(SettingsTab.CHATS, MikeIcons.thought, { it.chats }) { ChatsPage(it) },
    SettingsPageEntry(SettingsTab.ENGINES, MikeIcons.terminal, { it.engines }) { EnginesPage(it) },
    SettingsPageEntry(SettingsTab.MEMORY, MikeIcons.memory, { it.memory }) { MemoryPage(it) },
    SettingsPageEntry(SettingsTab.USAGE, MikeIcons.usage, { it.usage }) { UsagePage(it) },
    SettingsPageEntry(SettingsTab.KEYBOARD, MikeIcons.keyboard, { it.keyboard }) { KeyboardPage(it) },
    SettingsPageEntry(SettingsTab.DEVICES, MikeIcons.computer, { it.devices }) { DevicesPage(it) },
    SettingsPageEntry(SettingsTab.PRIVACY, MikeIcons.privacy, { it.privacy }) { PrivacyPage(it) },
    SettingsPageEntry(SettingsTab.ABOUT, MikeIcons.info, { it.about }) { AboutPage(it) },
    SettingsPageEntry(SettingsTab.ADVANCED, MikeIcons.advanced, { it.advanced }) { AdvancedPage(it) },
)

/**
 * What a page reads and how it sends. [send] performs an intent for the control tagged
 * [control]: a refusal is kept beside that control ([RefusalLine]) and cleared when the next one
 * is taken on. Nothing is read back after a send: the page waits for the node's state.
 */
@Stable
internal class SettingsContext(
    val node: NodeState,
    val info: NodeInfo,
    val client: NodeClient,
    val ui: AppState,
    val env: AppEnvironment,
    val model: SettingsModel,
) {
    fun id(): String = client.newId()

    fun send(control: String, intent: Intent, after: (IntentResult) -> Unit = {}) {
        // The page shows a refusal under its control: no toast while Settings is open (task W, A7).
        ui.showsOwnRefusal(intent.id) { ui.screen is Screen.Settings }
        client.perform(intent) { result ->
            when (result) {
                is IntentResult.Refused -> model.refusals[control] = result.message
                is IntentResult.Accepted -> model.refusals.remove(control)
                is IntentResult.Unrecognized -> Unit
            }
            after(result)
        }
    }

    fun prefs(change: (UiPrefs) -> UiPrefs) {
        ui.prefs = change(ui.prefs)
    }

    fun confirm(kind: SettingsConfirm) {
        model.openSelect = null
        ui.open(Surface.Dialog(kind))
    }

    fun now(): Long = env.clock()
}

/** True below [NARROW_BELOW]: rows put their control under their title. */
internal val LocalSettingsNarrow = staticCompositionLocalOf { false }

/**
 * The look the preferences choose, applied at once to Settings (the theme setting changes the
 * open page while it is open). The window's own theme follows the same
 * preferences in the real app; this only makes the page not wait for it.
 */
@Composable
internal fun PrefsLook(env: AppEnvironment, prefs: UiPrefs, content: @Composable () -> Unit) {
    val colors = MikeColors.of(env.themeMode(prefs))
    CompositionLocalProvider(
        LocalMikeColors provides colors,
        LocalContentColor provides colors.text,
        content = content,
    )
}

/** Back to the chats: the page is kept, open menus close. */
internal fun SettingsContext.goBack() {
    model.openSelect = null
    model.capturing = null
    ui.screen = Screen.Main
}

/** The frames without a focus after which it counts as lost, as in the shell. */
private const val LOST_FRAMES = 4

@Composable
internal fun SettingsFrame(ctx: SettingsContext, page: SettingsTab, modifier: Modifier = Modifier) {
    val colors = LocalMikeColors.current
    val focus = remember { FocusRequester() }
    val tabbing = LocalTabbing.current
    LaunchedEffect(Unit) {
        // The window's focus was in the shell, which is gone: take it, so Esc and Tab work here.
        runCatching { focus.requestFocus() }
    }
    // A button that goes away with what it acted on (Unpair) leaves nothing with the focus, and then every key is dead.
    val regions = LocalKeyRouter.current?.regions
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(regions?.lost, windowFocused) {
        if (regions?.lost != true || !windowFocused || regions.tabbed != null) return@LaunchedEffect
        // A move from one control to another passes through no focus at all; wait until it has settled.
        repeat(LOST_FRAMES) { withFrameNanos { } }
        runCatching { focus.requestFocus() }
    }
    LaunchedEffect(page) { ctx.model.openSelect = null }
    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .testTag(SettingsTags.settingsScreen)
            .background(colors.canvas)
            .focusRequester(focus)
            .onKeyEvent {
                // Bubble phase: a field, a menu or the key capture had the key first.
                if (it.type == KeyEventType.KeyDown && it.key == Key.Escape && ctx.ui.surface == null && ctx.model.capturing == null) {
                    ctx.goBack()
                    true
                } else {
                    false
                }
            }
            .focusProperties { canFocus = !tabbing() }
            .focusable(),
    ) {
        val narrow = maxWidth < NARROW_BELOW
        val entry = settingsPages.firstOrNull { it.tab == page } ?: settingsPages.first()
        CompositionLocalProvider(LocalSettingsNarrow provides narrow) {
            if (narrow) {
                Column(Modifier.fillMaxSize()) {
                    NarrowHeader(ctx)
                    NavRow(ctx, entry.tab)
                    Box(Modifier.fillMaxWidth().height(MikeDimens.border).background(colors.line))
                    PageArea(ctx, entry, Modifier.weight(1f))
                }
            } else {
                Row(Modifier.fillMaxSize()) {
                    NavColumn(ctx, entry.tab, Modifier.width(NAV_WIDTH).fillMaxHeight())
                    Box(Modifier.width(MikeDimens.border).fillMaxHeight().background(colors.line))
                    PageArea(ctx, entry, Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
private fun NavColumn(ctx: SettingsContext, selected: SettingsTab, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current
    Column(modifier.background(colors.chrome).padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space12)) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = MikeDimens.space12),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            IconButton(MikeIcons.back, s.settings.back, onClick = { ctx.goBack() }, modifier = Modifier.testTag(SettingsTags.back))
            Text(s.core.settings, style = MikeType.title, color = colors.text, modifier = Modifier.semantics { heading() })
        }
        Column(
            Modifier
                .testTag(SettingsTags.nav)
                .semantics { contentDescription = s.settings.pages }
                .selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space2),
        ) {
            for (entry in settingsPages) {
                NavItem(entry, entry.tab == selected, Modifier.fillMaxWidth()) { ctx.ui.screen = Screen.Settings(entry.tab) }
            }
        }
    }
}

@Composable
private fun NarrowHeader(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current
    Row(
        Modifier.fillMaxWidth().height(MikeDimens.listHeader).background(colors.chrome).padding(horizontal = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        IconButton(MikeIcons.back, s.settings.back, onClick = { ctx.goBack() }, modifier = Modifier.testTag(SettingsTags.back))
        Text(s.core.settings, style = MikeType.title, color = colors.text, modifier = Modifier.semantics { heading() })
    }
}

@Composable
private fun NavRow(ctx: SettingsContext, selected: SettingsTab) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val scroll = rememberScrollState()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val density = LocalDensity.current
    // The chosen page is scrolled into the strip at once, with no animation, so a narrow window always shows it (task C4).
    var strip by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var chosen by remember { mutableStateOf<LayoutCoordinates?>(null) }
    LaunchedEffect(selected, strip, chosen) {
        val outer = strip ?: return@LaunchedEffect
        val item = chosen ?: return@LaunchedEffect
        if (!outer.isAttached || !item.isAttached) return@LaunchedEffect
        val box = outer.localBoundingBoxOf(item, clipBounds = false)
        val width = outer.size.width.toFloat()
        val margin = with(density) { MikeDimens.space8.toPx() }
        val hidden = if (rtl) margin - box.left else box.right - (width - margin)
        val before = if (rtl) box.right - (width - margin) else margin - box.left
        when {
            hidden > 0f -> scroll.scrollTo((scroll.value + hidden).toInt())
            before > 0f -> scroll.scrollTo((scroll.value - before).toInt().coerceAtLeast(0))
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(colors.chrome)
            .testTag(SettingsTags.nav)
            .semantics { contentDescription = s.pages }
            .selectableGroup()
            .focusRing(RoundedCornerShape(MikeDimens.radius8))
            .onGloballyPositioned { strip = it }
            .horizontalScroll(scroll)
            .padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
    ) {
        for (entry in settingsPages) {
            val isChosen = entry.tab == selected
            NavItem(entry, isChosen, if (isChosen) Modifier.onGloballyPositioned { chosen = it } else Modifier) { ctx.ui.screen = Screen.Settings(entry.tab) }
        }
    }
}

/** A page in the list (mockup `.mi`): icon 16 and name 13.5, 34 high, radius 8; the chosen one on `tint` in `text`. */
@Composable
private fun NavItem(entry: SettingsPageEntry, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val source = remember { MutableInteractionSource() }
    val wash by washColor(source, base = if (selected) colors.tint else Color.Transparent)
    val shape = RoundedCornerShape(MikeDimens.menuItemRadius)
    val ink = if (selected) colors.text else colors.text2
    Row(
        modifier
            .testTag(SettingsTags.navItem(entry.tab))
            .defaultMinSize(minHeight = MikeDimens.menuItem)
            .control(shape, true, Modifier.selectable(selected, source, null, true, Role.Tab, onClick))
            .background(wash, shape)
            .padding(horizontal = MikeDimens.menuItemPaddingHorizontal, vertical = MikeDimens.menuItemPaddingVertical),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.menuItemPaddingHorizontal),
    ) {
        Icon(entry.icon, contentDescription = null, tint = ink, modifier = Modifier.size(MikeDimens.iconRow))
        Label(entry.title(s), MikeType.menuItem, ink)
    }
}

@Composable
private fun PageArea(ctx: SettingsContext, entry: SettingsPageEntry, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val narrow = LocalSettingsNarrow.current
    val inline = if (narrow) MikeDimens.space16 else MikeDimens.space40
    key(entry.tab) {
        ScrollArea(modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .testTag(SettingsTags.page(entry.tab))
                    .widthIn(max = CONTENT_MAX + inline * 2)
                    .fillMaxWidth()
                    .padding(horizontal = inline, vertical = MikeDimens.space24),
            ) {
                Text(entry.title(s), style = MikeType.titleLg, color = colors.text, modifier = Modifier.semantics { heading() })
                Spacer(Modifier.height(MikeDimens.space12))
                entry.content(ctx)
            }
        }
    }
}

// The pieces every page uses.

/** A group heading inside a page (mockup `h3`: 14 SemiBold, 22 above). */
@Composable
internal fun PageSection(title: String, note: String? = null) {
    val colors = LocalMikeColors.current
    Column(Modifier.fillMaxWidth().padding(top = MikeDimens.space24, bottom = MikeDimens.space4)) {
        Text(title, style = MikeType.listTitle, color = colors.text, modifier = Modifier.semantics { heading() })
        if (note != null) Text(note, style = MikeType.note, color = colors.text3)
    }
}

/**
 * A setting: [title] and [note] with the [control] at the end edge (`SettingRow`), or under
 * them in a narrow window, so a wide control never squeezes the title.
 */
@Composable
internal fun SettingLine(title: String, note: String? = null, control: @Composable () -> Unit) {
    if (!LocalSettingsNarrow.current) {
        SettingRow(title, note = note, trailing = control)
    } else {
        val colors = LocalMikeColors.current
        Column(Modifier.fillMaxWidth().padding(vertical = MikeDimens.settingRowPadding), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            Column {
                Text(title, style = MikeType.body, color = colors.text)
                if (note != null) Text(note, style = MikeType.note, color = colors.text3)
            }
            control()
        }
        Box(Modifier.fillMaxWidth().height(MikeDimens.border).background(colors.line))
    }
}

/** A setting chosen with a segmented control (mockup `.seg`), tagged [tag] (segments `ComponentTags.segment(i, tag)`). */
@Composable
internal fun ChoiceLine(title: String, note: String?, tag: String, choices: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    SettingLine(title, note) {
        SegmentedControl(choices.map { Choice(it) }, selected, onSelect, tag = tag)
    }
}

/** An on/off setting, its switch tagged [tag]. */
@Composable
internal fun ToggleLine(title: String, note: String?, tag: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    SettingRow(title, note = note) {
        Toggle(checked, onChange, label = title, modifier = Modifier.testTag(tag), enabled = enabled)
    }
}

/** A setting chosen from a short list: a [Select] tagged [tag], its menu [menuTag]; its open state is the model's. */
@Composable
internal fun SelectLine(
    ctx: SettingsContext,
    title: String,
    note: String?,
    tag: String,
    menuTag: String,
    options: List<String>,
    selected: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    SettingLine(title, note) {
        SettingSelect(ctx, title, tag, menuTag, options, selected, enabled, onSelect)
    }
}

/** A [Select] whose open state is [SettingsModel.openSelect]. */
@Composable
internal fun SettingSelect(
    ctx: SettingsContext,
    label: String,
    tag: String,
    menuTag: String,
    options: List<String>,
    selected: Int,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    Select(
        label = label,
        options = options,
        selected = selected,
        onSelect = onSelect,
        open = ctx.model.openSelect == tag,
        onOpenChange = { ctx.model.openSelect = if (it) tag else null },
        anchorTag = tag,
        enabled = enabled,
        menuTag = menuTag,
    )
}

/** The node's refusal of [control]'s last intent, in `failed`, as the node wrote it (English, left to right). */
@Composable
internal fun RefusalLine(ctx: SettingsContext, control: String) {
    val message = ctx.model.refusals[control] ?: return
    NodeMessage(message, SettingsTags.refusal(control))
}

/** A sentence from the node, shown as it is (constraints: English, left to right), in `failed`. */
@Composable
internal fun NodeMessage(message: String, tag: String) {
    Label(message, MikeType.caption, LocalMikeColors.current.failed, Modifier.testTag(tag).padding(top = MikeDimens.space4), maxLines = 4)
}

/** A card (mockup `.card`): `surface`, radius 16, a `line` border, padding 14/16, 12 below. */
@Composable
internal fun SettingCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = MikeDimens.space12)
            .background(colors.surface, shape)
            .border(MikeDimens.border, colors.line, shape)
            .padding(horizontal = MikeDimens.cardPaddingHorizontal, vertical = MikeDimens.cardPaddingVertical),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        content = content,
    )
}

/** The formats of the environment's zone. */
internal fun formats(ctx: SettingsContext): Formats = Formats(ctx.env.zone)

/** A chord as a key cap shows it: `Ctrl Shift F`. */
internal fun keysOf(chordText: String): String = chordText.split('+').joinToString(" ")
