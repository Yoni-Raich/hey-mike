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

package dev.androidagent.desktop.components

/**
 * The test tags the shared components put on their own parts, so a test of any area finds a
 * menu, a dialog or a toast the same way. A component never puts a tag on what its caller
 * passes in: give your own controls your own tags (DESIGN §11, `chatRow:<id>`).
 *
 * **The scheme.** A component that tags its parts takes a `tag` parameter, which names the
 * whole and prefixes every part: `<tag>:<part>`. The default is the constant here, so with no
 * `tag` a menu is `menu` and its items `menu:item:0`. When two of one kind are on the screen at
 * once (the tabs of two panes), give each its own `tag` and find its parts with the functions
 * here: `ComponentTags.tab(0, "pane1:tabs")` is `pane1:tabs:0`.
 *
 * The layer's own parts ([anchored], [outside], [scrim], [tooltip]) take no prefix: one of each
 * is open at a time, except that a surface opened inside a dialog sits above it with its own.
 */
object ComponentTags {
    /** The surface of [Anchored] (a menu, a popover). */
    const val anchored = "overlay:anchored"

    /** The invisible layer behind an anchored surface that takes an outside click and closes it. */
    const val outside = "overlay:outside"

    /** The scrim behind a dialog; a click on it reaches nothing. */
    const val scrim = "overlay:scrim"

    /** The tooltip that is showing. */
    const val tooltip = "tooltip"

    /** A [Menu]'s default tag. */
    const val menu = "menu"

    /** The [index]th item of a [Menu] (only items count, disabled ones too), from 0. */
    fun menuItem(index: Int, menu: String = ComponentTags.menu): String = "$menu:item:$index"

    /** A [DialogFrame]'s default tag: the node with the Dialog role. */
    const val dialog = "dialog"
    fun dialogTitle(dialog: String = ComponentTags.dialog): String = "$dialog:title"
    fun dialogPrimary(dialog: String = ComponentTags.dialog): String = "$dialog:primary"
    fun dialogSecondary(dialog: String = ComponentTags.dialog): String = "$dialog:secondary"

    /** A [ToastStack]'s default tag. */
    const val toasts = "toast"
    fun toastStack(toasts: String = ComponentTags.toasts): String = "$toasts:stack"

    /** The [index]th toast from the top, from 0, and its action. */
    fun toast(index: Int, toasts: String = ComponentTags.toasts): String = "$toasts:$index"
    fun toastAction(index: Int, toasts: String = ComponentTags.toasts): String = "$toasts:$index:action"

    /** [Tabs]' and [SegmentedControl]'s default tags, and their [index]th tab or segment from 0. */
    const val tabs = "tab"
    const val segments = "segment"
    fun tab(index: Int, tabs: String = ComponentTags.tabs): String = "$tabs:$index"
    fun segment(index: Int, segments: String = ComponentTags.segments): String = "$segments:$index"
}
