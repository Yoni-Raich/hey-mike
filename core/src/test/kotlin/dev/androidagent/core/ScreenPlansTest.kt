package dev.androidagent.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenPlansTest {
    private fun args(json: String): JsonObject = Json.parseToJsonElement(json).jsonObject

    @Test fun whatActsOnAReadScreenNeedsItUnchanged() {
        for (name in listOf("tap", "tap_node", "type_text", "swipe", "key"))
            assertTrue(name, ScreenPlans.needsFreshScreen(name, args("{}")))
        assertTrue(ScreenPlans.needsFreshScreen("act_and_observe", args("""{"action":"tap"}""")))
        assertTrue(ScreenPlans.needsFreshScreen("act_plan", args("""{"steps":[{"action":"tap"}]}""")))
        assertTrue(ScreenPlans.needsFreshScreen("shell", args("""{"command":"input tap 5 5"}""")))
    }

    @Test fun readingOrOpeningAScreenDoesNot() {
        for (name in listOf("read_ui", "screenshot", "open_app", "open_intent", "wait_for_change", "install_apk"))
            assertFalse(name, ScreenPlans.needsFreshScreen(name, args("{}")))
        assertFalse(ScreenPlans.needsFreshScreen("act_and_observe", args("""{"action":"open_app"}""")))
        assertFalse(ScreenPlans.needsFreshScreen("act_plan", args("""{"steps":[{"action":"open_app"},{"action":"tap"}]}""")))
        assertFalse(ScreenPlans.needsFreshScreen("shell", args("""{"command":"pm list packages"}""")))
    }
}
