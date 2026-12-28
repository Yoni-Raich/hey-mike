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

package dev.androidagent.desktop.dock

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import dev.androidagent.desktop.components.Chip
import dev.androidagent.desktop.components.Divider
import dev.androidagent.desktop.components.IconButton
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.ScrollArea
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.CancelQueued
import dev.androidagent.node.Delivery
import dev.androidagent.node.EditQueued
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.node.QueuedItem
import dev.androidagent.node.SendQueuedNow

/** The longest queued text kept in a row; the row shows two lines of it. */
private const val ROW_CHARS = 1000

/** The narrowest Up next that shows the keys' hint. */
private val QUEUE_HINT_MIN = MikeDimens.messageColumnNarrowBelow

/**
 * Up next (DESIGN §5.3, mockup 06-A): the header `Up next · 2` with the keys' hint, then one row
 * per queued turn of this chat, in order: its number, its text on two lines at most, its own
 * model and effort as a chip when it has them, an attachment mark, and `Edit`, `Send now`
 * (`SendQueuedNow`; off where the composer offers neither Send nor Steer) and `Remove`
 * (`CancelQueued`, at once: ruling 11). `Edit` turns the row into a field: Enter sends
 * `EditQueued`, Esc leaves it with nothing sent. The rows scroll when the dock is full.
 */
@Composable
internal fun QueueListView(items: List<QueuedItem>, dock: DockScope, modifier: Modifier = Modifier) {
    val strings = LocalStrings.current
    val words = strings.dock
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    // Items with an intent on its way: their buttons are off until the node answers or the queue changes.
    val pending = remember(items) { mutableStateListOf<String>() }
    fun act(itemId: String, intent: Intent) {
        if (itemId in pending) return
        pending += itemId
        dock.client.perform(intent) { if (it is IntentResult.Refused) pending -= itemId }
    }
    Column(
        modifier
            .padding(bottom = MikeDimens.space8)
            .fillMaxWidth()
            .testTag(DockTags.queue)
            .background(colors.surface, shape)
            .border(MikeDimens.border, colors.line, shape),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            // The keys' hint needs the room of a wide pane; in a narrow one it would be cut, so it is left out.
            val roomy = maxWidth >= QUEUE_HINT_MIN
            Row(
                Modifier.fillMaxWidth().height(MikeDimens.queueHeader).padding(start = MikeDimens.space12, end = MikeDimens.space8),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            ) {
                MikeIcon(MikeIcons.queue, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconRow))
                Text(
                    "${strings.core.upNext} · ${items.size}", style = MikeType.labelSm.copy(fontWeight = FontWeight.W600), color = colors.text2,
                    maxLines = 1, modifier = Modifier.testTag(DockTags.queueHeader),
                )
                Spacer(Modifier.weight(1f))
                if (roomy) {
                    Text(
                        words.queueHint, style = MikeType.caption, color = colors.text3, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.End, modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
        }
        ScrollArea(Modifier.weight(1f, fill = false).testTag(DockTags.queueList)) {
            items.forEachIndexed { i, item ->
                Divider()
                if (dock.pane.editingQueued == item.id) {
                    EditRow(i + 1, item, dock, busy = item.id in pending) { text -> act(item.id, EditQueued(dock.client.newId(), dock.chat.chatId, item.id, text)) }
                } else {
                    ItemRow(i + 1, item, dock, busy = item.id in pending, act = ::act)
                }
            }
        }
    }
}

@Composable
private fun ItemRow(position: Int, item: QueuedItem, dock: DockScope, busy: Boolean, act: (String, Intent) -> Unit) {
    val words = LocalStrings.current.dock
    val colors = LocalMikeColors.current
    val choices = dock.chat.composer.choices
    val canSendNow = Delivery.STEER in choices || Delivery.SEND in choices
    Row(
        Modifier.fillMaxWidth().testTag(DockTags.queueItem(item.id)).padding(start = MikeDimens.space12, end = MikeDimens.space8, top = MikeDimens.space8, bottom = MikeDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Position(position)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MikeDimens.space4)) {
            val text = DockText.plain(item.text, max = ROW_CHARS)
            SideOf(text) {
                Text(
                    text, style = MikeType.body.merge(paragraphOf(text)), color = colors.text, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag(DockTags.queueText(item.id)),
                )
            }
            Detail(item, dock)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space2)) {
            IconButton(
                MikeIcons.edit, words.edit, { dock.pane.editingQueued = item.id }, Modifier.testTag(DockTags.queueEdit(item.id)),
                enabled = !busy, size = MikeDimens.buttonSmall,
            )
            IconButton(
                MikeIcons.send, words.sendNow, { act(item.id, SendQueuedNow(dock.client.newId(), dock.chat.chatId, item.id)) },
                Modifier.testTag(DockTags.queueSendNow(item.id)), enabled = !busy && canSendNow, size = MikeDimens.buttonSmall,
                reason = if (canSendNow) null else words.sendNowOff,
            )
            IconButton(
                MikeIcons.close, words.remove, { act(item.id, CancelQueued(dock.client.newId(), dock.chat.chatId, item.id)) },
                Modifier.testTag(DockTags.queueRemove(item.id)), enabled = !busy, size = MikeDimens.buttonSmall,
            )
        }
    }
}

