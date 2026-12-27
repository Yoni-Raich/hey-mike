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



package dev.androidagent.desktop.firstrun

import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.app.PhoneSignIn
import dev.androidagent.desktop.app.codexDevicePage
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.app.NodeClient
import dev.androidagent.desktop.app.TerminalPlace
import dev.androidagent.desktop.app.rememberTerminalSignIn
import dev.androidagent.desktop.app.terminalOffered
import dev.androidagent.desktop.app.terminalSignIn
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.StatusGlyph
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.env.isOpenableLink
import dev.androidagent.desktop.text.Bidi
import dev.androidagent.desktop.text.Formats
import dev.androidagent.desktop.text.MikeStrings
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeFonts
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.ChatStatus
import dev.androidagent.node.CompleteSignIn
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.Intent
import dev.androidagent.node.NodeState
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn

/**
 * Where `Open install page` on Claude's card goes: Anthropic's page on installing Claude Code.
 * The contract has no field for it; plan 2E may take it from the node.
 */
const val CLAUDE_INSTALL_PAGE = "https://code.claude.com/docs/en/setup"

/**
 * Step 3 (DESIGN §4.5, mockup 11): `Connect an engine`, a card for Codex and one for Claude (in
 * that order, each only when the node lists it; no other engine has a card, ruling 12), then
 * `Back`, `Skip for now` (always there) and `Continue`, enabled when one of the two is ready and
 * signed in (`EngineState.ready`).
 *
 * Every button sends one intent with a fresh id; nothing opens a browser by itself; every state
 * comes from `NodeState.engines`. A sign-in state or a runtime stage this build does not know
 * draws one neutral line and `Check again` (`RefreshAccount`, which reads the engine's state
 * again), and offers nothing else.
 */
@Composable
internal fun Engines(node: NodeState, client: NodeClient, ui: AppState, env: AppEnvironment) {
    val strings = LocalStrings.current
    val model = ui.firstRunScreen
    val send: (Intent) -> Unit = { client.perform(it) }
    StepFrame(FirstRunStep.ENGINES, FirstRunTags.engines) {
        StepTitle(strings.firstRun.enginesTitle, strings.firstRun.enginesHint)
        for (kind in firstRunEngines) {
            val engine = node.engines.firstOrNull { it.kind == kind } ?: continue
            EngineCard(engine, strings, env, ui, client, send, Modifier.padding(bottom = MikeDimens.space12))
        }
        StepFooter(onBack = { model.step = FirstRunStep.CONSENT }) {
            QuietButton(strings.firstRun.skipForNow, { model.step = FirstRunStep.PLACE }, Modifier.testTag(FirstRunTags.skip))
            val ready = canContinue(node)
            PrimaryButton(
                strings.core.continueAction,
                { if (canContinue(client.state.value)) model.step = FirstRunStep.PLACE },
                Modifier.testTag(FirstRunTags.continueButton),
                enabled = ready,
                reason = if (ready) null else strings.firstRun.continueReason,
            )
        }
    }
}

/** An engine card (mockup 11): `surface`, radius 16, padding 16; its name and status tag above its body. */
@Composable
private fun EngineCard(
    engine: EngineState,
    strings: MikeStrings,
    env: AppEnvironment,
    ui: AppState,
    client: NodeClient,
    send: (Intent) -> Unit,
    modifier: Modifier,
) {
    val colors = LocalMikeColors.current
    val kind = engine.kind
    val name = engineName(kind, strings)
    val status = if (kind == Engine.CODEX) codexStatus(engine, strings) else claudeStatus(engine, strings)
    Column(
        modifier
            .testTag(FirstRunTags.card(kind))
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(MikeDimens.cardRadius))
            .padding(MikeDimens.space16),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeIcon(if (kind == Engine.CODEX) MikeIcons.terminal else MikeIcons.engines, contentDescription = null, tint = colors.text2, modifier = Modifier.size(MikeDimens.iconButton))
            Text(name, Modifier.semantics { heading() }, style = MikeType.title, color = colors.text)
            Spacer(Modifier.weight(1f))
            StatusTag(status.first, status.second, FirstRunTags.status(kind))
        }
        when (kind) {
            Engine.CODEX -> CodexBody(engine, strings, env, ui, client, send)
            else -> ClaudeBody(engine, strings, env, ui, client, send)
        }
    }
}

private fun engineName(kind: Engine, strings: MikeStrings): String =
    if (kind == Engine.CODEX) strings.firstRun.codex else strings.firstRun.claude

