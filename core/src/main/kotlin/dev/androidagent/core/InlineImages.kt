/* Copyright (C) 2025-2026 Yoni Raich. SPDX-License-Identifier: AGPL-3.0-only */
package dev.androidagent.core

/** Bound the in-memory part of a turn. Other images travel intact as ordinary files. */
class InlineImages(private val engine: EngineKind) {
    // Base64 and JSON expand the relay payload, with a second copy during encoding.
    private var remaining = 16L * 1024 * 1024

    fun accept(size: Long, extension: String): Boolean {
        if (size !in 0..remaining) return false
        if (engine == EngineKind.CLAUDE &&
            (size > 5L * 1024 * 1024 || extension.lowercase() !in setOf("png", "jpeg", "jpg", "gif", "webp"))) return false
        if (engine == EngineKind.ANTIGRAVITY && extension.lowercase() !in setOf("jpg", "jpeg", "webp", "png")) return false
        remaining -= size
        return true
    }
}
