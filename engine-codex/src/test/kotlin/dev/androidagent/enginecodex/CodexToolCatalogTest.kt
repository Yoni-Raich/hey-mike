package dev.androidagent.enginecodex

import dev.androidagent.core.ToolDefinition
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class CodexToolCatalogTest {
    @Test fun onlyTheOriginalThreadAndItsCompleteCatalogMatch() {
        val workspace = Files.createTempDirectory("mike-tool-catalog").toFile()
        try {
            val catalog = CodexToolCatalog(workspace)
            val first = ToolDefinition("device_status", "Status", buildJsonObject { put("type", "object") })
            val second = ToolDefinition("account_read", "Account reads", buildJsonObject { put("type", "object") })
            assertFalse(catalog.matches("old", listOf(first)))
            catalog.record("thread", listOf(first, second))
            assertTrue(catalog.matches("thread", listOf(second, first)))
            assertFalse(catalog.matches("old", listOf(first, second)))
            assertFalse(catalog.matches("thread", listOf(first)))
            assertFalse(catalog.matches("thread", listOf(first, second.copy(description = "New contract"))))

            // The chat goes on in a copy; the thread it left can still be gone back to.
            catalog.record("copy", listOf(first))
            assertTrue(catalog.matches("copy", listOf(first)))
            assertTrue(catalog.matches("thread", listOf(first, second)))
            catalog.record("thread", listOf(first))
            assertTrue(catalog.matches("thread", listOf(first)))
            repeat(60) { catalog.record("later-$it", listOf(first)) }
            assertTrue(catalog.matches("later-59", listOf(first)) && catalog.matches("later-9", listOf(first)))
            assertFalse("the file does not grow for ever", catalog.matches("later-8", listOf(first)))
        } finally { workspace.deleteRecursively() }
    }
}
