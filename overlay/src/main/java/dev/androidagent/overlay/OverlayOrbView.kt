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

package dev.androidagent.overlay

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.view.Choreographer
import android.view.View
import kotlin.math.exp

/**
 * The agent's live indicator on the floating controls: the voice-mode sphere
 * shrunk to a few hundred points. It churns harder the busier the agent is and
 * takes the colour of the run's state. It only animates while it is on screen.
 * Public because the assistant panel in `:app` shows the same sphere.
 */
class OverlayOrbView(context: Context) : View(context) {
    private val painter = OrbPainter(260)
    private var color = Color.WHITE
    private var colorAnimator: ValueAnimator? = null
    private var activity = 0.2f
    private var burst = 0f
    private var lastFrameNanos = 0L
    private var ticking = false
    private val frameCallback = Choreographer.FrameCallback { now -> onFrame(now) }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    /** Move to [target]'s colour and churn at [targetActivity] (0 calm, 1 busy). */
    fun setTone(target: Int, targetActivity: Float) {
        activity = targetActivity
        if (target == color) return
        colorAnimator?.cancel()
        if (!ValueAnimator.areAnimatorsEnabled() || !isAttachedToWindow) {
            color = target
            invalidate()
            return
        }
        colorAnimator = ValueAnimator.ofArgb(color, target).apply {
            duration = COLOR_MS
            addUpdateListener {
                color = it.animatedValue as Int
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (colorAnimator === animation) colorAnimator = null
                }
            })
            start()
        }
    }

    /** A short surge, for the moment an action lands on the screen. */
    fun pulse() {
        burst = 0.6f
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        updateTicking(isVisible)
    }

    override fun onDetachedFromWindow() {
        updateTicking(false)
        colorAnimator?.cancel()
        super.onDetachedFromWindow()
    }

    private fun updateTicking(visible: Boolean) {
        val shouldTick = visible && isAttachedToWindow && ValueAnimator.areAnimatorsEnabled()
        if (shouldTick && !ticking) {
            ticking = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(frameCallback)
        } else if (!shouldTick && ticking) {
            ticking = false
            Choreographer.getInstance().removeFrameCallback(frameCallback)
        }
    }

    private fun onFrame(now: Long) {
        if (!ticking) return
        // Cap the step so a dropped frame cannot jump the sphere.
        val dt = if (lastFrameNanos == 0L) 0.016f else ((now - lastFrameNanos).coerceIn(0L, 50_000_000L) / 1_000_000_000f)
        lastFrameNanos = now
        step(dt)
        invalidate()
        Choreographer.getInstance().postFrameCallbackDelayed(frameCallback, OrbPainter.FRAME_MS)
    }

    private fun step(dt: Float) {
        painter.step(dt, activity + burst)
        burst *= exp(-dt * 6f)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        painter.draw(canvas, width.toFloat(), height.toFloat(), color)
    }

    private companion object {
        const val COLOR_MS = 400L
    }
}
