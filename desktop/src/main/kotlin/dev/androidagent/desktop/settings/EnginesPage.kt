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



package dev.androidagent.desktop.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import dev.androidagent.desktop.app.AppActions
import dev.androidagent.desktop.app.PhoneSignIn
import dev.androidagent.desktop.app.codexDevicePage
import dev.androidagent.desktop.app.TerminalPlace
import dev.androidagent.desktop.app.rememberTerminalSignIn
import dev.androidagent.desktop.app.terminalOffered
import dev.androidagent.desktop.app.terminalSignIn
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.QuietButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeIcon
import dev.androidagent.desktop.theme.MikeIcons
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.AccountView
import dev.androidagent.node.AddCodexAccount
import dev.androidagent.node.CancelSignIn
import dev.androidagent.node.Engine
import dev.androidagent.node.EngineState
import dev.androidagent.node.PrepareEngine
import dev.androidagent.node.RefreshAccount
import dev.androidagent.node.RuntimeStage
import dev.androidagent.node.RuntimeView
import dev.androidagent.node.SetDefaultEngine
import dev.androidagent.node.SetEngineDefault
import dev.androidagent.node.SetLongContext
import dev.androidagent.node.SignIn
import dev.androidagent.node.StartSignIn
import dev.androidagent.node.SwitchCodexAccount
import kotlin.math.roundToInt

/** The engines Settings offers (ruling 12): no other engine has a section anywhere. */
internal val offeredEngines: List<Engine> = listOf(Engine.CODEX, Engine.CLAUDE)

/** The engines of [ctx]'s node this page draws, in the order of [offeredEngines]. */
internal fun offered(ctx: SettingsContext): List<EngineState> =
    offeredEngines.mapNotNull { kind -> ctx.node.engines.firstOrNull { it.kind == kind } }

/**
 * Engines and accounts (DESIGN §4.6, mockup 12-A): the default engine, a card per engine (its
 * runtime line, its sign-in, Codex's accounts in Mike's vault), the default model and effort of
 * each, and long context. Every control sends its intent; a refusal shows under the control.
 * Sign out and Remove ask first; Switch does not.
 */
@Composable
internal fun EnginesPage(ctx: SettingsContext) {
    val s = LocalStrings.current.settings
    ChoiceLine(
        s.defaultEngine, s.defaultEngineNote, SettingsTags.defaultEngine,
        offeredEngines.map { engineName(s, it) },
        offeredEngines.indexOf(ctx.node.settings.defaultEngine),
    ) { i ->
        if (offeredEngines[i] != ctx.node.settings.defaultEngine) {
            ctx.send(SettingsTags.defaultEngine, SetDefaultEngine(ctx.id(), offeredEngines[i]))
        }
    }
    RefusalLine(ctx, SettingsTags.defaultEngine)

    Box(Modifier.height(MikeDimens.space16))
    for (engine in offered(ctx)) EngineCard(ctx, engine)

    for (engine in offered(ctx)) ModelLine(ctx, engine)

    ToggleLine(s.longContext, s.longContextNote, SettingsTags.longContext, ctx.node.settings.longContext) { on ->
        ctx.send(SettingsTags.longContext, SetLongContext(ctx.id(), on))
    }
    RefusalLine(ctx, SettingsTags.longContext)
}

