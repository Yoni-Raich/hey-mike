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


package dev.androidagent.app

import android.app.Activity
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.res.Configuration
import android.net.Uri
import android.os.Bundle
import java.io.File
import java.util.Locale

/** The text size and direction the test app draws with, `2.0 rtl` for example, so a check of large text or Hebrew layout leaves the phone's settings alone. */
internal fun lookFile(context: Context) = File(context.noBackupFilesDir, "qa-look")

/** Debug builds of the test package only. A provider starts before the first activity does. */
class QaLook : ContentProvider() {
    override fun onCreate(): Boolean {
        val app = context?.applicationContext as? Application ?: return true
        if (!isTestPackage(app.packageName)) return true
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            @Suppress("DEPRECATION")
            override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                val look = lookFile(activity).takeIf(File::isFile)?.readText()?.trim()?.split(' ') ?: return
                val next = Configuration(activity.resources.configuration)
                look[0].toFloatOrNull()?.let { next.fontScale = it }
                if ("rtl" in look) next.setLayoutDirection(Locale("he"))
                activity.resources.updateConfiguration(next, activity.resources.displayMetrics)
            }
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        return true
    }

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, args: Array<String>?, sort: String?) = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<String>?) = 0
}
