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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.Command
import dev.androidagent.desktop.app.KeyScope
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.PaneModel
import dev.androidagent.desktop.components.focusRing
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.node.Intent
import dev.androidagent.node.IntentResult
import dev.androidagent.uilogic.containsRtl
import kotlinx.coroutines.delay

/** The timing of a card's keys. */
object DockCardKeys {
    /**
     * A card's answer keys (Y, N, S, 1–9, K) do nothing for this long after it appears, so a key
     * that was meant for the composer, or a key held while the card arrived, never answers it.
     * A click on a button is never held back. Esc works at once.
     */
    const val ARM_MILLIS = 400L
}

/** How a card is drawn (mockup `.card`, `.card.appr`, `.card.held`). */
internal enum class CardTone {
    /** `surface` with a `line` border. */
    PLAIN,

    /** `surface` with a `needs` border: an approval. */
    APPROVAL,

    /** `needs-bg`, no border: the held banner. */
    HELD,
}

/**
 * The focus of one dock: a requester per card that can take the focus, the card that answered
 * while it had the focus (focus rule 6), and the way back to the composer.
 *
 * The way back: the pane's own handle on its composer's field ([PaneModel.focusComposer]). Only
 * when that field is not on the screen, the old way: the dock's root, a focus target that can take
 * the focus only while [leaving] is true, takes it and moves it down to the next control.
 */
@Stable
internal class DockFocus {
    val root = FocusRequester()

    /** The pane this dock is drawn in; the dock sets it each time it draws. */
    var pane: PaneModel? = null
    private val cards = HashMap<String, FocusRequester>()

    /** True only inside [toComposer]: the root may take the focus. */
    var leaving: Boolean = false
        private set

    /** A card answered while it held the focus; the next card, or the composer, takes it. */
    var answeredWithFocus: Boolean = false

    /** The id of the card the dock draws now (set each time it draws), or null. */
    var currentCard: String? = null

    /** The id of the card that holds the focus (it or a control in it), or null. */
    var focusedCard: String? = null

    fun card(id: String): FocusRequester = cards.getOrPut(id) { FocusRequester() }

    fun toComposer(focusManager: FocusManager) {
        if (pane?.focusComposer() == true) return
        leaving = true
        try {
            runCatching { root.requestFocus() }
            focusManager.moveFocus(FocusDirection.Down)
        } finally {
            leaving = false
        }
    }
}

/**
 * The keys of a card that takes the focus. [onCommand] gets a CARD command (Y, N, S, 1–9, O, K)
 * once the card is armed; Esc ([Command.CARD_BACK]) returns to the composer at once.
 */
internal class CardKeys(
    val id: String,
    val ui: AppState,
    val focus: DockFocus,
    val focusManager: FocusManager,
    var onCommand: (Command) -> Boolean,
) {
    var armed: Boolean by mutableStateOf(false)
    var focused: Boolean by mutableStateOf(false)
    private var leaveOn: Key? = null

    /**
     * To the composer when [key] is let go. A keyboard sends the character of a key after its press,
     * to whatever has the focus then: moving on the press would type that letter into the answer.
     */
    fun toComposerAfter(key: Key) {
        leaveOn = key
    }

    fun handle(event: KeyEvent): Boolean {
        if (event.type == KeyEventType.KeyUp && event.key == leaveOn) {
            leaveOn = null
            focus.toComposer(focusManager)
            return true
        }
        if (event.type != KeyEventType.KeyDown) return false
        leaveOn = null
        val command = ui.keyMap.commandFor(event, KeyScope.CARD) ?: return false
        if (command.scope != KeyScope.CARD) return false
        if (command == Command.CARD_BACK) {
            focus.toComposer(focusManager)
            return true
        }
        // A key before the card is armed is swallowed: it was not meant for this card.
        if (!armed) return true
        return onCommand(command)
    }
}

/** [CardKeys] for the card [id], armed [DockCardKeys.ARM_MILLIS] after it first appears. */
@Composable
internal fun rememberCardKeys(id: String, ui: AppState, focus: DockFocus, focusManager: FocusManager, onCommand: (Command) -> Boolean): CardKeys {
    val keys = remember(id) { CardKeys(id, ui, focus, focusManager, onCommand) }
    // The latest handler: it reads the card's sender, which is made again when the card changes.
    keys.onCommand = onCommand
    LaunchedEffect(id) {
        delay(DockCardKeys.ARM_MILLIS)
        keys.armed = true
    }
    return keys
}

