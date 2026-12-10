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


package dev.androidagent.desktop.messages

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.node.FileRef
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image

/**
 * The 32 thumbnails of image attachments (DESIGN §5.8). A thumbnail is read and decoded with
 * Skia on the IO threads, never on the UI thread; only for an image type, only through
 * `NodeClient.localFile` (so only on a local node), and never for a file over [MAX_BYTES], by
 * what the node says or by what is on disk. Anything that fails gives no thumbnail, quietly: the
 * chip stays.
 *
 * Decoded results, a missing one included, are kept by file in a small cache shared by every
 * pane, guarded by its own lock; a message keeps its thumbnail when it scrolls out and back.
 */
internal object Thumbnails {
    /** No file larger than this is read (20 MB). */
    const val MAX_BYTES: Long = 20L * 1024 * 1024

    private const val CACHE_SIZE = 64

    /** File to its thumbnail; a null value is a file that gives none. Guarded by itself. */
    private val cache = object : LinkedHashMap<FileRef, ImageBitmap?>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FileRef, ImageBitmap?>?) = size > CACHE_SIZE
    }

    /** True when [ref] is of an image type: only those get a thumbnail. */
    fun isImage(ref: FileRef): Boolean = ref.mimeType?.lowercase()?.startsWith("image/") == true

    /** The thumbnail of [ref] when it is known: the bitmap, or null for "none"; [UNKNOWN] when not read yet. */
    fun known(ref: FileRef): Any? = synchronized(cache) { if (cache.containsKey(ref)) cache[ref] else UNKNOWN }

    /** Read and decode [ref] off the UI thread, once; the result is cached. Null: no thumbnail. */
    suspend fun load(client: NodeClient, ref: FileRef): ImageBitmap? {
        val known = known(ref)
        if (known !== UNKNOWN) return known as ImageBitmap?
        if (!isImage(ref) || ref.sizeBytes > MAX_BYTES) return keep(ref, null)
        val bitmap = withContext(Dispatchers.IO) {
            val file = try {
                client.localFile(ref)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            decode(ref, file)
        }
        return keep(ref, bitmap)
    }

    /** As [load], waiting on the calling thread: for a picture that must show the thumbnail in its first frame. */
    fun warm(client: NodeClient, ref: FileRef) {
        if (known(ref) !== UNKNOWN) return
        keep(ref, if (isImage(ref) && ref.sizeBytes <= MAX_BYTES) decode(ref, client.localFile(ref)) else null)
    }

    /**
     * The thumbnail of [file] for [ref]; null when it is not an image, when the node or the disk
     * says it is over [MAX_BYTES] (then [read] is never called), or when it does not decode.
     */
    fun decode(ref: FileRef, file: File?, read: (File) -> ByteArray = File::readBytes): ImageBitmap? {
        if (file == null || !isImage(ref) || ref.sizeBytes > MAX_BYTES) return null
        return try {
            if (!file.isFile || file.length() > MAX_BYTES) return null
            Image.makeFromEncoded(read(file)).toComposeImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    /** Forget every thumbnail (tests). */
    fun clear() = synchronized(cache) { cache.clear() }

    private fun keep(ref: FileRef, bitmap: ImageBitmap?): ImageBitmap? {
        synchronized(cache) { cache[ref] = bitmap }
        return bitmap
    }

    /** Not read yet. */
    val UNKNOWN = Any()
}

/** The thumbnail of [ref], null while it loads and when there is none. */
@Composable
internal fun rememberThumbnail(client: NodeClient, ref: FileRef): State<ImageBitmap?> {
    val known = Thumbnails.known(ref)
    return produceState(if (known === Thumbnails.UNKNOWN) null else known as ImageBitmap?, client, ref) {
        if (Thumbnails.isImage(ref)) value = Thumbnails.load(client, ref)
    }
}
