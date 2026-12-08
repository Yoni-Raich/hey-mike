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


package dev.androidagent.desktop.app

import androidx.compose.runtime.Composer
import androidx.compose.ui.Modifier
import dev.androidagent.desktop.components.ComponentTags
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.gallery.CaseList
import dev.androidagent.desktop.gallery.Gallery
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.node.ChatState
import dev.androidagent.node.ChatSummary
import dev.androidagent.node.NodeState
import java.lang.reflect.Method
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The contract between the shell and the thirteen screen groups (task A7): every group has its
 * slots with their exact signatures, its strings in two languages, its tags and its cases list,
 * and no two groups share the first word of a tag.
 */
class SlotsTest {
    private class Group(val pkg: String, val name: String, val slots: Map<String, List<Class<*>>>, val classes: List<String> = emptyList())

    private val node = NodeState::class.java
    private val chat = ChatState::class.java
    private val summary = ChatSummary::class.java
    private val pane = PaneModel::class.java
    private val int = Int::class.javaPrimitiveType!!
    private val boolean = Boolean::class.javaPrimitiveType!!
    private val string = String::class.java
    private val modifier = Modifier::class.java

    /** `act`: the client, the state and the environment, in that order. */
    private val act = listOf(NodeClient::class.java, AppState::class.java, AppEnvironment::class.java)

    private val groups = listOf(
        Group("list", "List", mapOf("ChatList" to listOf(node) + act, "ListSurfaces" to listOf(node) + act)),
        Group(
            "status", "Status",
            mapOf(
                "ListFooter" to listOf(node) + act,
                "StatusSurfaces" to listOf(node) + act,
                "NodePhaseScreen" to listOf(node) + act,
                "NoChatScreen" to listOf(node) + act,
                "EngineNotice" to listOf(node, chat) + act,
            ),
        ),
        Group(
            "markdown", "Markdown",
            mapOf(
                "MarkdownText" to listOf(string, boolean, List::class.java, int, Function1::class.java),
                "CodeBlock" to listOf(string, string, Function0::class.java),
            ),
        ),
        Group(
            "pane", "Pane",
            mapOf(
                "PaneHeader" to listOf(summary, chat, pane, int) + act,
                "PaneState" to listOf(summary, chat, pane) + act,
                "PaneSurfaces" to listOf(node) + act,
            ),
        ),
        Group("messages", "Messages", mapOf("MessageList" to listOf(chat, pane, int) + act)),
        Group("dock", "Dock", mapOf("Dock" to listOf(chat, pane, int) + act)),
        // The composable `chips: @Composable () -> Unit` compiles to a function of (Composer, Int).
        Group("composer", "Composer", mapOf("Composer" to listOf(node, chat, pane, int, Function2::class.java) + act)),
        Group("chips", "Chips", mapOf("ComposerChips" to listOf(node, chat, pane, int) + act, "ChipSurfaces" to listOf(node) + act)),
        Group("side", "Side", mapOf("SideArea" to listOf(node, chat, pane) + act, "NewChatPicker" to listOf(node) + act)),
        Group("firstrun", "FirstRun", mapOf("FirstRun" to listOf(node) + act)),
        Group("settings", "Settings", mapOf("SettingsScreen" to listOf(node, SettingsSection::class.java) + act)),
        Group("overlays", "Overlays", mapOf("Palette" to listOf(node) + act, "KeyMapSheet" to act, "Dialogs" to listOf(node) + act)),
        Group(
            "attention", "Attention",
            mapOf("windowTitle" to listOf(node, MikeStrings::class.java), "Announcer" to listOf(node) + act),
            classes = listOf("NotificationPlanner", "TrayModel"),
        ),
    )

    private val base = "dev.androidagent.desktop"

