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


package dev.androidagent.desktop.markdown

import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.app.SlotStub
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.MikeType

/*
 * The slots of this group (task A7). Each signature is fixed: the shell calls it, and a phase-B
 * task fills the body but never changes the parameters. `act` in the brief is the three
 * parameters `client`, `ui`, `env`; a body that needs the shared actions makes
 * `AppActions(client, ui, env)`. Until filled, a body draws a labelled stub box (`SlotStub`).
 */

/**
 * A reply in Markdown (ruling 7): each paragraph in its own direction, code left to right, the
 * find [highlights] (ranges of [text]) with the [currentHighlight] one marked, links through
 * [onLink]. [streaming] is true while the reply still arrives.
 */
@Composable
fun MarkdownText(
    text: String,
    streaming: Boolean = false,
    highlights: List<IntRange> = emptyList(),
    currentHighlight: Int = -1,
    onLink: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    SlotStub("MarkdownText", MarkdownTags.markdownText, modifier) {
        BasicText(text, style = MikeType.body.copy(color = LocalMikeColors.current.text))
    }
}

/** A code block: always left to right, a header with the [language] and Copy ([onCopy]). */
@Composable
fun CodeBlock(code: String, language: String?, onCopy: () -> Unit, modifier: Modifier = Modifier) {
    SlotStub("CodeBlock", MarkdownTags.codeBlock, modifier) {
        BasicText(code, style = MikeType.code.copy(color = LocalMikeColors.current.text))
    }
}