/** The runtime line of [engine] (mockup `.src`): built from the node's fields, never its message, except for ERROR. */
internal fun runtimeLine(s: SettingsStrings, engine: Engine, runtime: RuntimeView): String = when (runtime.stage) {
    RuntimeStage.READY, RuntimeStage.RUNNING -> {
        val version = runtime.version ?: "—"
        if (engine == Engine.CODEX) s.codexRuntime(version) else s.claudeVersion(version)
    }
    RuntimeStage.PREPARING -> runtime.progress?.let { s.preparing((it * 100).roundToInt().coerceIn(0, 100)) } ?: s.preparingNoProgress
    RuntimeStage.MISSING -> if (engine == Engine.CODEX) s.codexMissing else s.claudeMissing
    RuntimeStage.ERROR -> runtime.message
    RuntimeStage.UNKNOWN -> s.runtimeUnknown
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EngineCard(ctx: SettingsContext, engine: EngineState) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.settings
    val kind = engine.kind
    val control = SettingsTags.engineCard(kind)
    val enabled = !engine.busy
    // Claude found and signed out: the product's terminal is the way in (plan 2E), in place of Sign in.
    val terminal = if (kind == Engine.CLAUDE) ctx.ui.terminalSignIn(TerminalPlace.SETTINGS) else null
    val openTerminal = if (kind == Engine.CLAUDE) rememberTerminalSignIn(ctx.ui, TerminalPlace.SETTINGS, ctx.client, ctx.env, kind) else null
    val offered = terminalOffered(engine, ctx.env)
    SettingCard(Modifier.testTag(control)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            MikeIcon(if (kind == Engine.CODEX) MikeIcons.thought else MikeIcons.terminal, contentDescription = null, tint = colors.text, modifier = Modifier.size(MikeDimens.iconButton))
            Text(engineName(s, kind), style = MikeType.listTitle, color = colors.text)
            Box(Modifier.weight(1f))
        }
        val line = runtimeLine(s, kind, engine.runtime)
        val error = engine.runtime.stage == RuntimeStage.ERROR
        Label(line, MikeType.caption, if (error) colors.failed else colors.text3, Modifier.testTag(SettingsTags.engineVersion(kind)), maxLines = 3)
        if (engine.runtime.stage == RuntimeStage.PREPARING) Meter(engine.runtime.progress ?: 0f, colors.accent)

        SignInLine(ctx, engine, offerSignIn = !offered)

        if (kind == Engine.CODEX) {
            val pending = engine.signIn as? SignIn.InProgress
            if (pending != null) {
                val url = codexDevicePage(pending)
                val code = pending.userCode?.takeIf { it.isNotBlank() }
                FlowRow(
                    modifier = Modifier.padding(vertical = MikeDimens.space8),
                    horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                    verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
                ) {
                    if (code != null) SecondaryButton(strings.firstRun.copyCode, {
                        AppActions(ctx.client, ctx.ui, ctx.env).copy(code)
                    }, Modifier.testTag("codex:copyCode"), icon = MikeIcons.copy, small = true)
                    if (url != null) PrimaryButton(strings.firstRun.openSignInPage, {
                        ctx.env.platform.openLink(url)
                    }, Modifier.testTag("codex:open"), icon = MikeIcons.openExternal, small = true)
                }
                if (url != null && code != null) PhoneSignIn(url)
            }
            val phone = ctx.node.nodes.firstOrNull { it.kind == dev.androidagent.node.NodeKind.PHONE }
            val usePhone = ctx.env.usePhoneCodex
            if (phone != null && usePhone != null && (engine.signIn is SignIn.SignedOut || engine.signIn is SignIn.Failed)) {
                val scope = rememberCoroutineScope()
                val notice = remember(phone.id, phone.reachable) { mutableStateOf("") }
                val waiting = remember(phone.id) { mutableStateOf(false) }
                SecondaryButton("Use phone account", {
                    waiting.value = true
                    scope.launch {
                        try { notice.value = usePhone(phone.id) } finally { waiting.value = false }
                    }
                }, Modifier.testTag("codex:usePhone"), enabled = enabled && phone.reachable && phone.liveEnabled && !waiting.value, small = true)
                Text(when {
                    waiting.value -> "Approve on your phone within one minute."
                    !phone.liveEnabled || !phone.reachable -> "Turn on live control and open Mike on your phone."
                    notice.value.isNotBlank() -> notice.value
                    else -> "Temporary access for up to 15 minutes. Keep Mike open on your phone."
                }, style = MikeType.caption, color = colors.text2)
            }
            if ((engine.signIn as? SignIn.SignedIn)?.label == "Phone (temporary)") {
                Text("Sign out to stop using the phone account.", style = MikeType.caption, color = colors.text2)
                return@SettingCard
            }
            Accounts(ctx, enabled && pending == null)
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
            if (kind == Engine.CODEX) {
                SecondaryButton(s.addAccount, { ctx.send(control, AddCodexAccount(ctx.id())) }, Modifier.testTag(SettingsTags.addAccount), enabled = enabled && engine.signIn !is SignIn.InProgress, icon = MikeIcons.add, small = true)
            }
            when (engine.runtime.stage) {
                RuntimeStage.MISSING ->
                    if (kind == Engine.CODEX) {
                        PrimaryButton(s.downloadRuntime, { ctx.send(control, PrepareEngine(ctx.id(), kind)) }, Modifier.testTag(SettingsTags.prepare(kind)), enabled = enabled, icon = MikeIcons.download, small = true)
                    }
                RuntimeStage.ERROR ->
                    PrimaryButton(s.downloadAgain, { ctx.send(control, PrepareEngine(ctx.id(), kind)) }, Modifier.testTag(SettingsTags.prepare(kind)), enabled = enabled, icon = MikeIcons.download, small = true)
                RuntimeStage.READY, RuntimeStage.RUNNING ->
                    if (kind == Engine.CODEX) {
                        QuietButton(s.downloadAgain, { ctx.send(control, PrepareEngine(ctx.id(), kind)) }, Modifier.testTag(SettingsTags.prepare(kind)), enabled = enabled, icon = MikeIcons.download, small = true)
                    }
                RuntimeStage.PREPARING, RuntimeStage.UNKNOWN -> Unit
            }
            if (offered && openTerminal != null && terminal != null) {
                PrimaryButton(s.openTerminalToSignIn, openTerminal, Modifier.testTag(SettingsTags.openTerminal(kind)), enabled = enabled && !terminal.opening, icon = MikeIcons.terminal, small = true)
            }
            if (kind == Engine.CLAUDE && engine.runtime.stage != RuntimeStage.UNKNOWN) {
                QuietButton(strings.core.checkAgain, { ctx.send(control, RefreshAccount(ctx.id(), kind)) }, Modifier.testTag(SettingsTags.checkAgain(kind)), enabled = enabled, icon = MikeIcons.refresh, small = true)
            }
        }
        if (terminal?.waiting == true) Label(s.finishInTerminal, MikeType.caption, colors.text2, Modifier.testTag(SettingsTags.terminalWaiting(kind)), maxLines = 3)
        if (terminal?.failed == true) Label(s.terminalFailed, MikeType.caption, colors.failed, Modifier.testTag(SettingsTags.terminalFailed(kind)), maxLines = 3)
        Text(if (kind == Engine.CODEX) s.codexNote else s.claudeNote, style = MikeType.caption, color = colors.text3)
        RefusalLine(ctx, control)
    }
}

