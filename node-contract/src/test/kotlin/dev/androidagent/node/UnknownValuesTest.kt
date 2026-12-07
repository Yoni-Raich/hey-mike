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

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.SetSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.serializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlin.reflect.KClass
import kotlin.reflect.KType
import kotlin.reflect.full.memberProperties
import kotlin.reflect.full.starProjectedType

/** A plain class: the walk cannot see its fields as a data class's. */
@Serializable private class Unwalkable(val stage: RunStage)

/** A value class. */
@Serializable @JvmInline private value class Wrapped(val engine: Engine)

/** A value or a kind added by a newer node never makes a state unreadable. */
class UnknownValuesTest {
    private fun serializerOf(type: KClass<*>): KSerializer<Any?> = ContractJson.serializersModule.serializer(type.starProjectedType)

    /** Decoding a name [type] does not have gives its `UNKNOWN`, which is its last entry. */
    private fun assertReadsUnknownName(type: KClass<*>) {
        val entries = type.java.enumConstants.map { it as Enum<*> }
        assertEquals("$type: UNKNOWN is the last entry", "UNKNOWN", entries.last().name)
        val value = ContractJson.decodeFromString(serializerOf(type), "\"NOT_A_VALUE_OF_ANY_VERSION\"") as Enum<*>
        assertEquals("$type", "UNKNOWN", value.name)
    }

    /** Decoding an unknown discriminator of [type] gives its `Unrecognized`. */
    private fun assertReadsUnknownKind(type: KClass<*>) {
        val value = ContractJson.decodeFromString(serializerOf(type), """{"type":"notAKindOfAnyVersion","id":"x","extra":{"a":1}}""")!!
        assertEquals("$type", "Unrecognized", value::class.simpleName)
        assertTrue("$type", value::class in finalSubclasses(type))
    }

    /** Every enum and sealed type reachable from a class, through data classes, sealed types and type arguments. */
    private class Walk {
        val enums = mutableSetOf<KClass<*>>()
        val sealed = mutableSetOf<KClass<*>>()
        private val seen = mutableSetOf<KClass<*>>()

        fun visitClass(type: KClass<*>) {
            if (!seen.add(type)) return
            when {
                type.java.isEnum -> enums += type
                type.isSealed -> {
                    sealed += type
                    finalSubclasses(type).forEach { visitClass(it) }
                }
                type.isData || type.objectInstance != null -> type.memberProperties.forEach { visitType(it.returnType) }
                type.java.isAnnotationPresent(Serializable::class.java) || type.qualifiedName.orEmpty().startsWith("dev.androidagent.") ->
                    fail("The walk does not know how to walk $type; teach it, so no corner of the wire goes unchecked")
            }
        }

        private fun visitType(type: KType) {
            (type.classifier as? KClass<*>)?.let { visitClass(it) }
            type.arguments.mapNotNull { it.type }.forEach { visitType(it) }
        }
    }

    @Test fun everyEnumAndSealedTypeOfTheStateReadsAnUnknownValue() {
        val walk = Walk()
        walk.visitClass(NodeState::class)
        walk.visitClass(ChatState::class)
        // The answers are not reachable from the two states.
        walk.visitClass(IntentResult::class)
        walk.visitClass(QueryResult::class)

        // The walk reaches the corners: a map key, a set element, a nullable field, a sealed type.
        assertTrue(walk.enums.containsAll(
            setOf(Engine::class, ChatStatus::class, Delivery::class, ApprovalChoice::class, ApprovalKind::class,
                QueueHoldReason::class, LimitStage::class, RunResult::class, RuntimeStage::class, FileRoot::class,
                RefusalCode::class),
        ))
        assertTrue(walk.sealed.containsAll(setOf(SignIn::class, IntentResult::class, QueryResult::class)))

        walk.enums.forEach { assertReadsUnknownName(it) }
        walk.sealed.forEach { assertReadsUnknownKind(it) }
    }

