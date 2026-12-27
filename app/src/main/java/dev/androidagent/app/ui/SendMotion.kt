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

package dev.androidagent.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.androidagent.uilogic.FollowSpring
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Which sends of the open chat were already shown moving, so opening the chat
 * again or scrolling back to a message replays nothing. [known] were sent
 * before the chat was opened.
 */
internal class SendMotion(known: List<String>) {
    private val glided = known.toMutableSet()
    private val entered = known.toMutableSet()

    /** Something was sent since the chat was opened: rows that join its end glide in too. */
    var active = false
        private set

    fun isNewSend(id: String?): Boolean {
        if (id == null || !glided.add(id)) return false
        active = true
        return true
    }

    fun hasEntered(key: String) = key in entered
    fun enter(key: String) { entered += key }
}

/**
 * Raises a message from the composer to its place, once. In a chat longer than
 * the screen the bubble starts below the edge and [glideToEnd] does the
 * raising; in a short one the list has nothing to scroll and this does it.
 * A voice message was not in the field, so it [grows] out of its own corner.
 */
@Composable
internal fun SentEntrance(key: String, list: LazyListState, motion: SendMotion, grows: Boolean = false, content: @Composable () -> Unit) {
    val progress = remember { Animatable(if (motion.hasEntered(key)) 1f else 0f) }
    var rise by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        if (progress.value == 1f) return@LaunchedEffect
        val top = snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }?.offset }.filterNotNull().first()
        if (grows) {
            motion.enter(key)
            progress.animateTo(1f, keyframes { durationMillis = 300; 0.2f at 0 using LinearOutSlowInEasing; 1.01f at 160 })
            return@LaunchedEffect
        }
        rise = (list.layoutInfo.viewportEndOffset - top).coerceAtLeast(0).toFloat()
        motion.enter(key)
        // The same curve as the glide, so the two add up to one motion.
        progress.animateTo(
            1f, spring(Spring.DampingRatioNoBouncy, FollowSpring.RATE * FollowSpring.RATE, 0.001f),
            initialVelocity = FollowSpring.START * FollowSpring.RATE,
        )
    }
    val corner = TransformOrigin(if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0f else 1f, 1f)
    Box(
        Modifier.graphicsLayer {
            transformOrigin = corner
            if (grows) {
                scaleX = progress.value
                scaleY = progress.value
                return@graphicsLayer
            }
            val left = 1f - progress.value
            translationY = rise * left
            alpha = (progress.value * 2.5f).coerceIn(0f, 1f)
            scaleX = 1f - 0.05f * left
            scaleY = scaleX
        },
    ) { content() }
}

/**
 * Scroll to the end in one eased motion that follows an end that moves. A
 * finger on the list ends it. With animations off in Android it just jumps.
 */
internal suspend fun LazyListState.glideToEnd() {
    val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
    try {
        // Let the new row be measured first.
        var before = withFrameNanos { it }
        val last = layoutInfo.totalItemsCount - 1
        if (last < 0) return
        if (scale == 0f) { scrollToItem(last, Int.MAX_VALUE); return }
        // From far up, start one screen before the end instead of racing past the history.
        if (last - (layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) > GLIDE_ROWS) {
            scrollToItem(last, -layoutInfo.viewportSize.height)
        }
        scroll {
            val spring = FollowSpring()
            // The frame that measured the row already moves it.
            var seconds = FIRST_STEP_SECONDS / scale
            while (canScrollForward) {
                val remaining = distanceToEnd()
                val step = if (remaining < 1f) remaining else spring.step(remaining, seconds)
                if (step <= 0f) break
                scrollBy(step)
                if (remaining < 1f) break
                val now = withFrameNanos { it }
                // A late frame must not turn into a jump.
                seconds = ((now - before) / 1e9f).coerceAtMost(MAX_STEP_SECONDS) / scale
                before = now
            }
        }
    } catch (stopped: CancellationException) {
        // The user took the list; only the end of the chat screen ends the follower.
        currentCoroutineContext().ensureActive()
    }
}

/** What is left below the screen. Rows not measured yet count as one short line each, so the real size only adds. */
private fun LazyListState.distanceToEnd(): Float {
    val info = layoutInfo
    val shown = info.visibleItemsInfo.lastOrNull() ?: return 0f
    val unseen = info.totalItemsCount - 1 - shown.index
    val end = shown.offset + shown.size + info.afterContentPadding
    return (end - info.viewportEndOffset + unseen * (info.mainAxisItemSpacing + UNSEEN_ROW_PX)).toFloat()
}

private const val GLIDE_ROWS = 3
private const val UNSEEN_ROW_PX = 48
private const val FIRST_STEP_SECONDS = 0.016f
private const val MAX_STEP_SECONDS = 0.034f
