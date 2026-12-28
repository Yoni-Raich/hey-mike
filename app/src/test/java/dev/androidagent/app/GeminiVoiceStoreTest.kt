package dev.androidagent.app

import android.app.Application
import dev.androidagent.remote.SecretBox
import java.io.File
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 35], application = Application::class, manifest = Config.NONE)
class GeminiVoiceStoreTest {
    @Test fun theKeyIsSealedAndUsedOnlyWhileGeminiIsChosen() {
        val app = RuntimeEnvironment.getApplication()
        var readable = true
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain.reversedArray()
            override fun open(sealed: ByteArray) = sealed.also { check(readable) }.reversedArray()
        }
        fun store() = GeminiVoiceStore(app, box)
        val file = File(app.noBackupFilesDir, "gemini-voice.bin")
        val settings = store()
        assertEquals(GeminiVoiceStatus.EMPTY, settings.status.value)
        assertFalse(settings.on)
        assertTrue(runCatching { settings.choose(true) }.isFailure)
        val refused = runCatching { settings.save("bad key", true) }.exceptionOrNull()
        assertFalse(refused!!.message!!.contains("bad key"))
        assertFalse(file.exists())
        settings.save("  first-key  ", on = true)
        assertFalse(file.readText().contains("first-key"))
        assertEquals("first-key", store().active())
        settings.choose(false)
        assertNull(settings.active())
        assertEquals(GeminiVoiceStatus.OFF, store().status.value)
        settings.choose(true)
        assertEquals("first-key", store().active())
        readable = false
        assertEquals(GeminiVoiceStatus.UNREADABLE, store().status.value)
        assertFalse(store().on)
        settings.remove()
        assertFalse(file.exists())
        assertEquals(GeminiVoiceStatus.EMPTY, settings.status.value)
        assertNull(settings.active())
    }
}
