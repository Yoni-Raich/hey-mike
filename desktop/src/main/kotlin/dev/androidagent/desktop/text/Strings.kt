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


package dev.androidagent.desktop.text

import dev.androidagent.desktop.app.ShellStrings
import dev.androidagent.desktop.app.ShellStringsEn
import dev.androidagent.desktop.app.ShellStringsHe
import dev.androidagent.desktop.list.ListStrings
import dev.androidagent.desktop.list.ListStringsEn
import dev.androidagent.desktop.list.ListStringsHe
import dev.androidagent.desktop.status.StatusStrings
import dev.androidagent.desktop.status.StatusStringsEn
import dev.androidagent.desktop.status.StatusStringsHe
import dev.androidagent.desktop.markdown.MarkdownStrings
import dev.androidagent.desktop.markdown.MarkdownStringsEn
import dev.androidagent.desktop.markdown.MarkdownStringsHe
import dev.androidagent.desktop.pane.PaneStrings
import dev.androidagent.desktop.pane.PaneStringsEn
import dev.androidagent.desktop.pane.PaneStringsHe
import dev.androidagent.desktop.messages.MessagesStrings
import dev.androidagent.desktop.messages.MessagesStringsEn
import dev.androidagent.desktop.messages.MessagesStringsHe
import dev.androidagent.desktop.dock.DockStrings
import dev.androidagent.desktop.dock.DockStringsEn
import dev.androidagent.desktop.dock.DockStringsHe
import dev.androidagent.desktop.composer.ComposerStrings
import dev.androidagent.desktop.composer.ComposerStringsEn
import dev.androidagent.desktop.composer.ComposerStringsHe
import dev.androidagent.desktop.chips.ChipsStrings
import dev.androidagent.desktop.chips.ChipsStringsEn
import dev.androidagent.desktop.chips.ChipsStringsHe
import dev.androidagent.desktop.side.SideStrings
import dev.androidagent.desktop.side.SideStringsEn
import dev.androidagent.desktop.side.SideStringsHe
import dev.androidagent.desktop.firstrun.FirstRunStrings
import dev.androidagent.desktop.firstrun.FirstRunStringsEn
import dev.androidagent.desktop.firstrun.FirstRunStringsHe
import dev.androidagent.desktop.settings.SettingsStrings
import dev.androidagent.desktop.settings.SettingsStringsEn
import dev.androidagent.desktop.settings.SettingsStringsHe
import dev.androidagent.desktop.overlays.OverlaysStrings
import dev.androidagent.desktop.overlays.OverlaysStringsEn
import dev.androidagent.desktop.overlays.OverlaysStringsHe
import dev.androidagent.desktop.attention.AttentionStrings
import dev.androidagent.desktop.attention.AttentionStringsEn
import dev.androidagent.desktop.attention.AttentionStringsHe

/** The interface languages. Hebrew mirrors the window (DESIGN §5.10). */
enum class Language(val rtl: Boolean) { ENGLISH(false), HEBREW(true) }

/**
 * Every text the user reads, one member per group (ruling 5): an interface per group with an
 * English and a Hebrew object. A group reuses a word of [core] instead of writing it again.
 * Read it through `LocalStrings`. Texts with a number in them are functions.
 *
 * Every group already has its member here (task A7); a screen task fills its own
 * `<group>/<G>Strings.kt` and never edits this file. `StringsTest` walks every member.
 */
class MikeStrings(val language: Language, val core: CoreStrings) {
    /** The shell's own texts: the regions, the splitters, the list button (task A7). */
    val shell: ShellStrings get() = if (language.rtl) ShellStringsHe else ShellStringsEn
    val list: ListStrings get() = if (language.rtl) ListStringsHe else ListStringsEn
    val status: StatusStrings get() = if (language.rtl) StatusStringsHe else StatusStringsEn
    val markdown: MarkdownStrings get() = if (language.rtl) MarkdownStringsHe else MarkdownStringsEn
    val pane: PaneStrings get() = if (language.rtl) PaneStringsHe else PaneStringsEn
    val messages: MessagesStrings get() = if (language.rtl) MessagesStringsHe else MessagesStringsEn
    val dock: DockStrings get() = if (language.rtl) DockStringsHe else DockStringsEn
    val composer: ComposerStrings get() = if (language.rtl) ComposerStringsHe else ComposerStringsEn
    val chips: ChipsStrings get() = if (language.rtl) ChipsStringsHe else ChipsStringsEn
    val side: SideStrings get() = if (language.rtl) SideStringsHe else SideStringsEn
    val firstRun: FirstRunStrings get() = if (language.rtl) FirstRunStringsHe else FirstRunStringsEn
    val settings: SettingsStrings get() = if (language.rtl) SettingsStringsHe else SettingsStringsEn
    val overlays: OverlaysStrings get() = if (language.rtl) OverlaysStringsHe else OverlaysStringsEn
    val attention: AttentionStrings get() = if (language.rtl) AttentionStringsHe else AttentionStringsEn

    companion object {
        private val english = MikeStrings(Language.ENGLISH, CoreStringsEn)
        private val hebrew = MikeStrings(Language.HEBREW, CoreStringsHe)

        fun of(language: Language): MikeStrings = when (language) {
            Language.ENGLISH -> english
            Language.HEBREW -> hebrew
        }
    }
}