/** The row in edit (mockup `.qedit`): the field with the item's text, then `Cancel` (Esc) and `Save` (Enter). */
@Composable
private fun EditRow(position: Int, item: QueuedItem, dock: DockScope, busy: Boolean, save: (String) -> Unit) {
    val strings = LocalStrings.current
    val words = strings.dock
    // The text being written is only on the screen; it starts from the item's each time Edit is pressed.
    var value by remember(item.id) { mutableStateOf(TextFieldValue(item.text, TextRange(item.text.length))) }
    val requester = remember { FocusRequester() }
    LaunchedEffect(item.id) { runCatching { requester.requestFocus() } }
    fun leave() {
        dock.pane.editingQueued = null
    }
    fun done() {
        val text = value.text
        if (busy || text.isBlank()) return
        if (text != item.text) save(text)
        leave()
    }
    Row(
        Modifier.fillMaxWidth().testTag(DockTags.queueItem(item.id)).padding(start = MikeDimens.space12, end = MikeDimens.space8, top = MikeDimens.space8, bottom = MikeDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Position(position)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeTextField(
                value, { value = it }, placeholder = words.queuedMessage, label = words.queuedMessage,
                singleLine = false, maxLines = 4, shape = RoundedCornerShape(MikeDimens.optionRowRadius),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(requester)
                    .onPreviewKeyEvent {
                        if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when {
                            (it.key == Key.Enter || it.key == Key.NumPadEnter) && !it.isShiftPressed -> { done(); true }
                            it.key == Key.Escape -> { leave(); true }
                            else -> false
                        }
                    }
                    .testTag(DockTags.queueField(item.id)),
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                Box(Modifier.weight(1f)) { Detail(item, dock) }
                QuietButton(strings.core.cancel, ::leave, Modifier.testTag(DockTags.queueCancel(item.id)), key = "Esc", small = true)
                PrimaryButton(words.save, ::done, Modifier.testTag(DockTags.queueSave(item.id)), enabled = !busy, key = "Enter", small = true)
            }
        }
    }
}

/** The item's number in a 20 circle on `bubble` (mockup `.qn`). */
@Composable
private fun Position(n: Int) {
    val colors = LocalMikeColors.current
    Box(
        Modifier.padding(top = MikeDimens.space2).size(MikeDimens.space20).background(colors.bubble, MikeDimens.radiusFull),
        contentAlignment = Alignment.Center,
    ) {
        Text(n.toString(), style = MikeType.keyCap.copy(fontWeight = FontWeight.W600), color = colors.text2)
    }
}

/** The item's own model and effort as a chip, and its attachments as a mark: what it will run with. */
@Composable
private fun Detail(item: QueuedItem, dock: DockScope) {
    val words = LocalStrings.current.dock
    val colors = LocalMikeColors.current
    val model = item.model?.let { id -> dock.chat.selection.catalog.firstOrNull { it.id == id }?.displayName ?: id }
    val effort = item.effort?.let { effortLabel(it, words) }
    val label = listOfNotNull(model, effort).joinToString(" · ") { DockText.plain(it, multiline = false, max = 60) }
    if (label.isEmpty() && item.attachments.isEmpty()) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
        if (label.isNotEmpty()) Chip(label, onClick = null, modifier = Modifier.testTag(DockTags.queueChip(item.id)))
        if (item.attachments.isNotEmpty()) {
            Row(
                Modifier.testTag(DockTags.queueAttachments(item.id)),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space4),
            ) {
                MikeIcon(MikeIcons.attach, contentDescription = null, tint = colors.text3, modifier = Modifier.size(MikeDimens.iconChip))
                Text(words.files(item.attachments.size), style = MikeType.caption, color = colors.text3, maxLines = 1)
            }
        }
    }
}

/** An effort's name; one this build does not know is shown as the node wrote it. */
internal fun effortLabel(effort: String, words: DockStrings): String = when (effort.lowercase()) {
    "low" -> words.effortLow
    "medium" -> words.effortMedium
    "high" -> words.effortHigh
    "xhigh", "extra_high", "extra-high" -> words.effortExtraHigh
    else -> effort
}
