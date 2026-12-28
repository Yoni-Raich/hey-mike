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

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import dev.androidagent.desktop.app.AppState
import dev.androidagent.desktop.components.PrimaryButton
import dev.androidagent.desktop.components.Select
import dev.androidagent.desktop.env.AppEnvironment
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/**
 * Step 1 (DESIGN §4.5, mockup 11): the orb, `Mike on your computer.`, what Mike is and `Get started`.
 * The interface is English; there is no language to pick.
 */
@Composable
internal fun Welcome(ui: AppState, env: AppEnvironment) {
    val colors = LocalMikeColors.current
    val strings = LocalStrings.current.firstRun
    val model = ui.firstRunScreen
    StepFrame(FirstRunStep.WELCOME, FirstRunTags.welcome) {
        Orb(Modifier.align(Alignment.CenterHorizontally))
        Text(
            strings.welcomeTitle,
            Modifier.fillMaxWidth().padding(top = MikeDimens.space16).semantics { heading() },
            style = MikeType.display,
            color = colors.text,
            textAlign = TextAlign.Center,
        )
        Centred(
            strings.welcomeBody,
            MikeType.bodyLg,
            colors.text2,
            Modifier.padding(top = MikeDimens.space8, bottom = MikeDimens.space24, start = MikeDimens.space32, end = MikeDimens.space32),
        )
        PrimaryButton(
            strings.getStarted,
            { model.step = FirstRunStep.CONSENT },
            Modifier.align(Alignment.CenterHorizontally).testTag(FirstRunTags.getStarted),
        )
    }
}