    @Test fun everyEnumOfTheContractReadsAnUnknownName() {
        val enums = listOf(
            Engine::class, RunStage::class, RunResult::class, RuntimeStage::class, LimitStage::class, NodePhase::class,
            ChatStatus::class, NodeKind::class, PermissionLevel::class, UpdatePhase::class, Delivery::class,
            DeliveryForce::class, ComposerBlock::class, ApprovalChoice::class, FileRoot::class, FileChange::class,
            RefusalCode::class, ApprovalKind::class, QueueHoldReason::class,
        )
        enums.forEach { assertReadsUnknownName(it) }
    }

    @Test fun anEnumReadsAnUnknownNameAsAFieldAnElementAndAMapKey() {
        assertEquals(PairedNode("n", "Watch", NodeKind.UNKNOWN, true),
            ContractJson.decodeFromString<PairedNode>("""{"id":"n","name":"Watch","kind":"WATCH","reachable":true}"""))
        assertEquals(listOf(Engine.CODEX, Engine.UNKNOWN),
            ContractJson.decodeFromString(ListSerializer(Engine.serializer()), """["CODEX","GEMINI"]"""))
        assertEquals(setOf(Delivery.SEND, Delivery.UNKNOWN),
            ContractJson.decodeFromString(SetSerializer(Delivery.serializer()), """["SEND","TELEPATHY"]"""))
        val map = MapSerializer(Engine.serializer(), String.serializer())
        assertEquals(mapOf(Engine.CODEX to "a", Engine.UNKNOWN to "b"), ContractJson.decodeFromString(map, """{"CODEX":"a","GEMINI":"b"}"""))
        assertEquals("""{"CLAUDE":"a"}""", ContractJson.encodeToString(map, mapOf(Engine.CLAUDE to "a")))
    }

    @Test fun anUnknownUiRequestKeepsItsId() {
        assertEquals(UiRequest.Unrecognized("r7"),
            ContractJson.decodeFromString<UiRequest>("""{"type":"openBrowser","id":"r7","url":"https://x"}"""))
        // The discriminator need not come first.
        assertEquals(UiRequest.Unrecognized("r8"),
            ContractJson.decodeFromString<UiRequest>("""{"id":"r8","url":"https://x","type":"openBrowser"}"""))
    }

    @Test fun anUnknownQueryResultAndSignInAreUnrecognized() {
        assertEquals(QueryResult.Unrecognized, ContractJson.decodeFromString<QueryResult>("""{"type":"graph","nodes":[1,2]}"""))
        assertEquals(SignIn.Unrecognized, ContractJson.decodeFromString<SignIn>("""{"type":"passkey","hint":"x"}"""))
        assertReadsUnknownKind(UiRequest::class)
        assertReadsUnknownKind(QueryResult::class)
    }

    @Test fun anUnknownIntentResultIsUnrecognizedBareAndInsideAnOutcome() {
        assertEquals(IntentResult.Unrecognized("i1"), ContractJson.decodeFromString<IntentResult>("""{"type":"deferred","intentId":"i1","until":5}"""))
        assertEquals(IntentResult.Unrecognized(), ContractJson.decodeFromString<IntentResult>("""{"type":"deferred"}"""))
        // The JSON a reviewer proved unreadable before IntentResult had an Unrecognized.
        assertEquals(QueryResult.Outcome(IntentResult.Unrecognized()),
            ContractJson.decodeFromString<QueryResult>("""{"type":"outcome","result":{"type":"deferred"}}"""))
        // A known kind still reads as itself.
        assertEquals(QueryResult.Outcome(IntentResult.Accepted("i2", "c9")),
            ContractJson.decodeFromString<QueryResult>("""{"type":"outcome","result":{"type":"accepted","intentId":"i2","value":"c9"}}"""))
    }

    @Test fun theWalkRefusesAClassItCannotWalk() {
        val failure = runCatching { Walk().visitClass(Unwalkable::class) }.exceptionOrNull()
        assertTrue("$failure", failure is AssertionError)
        val value = runCatching { Walk().visitClass(Wrapped::class) }.exceptionOrNull()
        assertTrue("$value", value is AssertionError)
    }

