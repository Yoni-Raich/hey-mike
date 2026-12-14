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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import dev.androidagent.desktop.components.DangerButton
import dev.androidagent.desktop.components.Label
import dev.androidagent.desktop.components.MikeTextField
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.SecondaryButton
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType
import dev.androidagent.node.IntentResult
import dev.androidagent.node.Query
import dev.androidagent.node.QueryResult
import dev.androidagent.node.RefusalCode
import dev.androidagent.node.RunMemoryReviewNow
import dev.androidagent.node.SetMemoryAutoLearn
import dev.androidagent.node.SetMemoryEnabled
import dev.androidagent.node.SetMemoryNightlyHour
import dev.androidagent.node.WriteMemoryProfile

/** The hours a nightly review may run at, as the menu shows them. */
private val HOURS = (0..23).toList()

/**
 * Memory (DESIGN §4.6, the phone's `MemorySettings`): every field of `NodeState.memory` with its
 * intent. The profile is asked with `Query.MemoryProfile` once when the page opens (and again
 * after a clear or a restore), edited in a field, and saved with `WriteMemoryProfile` only when
 * the text changed. Clear memory and Restore ask first.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryPage(ctx: SettingsContext) {
    val colors = LocalMikeColors.current
    val s = LocalStrings.current.settings
    val memory = ctx.node.memory
    val model = ctx.model
    val formats = formats(ctx)

    LaunchedEffect(model.profileReload) {
        model.profile = when (val answer = ctx.client.ask(Query.MemoryProfile)) {
            is QueryResult.MemoryProfile -> ProfileView(answer.text, answer.backups)
            is QueryResult.Failed -> ProfileView("", failure = answer.message)
            else -> ProfileView("")
        }
    }

    ToggleLine(s.useMemory, s.useMemoryNote, SettingsTags.memoryEnabled, memory.enabled) { on ->
        ctx.send(SettingsTags.memoryEnabled, SetMemoryEnabled(ctx.id(), on))
    }
    RefusalLine(ctx, SettingsTags.memoryEnabled)
    ToggleLine(s.autoLearn, s.autoLearnNote, SettingsTags.memoryAutoLearn, memory.autoLearn, enabled = memory.enabled) { on ->
        ctx.send(SettingsTags.memoryAutoLearn, SetMemoryAutoLearn(ctx.id(), on))
    }
    RefusalLine(ctx, SettingsTags.memoryAutoLearn)
    val hours: List<Int?> = listOf<Int?>(null) + HOURS
    SelectLine(
        ctx, s.nightlyReview, memory.nextRunAt?.let { s.nextReview(formats.resetTime(it, ctx.now())) },
        SettingsTags.memoryNightly, SettingsTags.memoryNightlyMenu,
        options = hours.map { hour -> hour?.let { "${it.toString().padStart(2, '0')}:00" } ?: s.off },
        selected = hours.indexOf(memory.nightlyHour).coerceAtLeast(0),
        enabled = memory.enabled,
    ) { i -> ctx.send(SettingsTags.memoryNightly, SetMemoryNightlyHour(ctx.id(), hours[i])) }
    RefusalLine(ctx, SettingsTags.memoryNightly)

    PageSection(s.profile)
    val profile = model.profile
    val draft = model.profileDraft ?: TextFieldValue(profile?.text.orEmpty(), TextRange(profile?.text.orEmpty().length))
    MikeTextField(
        value = draft,
        onValueChange = { model.profileDraft = it },
        placeholder = if (profile == null) s.profileLoading else s.profileEmpty,
        label = s.profile,
        modifier = Modifier.fillMaxWidth().testTag(SettingsTags.memoryProfile),
        enabled = profile != null && profile.failure == null,
        singleLine = false,
        minLines = 5,
        maxLines = 12,
    )
    profile?.failure?.let { NodeMessage(it, SettingsTags.refusal(SettingsTags.memoryProfile)) }
    if (memory.busy) Text(s.memoryBusy, style = MikeType.caption, color = colors.text3, modifier = Modifier.padding(top = MikeDimens.space4))
    val text = draft.text
    val changed = profile != null && profile.failure == null && text != profile.text
    FlowRow(
        Modifier.fillMaxWidth().padding(top = MikeDimens.space12),
        horizontalArrangement = Arrangement.spacedBy(MikeDimens.space8),
        verticalArrangement = Arrangement.spacedBy(MikeDimens.space8),
    ) {
        PrimaryButton(s.save, {
            if (changed) {
                ctx.send(SettingsTags.memorySave, WriteMemoryProfile(ctx.id(), text)) { result ->
                    if (result is IntentResult.Accepted) {
                        model.profile = model.profile?.copy(text = text)
                        model.profileDraft = null
                    }
                }
            }
        }, Modifier.testTag(SettingsTags.memorySave), enabled = changed && !memory.busy, small = true)
        val unavailable = model.reviewUnavailable
        SecondaryButton(
            s.reviewNow,
            {
                ctx.send(SettingsTags.memoryReview, RunMemoryReviewNow(ctx.id())) {
                    if (it is IntentResult.Refused && it.code == RefusalCode.UNSUPPORTED) model.reviewUnavailable = it.message
                }
            },
            Modifier.testTag(SettingsTags.memoryReview),
            enabled = memory.enabled && !memory.busy && unavailable == null,
            small = true,
            reason = unavailable,
        )
        DangerButton(s.clearMemory, { ctx.confirm(SettingsConfirm.ClearMemory) }, Modifier.testTag(SettingsTags.memoryClear), enabled = !memory.busy, small = true)
    }
    for (control in listOf(SettingsTags.memorySave, SettingsTags.memoryReview, SettingsTags.memoryClear)) RefusalLine(ctx, control)

    PageSection(s.backups)
    val backups = profile?.backups.orEmpty()
    if (backups.isEmpty()) {
        Text(s.noBackups, style = MikeType.body, color = colors.text2)
    }
    for (backup in backups.sortedByDescending { it.savedAt }) {
        SettingLine(s.backupSaved(formats.ago(backup.savedAt, ctx.now()))) {
            SecondaryButton(s.restore, { ctx.confirm(SettingsConfirm.RestoreBackup(backup.id)) }, Modifier.testTag(SettingsTags.memoryRestore(backup.id)), enabled = !memory.busy, small = true)
        }
        RefusalLine(ctx, SettingsTags.memoryRestore(backup.id))
    }
}

/** After a clear or a restore the node took on, the profile is asked again. */
internal fun reloadProfileAfter(ctx: SettingsContext, result: IntentResult) {
    if (result !is IntentResult.Accepted) return
    ctx.model.profileDraft = null
    ctx.model.profile = null
    ctx.model.profileReload++
}
