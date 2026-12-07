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

package dev.androidagent.node

import dev.androidagent.core.EngineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.isSubclassOf
import kotlin.reflect.full.memberProperties

class RemoteViewTest {
    @Test fun signInMaterialDoesNotLeaveTheNode() {
        val codex = EngineState(
            kind = EngineKind.CODEX,
            signIn = SignIn.InProgress(loginUrl = "https://x", userCode = "ABCD-1234", needsPastedCode = false),
            busy = true,
        )
        val full = fullNodeState()
        val state = full.copy(engines = listOf(codex) + full.engines)

        val remote = state.forRemote()

        val cleared = codex.copy(signIn = SignIn.InProgress(loginUrl = null, userCode = null, needsPastedCode = false))
        assertEquals(state.copy(engines = listOf(cleared) + full.engines), remote)
    }

    /** A field of type [SignIn] outside `EngineState.signIn` would leave the node unless `forRemote()` learns of it. */
    @Test fun signInAppearsOnlyWhereForRemoteLooks() {
        val walk = SignInWalk()
        walk.visitClass(NodeState::class)
        assertTrue("the walk reached EngineState", EngineState::class in walk.seen)
        assertEquals(setOf("EngineState.signIn"), walk.found)
    }

    /** Walks data classes, and the type arguments of lists and maps, noting every property of a [SignIn] type. */
    private class SignInWalk {
        val found = mutableSetOf<String>()
        val seen = mutableSetOf<KClass<*>>()

        fun visitClass(type: KClass<*>) {
            if (!seen.add(type)) return
            for (property in type.memberProperties) {
                visitType(property.returnType, "${type.simpleName}.${property.name}")
            }
        }

        private fun visitType(type: KType, where: String) {
            val classifier = type.classifier as? KClass<*>
            if (classifier != null && classifier.isSubclassOf(SignIn::class)) {
                found += where
            } else if (classifier != null && classifier.isData) {
                visitClass(classifier)
            }
            type.arguments.mapNotNull { it.type }.forEach { visitType(it, where) }
        }
    }

    @Test fun aLocalOnlyIntentIsNotAllowedFromARemoteUi() {
        val setPermission = SetPermission(id = "i", chatId = "c", level = PermissionLevel.FULL)
        assertFalse(setPermission.allowedFrom(remote = true))
        assertTrue(setPermission.allowedFrom(remote = false))

        val rename = RenameChat(id = "i", chatId = "c", title = "New")
        assertTrue(rename.allowedFrom(remote = true))
        assertTrue(rename.allowedFrom(remote = false))
    }
}
