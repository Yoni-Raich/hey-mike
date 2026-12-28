package dev.androidagent.app

import android.content.Context
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import dev.androidagent.core.JevClient
import dev.androidagent.core.JevCredential
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

enum class JevStatus(val label: String) {
    EMPTY("Off · Add your TypeSafe key"), OFF("Off · Key saved"), ON("On · Personal key"),
    UNREADABLE("Off · Replace or remove the unreadable key")
}

class JevSettingsStore(
    context: Context,
    private val box: dev.androidagent.remote.SecretBox = KeystoreSecretBox("hey_mike_jev"),
    private val refresh: (Boolean) -> Unit,
) {
    private val file = File(context.noBackupFilesDir, "jev-settings.bin")
    @Volatile private var current: JevCredential? = null
    private val state = MutableStateFlow(load())
    val status = state.asStateFlow()
    fun active() = current

    private fun load(): JevStatus = try {
        val bytes = box.open(file.readBytes())
        val saved = JevCredential(bytes.decodeToString(startIndex = 1))
        if (bytes.first() == 1.toByte()) {
            current = saved
            JevStatus.ON
        } else JevStatus.OFF
    } catch (_: Exception) {
        if (file.exists()) JevStatus.UNREADABLE else JevStatus.EMPTY
    }

    private fun savedKey() = box.open(file.readBytes()).decodeToString(startIndex = 1)

    @Synchronized fun save(input: String) = write(JevCredential(input.trim()), false)
    @Synchronized fun enable(on: Boolean) = write(JevCredential(savedKey()), on)

    private fun write(value: JevCredential, on: Boolean) {
        val bytes = box.seal(byteArrayOf(if (on) 1 else 0) + value.key.encodeToByteArray())
        val stage = Files.createTempFile(file.parentFile!!.toPath(), "jev-", ".tmp")
        try {
            Files.write(stage, bytes)
            Files.move(stage, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(stage)
        }
        publish(if (on) value else null, if (on) JevStatus.ON else JevStatus.OFF)
    }

    @Synchronized fun remove() {
        file.delete()
        check(!file.exists())
        publish(null, JevStatus.EMPTY)
    }

    private fun publish(value: JevCredential?, status: JevStatus) {
        val changed = (current == null) != (value == null)
        current = value
        state.value = status
        if (changed) refresh(value != null)
    }

    suspend fun testKey() {
        val reply = JevClient.http(savedKey()).ask(JevClient.DEFAULT_MODEL, JsonPrimitive("2 + 2 = 4"),
            buildJsonObject {
                put("correct", buildJsonObject {
                    put("type", "noul")
                    put("instructions", "Is the equation correct?")
                })
            })
        check(reply.answers["correct"]?.noul != null)
    }
}