/**
 * The sign-in of [engine] and its one action: Sign in, Sign out (asks first) or Cancel. Unknown
 * kinds offer nothing; no Sign in when not [offerSignIn] (the card offers a terminal instead).
 */
@Composable
private fun SignInLine(ctx: SettingsContext, engine: EngineState, offerSignIn: Boolean = true) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current
    val s = strings.settings
    val kind = engine.kind
    val control = SettingsTags.engineCard(kind)
    val enabled = !engine.busy
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space12)) {
        Column(Modifier.weight(1f)) {
            when (val signIn = engine.signIn) {
                is SignIn.SignedIn -> Label(s.signedInAs(signIn.label), MikeType.body, colors.text)
                SignIn.SignedOut -> Label(s.signedOut, MikeType.body, colors.needs)
                is SignIn.InProgress -> {
                    Label(s.signingIn, MikeType.body, colors.text)
                    signIn.userCode?.let { Label(s.signInCode(it), MikeType.code, colors.text2) }
                }
                is SignIn.Failed -> {
                    Label(s.signInFailed, MikeType.body, colors.failed)
                    Label(signIn.message, MikeType.caption, colors.text3, maxLines = 3)
                }
                SignIn.Unknown, SignIn.Unrecognized -> Label(s.signInUnknown, MikeType.body, colors.text3)
            }
        }
        when (engine.signIn) {
            is SignIn.SignedIn ->
                SecondaryButton(s.signOut, { ctx.confirm(SettingsConfirm.SignOutEngine(kind)) }, Modifier.testTag(SettingsTags.signOut(kind)), enabled = enabled, small = true)
            SignIn.SignedOut, is SignIn.Failed -> if (offerSignIn) {
                PrimaryButton(strings.core.signIn, { ctx.send(control, StartSignIn(ctx.id(), kind)) }, Modifier.testTag(SettingsTags.signIn(kind)), enabled = enabled, small = true)
            }
            is SignIn.InProgress ->
                QuietButton(strings.core.cancel, { ctx.send(control, CancelSignIn(ctx.id(), kind)) }, Modifier.testTag(SettingsTags.cancelSignIn(kind)), small = true)
            SignIn.Unknown, SignIn.Unrecognized -> Unit
        }
    }
}

