/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.app

import android.content.Context
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/**
 * Persistent device UUID for this Android phone, stored under `noBackupFilesDir/node-id`.
 * Kept strictly separate from display names, SSH entries, IP addresses, and provider accounts.
 */
object DeviceIdentity {
    private const val FILE_NAME = "node-id"

    fun of(context: Context): String = of(context.noBackupFilesDir)

    @Synchronized
    fun of(directory: File): String {
        val file = File(directory, FILE_NAME)
        val saved = runCatching { file.readText(Charsets.UTF_8).trim() }.getOrNull()
        if (saved != null && isUuid(saved)) return saved
        val id = UUID.randomUUID().toString()
        save(file, id)
        return id
    }

    private fun isUuid(text: String): Boolean =
        text.length == 36 && runCatching { UUID.fromString(text).toString() == text }.getOrDefault(false)

    private fun save(file: File, id: String) {
        val folder = checkNotNull(file.absoluteFile.parentFile) { "Missing parent directory for $file" }
        Files.createDirectories(folder.toPath())
        val temporary = File.createTempFile("node-id", ".tmp", folder)
        try {
            temporary.writeText(id, Charsets.UTF_8)
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }
}