/** Codex's tag: the runtime's trouble first, then the sign-in. */
internal fun codexStatus(engine: EngineState, strings: MikeStrings): Pair<String, TagTone> {
    val s = strings.firstRun
    val stage = engine.runtime.stage
    return when {
        stage == RuntimeStage.ERROR -> s.tagRuntimeError to TagTone.FAILED
        else -> when (val signIn = engine.signIn) {
            is SignIn.Failed -> s.tagFailed to TagTone.FAILED
            is SignIn.InProgress -> s.tagWaiting to TagTone.WORKING
            is SignIn.SignedIn -> when {
                engine.ready -> s.tagReady to TagTone.DONE
                stage == RuntimeStage.PREPARING -> s.tagPreparing to TagTone.WORKING
                else -> s.signedIn to TagTone.NEUTRAL
            }
            SignIn.SignedOut -> s.tagSignedOut to TagTone.NEUTRAL
            SignIn.Unknown, SignIn.Unrecognized -> s.tagUnknown to TagTone.NEUTRAL
        }
    }
}

/** Claude's tag: not installed first, then the sign-in. */
internal fun claudeStatus(engine: EngineState, strings: MikeStrings): Pair<String, TagTone> {
    val s = strings.firstRun
    return when (engine.runtime.stage) {
        RuntimeStage.MISSING -> s.tagNotInstalled to TagTone.NEEDS
        RuntimeStage.ERROR -> s.tagRuntimeError to TagTone.FAILED
        RuntimeStage.PREPARING -> s.tagPreparing to TagTone.WORKING
        RuntimeStage.UNKNOWN -> s.tagUnknown to TagTone.NEUTRAL
        RuntimeStage.READY, RuntimeStage.RUNNING -> when (engine.signIn) {
            is SignIn.SignedIn -> s.tagReady to TagTone.DONE
            is SignIn.Failed -> s.tagFailed to TagTone.FAILED
            is SignIn.InProgress, SignIn.SignedOut -> s.tagSignedOut to TagTone.NEUTRAL
            SignIn.Unknown, SignIn.Unrecognized -> s.tagUnknown to TagTone.NEUTRAL
        }
    }
}

/**
 * Codex: the runtime (prepared with a bar and its share; not downloaded; an error with the
 * node's message; a stage not known), then the sign-in, which the runtime never blocks. The
 * runtime's button (`Download`, `Download again`) shares one row with the sign-in's, after it.
 */
@Composable
private fun CodexBody(engine: EngineState, strings: MikeStrings, env: AppEnvironment, ui: AppState, client: NodeClient, send: (Intent) -> Unit) {
    val colors = LocalMikeColors.current
    val s = strings.firstRun
    val kind = engine.kind
    val runtime = engine.runtime
    val top = Modifier.padding(top = MikeDimens.space12)
    val prepare = { send(PrepareEngine(env.newId(), kind)) }
    val runtimeActions = when (runtime.stage) {
        RuntimeStage.MISSING -> listOf(CardAction(s.download, FirstRunTags.download(kind), prepare, MikeIcons.download))
        RuntimeStage.ERROR -> listOf(CardAction(s.downloadAgain, FirstRunTags.downloadAgain(kind), prepare, MikeIcons.download))
        RuntimeStage.READY, RuntimeStage.RUNNING, RuntimeStage.PREPARING, RuntimeStage.UNKNOWN -> emptyList()
    }
    when (runtime.stage) {
        RuntimeStage.READY, RuntimeStage.RUNNING -> Unit
        RuntimeStage.PREPARING -> Preparing(engine, strings, env)
        RuntimeStage.MISSING -> Caption(s.runtimeMissing, FirstRunTags.runtimeLine(kind), colors.text2, top)
        RuntimeStage.ERROR -> Problem(runtime.message.ifBlank { s.tagRuntimeError }, FirstRunTags.runtimeMessage(kind), top)
        RuntimeStage.UNKNOWN -> Caption(s.unknownRuntime, FirstRunTags.runtimeLine(kind), colors.text3, top)
    }
    when (val signIn = engine.signIn) {
        SignIn.SignedOut -> {
            val signInAction = CardAction(
                strings.core.signIn, FirstRunTags.signIn(kind), { send(StartSignIn(env.newId(), kind)) },
                MikeIcons.account, ActionKind.PRIMARY, enabled = !engine.busy,
            )
            CardActions(listOf(signInAction) + runtimeActions)
            Caption(s.vaultNote, FirstRunTags.note(kind), colors.text3, Modifier.padding(top = MikeDimens.space8))
        }
        is SignIn.InProgress -> {
            CardActions(runtimeActions)
            InProgress(engine, signIn, strings, env, ui, client, send)
        }
        is SignIn.SignedIn -> {
            SignedInLine(engine, signIn, strings, top)
            CardActions(runtimeActions)
        }
        is SignIn.Failed -> {
            Problem(signIn.message, FirstRunTags.failure(kind), top)
            CardActions(listOf(CardAction(s.tryAgain, FirstRunTags.tryAgain(kind), { send(StartSignIn(env.newId(), kind)) }, MikeIcons.refresh)) + runtimeActions)
        }
        SignIn.Unknown, SignIn.Unrecognized -> {
            Caption(s.unknownSignIn, FirstRunTags.neutral(kind), colors.text2, top)
            CardActions(listOf(checkAgain(kind, strings, env, send)) + runtimeActions)
        }
    }
}

