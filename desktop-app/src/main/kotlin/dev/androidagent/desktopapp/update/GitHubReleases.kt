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
package dev.androidagent.desktopapp.update

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URI
import java.util.Locale

/** One release that carries a desktop installer for its own version, as [GitHubReleases.parse] read it. */
data class ReleaseInfo(val version: String, val notesUrl: String?, val msiName: String, val msiUrl: String, val msiSize: Long, val checksumUrl: String)

/** GitHub's "latest release" answer, read by the rules of facts §11. */
object GitHubReleases {
    const val LATEST = "https://api.github.com/repos/Yoni-Raich/hey-mike/releases/latest"

    /** The largest installer Mike downloads; a release that states more is not offered. */
    const val MAX_MSI_BYTES: Long = 512L * 1024 * 1024

    /**
     * A version as it may appear in a tag and so in a file name: three ASCII numbers, then at most a short tail of
     * ASCII letters, digits, `.`, `+` and `-` that starts with one of `.`, `+`, `-`. Nothing in it can name a folder,
     * a drive, a stream or a device; `..` is refused on its own.
     */
    private val VERSION = Regex("""^[0-9]{1,9}\.[0-9]{1,9}\.[0-9]{1,9}(?:[.+-][0-9A-Za-z.+-]{0,40})?$""")
    private val NUMBERS = Regex("""^([0-9]{1,9})\.([0-9]{1,9})\.([0-9]{1,9})(?:[.+-].*)?$""")

    /**
     * Null when the JSON has no tag, or no hey-mike-desktop-<version>.msi with its .sha256 for the tag's version.
     * Also null when the tag is not a plain version, the msi's size is missing, 0 or over [MAX_MSI_BYTES], or an
     * address does not parse. Throws IllegalArgumentException when [json] is not a JSON object at all (an error
     * page), so a caller can tell "no update" from "no answer". Reads only `tag_name`, `html_url` and
     * `assets[].name`, `.browser_download_url`, `.size`.
     */
    fun parse(json: String): ReleaseInfo? {
        val root = Json.parseToJsonElement(json) as? JsonObject
            ?: throw IllegalArgumentException("A release is a JSON object.")
        val tag = root.string("tag_name") ?: return null
        val version = tag.removePrefix("v")
        if (!VERSION.matches(version) || version.contains("..")) return null
        val notesUrl = root.string("html_url")?.takeIf { text -> uriOrNull(text)?.let(::isTrusted) == true }
        val assets = (root["assets"] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        val msiName = "hey-mike-desktop-$version.msi"
        val msi = assets.firstOrNull { it.string("name") == msiName } ?: return null
        val sha = assets.firstOrNull { it.string("name") == "$msiName.sha256" } ?: return null
        val msiUrl = msi.string("browser_download_url")?.takeIf { uriOrNull(it) != null } ?: return null
        val checksumUrl = sha.string("browser_download_url")?.takeIf { uriOrNull(it) != null } ?: return null
        val size = (msi["size"] as? JsonPrimitive)?.takeIf { !it.isString }?.longOrNull ?: return null
        if (size !in 1..MAX_MSI_BYTES) return null
        return ReleaseInfo(version, notesUrl, msiName, msiUrl, size, checksumUrl)
    }

    /**
     * True only when the first three dot-separated numbers of [candidate] are strictly greater than those of
     * [current] (facts §11). Each must start with exactly three ASCII numbers of at most nine digits, followed by
     * nothing or by `.`, `+` or `-`; anything else (a leading `v`, white space, other digits) is never newer.
     */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = numbers(candidate) ?: return false
        val b = numbers(current) ?: return false
        for (i in 0 until 3) {
            if (a[i] != b[i]) return a[i] > b[i]
        }
        return false
    }

    /**
     * https, no user info, the default port, and a host in [TRUSTED_HOSTS]. Hosts compare without letter case, as DNS
     * does; a trailing dot (`github.com.`) names the same host in DNS but is refused, as is every host not listed.
     */
    fun isTrusted(uri: java.net.URI): Boolean {
        if (!uri.isAbsolute || !uri.scheme.equals("https", ignoreCase = true)) return false
        if (uri.rawUserInfo != null || (uri.port != -1 && uri.port != 443)) return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return host in TRUSTED_HOSTS
    }

    /**
     * Every host Mike's update talks to, exactly. A list, not "any host under github.com or githubusercontent.com":
     * other hosts under those domains serve content anyone can publish (`raw.githubusercontent.com`,
     * `gist.githubusercontent.com`), so a suffix rule would let one redirect lead to a stranger's file. The API and
     * the asset links are on `api.github.com` and `github.com`; a release asset is then served, after GitHub's
     * redirect, from `objects.githubusercontent.com` or `release-assets.githubusercontent.com`. If GitHub moves its
     * assets to another host, the update fails closed until this list is changed.
     */
    val TRUSTED_HOSTS: Set<String> = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )

    private fun numbers(version: String): IntArray? {
        val match = NUMBERS.matchEntire(version) ?: return null
        return IntArray(3) { match.groupValues[it + 1].toInt() }
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun uriOrNull(text: String): URI? = try {
        URI(text).takeIf { it.isAbsolute }
    } catch (e: java.net.URISyntaxException) {
        null
    }
}
