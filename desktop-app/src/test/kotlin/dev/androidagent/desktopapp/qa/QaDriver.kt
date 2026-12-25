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


package dev.androidagent.desktopapp.qa

import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.Frame
import java.awt.Point
import java.awt.event.InputEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseEvent
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import javax.accessibility.Accessible
import javax.accessibility.AccessibleState
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.system.exitProcess
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skiko.SkiaLayer

/**
 * Drives the real window of a QA run from inside its own process (`-Pqa.drive=<file>`): a line of the file is one
 * command. Keys and clicks are events for Mike's own component, never the computer's keyboard or mouse; a picture is
 * Mike's own drawing surface, so no other window can be in it. What is on screen is read from the Java accessibility
 * tree, as a screen reader would. Each line is written to `drive.txt` beside the pictures with PASS or FAIL.
 *
 * `size W H` · `type text` · `key ctrl+n` · `click name` · `until text` · `gone text` · `wait ms` · `shot name` ·
 * `tab n` (press Tab, write down what has the focus) · `tree` · `quit`. `\n` in `type` is Shift+Enter.
 */
internal class QaDriver(private val script: File, private val out: File) {
    private val log = File(out.apply { mkdirs() }, "drive.txt").apply { writeText("") }
    private var failed = 0

    fun start() {
        Thread({ run() }, "qa-driver").apply { isDaemon = true }.start()
    }

