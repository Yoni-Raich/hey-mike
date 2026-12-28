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


package dev.androidagent.desktopapp

import java.util.Properties

/** The version the build wrote into `/mike-app.properties`. */
data class AppVersion(val name: String, val code: Int, val packageVersion: String) {
    companion object {
        private const val RESOURCE = "mike-app.properties"
        private val START = Regex("""^(\d{1,9})\.(\d{1,9})(?!\d)""")

        /** Read once from the classpath; the build always writes it, so a missing file is a broken build. */
        private val current: AppVersion by lazy {
            val stream = AppVersion::class.java.classLoader.getResourceAsStream(RESOURCE)
                ?: error("$RESOURCE is missing from the classpath")
            val props = Properties().apply { stream.use { load(it) } }
            fun value(key: String) = props.getProperty(key)?.trim() ?: error("$RESOURCE has no $key")
            AppVersion(value("versionName"), value("versionCode").toInt(), value("packageVersion"))
        }

        fun current(): AppVersion = current

        /**
         * "<MAJOR>.<MINOR>.<code>" from the first two numbers of [name]; IllegalArgumentException when MAJOR or
         * MINOR > 255, code > 65535, or [name] does not start with two dotted numbers. The build file holds the
         * same rule and the same message (`desktop-app/build.gradle.kts`).
         */
        fun packageVersionOf(name: String, code: Int): String {
            val problem = "The package version needs versionName to start with MAJOR.MINOR, each 0 to 255, " +
                "and versionCode 0 to 65535 (got versionName \"$name\", versionCode $code)."
            val match = START.find(name) ?: throw IllegalArgumentException(problem)
            val major = match.groupValues[1].toInt()
            val minor = match.groupValues[2].toInt()
            require(major <= 255 && minor <= 255 && code in 0..65535) { problem }
            return "$major.$minor.$code"
        }
    }
}