    @Test
    fun `every group has slots, strings in two languages, tags and a cases list`() {
        val problems = mutableListOf<String>()
        for (group in groups) {
            val slots = runCatching { Class.forName("$base.${group.pkg}.${group.name}SlotsKt") }.getOrNull()
            if (slots == null) {
                problems += "${group.pkg}: no ${group.name}Slots.kt"
            } else {
                for ((slot, types) in group.slots) {
                    val methods = slots.methods.filter { it.name == slot }
                    if (methods.size != 1) {
                        problems += "${group.pkg}.$slot: ${methods.size} functions of that name"
                        continue
                    }
                    val method = methods.single()
                    val composable = method.parameterTypes.contains(Composer::class.java)
                    val wanted = if (composable) types + modifier else types
                    if (params(method) != wanted) problems += "${group.pkg}.$slot: (${params(method).joinToString { it.simpleName }}), wanted (${wanted.joinToString { it.simpleName }})"
                    if (!composable && slot != "windowTitle") problems += "${group.pkg}.$slot is not @Composable"
                }
            }
            for (name in group.classes) {
                if (runCatching { Class.forName("$base.${group.pkg}.$name") }.isFailure) problems += "${group.pkg}: no class $name"
            }

            val strings = runCatching { Class.forName("$base.${group.pkg}.${group.name}Strings") }.getOrNull()
            if (strings == null || !strings.isInterface) {
                problems += "${group.pkg}: no interface ${group.name}Strings"
            } else {
                for ((language, suffix) in listOf(Language.ENGLISH to "En", Language.HEBREW to "He")) {
                    val impl = runCatching { Class.forName("$base.${group.pkg}.${group.name}Strings$suffix").getField("INSTANCE").get(null) }.getOrNull()
                    if (impl == null || !strings.isInstance(impl)) {
                        problems += "${group.pkg}: no object ${group.name}Strings$suffix"
                        continue
                    }
                    val getter = MikeStrings::class.java.methods.firstOrNull { it.parameterCount == 0 && it.returnType == strings }
                    if (getter == null) {
                        problems += "MikeStrings has no member of type ${group.name}Strings"
                    } else if (getter.invoke(MikeStrings.of(language)) !== impl) {
                        problems += "MikeStrings.of($language).${getter.name} is not ${group.name}Strings$suffix"
                    }
                }
            }

            if (tagsOf("$base.${group.pkg}.${group.name}Tags") == null) problems += "${group.pkg}: no object ${group.name}Tags"

            val cases = runCatching { Class.forName("$base.gallery.cases.${group.name}Cases").getField("INSTANCE").get(null) }.getOrNull()
            if (cases !is CaseList) {
                problems += "${group.pkg}: no object ${group.name}Cases : CaseList"
            } else if (Gallery.groups.none { it === cases }) {
                problems += "${group.name}Cases is not in Gallery.groups"
            }
        }
        assertEquals(emptyList<String>(), problems)
        assertEquals(13, groups.size)
    }

    @Test
    fun `no tag is used by two groups`() {
        val objects = groups.map { "${it.pkg}:${it.name}Tags" to "$base.${it.pkg}.${it.name}Tags" } +
            listOf("app:ShellTags" to ShellTags::class.java.name, "components:ComponentTags" to ComponentTags::class.java.name)
        val words = objects.associate { (owner, type) ->
            val tags = tagsOf(type)
            assertNotNull("no tags object $type", tags)
            assertTrue("$owner has no tag", tags!!.isNotEmpty())
            owner to tags.map { it.substringBefore(':') }.toSet()
        }
        val clashes = mutableListOf<String>()
        val owners = words.keys.toList()
        for (i in owners.indices) for (j in i + 1 until owners.size) {
            val shared = words.getValue(owners[i]) intersect words.getValue(owners[j])
            if (shared.isNotEmpty()) clashes += "${owners[i]} and ${owners[j]} share $shared"
        }
        assertEquals(emptyList<String>(), clashes)
    }

    @Test
    fun `the tags of the shell and the pane are the ones the brief names`() {
        assertEquals("pane:chip:2", dev.androidagent.desktop.pane.PaneTags.chip(2))
        assertEquals("pane:stop:1", dev.androidagent.desktop.pane.PaneTags.stop(1))
        assertEquals("chatRow:chat-1", dev.androidagent.desktop.list.ListTags.chatRow("chat-1"))
        assertEquals("composer:0", dev.androidagent.desktop.composer.ComposerTags.composer(0))
        assertEquals("approval:allow", dev.androidagent.desktop.dock.DockTags.approvalAllow)
        assertSame(dev.androidagent.desktop.list.ListStringsEn, MikeStrings.of(Language.ENGLISH).list)
    }

    /** The parameters a caller passes: a composable's own come before the `Composer`. */
    private fun params(method: Method): List<Class<*>> = method.parameterTypes.takeWhile { it != Composer::class.java }

    /**
     * Every tag of a tags object: each `String` constant and property, and the result of each
     * function whose parameters are strings or numbers, called with "x" and 0.
     */
    private fun tagsOf(type: String): List<String>? {
        val cls = runCatching { Class.forName(type) }.getOrNull() ?: return null
        val instance = runCatching { cls.getField("INSTANCE").get(null) }.getOrNull() ?: return null
        val out = mutableListOf<String>()
        for (field in cls.declaredFields) {
            if (field.type == String::class.java && java.lang.reflect.Modifier.isStatic(field.modifiers)) {
                field.isAccessible = true
                (field.get(null) as? String)?.let { out += it }
            }
        }
        for (method in cls.declaredMethods) {
            if (method.returnType != String::class.java || !java.lang.reflect.Modifier.isPublic(method.modifiers)) continue
            val types = method.parameterTypes
            if (!types.all { it == String::class.java || it == Int::class.javaPrimitiveType }) continue
            val args = types.map<Class<*>, Any> { if (it == String::class.java) "x" else 0 }.toTypedArray()
            out += method.invoke(instance, *args) as String
        }
        return out.distinct()
    }
}