/** A runtime being prepared: the bar, `Preparing runtime · 38%`, and the node's own words under it. */
@Composable
private fun Preparing(engine: EngineState, strings: MikeStrings, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val kind = engine.kind
    val progress = engine.runtime.progress
    val formats = remember(env.zone) { Formats(env.zone) }
    ProgressBar(progress, FirstRunTags.progress(kind), Modifier.padding(top = MikeDimens.space12, bottom = MikeDimens.space4))
    val line = progress?.let { strings.firstRun.preparingRuntime(formats.percent(it.coerceIn(0f, 1f).toDouble())) }
        ?: strings.firstRun.preparingRuntimeNoShare
    Caption(line, FirstRunTags.runtimeLine(kind), colors.text3)
    val message = engine.runtime.message
    if (message.isNotBlank()) {
        Text(message, Modifier.testTag(FirstRunTags.runtimeMessage(kind)), style = MikeType.caption.copy(textDirection = NodeText), color = colors.text3)
    }
}

/**
 * A sign-in under way: the device code large (mono 28, left to right) with `Copy code`, `Open
 * sign-in page` when the node gives an http or https link (nothing opens by itself), the form for
 * a pasted code when the sign-in asks for one, the waiting line and `Cancel`.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InProgress(
    engine: EngineState,
    signIn: SignIn.InProgress,
    strings: MikeStrings,
    env: AppEnvironment,
    ui: AppState,
    client: NodeClient,
    send: (Intent) -> Unit,
) {
    val colors = LocalMikeColors.current
    val s = strings.firstRun
    val kind = engine.kind
    val model = ui.firstRunScreen
    val code = signIn.userCode?.takeIf { it.isNotBlank() }
    val url = signIn.loginUrl?.takeIf { isOpenableLink(it) }
    val devicePage = if (kind == Engine.CODEX) codexDevicePage(signIn) else null
    val open = (devicePage ?: url)?.let {
        CardAction(
            s.openSignInPage, FirstRunTags.openSignInPage(kind), { env.platform.openLink(it) }, MikeIcons.openExternal,
            if (signIn.needsPastedCode) ActionKind.SECONDARY else ActionKind.PRIMARY,
        )
    }
    if (code != null) {
        Text(s.enterCode, Modifier.padding(top = MikeDimens.space12), style = MikeType.label, color = colors.text2)
        FlowRow(
            Modifier.fillMaxWidth().padding(top = MikeDimens.gapIconText),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        ) {
            CodeBox(code, FirstRunTags.code(kind))
            CardButton(CardAction(s.copyCode, FirstRunTags.copyCode(kind), { AppActions(client, ui, env).copy(code) }, MikeIcons.copy))
            if (open != null) {
                Spacer(Modifier.weight(1f))
                CardButton(open)
            }
        }
        if (devicePage != null) PhoneSignIn(devicePage)
    } else if (open != null) {
        CardActions(listOf(open))
    }
    if (signIn.needsPastedCode) {
        Text(s.pasteCode, Modifier.padding(top = MikeDimens.space12), style = MikeType.label, color = colors.text2)
        Row(
            Modifier.fillMaxWidth().padding(top = MikeDimens.gapIconText),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val typed = model.pastedCode.text.trim()
            val complete = {
                if (typed.isNotEmpty()) {
                    send(CompleteSignIn(env.newId(), kind, typed))
                    model.pastedCode = TextFieldValue("")
                }
            }
            MikeTextField(
                value = model.pastedCode,
                onValueChange = { model.pastedCode = it },
                placeholder = s.codePlaceholder,
                modifier = Modifier.weight(1f).testTag(FirstRunTags.pastedCode(kind)),
                label = s.pasteCode,
                textStyle = MikeType.code,
                onSubmit = complete,
            )
            PrimaryButton(
                strings.core.continueAction,
                complete,
                Modifier.testTag(FirstRunTags.completeSignIn(kind)),
                enabled = typed.isNotEmpty(),
                small = true,
            )
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = MikeDimens.space12),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        StatusGlyph(ChatStatus.WORKING, Modifier.clearAndSetSemantics { })
        Caption(s.waitingForSignIn, FirstRunTags.waiting(kind), colors.text3, Modifier.weight(1f))
        QuietButton(
            strings.core.cancel,
            {
                model.pastedCode = TextFieldValue("")
                send(CancelSignIn(env.newId(), kind))
            },
            Modifier.testTag(FirstRunTags.cancelSignIn(kind)),
            small = true,
        )
    }
    if (kind == Engine.CODEX) Caption(s.vaultNote, FirstRunTags.note(kind), colors.text3, Modifier.padding(top = MikeDimens.space8))
}

/** The device code: mono 28 SemiBold, left to right, on `sunken` with a `line` border (mockup 11). */
@Composable
private fun CodeBox(code: String, tag: String) {
    val colors = LocalMikeColors.current
    val shape = RoundedCornerShape(MikeDimens.commandBlockRadius)
    Text(
        Bidi.safe(code),
        Modifier
            .testTag(tag)
            .background(colors.sunken, shape)
            .border(MikeDimens.border, colors.line, shape)
            .padding(horizontal = MikeDimens.space12, vertical = MikeDimens.space4),
        style = MikeType.display.copy(fontFamily = MikeFonts.mono, fontWeight = FontWeight.W600, textDirection = NodeText, letterSpacing = MikeType.overline.letterSpacing * 3),
        color = colors.text,
        maxLines = 1,
    )
}

