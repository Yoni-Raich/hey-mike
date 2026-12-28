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

package dev.androidagent.desktop.list

import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.Engine
import dev.androidagent.uilogic.containsRtl
import dev.androidagent.uilogic.runStatusLabel
import java.time.Instant

/** The colour of a row's second line (DESIGN §4.1, the table's last column). */
enum class LineTone { NEEDS, FAILED, WORKING, DONE, QUIET }

/**
 * A row's second line. [text] is what it says, values from the node already wrapped
 * (`Bidi.ltr` for a command or a path, `Bidi.auto` for a sentence or a question). [lead] is a
 * word in the `failed` colour before it (`Failed` · preview, a seen failure). [resume] adds a
 * `Resume` button after it (a queue held by Stop). [value] is the text from the node that [text]
 * holds as it is: when the line does not fit, the row shortens that value before layout (DESIGN
 * §5.10), in the [middle] for a command or a path so its head and end stay, else at its own end,
 * so the words around it stay and the `…` falls inside the value, in its own direction.
 */
data class SecondLine(
    val text: String,
    val tone: LineTone,
    val lead: String? = null,
    val resume: String? = null,
    val value: String? = null,
    val middle: Boolean = false,
    /** The line is only a preview from the chat and that text reads right to left: the row aligns and mirrors it (the phone's rule). */
    val rtl: Boolean = false,
) {
    /** What the line reads, the parts joined with ` · `, direction marks left out: for tests and a screen reader. */
    val plain: String get() = listOfNotNull(lead, text.ifEmpty { null }, resume).joinToString(SEPARATOR).let(Bidi::clean)

    companion object {
        const val SEPARATOR = " · "
    }
}

/**
 * Everything one row draws, worked out from the chat's summary alone (DESIGN §4.1). Pure; the
 * composable only lays it out.
 *
 * - [title]: the chat's title, not shortened (the row shortens it in the middle to its width,
 *   [fitMiddle]). Until the agent names the chat it is the start of the first request, as on the
 *   phone; an engine that never names one leaves it at that.
 * - [bold]: an unread chat's title is SemiBold, and a screen reader hears "Unread".
 * - [trailing]: the elapsed time while a run goes (`3:12`), else the time of the last activity
 *   (`12 min`, `14:05`, `Yesterday`, `3 Dec`); empty while waiting for a reset.
 * - [folder]: the folder's name, or null for a general chat; [folderMissing] draws the quiet
 *   `Folder missing` mark instead.
 */
data class RowModel(
    val chatId: String,
    val status: ChatStatus,
    val unread: Boolean,
    val title: String,
    val bold: Boolean,
    val line: SecondLine,
    val trailing: String,
    val folder: String?,
    val folderMissing: Boolean,
    val pinned: Boolean,
    val phonePinned: Boolean = false,
)

/**
 * The row of [chat] at [now], in the words of [strings]. Every branch of `status` draws
 * something; `UNKNOWN` shows the preview in the quiet colour (with the glyph's plain dot).
 */
