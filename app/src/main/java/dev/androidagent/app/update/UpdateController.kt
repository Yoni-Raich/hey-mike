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
package dev.androidagent.app.update

import android.app.Application
import android.content.SharedPreferences
import dev.androidagent.app.ui.AgentUiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal fun AppUpdateInfo.bannerKey() = commitSha ?: latestTag

internal class UpdateController(
    private val app: Application,
    private val updateManager: AppUpdateManager,
    private val preferences: SharedPreferences,
    private val mutable: MutableStateFlow<AgentUiState>,
) {
    private fun error(message: String) = mutable.update { it.copy(errorMessage = message) }

    suspend fun checkForUpdates(manual: Boolean) {
        mutable.update { it.copy(updateStatus = UpdateStatus.Checking) }
        try {
            val info = updateManager.checkForUpdates()
            if (info.isUpdateAvailable) {
                val dismissedKey = preferences.getString("dismissed_update_key", null)
                    ?: preferences.getString("dismissed_update_tag", null)
                val isDismissed = dismissedKey == info.bannerKey()
                mutable.update { it.copy(updateStatus = UpdateStatus.Available(info), updateInfo = info, isUpdateBannerVisible = !isDismissed) }
            } else {
                mutable.update { it.copy(updateStatus = UpdateStatus.UpToDate(info.latestVersionName), updateInfo = info) }
                if (manual) mutable.update { it.copy(infoMessage = "You have the latest version (${info.latestVersionName}).") }
            }
        } catch (e: Exception) {
            if (manual) {
                mutable.update { it.copy(updateStatus = UpdateStatus.Error(e.message ?: "Failed to check for updates")) }
                error(e.message ?: "Failed to check for updates.")
            } else {
                // Background check stays silent on rate limit or network absence
                mutable.update { it.copy(updateStatus = UpdateStatus.Idle) }
            }
        }
    }
    suspend fun downloadUpdate() {
        val info = mutable.value.updateInfo ?: return
        mutable.update { it.copy(updateStatus = UpdateStatus.Downloading(0f, 0L, info.apkSize)) }
        try {
            val apk = updateManager.downloadUpdate(info) { progress, downloaded, total ->
                mutable.update { it.copy(updateStatus = UpdateStatus.Downloading(progress, downloaded, total)) }
            }
            mutable.update { it.copy(updateStatus = UpdateStatus.ReadyToInstall(apk, info)) }
        } catch (e: Exception) {
            mutable.update { it.copy(updateStatus = UpdateStatus.Error(e.message ?: "Failed to download update")) }
            error("Download failed: ${e.message}")
        }
    }
    fun installUpdate() {
        val status = mutable.value.updateStatus
        val apk = (status as? UpdateStatus.ReadyToInstall)?.apkFile ?: return
        try {
            if (!updateManager.canRequestPackageInstalls()) {
                val intent = updateManager.createPermissionIntent()
                app.startActivity(intent)
                return
            }
            val intent = updateManager.createInstallIntent(apk)
            app.startActivity(intent)
        } catch (e: Exception) {
            error("Could not start package installer: ${e.message}")
        }
    }
    fun openInstallPermission() {
        runCatching { app.startActivity(updateManager.createPermissionIntent()) }
            .onFailure { error("Could not open install settings: ${it.message}") }
    }
    fun dismissUpdateBanner() {
        val info = mutable.value.updateInfo
        if (info != null) {
            preferences.edit().putString("dismissed_update_key", info.bannerKey()).apply()
        }
        mutable.update { it.copy(isUpdateBannerVisible = false) }
    }
}
