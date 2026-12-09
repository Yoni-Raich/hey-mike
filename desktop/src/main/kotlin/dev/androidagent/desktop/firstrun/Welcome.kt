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
import dev.androidagent.desktop.text.Language
import dev.androidagent.desktop.theme.LocalMikeColors
import dev.androidagent.desktop.theme.LocalStrings
import dev.androidagent.desktop.theme.MikeDimens
import dev.androidagent.desktop.theme.MikeType

/**
 * Each interface language in its own name, as a language menu shows it whatever the window's
 * language is. Not a text to translate, so not a member of the strings.
 */
internal fun ownName(language: Language): String = when (language) {
    Language.ENGLISH -> "English"
    Language.HEBREW -> "עברית"
}

/** The choices of the language menu, in order: the system's, English, Hebrew. Null is the system's. */
internal val languageChoices: List<Language?> = listOf(null, Language.ENGLISH, Language.HEBREW)

/**
 * Step 1 (DESIGN §4.5, mockup 11): the orb, `Mike on your computer.`, what Mike is, `Get started`,
 * and `Language: System ▾`. A language picked changes the whole window at once and is kept in
 * the preferences (`UiPrefs.language`, null for the system's).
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
        Row(
            Modifier.align(Alignment.CenterHorizontally).padding(top = MikeDimens.space16),
            horizontalArrangement = Arrangement.spacedBy(MikeDimens.gapIconText),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(strings.language, style = MikeType.note, color = colors.text3)
            val options = languageChoices.map { if (it == null) strings.systemLanguage(ownName(env.look.language)) else ownName(it) }
            Select(
                label = strings.language,
                options = options,
                selected = languageChoices.indexOf(ui.prefs.language).coerceAtLeast(0),
                onSelect = { ui.prefs = ui.prefs.copy(language = languageChoices[it]) },
                open = model.languageMenuOpen,
                onOpenChange = { model.languageMenuOpen = it },
                anchorTag = FirstRunTags.language,
                menuTag = FirstRunTags.languageMenu,
            )
        }
    }
}