fun rowModel(chat: ChatSummary, now: Long, strings: MikeStrings, formats: Formats): RowModel {
    val s = strings.list
    val core = strings.core
    val detail = chat.statusDetail?.takeIf { it.isNotBlank() }
    val rawPreview = chat.preview?.takeIf { it.isNotBlank() }
    // The interface is left to right; a preview with Hebrew or Arabic in it reads, and sits, right to left (the phone's rule).
    val previewRtl = rawPreview?.let(::containsRtl) == true
    val preview = rawPreview?.let { Bidi.auto(it, previewRtl) }.orEmpty()
    val leadPreview = rawPreview?.let { Bidi.auto(it) }.orEmpty()
    val line = if (chat.blank) {
        SecondLine(s.notStarted, LineTone.QUIET)
    } else {
        when (chat.status) {
            ChatStatus.NEEDS_APPROVAL -> SecondLine(
                when {
                    detail == null -> core.waitingForApproval
                    chat.fromHelper -> s.helperWantsToRun(code(detail))
                    else -> s.wantsToRun(code(detail))
                },
                LineTone.NEEDS,
                value = detail,
                middle = true,
            )
            ChatStatus.NEEDS_ANSWER -> SecondLine(
                when {
                    detail == null -> core.asksYou
                    chat.fromHelper -> s.helperAsks(Bidi.auto(detail))
                    else -> s.asks(Bidi.auto(detail))
                },
                LineTone.NEEDS,
                value = detail,
            )
            ChatStatus.NEEDS_PANEL -> SecondLine(core.waitingForYourAnswer, LineTone.NEEDS)
            ChatStatus.LIMIT_REACHED -> {
                val engine = engineName(chat.engine)
                val resets = chat.resumesAt?.let { Bidi.ltr(formats.resetTime(it, now)) }
                val passed = chat.resumesAt?.let { it <= now } == true
                SecondLine(
                    when {
                        engine == null && resets == null -> s.usageLimitReached
                        engine == null -> if (passed) s.usageLimitWasReset(resets!!) else s.usageLimitResets(resets!!)
                        resets == null -> s.limitReached(engine)
                        passed -> s.limitWasReset(engine, resets)
                        else -> s.limitResets(engine, resets)
                    },
                    LineTone.NEEDS,
                )
            }
            ChatStatus.STOP_UNCONFIRMED -> SecondLine(core.stopNotConfirmed, LineTone.NEEDS)
            ChatStatus.QUEUE_HELD -> SecondLine(s.held(chat.queuedCount), LineTone.NEEDS, resume = core.resume)
            ChatStatus.FAILED -> if (chat.unread) {
                SecondLine(detail?.let { s.failedBecause(Bidi.ltr(it)) } ?: core.failed, LineTone.FAILED, value = detail)
            } else {
                SecondLine(leadPreview, LineTone.QUIET, lead = core.failed, value = rawPreview)
            }
            ChatStatus.STARTING -> SecondLine(core.starting, LineTone.WORKING)
            ChatStatus.WORKING -> SecondLine(detail?.let { Bidi.auto(runStatusLabel(it)) } ?: s.thinking, LineTone.WORKING, value = detail?.let(::runStatusLabel), middle = true)
            ChatStatus.STOPPING -> SecondLine(core.stopping, LineTone.NEEDS)
            ChatStatus.WAITING_FOR_RESET -> SecondLine(
                chat.resumesAt?.let { s.continuesAt(Bidi.ltr(formats.resetTime(it, now))) } ?: core.glyphWaitingForReset,
                LineTone.WORKING,
            )
            ChatStatus.DONE -> if (chat.unread) {
                SecondLine(s.doneAgo(formats.ago(chat.statusSince ?: chat.lastActivityAt, now)), LineTone.DONE)
            } else {
                SecondLine(preview, LineTone.QUIET, value = rawPreview, rtl = previewRtl)
            }
            ChatStatus.STOPPED -> SecondLine(core.stopped, LineTone.QUIET)
            ChatStatus.IDLE, ChatStatus.UNKNOWN -> SecondLine(preview, LineTone.QUIET, value = rawPreview, rtl = previewRtl)
        }
    }
    val withHelpers = if (chat.helperCount > 0) {
        line.copy(text = listOf(line.text, s.helpers(chat.helperCount)).filter { it.isNotEmpty() }.joinToString(SecondLine.SEPARATOR))
    } else {
        line
    }
    return RowModel(
        chatId = chat.id,
        status = chat.status,
        unread = chat.unread,
        title = chat.title,
        bold = chat.unread,
        line = withHelpers,
        trailing = trailing(chat, now, formats),
        folder = chat.listProjectName,
        folderMissing = chat.folder?.missing == true,
        pinned = chat.pinned,
        phonePinned = chat.phonePinned,
    )
}

/**
 * The row's trailing time: the elapsed time of a run that goes (`3:12`), nothing while waiting
 * for a reset, else when the chat was last active: `12 min` within the hour, `14:05` earlier
 * today, then `Yesterday`, `3 Dec`.
 */
fun trailing(chat: ChatSummary, now: Long, formats: Formats): String {
    val runs = chat.status == ChatStatus.STARTING || chat.status == ChatStatus.WORKING || chat.status == ChatStatus.STOPPING
    if (chat.inProgress && runs && chat.statusSince != null) return formats.elapsed(now - chat.statusSince!!)
    if (chat.status == ChatStatus.WAITING_FOR_RESET) return ""
    val at = chat.lastActivityAt
    val sameDay = Instant.ofEpochMilli(at).atZone(formats.zone).toLocalDate() == Instant.ofEpochMilli(now).atZone(formats.zone).toLocalDate()
    return if (sameDay && now - at >= HOUR) formats.clock(at) else formats.ago(at, now)
}

/**
 * [text] shortened in the middle (`Bidi.middle`) to the longest form that [fits], so its head
 * and its end both show (DESIGN §5.10: shorten before layout). [text] itself when it fits.
 */
fun fitMiddle(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    var low = 1
    var high = text.length - 1
    var best = Bidi.middle(text, 1)
    while (low <= high) {
        val mid = (low + high) / 2
        val candidate = Bidi.middle(text, mid)
        if (fits(candidate)) {
            best = candidate
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}

/**
 * [text] cut at its end with one `…` to the longest form that [fits], so its head shows; never
 * splits a surrogate pair. [text] itself when it fits.
 */
fun fitEnd(text: String, fits: (String) -> Boolean): String {
    if (fits(text)) return text
    fun cut(n: Int): String {
        var end = n
        if (end > 0 && text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end).trimEnd() + "…"
    }
    var low = 0
    var high = text.length - 1
    var best = cut(0)
    while (low <= high) {
        val mid = (low + high) / 2
        val candidate = cut(mid)
        if (fits(candidate)) {
            best = candidate
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return best
}

/** The engine's name, in Latin letters; null for one this build does not know. */
internal fun engineName(engine: Engine): String? = when (engine) {
    Engine.CODEX -> "Codex"
    Engine.CLAUDE -> "Claude"
    // Ruling 12: another engine shows its name from the contract; an enum name is Latin letters only, so it needs no direction mark.
    Engine.ANTIGRAVITY -> engine.name.lowercase().replaceFirstChar(Char::uppercaseChar)
    Engine.UNKNOWN -> null
}

/** A command, a path or a tool from the node: left to right, unless it is a sentence in Hebrew. */
private fun code(text: String): String = if (containsRtl(text)) Bidi.auto(text) else Bidi.ltr(text)

private const val HOUR = 60 * 60_000L
