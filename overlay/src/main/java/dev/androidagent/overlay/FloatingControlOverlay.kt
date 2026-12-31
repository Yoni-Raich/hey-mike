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
import android.accessibilityservice.AccessibilityService
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import dev.androidagent.core.ControlOverlay
import dev.androidagent.core.OverlayState
import io.noties.markwon.AbstractMarkwonPlugin
import io.noties.markwon.BlockHandlerDef
import io.noties.markwon.Markwon
import io.noties.markwon.MarkwonVisitor
import io.noties.markwon.core.MarkwonTheme
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin
import io.noties.markwon.movement.MovementMethodPlugin
import kotlinx.coroutines.Dispatchers
import org.commonmark.node.Node
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume

/**
 * Native floating controls for the screen actions in a run.
 *
 * A pill under the status bar says what the agent is doing right now, with
 * Stop on it. Tap to expand, tap the header again to dock the orb
 * at the nearest edge. Tap the orb to restore the pill. The pill is
 * the only touchable window, so other apps keep receiving their own input
 * outside its bounds.
 * A connected accessibility service supplies the window token; device actions
 * stay in the core gateways. ADB-only control falls back to the app overlay.
 */
class FloatingControlOverlay(
    context: Context,
    private val onStop: () -> Unit,
    private val onSend: (String) -> Unit,
    private val onOpenApp: () -> Unit,
    private val accessibilityService: () -> AccessibilityService? = { null },
) : ControlOverlay {

    private val appContext = context.applicationContext
    private val applicationWindowManager =
        appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var windowService: AccessibilityService? = null
    private var windowContext: Context = appContext
    private var windowManager = applicationWindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var controlRoot: FrameLayout? = null
    private var targetMarkerView: View? = null
    private var targetMarkerAnimator: ValueAnimator? = null
    private var targetMarkerManager: WindowManager? = null
    private var card: LinearLayout? = null
    private var header: LinearLayout? = null
    private var body: LinearLayout? = null
    private var headlineView: TextView? = null
    private var stopView: View? = null
    private var commentaryView: TextView? = null

    // No movement method: the card is a drag handle, so its text never takes taps or opens links.
    private val markdown: Markwon by lazy {
        Markwon.builder(appContext)
            .usePlugin(StrikethroughPlugin.create())
            .usePlugin(MovementMethodPlugin.none())
            .usePlugin(object : AbstractMarkwonPlugin() {
                override fun configureTheme(builder: MarkwonTheme.Builder) {
                    builder.codeTextColor(INK)
                        .codeBackgroundColor(CODE_SURFACE)
                        .codeBlockTextColor(INK)
                        .codeBlockBackgroundColor(CODE_SURFACE)
                        .codeBlockMargin(dp(6))
                        .linkColor(INK)
                        .blockQuoteColor(INK_DIM)
                        .blockQuoteWidth(dp(2))
                        .bulletWidth(dp(4))
                        .listItemColor(INK_DIM)
                        .headingBreakHeight(0)
                        .headingTextSizeMultipliers(floatArrayOf(1f, 1f, 1f, 1f, 1f, 1f))
                }

                // One line break between blocks, not a blank line: the card has four lines.
                override fun configureVisitor(builder: MarkwonVisitor.Builder) {
                    builder.blockHandler(object : BlockHandlerDef() {
                        override fun blockEnd(visitor: MarkwonVisitor, node: Node) {
                            if (visitor.hasNext(node)) visitor.ensureNewLine()
                        }
                    })
                }
            })
            .build()
    }
    private var steerRow: View? = null
    private var approveButton: View? = null
    private var orbView: OverlayOrbView? = null
    private var inputView: EditText? = null
    private var controlParams: WindowManager.LayoutParams? = null
    private var configCallbacks: ComponentCallbacks? = null
    private var attachListener: View.OnAttachStateChangeListener? = null
    private var morph: ValueAnimator? = null
    private var showing = false
    private var inputFocusEnabled = false
    private var captureHidden = false
    private var finishRunnable: Runnable? = null
    private var appForeground = false
    private var collapsed = true
    private var dockRight: Boolean? = null
    private var dockTop: Int? = null
    private var idleDraft: String? = null
    private val dismissIdle = Runnable {
        if (!runActive && showing && finishRunnable == null) {
            idleDraft = inputView?.text?.toString()?.takeIf { it.isNotEmpty() }
            removeViews()
        }
    }
    private var runActive = false
    private var currentStatus = "Ready"
    private var content: OverlayContent? = null

    // Horizontal centre the pill keeps as it grows and shrinks, in screen px.
    // Null until the user drags it, which means "centred on the screen".
    private var anchorX: Int? = null
    private var imeBottomInsetPx = 0

    override suspend fun show(status: String) {
        requireOverlayPermission()
        withContext(Dispatchers.Main.immediate) {
            // Check again on the UI thread immediately before addView. This
            // keeps permission denial ahead of any visible/device action.
            requireOverlayPermission()
            currentStatus = status.ifBlank { "Ready" }
            mainHandler.removeCallbacks(dismissIdle)
            if (!runActive && (!showing || finishRunnable != null)) {
                collapsed = idleDraft == null
                content = null
                captureHidden = false
            }
            runActive = true
            if (appForeground) {
                // The app owns the foreground surface, so keep the run state
                // without placing a window over the app. It will be rebuilt
                // when the user leaves the app.
                removeViews()
                return@withContext
            }

            finishRunnable?.let(mainHandler::removeCallbacks)
            finishRunnable = null
            addViewsIfNeeded()
            val control = controlRoot ?: error("Overlay controls were not created")
            try {
                waitForAttach(control)
            } catch (error: Throwable) {
                runActive = false
                removeViews()
                throw error
            }
        }
    }

    override fun update(status: String) {
        runOnMain {
            currentStatus = status.ifBlank { "Ready" }
            applyStatus(currentStatus)
        }
    }

    override fun screenIdle() {
        runOnMain {
            runActive = false
            mainHandler.removeCallbacks(dismissIdle)
            // One model round trip can take seconds. Reuse this window during
            // the gap, without claiming the previous action is still running.
            if (showing) {
                currentStatus = "Working"
                applyStatus(currentStatus)
                mainHandler.postDelayed(dismissIdle, IDLE_DELAY_MS)
            }
        }
    }

    override fun endScreenSequence() {
        runOnMain { dismissIdle.run() }
    }

    override fun finish(state: OverlayState) {
        runOnMain {
            idleDraft = null
            finishRunnable?.let(mainHandler::removeCallbacks)
            finishRunnable = null
            currentStatus = state.label
            val hadControl = runActive
            runActive = false
            if (!hadControl) { removeViews(); return@runOnMain }
            if (appForeground) {
                removeViews()
                return@runOnMain
            }
            applyStatus(currentStatus)
            if (!showing) {
                removeViews()
                openAppAfterFinish()
                return@runOnMain
            }
            val callback = Runnable {
                finishRunnable = null
                removeViews()
                openAppAfterFinish()
            }
            finishRunnable = callback
            mainHandler.postDelayed(callback, FINISH_DISPLAY_MS)
        }
    }

    override fun hide() {
        runOnMain {
            idleDraft = null
            runActive = false
            captureHidden = false
            removeTargetMarker()
            removeViews()
        }
    }

    /** Draw a brief, non-touchable Skydive-style pulse ring (and optional short callout) at (x, y). */
    override fun flashTarget(x: Int, y: Int, label: String?) {
        runOnMain {
            val service = accessibilityService()
            if (service == null && !Settings.canDrawOverlays(appContext)) return@runOnMain
            removeTargetMarker()
            val hostCtx = service ?: appContext
            val wm = hostCtx.getSystemService(Context.WINDOW_SERVICE) as WindowManager
            val ringSize = dp(64)
            val labelText = label?.trim()?.take(24).orEmpty()
            val marker = TargetPulseView(hostCtx, labelText)
            val totalW = if (labelText.isNotEmpty()) maxOf(ringSize, dp(160)) else ringSize
            val totalH = if (labelText.isNotEmpty()) ringSize + dp(28) else ringSize
            val lp = WindowManager.LayoutParams(
                totalW,
                totalH,
                if (service != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.LEFT
                this.x = (x - totalW / 2).coerceAtLeast(0)
                this.y = (y - ringSize / 2).coerceAtLeast(0)
                // Same window title so Screenshotter excludes it from captures.
                this.title = WINDOW_TITLE
            }
            if (runCatching { wm.addView(marker, lp); true }.getOrDefault(false)) {
                targetMarkerView = marker
                targetMarkerManager = wm
                targetMarkerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
                    duration = if (labelText.isNotEmpty()) 950L else 520L
                    interpolator = PathInterpolator(0.2f, 0.8f, 0.2f, 1f)
                    addUpdateListener { anim ->
                        marker.progress = anim.animatedValue as Float
                        marker.invalidate()
                    }
                    addListener(object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            if (targetMarkerView === marker) removeTargetMarker()
                        }
                    })
                    start()
                }
            }
        }
    }

    private fun removeTargetMarker() {
        targetMarkerAnimator?.cancel()
        targetMarkerAnimator = null
        val view = targetMarkerView
        val wm = targetMarkerManager
        targetMarkerView = null
        targetMarkerManager = null
        if (view != null && wm != null) {
            runCatching { if (view.isAttachedToWindow) wm.removeViewImmediate(view) }
        }
    }

    /** Reattach with the new service's token after connect, disconnect or rebind. */
    fun refreshWindowHost() {
        runOnMain {
            if (!runActive || appForeground) return@runOnMain
            runCatching { addViewsIfNeeded() }.onFailure { removeViews() }
        }
    }

    /**
     * Keeps the run alive while the app owns the foreground window. The
     * contract has a default implementation in core so other overlays can
     * ignore this lifecycle hint.
     */
    fun setAppForeground(foreground: Boolean) {
        runOnMain {
            if (appForeground == foreground) return@runOnMain
            appForeground = foreground
            if (foreground) {
                // Removing the window makes the foreground app completely
                // unobstructed and also removes it from capture surfaces.
                removeViews()
            } else if (runActive) {
                // A run may have started from the app while this flag was
                // true. Restore the latest status as soon as another app is
                // visible. Lifecycle callbacks must not crash the process if
                // permission was revoked while the app was away.
                runCatching {
                    requireOverlayPermission()
                    addViewsIfNeeded()
                }.onFailure { removeViews() }
            }
        }
    }

    /**
     * Temporarily removes the overlay from the captured view without
     * clearing the edit text. Only needed where a capture cannot leave our
     * window out by itself; core restores it straight after.
     */
    override suspend fun setCaptureHidden(hidden: Boolean) {
        withContext(Dispatchers.Main.immediate) {
            captureHidden = hidden
            val control = controlRoot ?: return@withContext
            if (!control.isAttachedToWindow) waitForAttach(control)
            if (hidden) {
                // Device actions must not leave the overlay IME focused while
                // the card is hidden from the captured surface.
                disableInputFocus()
                hideKeyboard()
            }
            val visibility = if (hidden) View.INVISIBLE else View.VISIBLE
            // Visibility preserves EditText contents and the current focus
            // state while making the window absent from a screenshot.
            control.visibility = visibility
            if (!hidden) clampPosition()
        }
    }

    /** Move the pill away when a planned device tap would hit it. */
    override fun avoidTouch(x: Int, y: Int) {
        runOnMain {
            val control = controlRoot ?: return@runOnMain
            val lp = controlParams ?: return@runOnMain
            if (!control.isAttachedToWindow || captureHidden) return@runOnMain

            val width = lp.width.takeIf { it > 0 } ?: control.width.takeIf { it > 0 } ?: windowWidthPx()
            val height = control.height.takeIf { it > 0 } ?: dp(HEADER_DP + ROOT_PAD_DP * 2)
            val bounds = screenBounds()
            if (!pointInside(lp.x, lp.y, width, height, x, y)) return@runOnMain

            val margin = dp(12)
            val maxX = (bounds.width() - width - margin).coerceAtLeast(margin)
            val maxY = bottomLimit(bounds, height, margin)
            val currentX = lp.x
            val currentY = lp.y
            val candidates = listOf(
                currentX.coerceIn(margin, maxX) to
                    (if (currentY > bounds.height() / 2) margin else maxY),
                (if (currentX > bounds.width() / 2) margin else maxX) to
                    currentY.coerceIn(margin, maxY),
                margin to margin,
                maxX to maxY,
            )
            val destination = candidates.firstOrNull { (candidateX, candidateY) ->
                !pointInside(candidateX, candidateY, width, height, x, y)
            } ?: return@runOnMain
            lp.x = destination.first
            lp.y = destination.second
            anchorX = lp.x + width / 2
            updateControlLayout(control, lp)
        }
    }

    // ---------- view construction; main thread only ----------

    private fun addViewsIfNeeded() {
        val service = accessibilityService()
        if (service == null && !Settings.canDrawOverlays(appContext)) {
            throw SecurityException("Overlay permission missing: enable Display over other apps before starting device control.")
        }
        if (showing && controlRoot?.isAttachedToWindow == true && windowService === service) {
            applyStatus(currentStatus)
            return
        }
        val draft = inputView?.text?.toString() ?: idleDraft
        val top = controlParams?.y
        if (controlRoot != null || controlParams != null) removeViews()
        windowService = service
        windowContext = service ?: appContext
        // The service's WindowManager installs its accessibility window token.
        // An application WindowManager cannot create this type of window.
        windowManager = windowContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        buildViews()
        val control = controlRoot ?: error("Overlay controls were not created")
        val controlLayout = controlParams ?: error("Overlay control parameters were not created")
        draft?.let { inputView?.setText(it) }
        idleDraft = null
        top?.let { controlLayout.y = it }
        clampPosition(controlLayout)
        control.visibility = if (captureHidden) View.INVISIBLE else View.VISIBLE
        try {
            windowManager.addView(control, controlLayout)
            showing = true
            registerConfigurationCallbacks()
            applyStatus(currentStatus)
        } catch (error: Throwable) {
            removeViews()
            throw error
        }
    }

    private fun buildViews() {
        val root = FrameLayout(windowContext).apply {
            // The window owns the shadow halo. Keep padding stable so IME
            // insets never create an invisible, touch-blocking strip.
            val pad = dp(ROOT_PAD_DP)
            setPadding(pad, pad, pad, pad)
            clipChildren = false
            clipToPadding = false
            isClickable = false
            isFocusable = false
            isFocusableInTouchMode = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        }

        val orb = OverlayOrbView(appContext)
        orbView = orb
        val headline = TextView(appContext).apply {
            setTextColor(INK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            includeFontPadding = false
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isClickable = false
            isFocusable = false
        }
        headlineView = headline
        val stopButton = circleButton(
            description = "Stop run",
            diameterDp = 36,
            fill = INK,
            stroke = Color.TRANSPARENT,
            icon = ActionIcon.STOP,
            tint = ON_LIGHT,
            iconDp = 13,
        ) {
            // Release any IME focus before the immediate local stop callback.
            disableInputFocus()
            hideKeyboard()
            onStop()
        }
        stopView = stopButton
        val headerRow = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPaddingRelative(dp(8), 0, 0, 0)
            isClickable = true
            isFocusable = true
            setOnClickListener {
                when {
                    morph != null && dockRight != null -> Unit
                    dockRight != null -> setDock(null)
                    collapsed -> setCollapsed(false)
                    else -> setCollapsed(true)
                }
            }
            addView(orb, LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) })
            addView(headline, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(stopButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        header = headerRow
        applyDock()
        // The pill is also its own drag handle; a tap without movement toggles it.
        attachDrag(headerRow)

        val commentary = TextView(appContext).apply {
            setTextColor(INK_DIM)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setLineSpacing(0f, 1.3f)
            includeFontPadding = false
            // Room for the agent's own message, not just a status line.
            maxLines = 4
            ellipsize = TextUtils.TruncateAt.END
            // Per paragraph, like the chat: any Hebrew or Arabic letter makes it right-to-left.
            textDirection = View.TEXT_DIRECTION_ANY_RTL
            setPaddingRelative(dp(16), dp(2), dp(16), 0)
            visibility = View.GONE
        }
        commentaryView = commentary

        val openButton = circleButton(
            description = "Open Hey Mike",
            diameterDp = 40,
            fill = Color.TRANSPARENT,
            stroke = OUTLINE,
            icon = ActionIcon.OPEN,
            tint = INK,
            iconDp = 18,
        ) {
            // Release focus before handing control back to the app window.
            disableInputFocus()
            hideKeyboard()
            onOpenApp()
        }
        val input = EditText(appContext).apply {
            hint = "Steer or reply"
            setHintTextColor(HINT)
            setTextColor(INK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            includeFontPadding = false
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            imeOptions = EditorInfo.IME_ACTION_SEND
            maxLines = 1
            isSingleLine = true
            isFocusable = true
            isFocusableInTouchMode = true
            textDirection = View.TEXT_DIRECTION_FIRST_STRONG
            background = rounded(fill = FIELD, stroke = OUTLINE, radiusDp = 22f)
            setPaddingRelative(dp(16), 0, dp(16), 0)
            contentDescription = "Steer or reply"
            setOnClickListener { enableInputFocus() }
            setOnTouchListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_DOWN) enableInputFocus()
                false
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_SEND) {
                    sendFromInput()
                    true
                } else {
                    false
                }
            }
        }
        inputView = input
        val sendButton = circleButton(
            description = "Send message",
            diameterDp = 40,
            fill = INK,
            stroke = Color.TRANSPARENT,
            icon = ActionIcon.ARROW_UP,
            tint = ON_LIGHT,
            iconDp = 20,
        ) {
            sendFromInput()
        }
        val steer = LinearLayout(appContext).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(8), dp(4), dp(4))
            addView(openButton, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(input, LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
            addView(sendButton, LinearLayout.LayoutParams(dp(48), dp(48)))
        }
        steerRow = steer

        // Shown instead of the steer field while an approval is waiting: the
        // approval card lives only in the app.
        val approve = TextView(appContext).apply {
            text = "Review in Hey Mike"
            setTextColor(APPROVE_INK)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            gravity = Gravity.CENTER
            background = rounded(fill = APPROVE, stroke = Color.TRANSPARENT, radiusDp = 22f)
            foreground = ripple(APPROVE_INK, rounded(Color.WHITE, Color.TRANSPARENT, 22f))
            isClickable = true
            isFocusable = true
            visibility = View.GONE
            setOnClickListener {
                disableInputFocus()
                hideKeyboard()
                onOpenApp()
            }
        }
        approveButton = approve

        val bodyColumn = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(appContext).apply {
                text = "Tap the header again to dock to the side"
                setTextColor(INK_DIM)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                gravity = Gravity.CENTER
                setPadding(dp(12), 0, dp(12), dp(8))
                setOnClickListener { if (!collapsed) setCollapsed(true) }
            })
            addView(commentary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(steer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            addView(approve, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(44)).apply {
                setMargins(dp(12), dp(12), dp(12), dp(12))
            })
            visibility = if (collapsed) View.GONE else View.VISIBLE
        }
        body = bodyColumn

        val cardView = LinearLayout(appContext).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(fill = GLASS, stroke = GLASS_EDGE, radiusDp = CARD_RADIUS_DP)
            // Clip to the rounded card so the body can grow out of the pill.
            clipToOutline = true
            elevation = dpF(12f)
            isClickable = true
            isFocusable = false
            addView(headerRow, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(HEADER_DP)))
            addView(bodyColumn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        }
        card = cardView
        root.addView(
            cardView,
            FrameLayout.LayoutParams(cardWidthPx(), FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL),
        )

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val bottomInset = maxOf(ime.bottom, bars.bottom)
            // Keep the card's measured size stable and use the inset only as
            // a positioning bound while the keyboard is visible.
            if (imeBottomInsetPx != bottomInset) {
                imeBottomInsetPx = bottomInset
                runOnMain { resizeControlWindow() }
            }
            insets
        }

        controlRoot = root
        inputFocusEnabled = false

        controlParams = WindowManager.LayoutParams(
            windowWidthPx(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (windowService != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT,
        ).apply {
            // x is an absolute screen coordinate, also on Hebrew/RTL devices.
            gravity = Gravity.TOP or Gravity.LEFT
            y = dockTop ?: defaultTopPx()
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or
                WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN
            token = null
            // The accessibility screenshot recognises our window by this title.
            this.title = WINDOW_TITLE
        }.also(::positionFromAnchor)
        updateHeaderDescription()
    }

    /** A round button with a 48dp touch target around a smaller visible disc. */
    private fun circleButton(
        description: String,
        diameterDp: Int,
        fill: Int,
        stroke: Int,
        icon: ActionIcon,
        tint: Int,
        iconDp: Int,
        action: () -> Unit,
    ): FrameLayout = FrameLayout(appContext).apply {
        contentDescription = description
        isClickable = true
        isFocusable = true
        addView(
            View(appContext).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(fill)
                    if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
                }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(dp(diameterDp), dp(diameterDp), Gravity.CENTER),
        )
        addView(
            ActionIconView(appContext, icon, tint).apply {
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            },
            FrameLayout.LayoutParams(dp(iconDp), dp(iconDp), Gravity.CENTER),
        )
        foreground = ripple(if (fill == INK) ON_LIGHT else INK, ShapeDrawable(OvalShape()))
        setOnClickListener { action() }
    }

    private fun attachDrag(handle: View) {
        val slop = ViewConfiguration.get(appContext).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        handle.setOnTouchListener { _, event ->
            val lp = controlParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.rawX
                    downY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downX).toInt()
                    val dy = (event.rawY - downY).toInt()
                    if (!dragging && (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)) {
                        dragging = true
                    }
                    if (dragging) {
                        lp.x = startX + dx
                        lp.y = startY + dy
                        clampPosition(lp)
                        anchorX = lp.x + lp.width / 2
                        updateControlLayout(controlRoot, lp)
                        true
                    } else {
                        false
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val moved = dragging
                    dragging = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        if (!moved) handle.performClick()
                        else if (collapsed && morph == null) {
                            val bounds = screenBounds()
                            val side = when {
                                event.rawX <= dp(32) -> false
                                event.rawX >= bounds.width() - dp(32) -> true
                                else -> null
                            }
                            setDock(side)
                        }
                    }
                    moved
                }
                else -> false
            }
        }
    }

    private fun setDock(right: Boolean?) {
        dockRight = right
        dockTop = if (right != null) controlParams?.y else null
        applyDock()
        resizeControlWindow()
        updateHeaderDescription()
    }

    private fun applyDock() {
        val docked = dockRight != null
        val visibility = if (docked) View.GONE else View.VISIBLE
        headlineView?.visibility = visibility
        stopView?.visibility = visibility
        header?.apply {
            gravity = if (docked) Gravity.CENTER else Gravity.CENTER_VERTICAL
            setPaddingRelative(if (docked) 0 else dp(8), 0, 0, 0)
        }
        (orbView?.layoutParams as? LinearLayout.LayoutParams)?.let {
            it.marginEnd = if (docked) 0 else dp(10)
            orbView?.layoutParams = it
        }
    }

    private fun sendFromInput() {
        val input = inputView ?: return
        val text = input.text?.toString()?.trim().orEmpty()
        if (text.isBlank()) return
        input.setText("")
        hideKeyboard()
        disableInputFocus()
        onSend(text)
    }

    private fun enableInputFocus() {
        runOnMain {
            val root = controlRoot ?: return@runOnMain
            val input = inputView ?: return@runOnMain
            val lp = controlParams ?: return@runOnMain
            if (!showing || captureHidden) return@runOnMain
            if (!inputFocusEnabled) {
                lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                updateControlLayout(root, lp)
                inputFocusEnabled = true
            }
            input.requestFocus()
            input.post {
                val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun disableInputFocus() {
        val root = controlRoot ?: return
        val input = inputView
        input?.clearFocus()
        val lp = controlParams ?: return
        if (inputFocusEnabled || lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE == 0) {
            lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            inputFocusEnabled = false
            updateControlLayout(root, lp)
        }
    }

    // ---------- pill and card ----------

    private fun setCollapsed(value: Boolean) {
        disableInputFocus()
        hideKeyboard()
        if (collapsed == value) return
        collapsed = value
        val cardView = card ?: return
        val bodyView = body ?: return
        val lp = controlParams ?: return
        val previous = morph
        morph = null
        previous?.cancel()
        val startCenter = lp.x + lp.width / 2
        if (value) {
            dockRight = startCenter >= screenBounds().width() / 2
            dockTop = lp.y
            anchorX = startCenter
        }
        if (!showing || !ValueAnimator.areAnimatorsEnabled()) {
            settleLayout()
            return
        }

        val panel = panelWidthPx()
        val fromWidth = cardView.width.takeIf { it > 0 } ?: cardView.layoutParams.width
        val toWidth = cardWidthPx()
        bodyView.visibility = View.VISIBLE
        bodyView.measure(
            View.MeasureSpec.makeMeasureSpec(panel, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
        )
        val fullBody = bodyView.measuredHeight
        val fromBody = if (value) bodyView.height.takeIf { it > 0 } ?: fullBody else 0
        val toBody = if (value) 0 else fullBody

        // Hold the window at the card's largest size while the card changes
        // shape inside it, so the window manager relayouts twice, not per frame.
        lp.width = panel + dp(ROOT_PAD_DP) * 2
        lp.height = dp(HEADER_DP) + fullBody + dp(ROOT_PAD_DP) * 2
        val screenWidth = screenBounds().width()
        // Keep the card centred until it folds, then glide the orb to the edge.
        lp.x = startCenter - lp.width / 2
        clampPosition(lp)
        val startX = lp.x
        val endX = if (dockRight == true) screenWidth - windowWidthPx() - dp(4) else dp(4)
        updateControlLayout(controlRoot, lp)
        setBodyHeight(bodyView, fromBody)

        morph = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = if (value) 480L else MORPH_MS
            interpolator = if (value) android.view.animation.LinearInterpolator() else PathInterpolator(0.2f, 0.8f, 0.2f, 1f)
            addUpdateListener { animator ->
                val t = animator.animatedValue as Float
                val fold = (t / 0.62f).coerceIn(0f, 1f)
                val progress = if (value) fold * fold * (3f - 2f * fold) else t
                val width = lerp(fromWidth, toWidth, progress)
                cardView.layoutParams = cardView.layoutParams.also { it.width = width }
                if (value) {
                    val move = ((t - 0.22f) / 0.78f).coerceIn(0f, 1f)
                    val glide = move * move * (3f - 2f * move)
                    val arc = kotlin.math.sin(move * Math.PI).toFloat()
                    lp.width = width + 2 * dp(ROOT_PAD_DP)
                    lp.x = lerp(startX + (panel - width) / 2, endX, glide)
                    cardView.translationY = -dp(5) * arc
                    cardView.scaleY = 1f - 0.10f * arc
                    val fade = (1f - progress * 2.4f).coerceAtLeast(0f)
                    headlineView?.alpha = fade
                    stopView?.alpha = fade
                    if (fade == 0f && stopView?.visibility != View.GONE) applyDock()
                    updateControlLayout(controlRoot, lp)
                }
                setBodyHeight(bodyView, lerp(fromBody, toBody, progress))
                // The body fades out quickly on the way in to the pill and
                // arrives late on the way out, so text never squeezes visibly.
                bodyView.alpha = if (value) {
                    (1f - progress / 0.5f).coerceIn(0f, 1f)
                } else {
                    ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (morph !== animation) return
                    morph = null
                    settleLayout()
                }
            })
            start()
        }
    }

    /** Final sizes for the current state, with the window fitted to the card. */
    private fun settleLayout() {
        val cardView = card ?: return
        cardView.translationY = 0f
        cardView.scaleY = 1f
        headlineView?.alpha = 1f
        stopView?.alpha = 1f
        applyDock()
        if (dockRight != null) orbView?.pulse()
        val bodyView = body ?: return
        val lp = controlParams ?: return
        cardView.layoutParams = cardView.layoutParams.also { it.width = cardWidthPx() }
        setBodyHeight(bodyView, LinearLayout.LayoutParams.WRAP_CONTENT)
        bodyView.alpha = 1f
        bodyView.visibility = if (collapsed) View.GONE else View.VISIBLE
        lp.width = windowWidthPx()
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT
        positionFromAnchor(lp)
        updateControlLayout(controlRoot, lp)
        updateHeaderDescription()
        controlRoot?.post { clampPosition() }
    }

    private fun setBodyHeight(bodyView: View, height: Int) {
        bodyView.layoutParams = bodyView.layoutParams.also { it.height = height }
    }

    private fun updateHeaderDescription() {
        val headline = content?.headline ?: currentStatus
        header?.contentDescription = when {
            dockRight != null -> "Show Stop and agent controls · $headline"
            collapsed -> "Expand agent controls · $headline"
            else -> "Dock agent controls to the side"
        }
    }

    // ---------- window lifecycle ----------

    private fun requireOverlayPermission() {
        if (accessibilityService() == null && !Settings.canDrawOverlays(appContext)) {
            throw SecurityException("Overlay permission missing: enable Display over other apps before starting device control.")
        }
    }

    private suspend fun waitForAttach(view: View) {
        if (view.isAttachedToWindow) return
        withTimeout(2_000L) {
            suspendCancellableCoroutine<Unit> { continuation ->
                val listener = object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(attached: View) {
                        attached.removeOnAttachStateChangeListener(this)
                        if (attachListener === this) attachListener = null
                        if (continuation.isActive) continuation.resume(Unit)
                    }

                    override fun onViewDetachedFromWindow(detached: View) = Unit
                }
                attachListener = listener
                view.addOnAttachStateChangeListener(listener)
                if (view.isAttachedToWindow) {
                    view.removeOnAttachStateChangeListener(listener)
                    if (attachListener === listener) attachListener = null
                    if (continuation.isActive) continuation.resume(Unit)
                }
                continuation.invokeOnCancellation {
                    view.removeOnAttachStateChangeListener(listener)
                    if (attachListener === listener) attachListener = null
                }
            }
        }
    }

    private fun registerConfigurationCallbacks() {
        if (configCallbacks != null) return
        val callbacks = object : ComponentCallbacks {
            override fun onConfigurationChanged(newConfig: Configuration) {
                runOnMain { resizeControlWindow() }
            }

            override fun onLowMemory() = Unit
        }
        configCallbacks = callbacks
        appContext.registerComponentCallbacks(callbacks)
    }

    private fun removeViews() {
        mainHandler.removeCallbacks(dismissIdle)
        finishRunnable?.let(mainHandler::removeCallbacks)
        finishRunnable = null
        val running = morph
        morph = null
        running?.cancel()
        hideKeyboard()
        disableInputFocus()
        configCallbacks?.let {
            try {
                appContext.unregisterComponentCallbacks(it)
            } catch (_: Exception) {
            }
        }
        configCallbacks = null
        attachListener?.let { listener ->
            controlRoot?.removeOnAttachStateChangeListener(listener)
        }
        attachListener = null
        removeWindow(controlRoot)
        controlRoot = null
        card = null
        header = null
        body = null
        headlineView = null
        stopView = null
        commentaryView = null
        steerRow = null
        approveButton = null
        orbView = null
        inputView = null
        controlParams = null
        imeBottomInsetPx = 0
        showing = false
        windowService = null
        windowContext = appContext
        windowManager = applicationWindowManager
    }

    private fun openAppAfterFinish() {
        if (!appForeground) onOpenApp()
    }

    private fun removeWindow(view: View?) {
        if (view == null) return
        try {
            // A service token can detach a window before this callback. Remove
            // its WindowManager registration too; an unregistered view is safe.
            windowManager.removeViewImmediate(view)
        } catch (_: IllegalArgumentException) {
        } catch (_: Exception) {
        }
    }

    private fun hideKeyboard() {
        val input = inputView ?: return
        try {
            val imm = appContext.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(input.windowToken, 0)
        } catch (_: Exception) {
        }
    }

    private fun updateControlLayout(
        root: View?,
        lp: WindowManager.LayoutParams,
    ) {
        if (!showing || root == null || !root.isAttachedToWindow) return
        try {
            windowManager.updateViewLayout(root, lp)
        } catch (_: IllegalArgumentException) {
        } catch (_: Exception) {
        }
    }

    private fun clampPosition() {
        val lp = controlParams ?: return
        clampPosition(lp)
        updateControlLayout(controlRoot, lp)
    }

    private fun clampPosition(lp: WindowManager.LayoutParams) {
        val root = controlRoot
        val width = lp.width.takeIf { it > 0 } ?: root?.width?.takeIf { it > 0 } ?: windowWidthPx()
        val height = root?.height?.takeIf { it > 0 } ?: dp(HEADER_DP + ROOT_PAD_DP * 2)
        val bounds = screenBounds()
        val margin = dp(4)
        lp.x = lp.x.coerceIn(margin, (bounds.width() - width - margin).coerceAtLeast(margin))
        lp.y = lp.y.coerceIn(margin, bottomLimit(bounds, height, margin))
    }

    /** Centre the window on the pill's anchor, which survives every resize. */
    private fun positionFromAnchor(lp: WindowManager.LayoutParams) {
        val centre = anchorX ?: (screenBounds().width() / 2)
        lp.x = when (dockRight) {
            true -> screenBounds().width() - lp.width
            false -> 0
            null -> centre - lp.width / 2
        }
        clampPosition(lp)
    }

    private fun screenBounds() = windowManager.currentWindowMetrics.bounds

    /** Just under the status bar, where the pill is out of the way of most content. */
    private fun defaultTopPx(): Int {
        val statusBar = runCatching {
            windowManager.currentWindowMetrics.windowInsets
                .getInsets(android.view.WindowInsets.Type.statusBars()).top
        }.getOrDefault(0)
        return statusBar + dp(8) - dp(ROOT_PAD_DP)
    }

    private fun panelWidthPx(): Int = minOf(
        dp(PANEL_WIDTH_DP),
        (screenBounds().width() - dp(16)).coerceAtLeast(dp(1)),
    )

    private fun cardWidthPx(): Int = when {
        dockRight != null -> dp(HEADER_DP)
        collapsed -> minOf(dp(PILL_WIDTH_DP), panelWidthPx())
        else -> panelWidthPx()
    }

    private fun windowWidthPx(): Int = cardWidthPx() + dp(ROOT_PAD_DP) * 2

    private fun bottomLimit(bounds: android.graphics.Rect, height: Int, margin: Int): Int =
        (bounds.height() - imeBottomInsetPx - height - margin).coerceAtLeast(margin)

    private fun resizeControlWindow() {
        if (morph != null) return
        val lp = controlParams ?: return
        card?.let { cardView -> cardView.layoutParams = cardView.layoutParams.also { it.width = cardWidthPx() } }
        lp.width = windowWidthPx()
        positionFromAnchor(lp)
        updateControlLayout(controlRoot, lp)
    }

    private fun pointInside(left: Int, top: Int, width: Int, height: Int, x: Int, y: Int): Boolean =
        x >= left && x <= left + width && y >= top && y <= top + height

    private fun runOnMain(action: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) action() else mainHandler.post(action)
    }

    /**
     * The agent's own latest words, as the chat shows them. They outlive the
     * status label: a tool call changes the headline and leaves these on the
     * card until the agent says something new.
     */
    override fun say(text: String) {
        runOnMain {
            val line = cardMarkdown(text)
            if (line.isEmpty() || content?.commentary == line) return@runOnMain
            // Speech wins over whatever the current label carried, including
            // the empty commentary a fresh run starts with.
            applyContent(overlayContent(currentStatus, line).copy(commentary = line))
        }
    }

    private fun applyStatus(status: String) {
        applyContent(overlayContent(status.ifBlank { "Ready" }, content?.commentary))
    }

    private fun applyContent(next: OverlayContent) {
        val headlineChanged = next.headline != content?.headline
        content = next
        headlineView?.text = next.headline
        commentaryView?.apply {
            markdown.setMarkdown(this, next.commentary.orEmpty())
            contentDescription = next.commentary?.let(::oneLine)
            visibility = if (next.commentary.isNullOrBlank()) View.GONE else View.VISIBLE
        }
        steerRow?.visibility = if (next.needsApproval) View.GONE else View.VISIBLE
        approveButton?.visibility = if (next.needsApproval) View.VISIBLE else View.GONE
        orbView?.let { orb ->
            orb.setTone(toneColor(next.tone), toneActivity(next.tone))
            if (headlineChanged && next.tone == OverlayTone.CONTROLLING) orb.pulse()
        }
        updateHeaderDescription()
    }

    private fun toneColor(tone: OverlayTone): Int = when (tone) {
        OverlayTone.ACTIVE -> TONE_WORKING
        OverlayTone.CONTROLLING -> TONE_CONTROLLING
        OverlayTone.WAITING, OverlayTone.STOPPING -> TONE_WAITING
        OverlayTone.DONE -> TONE_DONE
        OverlayTone.ERROR -> TONE_ERROR
    }

    // How hard the sphere churns: busiest while acting on the screen.
    private fun toneActivity(tone: OverlayTone): Float = when (tone) {
        OverlayTone.ACTIVE -> 0.28f
        OverlayTone.CONTROLLING -> 0.42f
        OverlayTone.WAITING, OverlayTone.STOPPING -> 0.2f
        OverlayTone.DONE -> 0.12f
        OverlayTone.ERROR -> 0.08f
    }

    // ---------- small visual helpers ----------

    private fun ripple(tint: Int, mask: android.graphics.drawable.Drawable) = RippleDrawable(
        ColorStateList.valueOf(Color.argb(45, Color.red(tint), Color.green(tint), Color.blue(tint))),
        null,
        mask,
    )

    private fun rounded(fill: Int, stroke: Int, radiusDp: Float): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dpF(radiusDp)
            setColor(fill)
            if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
        }

    private fun lerp(from: Int, to: Int, fraction: Float): Int = (from + (to - from) * fraction).toInt()

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        appContext.resources.displayMetrics,
    ).toInt()

    private fun dpF(value: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value,
        appContext.resources.displayMetrics,
    )

    private companion object {
        const val PANEL_WIDTH_DP = 358
        const val PILL_WIDTH_DP = 248
        const val HEADER_DP = 48
        const val ROOT_PAD_DP = 6
        const val CARD_RADIUS_DP = 24f
        const val MORPH_MS = 320L
        const val FINISH_DISPLAY_MS = 350L
        const val IDLE_DELAY_MS = 8_000L

        /** The accessibility screenshot leaves the window with this title out. */
        const val WINDOW_TITLE = "AndroidAgentControl"

        // Always dark, like the app: the same ink, field and outline colours
        // as its composer, on near-black glass.
        val GLASS = Color.argb(235, 18, 18, 18)
        val GLASS_EDGE = Color.argb(23, 255, 255, 255)
        val INK = Color.parseColor("#F2F2F2")
        val INK_DIM = Color.parseColor("#BDBDBD")
        val CODE_SURFACE = Color.parseColor("#33FFFFFF")
        val ON_LIGHT = Color.parseColor("#111111")
        val FIELD = Color.parseColor("#202020")
        val OUTLINE = Color.parseColor("#383838")
        val HINT = Color.parseColor("#8A8A8A")
        val APPROVE = Color.parseColor("#F6B86A")
        val APPROVE_INK = Color.parseColor("#2A1A05")
        val TONE_WORKING = Color.parseColor("#83D9CA")
        val TONE_CONTROLLING = Color.parseColor("#69A7FF")
        val TONE_WAITING = Color.parseColor("#F6B86A")
        val TONE_DONE = Color.parseColor("#78E2B4")
        val TONE_ERROR = Color.parseColor("#FFB4AB")
    }

    private class TargetPulseView(
        context: Context,
        private val label: String,
    ) : View(context) {
        var progress: Float = 0f
        private val density = context.resources.displayMetrics.density
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f * density
            color = TONE_CONTROLLING
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = TONE_CONTROLLING
        }
        private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.argb(220, 18, 22, 30)
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = 11.5f * density
            textAlign = Paint.Align.CENTER
        }
        private val pillRect = RectF()

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val cx = width / 2f
            val ringDiameter = 64f * density
            val cy = ringDiameter / 2f
            val fade = (1f - ((progress - 0.55f).coerceAtLeast(0f) / 0.45f)).coerceIn(0f, 1f)
            val radius = (10f + 18f * progress) * density
            ringPaint.alpha = (240 * fade).toInt()
            dotPaint.alpha = (220 * fade).toInt()
            canvas.drawCircle(cx, cy, radius, ringPaint)
            canvas.drawCircle(cx, cy, 4.5f * density, dotPaint)
            if (label.isNotEmpty()) {
                val tw = textPaint.measureText(label)
                val padX = 8f * density
                val pillH = 20f * density
                val top = ringDiameter + 2f * density
                pillRect.set(cx - tw / 2f - padX, top, cx + tw / 2f + padX, top + pillH)
                pillPaint.alpha = (220 * fade).toInt()
                textPaint.alpha = (255 * fade).toInt()
                canvas.drawRoundRect(pillRect, pillH / 2f, pillH / 2f, pillPaint)
                canvas.drawText(label, cx, top + pillH * 0.72f, textPaint)
            }
        }
    }

    private enum class ActionIcon {
        ARROW_UP,
        OPEN,
        STOP,
    }

    /** Icons drawn on a 24-unit grid, scaled to the view. */
    private class ActionIconView(
        context: Context,
        private val icon: ActionIcon,
        tint: Int,
    ) : View(context) {
        private val path = Path()
        private val rect = RectF()
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = tint
            style = Paint.Style.FILL
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val unit = minOf(width, height) / 24f
            stroke.strokeWidth = (if (icon == ActionIcon.ARROW_UP) 2.2f else 1.9f) * unit
            fun x(value: Float) = value * unit
            when (icon) {
                ActionIcon.ARROW_UP -> {
                    path.reset()
                    path.moveTo(x(12f), x(19f))
                    path.lineTo(x(12f), x(5f))
                    path.moveTo(x(6f), x(11f))
                    path.lineTo(x(12f), x(5f))
                    path.lineTo(x(18f), x(11f))
                    canvas.drawPath(path, stroke)
                }
                ActionIcon.OPEN -> {
                    path.reset()
                    path.moveTo(x(14f), x(4f))
                    path.lineTo(x(20f), x(4f))
                    path.lineTo(x(20f), x(10f))
                    path.moveTo(x(20f), x(4f))
                    path.lineTo(x(11f), x(13f))
                    path.moveTo(x(18f), x(14f))
                    path.lineTo(x(18f), x(20f))
                    path.lineTo(x(4f), x(20f))
                    path.lineTo(x(4f), x(6f))
                    path.lineTo(x(10f), x(6f))
                    canvas.drawPath(path, stroke)
                }
                ActionIcon.STOP -> {
                    rect.set(x(1f), x(1f), x(23f), x(23f))
                    canvas.drawRoundRect(rect, x(5f), x(5f), fill)
                }
            }
        }
    }
}