/** Signed in: a `done` check and `Codex is ready · signed in` (or `Signed in` while the runtime is not ready), the account under it. */
@Composable
private fun SignedInLine(engine: EngineState, signIn: SignIn.SignedIn, strings: MikeStrings, modifier: Modifier) {
    val colors = LocalMikeColors.current
    val kind = engine.kind
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText)) {
        MikeIcon(MikeIcons.check, contentDescription = null, tint = colors.done, modifier = Modifier.size(MikeDimens.iconRow))
        Text(
            if (engine.ready) strings.firstRun.readySignedIn(engineName(kind, strings)) else strings.firstRun.signedIn,
            Modifier.testTag(FirstRunTags.signedIn(kind)),
            style = MikeType.body,
            color = colors.text,
        )
    }
    if (signIn.label.isNotBlank()) {
        Text(
            signIn.label,
            Modifier.padding(top = MikeDimens.space2).testTag(FirstRunTags.account(kind)),
            style = MikeType.caption,
            color = colors.text2,
        )
    }
}

/**
 * Claude: not installed (`Open install page`, `Check again`); found and signed out (`Sign in
 * inside Claude Code, then check again.`, and `Open a terminal to sign in` when the product can
 * open one); signed in; a failure or a state not known (one line and `Check again`). Its buttons
 * come from [claudeActions]. After `Open a terminal to sign in`, the wait (`Finish the sign-in in
 * the terminal…`) or the failure shows under the buttons; the wait ends when the card leaves.
 */