/** Codex's saved accounts (mockup 12-A): label, Active, banked resets, Switch and Remove. */
@Composable
private fun ColumnScope.Accounts(ctx: SettingsContext, enabled: Boolean) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val accounts = ctx.node.codexAccounts
    Text(s.accounts, style = MikeType.caption, color = colors.text3, modifier = Modifier.padding(top = MikeDimens.space4))
    if (accounts.accounts.isEmpty()) {
        Text(s.noAccounts, style = MikeType.body, color = colors.text2)
        return
    }
    Column {
        for (account in accounts.accounts) AccountRow(ctx, account, account.id == accounts.activeId, enabled && !accounts.switching)
    }
}

@Composable
private fun AccountRow(ctx: SettingsContext, account: AccountView, active: Boolean, enabled: Boolean) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val control = SettingsTags.engineCard(Engine.CODEX)
    Box(Modifier.fillMaxWidth().height(MikeDimens.border).background(colors.line))
    Row(
        Modifier.fillMaxWidth().testTag(SettingsTags.account(account.id)).padding(vertical = MikeDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8)) {
                Label(account.label, MikeType.menuItem, colors.text)
                if (active) ActiveTag(s.active)
            }
            val banked = ctx.node.codexAccounts.resetCredits[account.id]?.available ?: 0
            if (banked > 0) Text(s.resetsBanked(banked), style = MikeType.caption, color = colors.text3)
        }
        if (!active) {
            SecondaryButton(s.switchAccount, { ctx.send(control, SwitchCodexAccount(ctx.id(), account.id)) }, Modifier.testTag(SettingsTags.switchAccount(account.id)), enabled = enabled, small = true)
        }
        QuietButton(s.remove, { ctx.confirm(SettingsConfirm.RemoveAccount(account.id)) }, Modifier.testTag(SettingsTags.removeAccount(account.id)), enabled = enabled, small = true)
    }
}

/** The mockup's `.tag`: `working` on `working-bg`, radius 8. */
@Composable
private fun ActiveTag(text: String) {
    val colors = LocalMikeColors.current
    Box(Modifier.background(colors.workingBg, RoundedCornerShape(MikeDimens.radius8)).padding(horizontal = MikeDimens.space8, vertical = MikeDimens.space2)) {
        Label(text, MikeType.caption, colors.working)
    }
}

/** The default model and effort of [engine] for new chats (`SetEngineDefault`); null is the engine's default. */
@Composable
private fun ModelLine(ctx: SettingsContext, engine: EngineState) {
    val s = LocalStrings.current.settings
    val kind = engine.kind
    val chosen = ctx.node.settings.engineDefaults[kind]
    val models = engine.models
    val modelIds: List<String?> = listOf<String?>(null) + models.map { it.id } +
        listOfNotNull(chosen?.model?.takeIf { id -> models.none { it.id == id } })
    val modelNames = listOf(s.engineDefault) + models.map { it.displayName } + modelIds.drop(1 + models.size).map { it.orEmpty() }
    val model = models.firstOrNull { it.id == chosen?.model }
    val efforts: List<String?> = model?.efforts?.let { list -> listOf<String?>(null) + list.map { it.value } }.orEmpty()
    SettingLine(s.defaultModel(engineName(s, kind)), s.defaultModelNote) {
        Row(horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8), verticalAlignment = Alignment.CenterVertically) {
            SettingSelect(ctx, s.defaultModel(engineName(s, kind)), SettingsTags.model(kind), SettingsTags.modelMenu(kind), modelNames, modelIds.indexOf(chosen?.model)) { i ->
                val id = modelIds[i]
                val keep = chosen?.effort?.takeIf { effort -> models.firstOrNull { it.id == id }?.efforts?.any { it.value == effort } == true }
                ctx.send(SettingsTags.model(kind), SetEngineDefault(ctx.id(), kind, id, keep))
            }
            if (efforts.size > 1) {
                SettingSelect(ctx, s.effort, SettingsTags.effort(kind), SettingsTags.effortMenu(kind), efforts.map { effortName(s, it) }, efforts.indexOf(chosen?.effort).coerceAtLeast(0)) { i ->
                    ctx.send(SettingsTags.model(kind), SetEngineDefault(ctx.id(), kind, chosen?.model, efforts[i]))
                }
            }
        }
    }
    RefusalLine(ctx, SettingsTags.model(kind))
}

/** An effort's name: the four the design names, else the engine's value as it is. */
internal fun effortName(s: SettingsStrings, value: String?): String = when (value) {
    null -> s.modelDefaultEffort
    "low" -> s.effortLow
    "medium" -> s.effortMedium
    "high" -> s.effortHigh
    "xhigh" -> s.effortExtraHigh
    else -> value
}
