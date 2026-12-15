/*
 * Hey Mike - an on-device Android AI agent.
 * Copyright (C) 2025-2026 Yoni Raich
 *
 * SPDX-License-Identifier: AGPL-3.0-only
 */

package dev.androidagent.desktopapp.shell

import dev.androidagent.core.NodeGrant
import dev.androidagent.remote.EnrollmentDecision
import dev.androidagent.remote.EnrollmentPrompt
import dev.androidagent.remote.NodeEnrollmentServer
import dev.androidagent.remote.NodeGrantText
import java.awt.BorderLayout
import java.awt.Dimension
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import javax.swing.BorderFactory
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.JButton
import javax.swing.JCheckBox
import javax.swing.JDialog
import javax.swing.JFileChooser
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import javax.swing.Timer

/**
 * The Windows dialogs for live control, in the same Swing style as the chat-sync pairing dialog.
 * Nothing is checked by default: the person picks each access the phone gets.
 */
object DeviceAccessDialogs {
    /** Asked from a network thread while the phone waits; declines by itself shortly before the phone gives up. */
    fun ask(prompt: EnrollmentPrompt): EnrollmentDecision? {
        val answer = CompletableFuture<EnrollmentDecision?>()
        val window = NodeEnrollmentServer.CONFIRM_WINDOW_MS.toLong() - 10_000L
        SwingUtilities.invokeLater {
            val shares = if (prompt.callerShares.isEmpty()) "nothing yet" else NodeGrantText.join(prompt.callerShares)
            val dialog = accessDialog(
                title = "Live control request",
                lines = listOf(
                    "${prompt.caller.displayName} asks to use this computer.",
                    "It shares with this computer: $shares.",
                    "Choose what ${prompt.caller.displayName} may use here. You can change this later in Settings.",
                ),
                current = EnrollmentDecision(emptySet()),
                allow = "Allow",
                decline = "Decline",
            ) { answer.complete(it) }
            Timer(window.toInt()) { if (dialog.isVisible) dialog.dispose(); answer.complete(null) }
                .apply { isRepeats = false }
                .start()
            dialog.isVisible = true
        }
        return runCatching { answer.get(window + 1_000L, TimeUnit.MILLISECONDS) }.getOrNull()
    }

    /** Called from the Settings button on the UI thread. */
    fun changeAccess(peerName: String, current: EnrollmentDecision): EnrollmentDecision? {
        var result: EnrollmentDecision? = null
        onEdt {
            accessDialog(
                title = "Access for $peerName",
                lines = listOf("Choose what $peerName may use on this computer. Removing access applies at once."),
                current = current,
                allow = "Save",
                decline = "Cancel",
            ) { result = it }.isVisible = true
        }
        return result
    }

    fun confirmUnpair(peerName: String): Boolean {
        var yes = false
        onEdt {
            yes = JOptionPane.showConfirmDialog(
                null,
                "Unpair $peerName? Live control and chat sync stop on this computer. Chat history stays on both devices.",
                "Unpair",
                JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE,
            ) == JOptionPane.OK_OPTION
        }
        return yes
    }

    private fun accessDialog(
        title: String,
        lines: List<String>,
        current: EnrollmentDecision,
        allow: String,
        decline: String,
        done: (EnrollmentDecision?) -> Unit,
    ): JDialog {
        val dialog = JDialog(null as java.awt.Frame?, title, true)
        dialog.defaultCloseOperation = JDialog.DISPOSE_ON_CLOSE
        val body = JPanel().apply {
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = BorderFactory.createEmptyBorder(12, 14, 8, 14)
        }
        lines.forEach { body.add(JLabel(it)) }
        val boxes = DesktopDeviceLink.offered.associateWith { grant ->
            JCheckBox(NodeGrantText.describe(grant), grant in current.grants).also(body::add)
        }
        body.add(JLabel(" "))
        body.add(JLabel("Allowed project folders (needed for runs, commands and files):"))
        val folders = DefaultListModel<String>().apply { current.allowedProjects.sorted().forEach(::addElement) }
        val list = JList(folders)
        body.add(JScrollPane(list).apply { preferredSize = Dimension(480, 90); alignmentX = 0f })
        val folderButtons = JPanel().apply {
            alignmentX = 0f
            add(JButton("Add folder").apply {
                addActionListener {
                    val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
                    if (chooser.showOpenDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                        val path = chooser.selectedFile.canonicalPath
                        if (!folders.contains(path)) folders.addElement(path)
                    }
                }
            })
            add(JButton("Remove").apply { addActionListener { list.selectedValuesList.forEach(folders::removeElement) } })
        }
        body.add(folderButtons)

        var answered = false
        fun finish(decision: EnrollmentDecision?) {
            if (answered) return
            answered = true
            dialog.dispose()
            done(decision)
        }
        val buttons = JPanel().apply {
            add(JButton(allow).apply {
                addActionListener {
                    val chosen: Set<NodeGrant> = boxes.filterValues { it.isSelected }.keys
                    val projects = (0 until folders.size()).map(folders::get).toSet()
                    if (chosen.any { it in NodeGrantText.projectScoped } && projects.isEmpty()) {
                        JOptionPane.showMessageDialog(dialog, "Add at least one project folder for runs, commands or files.")
                    } else {
                        finish(EnrollmentDecision(chosen, projects))
                    }
                }
            })
            add(JButton(decline).apply { addActionListener { finish(null) } })
        }
        dialog.addWindowListener(object : java.awt.event.WindowAdapter() {
            override fun windowClosed(e: java.awt.event.WindowEvent) = finish(null)
        })
        dialog.contentPane.add(body, BorderLayout.CENTER)
        dialog.contentPane.add(buttons, BorderLayout.SOUTH)
        dialog.pack()
        dialog.setLocationRelativeTo(null)
        dialog.isAlwaysOnTop = true
        return dialog
    }

    private fun onEdt(block: () -> Unit) {
        if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeAndWait(block)
    }
}