@Composable
private fun ClaudeBody(engine: EngineState, strings: MikeStrings, env: AppEnvironment, ui: AppState, client: NodeClient, send: (Intent) -> Unit) {
    val colors = LocalMikeColors.current
    val s = strings.firstRun
    val kind = engine.kind
    val top = Modifier.padding(top = MikeDimens.space12)
    val runtime = engine.runtime
    when (runtime.stage) {
        RuntimeStage.MISSING -> {
            Text(s.claudeMissing, top.testTag(FirstRunTags.note(kind)), style = MikeType.body, color = colors.text2)
            Caption(s.claudeMissingNote, "", colors.text3, Modifier.padding(top = MikeDimens.space4))
        }
        RuntimeStage.PREPARING -> Preparing(engine, strings, env)
        RuntimeStage.ERROR -> Problem(runtime.message.ifBlank { s.tagRuntimeError }, FirstRunTags.runtimeMessage(kind), top)
        RuntimeStage.UNKNOWN -> Caption(s.unknownRuntime, FirstRunTags.neutral(kind), colors.text2, top)
        RuntimeStage.READY, RuntimeStage.RUNNING -> when (val signIn = engine.signIn) {
            is SignIn.SignedIn -> SignedInLine(engine, signIn, strings, top)
            is SignIn.Failed -> Problem(signIn.message, FirstRunTags.failure(kind), top)
            SignIn.SignedOut, is SignIn.InProgress -> Text(s.claudeSignIn, top.testTag(FirstRunTags.note(kind)), style = MikeType.body, color = colors.text2)
            SignIn.Unknown, SignIn.Unrecognized -> Caption(s.unknownSignIn, FirstRunTags.neutral(kind), colors.text2, top)
        }
    }
    val terminal = ui.terminalSignIn(TerminalPlace.FIRST_RUN)
    val openTerminal = rememberTerminalSignIn(ui, TerminalPlace.FIRST_RUN, client, env, kind)
    val offered = terminalOffered(engine, env)
    CardActions(claudeActions(engine, strings, env, send, if (offered) openTerminal else null, terminal.opening))
    if (terminal.waiting) Caption(s.finishInTerminal, FirstRunTags.terminalWaiting(kind), colors.text2, Modifier.padding(top = MikeDimens.space8))
    if (terminal.failed) Caption(s.terminalFailed, FirstRunTags.terminalFailed(kind), colors.failed, Modifier.padding(top = MikeDimens.space8))
}

/**
 * The buttons of Claude's card, in order. For a Claude that is found and signed out,
 * [openTerminal] (given only when the product can open a terminal) is the primary `Open a
 * terminal to sign in`, before `Check again`; it is disabled while [opening].
 */
internal fun claudeActions(
    engine: EngineState,
    strings: MikeStrings,
    env: AppEnvironment,
    send: (Intent) -> Unit,
    openTerminal: (() -> Unit)? = null,
    opening: Boolean = false,
): List<CardAction> {
    val kind = engine.kind
    val check = checkAgain(kind, strings, env, send)
    return when (engine.runtime.stage) {
        RuntimeStage.MISSING -> listOf(
            CardAction(strings.firstRun.openInstallPage, FirstRunTags.openInstallPage(kind), { env.platform.openLink(CLAUDE_INSTALL_PAGE) }, MikeIcons.openExternal),
            check,
        )
        RuntimeStage.READY, RuntimeStage.RUNNING -> when {
            engine.signIn is SignIn.SignedIn -> emptyList()
            openTerminal != null && engine.signIn == SignIn.SignedOut -> listOf(
                CardAction(strings.firstRun.openTerminalToSignIn, FirstRunTags.openTerminal(kind), openTerminal, MikeIcons.terminal, ActionKind.PRIMARY, enabled = !opening),
                check,
            )
            else -> listOf(check)
        }
        RuntimeStage.PREPARING, RuntimeStage.ERROR, RuntimeStage.UNKNOWN -> listOf(check)
    }
}

/** `Check again`: `RefreshAccount`, which reads the engine's install and sign-in state again. */
private fun checkAgain(kind: Engine, strings: MikeStrings, env: AppEnvironment, send: (Intent) -> Unit) =
    CardAction(strings.core.checkAgain, FirstRunTags.checkAgain(kind), { send(RefreshAccount(env.newId(), kind)) }, MikeIcons.refresh)

/** A caption (12/16) in [color], tagged [tag] when it is not empty. */
@Composable
private fun Caption(text: String, tag: String, color: Color, modifier: Modifier = Modifier) {
    Text(text, if (tag.isEmpty()) modifier else modifier.testTag(tag), style = MikeType.caption, color = color)
}

/** A trouble the node reports: a `failed` warning and its English words, left to right. */
@Composable
private fun Problem(message: String, tag: String, modifier: Modifier) {
    val colors = LocalMikeColors.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalAlignment = Alignment.Top) {
        MikeIcon(MikeIcons.warning, contentDescription = null, tint = colors.failed, modifier = Modifier.padding(top = MikeDimens.space2).size(MikeDimens.iconRow))
        // The node's English sentence reads left to right, and sits beside its icon at the window's start (task C4).
        val start = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
        Text(message, Modifier.weight(1f).testTag(tag), style = MikeType.body.copy(textDirection = NodeText, textAlign = start), color = colors.text)
    }
}