    @Test fun aNodeStateFromANewerNodeIsReadable() {
        val text = """
            {
              "phase": "READY",
              "chats": [
                {"id":"c1","title":"New","homeNodeId":"n","engine":"GEMINI","createdAt":1,"lastActivityAt":2,
                 "status":"DREAMING","needsYou":true,"futureField":[1,2]},
                {"id":"c2","title":"Old","homeNodeId":"n","engine":"CODEX","createdAt":3,"lastActivityAt":4,"status":"DONE"}
              ],
              "engines": [
                {"kind":"CLAUDE","signIn":{"type":"passkey","hint":"x"}},
                {"kind":"CODEX","runtime":{"stage":"READY"},"signIn":{"type":"signedIn","label":"me@example.com"}}
              ],
              "settings": {"nodeName":"Desk","engineDefaults":{"GEMINI":{"model":"g"},"CODEX":{"model":"gpt","effort":"low"}}}
            }
        """.trimIndent()

        val state = ContractJson.decodeFromString<NodeState>(text)

        assertEquals(NodePhase.READY, state.phase)
        assertEquals(
            ChatSummary(
                id = "c1", title = "New", homeNodeId = "n", engine = Engine.UNKNOWN, createdAt = 1, lastActivityAt = 2,
                status = ChatStatus.UNKNOWN, needsYou = true,
            ),
            state.chats[0],
        )
        assertEquals(
            ChatSummary(id = "c2", title = "Old", homeNodeId = "n", engine = Engine.CODEX, createdAt = 3, lastActivityAt = 4, status = ChatStatus.DONE),
            state.chats[1],
        )
        assertEquals(EngineState(kind = Engine.CLAUDE, signIn = SignIn.Unrecognized), state.engines[0])
        assertEquals(
            EngineState(kind = Engine.CODEX, runtime = RuntimeView(RuntimeStage.READY), signIn = SignIn.SignedIn("me@example.com")),
            state.engines[1],
        )
        assertTrue(state.engines[1].ready)
        assertEquals("Desk", state.settings.nodeName)
        assertEquals(
            mapOf(Engine.UNKNOWN to EngineDefault(model = "g"), Engine.CODEX to EngineDefault("gpt", "low")),
            state.settings.engineDefaults,
        )
    }

    @Test fun aChatStateFromANewerNodeIsReadable() {
        val text = """
            {
              "chatId": "c",
              "messages": [{"id":"m1","role":"user","text":"Hi","createdAt":5}],
              "run": {
                "stage": "DANCING",
                "runId": "r",
                "approval": {"id":"a1","kind":"PAYMENT","title":"Pay","summary":"Pay 5","choices":["ALLOW","ALLOW_FOREVER"]}
              },
              "composer": {"delivery":"STEER","choices":["STEER","TELEPATHY"],"canStop":true},
              "queueHeld": true,
              "queueHoldReason": "SLEEPING"
            }
        """.trimIndent()

        val state = ContractJson.decodeFromString<ChatState>(text)

        assertEquals(listOf(ChatMessageView("m1", MessageRole.USER, "Hi", 5)), state.messages)
        assertEquals(RunStage.UNKNOWN, state.run.stage)
        assertEquals("r", state.run.runId)
        assertEquals(
            ApprovalCard(
                id = "a1", kind = ApprovalKind.UNKNOWN, title = "Pay", summary = "Pay 5",
                choices = setOf(ApprovalChoice.ALLOW, ApprovalChoice.UNKNOWN),
            ),
            state.run.approval,
        )
        assertEquals(ComposerState(delivery = Delivery.STEER, choices = setOf(Delivery.STEER, Delivery.UNKNOWN), canStop = true), state.composer)
        assertTrue(state.queueHeld)
        assertEquals(QueueHoldReason.UNKNOWN, state.queueHoldReason)
    }
}