/**
 * Sends one intent at a time for one card (the dispatch's rule): after the first, [busy] is true
 * and every later [send] is dropped, so a double click or a second key press sends nothing more.
 * A refusal clears it; the shell's toast says why. Made again (and so cleared) when the state it
 * is remembered with changes.
 */
@Stable
internal class Sender(private val client: NodeClient) {
    var busy: Boolean by mutableStateOf(false)
        private set

    /** Sends [intent] unless one is on its way; [onRefused] runs when the node refuses it. False when dropped. */
    fun send(intent: Intent, onRefused: () -> Unit = {}): Boolean {
        if (busy) return false
        busy = true
        client.perform(intent) { result ->
            if (result is IntentResult.Refused) {
                busy = false
                onRefused()
            }
        }
        return true
    }
}

@Composable
internal fun rememberSender(client: NodeClient, key: Any?): Sender = remember(key) { Sender(client) }

/**
 * A card of the dock (mockup `.card`): radius 16, padding 14/16, 8 below it. With [keys] it takes
 * the focus on a press anywhere in it, shows the focus ring, and reads its keys. With [announce] it
 * is an assertive live region that says [announce] (DESIGN §5.5, §12).
 */
@Composable
internal fun DockCard(
    tag: String,
    tone: CardTone,
    modifier: Modifier = Modifier,
    keys: CardKeys? = null,
    focus: DockFocus? = null,
    announce: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.cardRadius)
    val fill = if (tone == CardTone.HELD) colors.needsBg else colors.surface
    val line = when (tone) {
        CardTone.PLAIN -> colors.line
        CardTone.APPROVAL -> colors.needs
        CardTone.HELD -> Color.Transparent
    }
    val focusable = if (keys != null && focus != null) {
        Modifier
            .focusRing(shape)
            .focusRequester(focus.card(keys.id))
            .onFocusChanged {
                keys.focused = it.hasFocus
                if (it.hasFocus) {
                    focus.focusedCard = keys.id
                } else if (focus.focusedCard == keys.id) {
                    focus.focusedCard = null
                    // The card went while it had the focus (answered elsewhere): the next card or the composer takes it, as after an answer (rule 6).
                    if (focus.currentCard != keys.id) focus.answeredWithFocus = true
                }
            }
            .onKeyEvent { keys.handle(it) }
            .pointerInput(keys.id) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    runCatching { focus.card(keys.id).requestFocus() }
                }
            }
            .focusable()
    } else {
        Modifier
    }
    Column(
        modifier
            .padding(bottom = MikeDimens.space8)
            .fillMaxWidth()
            .then(focusable)
            .testTag(tag)
            .then(
                if (announce != null) {
                    Modifier.semantics {
                        liveRegion = LiveRegionMode.Assertive
                        contentDescription = announce
                    }
                } else {
                    Modifier
                },
            )
            .background(fill, shape)
            .border(MikeDimens.border, line, shape)
            .padding(horizontal = MikeDimens.cardPaddingHorizontal, vertical = MikeDimens.cardPaddingVertical),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        content = content,
    )
}

/** Right to left when [text] holds a Hebrew or Arabic letter (the phone's rule), else left to right. */
internal fun directionOf(text: String): LayoutDirection = if (containsRtl(text)) LayoutDirection.Rtl else LayoutDirection.Ltr

/** A paragraph's direction and alignment from its own letters, whatever the window's direction. */
internal fun paragraphOf(text: String): TextStyle =
    if (containsRtl(text)) TextStyle(textDirection = TextDirection.Rtl, textAlign = TextAlign.Right)
    else TextStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)

/** Left to right, aligned left: text from the node, a command, a path. */
internal val ltrParagraph = TextStyle(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left)

/** A box that holds [content] at the side its [text] starts on: right for Hebrew, left otherwise. */
@Composable
internal fun SideOf(text: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxWidth(), contentAlignment = if (containsRtl(text)) AbsoluteAlignment.TopRight else AbsoluteAlignment.TopLeft) {
        content()
    }
}
