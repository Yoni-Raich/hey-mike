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
class JevSettingsStoreTest {
    @Test fun optInIsExplicitAndChangingTheKeyRevokesPriorAccess() {
        val app = RuntimeEnvironment.getApplication()
        val changes = mutableListOf<Boolean>()
        val box = object : SecretBox {
            override fun seal(plain: ByteArray) = plain.reversedArray()
            override fun open(sealed: ByteArray) = sealed.reversedArray()
        }
        fun store() = JevSettingsStore(app, box) { changes += it }
        val file = File(app.noBackupFilesDir, "jev-settings.bin")
        val settings = store()
        assertEquals(JevStatus.EMPTY, settings.status.value)
        assertTrue(runCatching { settings.save("bad key") }.isFailure)
        settings.save("  first-token  ")
        assertFalse(file.readText().contains("first-token"))
        assertNull(store().active())
        settings.enable(true)
        val initial = settings.active()
        assertEquals("first-token", store().active()?.key)
        settings.enable(false)
        assertNull(store().active())
        settings.enable(true)
        assertNotSame(initial, settings.active())
        settings.save("new-token")
        assertNull(settings.active())
        settings.enable(true)
        assertEquals("new-token", settings.active()?.key)
        settings.remove()
        assertFalse(file.exists())
        assertNull(store().active())
        assertEquals(listOf(true, false, true, false, true, false), changes)
    }
}