    private fun run() {
        val window = await(60_000) { onUi { Frame.getFrames().filterIsInstance<JFrame>().firstOrNull { it.isShowing && layer(it) != null } } }
        if (window == null) say("FAIL no window") else script.readLines(Charsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.forEach { line ->
            val result = runCatching { command(window, line.substringBefore(' '), line.substringAfter(' ', "")) }
            val note = result.getOrElse { "${it::class.simpleName}: ${it.message}" }
            if (result.isFailure) failed++
            say((if (result.isSuccess) "PASS " else "FAIL ") + line + if (note.isEmpty()) "" else "  -> $note")
        }
        say("END failed=$failed")
        exitProcess(if (failed == 0 && window != null) 0 else 3)
    }

    private fun say(line: String) = log.appendText(line + "\n", Charsets.UTF_8)

    private fun command(window: JFrame, name: String, rest: String): String = when (name) {
        "size" -> rest.split(' ').map { it.toInt() }.let { (w, h) ->
            onUi { window.size = Dimension(w, h) }
            Thread.sleep(400)
            onUi { "${window.width}x${window.height}" }
        }
        "type" -> { type(window, rest.replace("\\n", "\n")); "" }
        "key" -> { key(window, rest); Thread.sleep(150); "" }
        "click" -> { click(window, checkNotNull(await(10_000) { find(window, rest, exact = true) ?: find(window, rest, exact = false) }) { "not on screen" }); Thread.sleep(200); "" }
        "until" -> { checkNotNull(await(30_000) { find(window, rest, exact = false) }) { "not on screen after 30 s" }; "" }
        "gone" -> { check(await(15_000) { if (find(window, rest, exact = false) == null) true else null } == true) { "still on screen" }; "" }
        "wait" -> { Thread.sleep(rest.toLong()); "" }
        "shot" -> { shot(window, rest); "" }
        "tab" -> (1..rest.toInt()).joinToString(" | ") { key(window, "tab"); Thread.sleep(80); focused(window) }
        "focus" -> focused(window)
        "quit" -> ""
        "tree" -> nodes(window).joinToString(" | ") { it.label() }
        else -> error("unknown command")
    }

    private fun <T : Any> await(millis: Long, look: () -> T?): T? {
        val end = System.currentTimeMillis() + millis
        while (System.currentTimeMillis() < end) {
            look()?.let { return it }
            Thread.sleep(100)
        }
        return look()
    }

    private fun <T> onUi(block: () -> T): T {
        val result = AtomicReference<Result<T>>()
        SwingUtilities.invokeAndWait { result.set(runCatching(block)) }
        return result.get().getOrThrow()
    }

    private fun layer(root: Component): SkiaLayer? =
        root as? SkiaLayer ?: (root as? Container)?.components?.firstNotNullOfOrNull { layer(it) }

    // ---- What is on screen ----

    private class Node(val name: String, val description: String, val focused: Boolean, val role: String, val at: Point?) {
        fun label() = listOf(name, description).filter { it.isNotBlank() }.distinct().joinToString(" / ").ifEmpty { "($role)" }
    }

    private fun nodes(window: JFrame): List<Node> = onUi {
        val found = mutableListOf<Node>()
        fun walk(item: Accessible, depth: Int) {
            val context = item.accessibleContext ?: return
            val box = runCatching { context.accessibleComponent }.getOrNull()
            val shown = runCatching { context.accessibleStateSet.contains(AccessibleState.SHOWING) || context.accessibleStateSet.contains(AccessibleState.VISIBLE) }.getOrDefault(true)
            val at = runCatching { box?.locationOnScreen?.let { Point(it.x + box.size.width / 2, it.y + box.size.height / 2) } }.getOrNull()
            val text = runCatching { context.accessibleText?.let { t -> (0 until t.charCount).joinToString("") { i -> t.getAtIndex(1, i).orEmpty() } } }.getOrNull()
            if (shown) found += Node(
                context.accessibleName ?: text.orEmpty(), context.accessibleDescription ?: text.orEmpty(),
                runCatching { context.accessibleStateSet.contains(AccessibleState.FOCUSED) }.getOrDefault(false), context.accessibleRole?.toString().orEmpty(), at,
            )
            if (depth < 60) for (i in 0 until context.accessibleChildrenCount) context.getAccessibleChild(i)?.let { walk(it, depth + 1) }
        }
        walk(window, 0)
        found
    }

    /** The last match is the innermost, or the one drawn on top. */
    private fun find(window: JFrame, text: String, exact: Boolean): Node? = nodes(window).lastOrNull { node ->
        node.at != null && listOf(node.name, node.description).any { if (exact) it.trim() == text else text in it }
    }

    private fun focused(window: JFrame) = nodes(window).lastOrNull { it.focused }?.label() ?: "(nothing)"

    // ---- What a person does ----

    private fun click(window: JFrame, node: Node) = onUi {
        val target = checkNotNull(layer(window)).canvas
        val at = Point(checkNotNull(node.at)).also { SwingUtilities.convertPointFromScreen(it, target) }
        fun send(id: Int, buttons: Int, button: Int, clicks: Int) =
            target.dispatchEvent(MouseEvent(target, id, System.currentTimeMillis(), buttons, at.x, at.y, clicks, false, button))
        send(MouseEvent.MOUSE_MOVED, 0, MouseEvent.NOBUTTON, 0)
        send(MouseEvent.MOUSE_PRESSED, InputEvent.BUTTON1_DOWN_MASK, MouseEvent.BUTTON1, 1)
        send(MouseEvent.MOUSE_RELEASED, 0, MouseEvent.BUTTON1, 1)
    }

    private fun keyEvent(window: JFrame, id: Int, modifiers: Int, code: Int, char: Char) = onUi {
        val target = window.mostRecentFocusOwner ?: checkNotNull(layer(window)).canvas
        val location = if (id == KeyEvent.KEY_TYPED) KeyEvent.KEY_LOCATION_UNKNOWN else KeyEvent.KEY_LOCATION_STANDARD
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager()
            .redispatchEvent(target, KeyEvent(target, id, System.currentTimeMillis(), modifiers, code, char, location))
    }

    private fun type(window: JFrame, text: String) {
        for (char in text) {
            // After a new line the box is drawn again before the next letter, as at a person's speed.
            if (char == '\n') key(window, "shift+enter").also { Thread.sleep(120) } else keyEvent(window, KeyEvent.KEY_TYPED, 0, KeyEvent.VK_UNDEFINED, char)
            Thread.sleep(8)
        }
    }

    private fun key(window: JFrame, chord: String) {
        val parts = chord.lowercase().split('+')
        var modifiers = 0
        for (part in parts.dropLast(1)) modifiers = modifiers or when (part) {
            "ctrl" -> InputEvent.CTRL_DOWN_MASK
            "shift" -> InputEvent.SHIFT_DOWN_MASK
            "alt" -> InputEvent.ALT_DOWN_MASK
            else -> error("unknown modifier $part")
        }
        val (code, char) = when (val last = parts.last()) {
            "enter" -> KeyEvent.VK_ENTER to '\n'
            "esc" -> KeyEvent.VK_ESCAPE to 27.toChar()
            "tab" -> KeyEvent.VK_TAB to '\t'
            "space" -> KeyEvent.VK_SPACE to ' '
            "up" -> KeyEvent.VK_UP to KeyEvent.CHAR_UNDEFINED
            "down" -> KeyEvent.VK_DOWN to KeyEvent.CHAR_UNDEFINED
            "f6" -> KeyEvent.VK_F6 to KeyEvent.CHAR_UNDEFINED
            else -> KeyEvent.getExtendedKeyCodeForChar(last.single().code) to last.single()
        }
        keyEvent(window, KeyEvent.KEY_PRESSED, modifiers, code, char)
        if (modifiers == 0 && char != KeyEvent.CHAR_UNDEFINED) keyEvent(window, KeyEvent.KEY_TYPED, 0, KeyEvent.VK_UNDEFINED, char)
        keyEvent(window, KeyEvent.KEY_RELEASED, modifiers, code, char)
    }

    private fun shot(window: JFrame, name: String) {
        Thread.sleep(300)
        val bitmap = checkNotNull(onUi { layer(window)?.screenshot() }) { "nothing drawn yet" }
        val png = checkNotNull(Image.makeFromBitmap(bitmap).encodeToData(EncodedImageFormat.PNG)) { "not encoded" }
        File(out, "$name.png").writeBytes(png.bytes)
    }
}
