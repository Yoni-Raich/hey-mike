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
 * Only one anchored surface, one dialog and one toast stack are drawn at a time in a window, so
 * these tags are unique while their surface is open.
 */
object ComponentTags {
    /** The surface of [Anchored] (a menu, a popover). */
    const val anchored = "overlay:anchored"

    /** The invisible layer behind an anchored surface that takes an outside click and closes it. */
    const val outside = "overlay:outside"

    /** The scrim behind a dialog; a click on it reaches nothing. */
    const val scrim = "overlay:scrim"

    /** A [Menu]. */
    const val menu = "menu"

    /** The [index]th item of a [Menu], counting every item, disabled ones too, from 0. */
    fun menuItem(index: Int): String = "menu:item:$index"

    /** A [DialogFrame], the node with the Dialog role. */
    const val dialog = "dialog"
    const val dialogTitle = "dialog:title"
    const val dialogPrimary = "dialog:primary"
    const val dialogSecondary = "dialog:secondary"

    /** A [ToastStack]'s column, and its toasts from the top, from 0. */
    const val toastStack = "toast:stack"
    fun toast(index: Int): String = "toast:$index"
    fun toastAction(index: Int): String = "toast:$index:action"

    /** The tooltip that is showing. */
    const val tooltip = "tooltip"

    /** The [index]th tab of [Tabs] and segment of [SegmentedControl], from 0. */
    fun tab(index: Int): String = "tab:$index"
    fun segment(index: Int): String = "segment:$index"
}
