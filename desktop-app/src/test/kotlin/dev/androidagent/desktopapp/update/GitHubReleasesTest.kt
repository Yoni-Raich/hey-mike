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

import dev.androidagent.desktopapp.update.ReleaseServer.Asset
import dev.androidagent.desktopapp.update.ReleaseServer.Companion.releaseJson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class GitHubReleasesTest {
    private val gh = "https://github.com/Yoni-Raich/hey-mike/releases/download"

    private fun assets(version: String, msiVersion: String = version, sha: Boolean = true) = listOfNotNull(
        Asset("hey-mike-$version.apk", "$gh/v$version/hey-mike-$version.apk", 50_000_000),
        Asset("hey-mike-desktop-$msiVersion.msi", "$gh/v$version/hey-mike-desktop-$msiVersion.msi", 140_000_000),
        if (sha) Asset("hey-mike-desktop-$msiVersion.msi.sha256", "$gh/v$version/hey-mike-desktop-$msiVersion.msi.sha256", 90) else null,
    )

    @Test
    fun `the msi and its checksum of the tag's version are found and the apk is ignored`() {
        val notes = "https://github.com/Yoni-Raich/hey-mike/releases/tag/v0.18.0"
        val info = GitHubReleases.parse(releaseJson("v0.18.0", notes, assets("0.18.0")))
        assertEquals(
            ReleaseInfo(
                version = "0.18.0",
                notesUrl = notes,
                msiName = "hey-mike-desktop-0.18.0.msi",
                msiUrl = "$gh/v0.18.0/hey-mike-desktop-0.18.0.msi",
                msiSize = 140_000_000,
                checksumUrl = "$gh/v0.18.0/hey-mike-desktop-0.18.0.msi.sha256",
            ),
            info,
        )
    }

    @Test
    fun `a release without the sha256 is null`() {
        assertNull(GitHubReleases.parse(releaseJson("v0.18.0", null, assets("0.18.0", sha = false))))
    }

    @Test
    fun `an msi of another version than the tag is null`() {
        assertNull(GitHubReleases.parse(releaseJson("v0.18.0", null, assets("0.18.0", msiVersion = "0.19.0"))))
    }

    @Test
    fun `a tag without v works`() {
        assertEquals("0.18.0", GitHubReleases.parse(releaseJson("0.18.0", null, assets("0.18.0")))?.version)
    }

    @Test
    fun `no tag is null, and text that is not a JSON object throws`() {
        assertNull(GitHubReleases.parse(releaseJson(null, null, assets("0.18.0"))))
        assertThrows(IllegalArgumentException::class.java) { GitHubReleases.parse("<html>rate limited</html>") }
        assertThrows(IllegalArgumentException::class.java) { GitHubReleases.parse("[1, 2]") }
    }

    @Test
    fun `notes that are not on a GitHub https host are dropped`() {
        val info = GitHubReleases.parse(releaseJson("v0.18.0", "javascript:alert(1)", assets("0.18.0")))
        assertEquals("0.18.0", info?.version)
        assertNull(info?.notesUrl)
        assertNull(GitHubReleases.parse(releaseJson("v0.18.0", "http://github.com/x", assets("0.18.0")))?.notesUrl)
    }

    @Test
    fun `an msi with no size, size 0, or a size over the cap is null`() {
        fun withSize(size: Long) = releaseJson(
            "v0.18.0", null,
            listOf(
                Asset("hey-mike-desktop-0.18.0.msi", "$gh/v0.18.0/hey-mike-desktop-0.18.0.msi", size),
                Asset("hey-mike-desktop-0.18.0.msi.sha256", "$gh/v0.18.0/hey-mike-desktop-0.18.0.msi.sha256", 90),
            ),
        )
        assertNull(GitHubReleases.parse(withSize(0)))
        assertNull(GitHubReleases.parse(withSize(-5)))
        assertNull(GitHubReleases.parse(withSize(GitHubReleases.MAX_MSI_BYTES + 1)))
        assertEquals(GitHubReleases.MAX_MSI_BYTES, GitHubReleases.parse(withSize(GitHubReleases.MAX_MSI_BYTES))?.msiSize)
        assertNull(GitHubReleases.parse(withSize(1).replace("\"size\": 1,", "\"size\": \"1\",")))
    }

    /** The file name is made from the tag, so a tag must not be able to name a path outside the download folder. */
    @Test
    fun `a tag that would make the file name leave the folder is null`() {
        for (tag in listOf(
            "v0.18.0/../../evil", "v0.18.0\\..\\evil", "v..", "v0.18.0..", "vC:0.18.0", "v0.18.0:stream",
            "v0.18.0 ", "v 0.18.0", "v0.18.0\u0000", "v0.18.0/x", "vCON", "v0.18.0-a\\b", "v١.٢.٣",
        )) {
            val msi = "hey-mike-desktop-${tag.removePrefix("v")}.msi"
            val json = releaseJson(
                tag, null,
                listOf(Asset(msi, "$gh/x/msi", 100), Asset("$msi.sha256", "$gh/x/sha", 90)),
            )
            assertNull(tag, GitHubReleases.parse(json))
        }
    }

    @Test
    fun isNewer() {
        assertTrue(GitHubReleases.isNewer("0.18.0", "0.17.0-dev.codex171-1232"))
        assertFalse(GitHubReleases.isNewer("0.17.0", "0.17.0-dev.codex171-1232"))
        assertTrue(GitHubReleases.isNewer("0.17.1", "0.17.0"))
        assertTrue(GitHubReleases.isNewer("1.0.0", "0.99.0"))
        assertFalse(GitHubReleases.isNewer("garbage", "0.17.0"))
    }

    /** Odd tags never count as newer than they are: the comparison is by number, on exactly three ASCII numbers. */
    @Test
    fun `isNewer cannot be fooled into a downgrade`() {
        val current = "0.17.0-dev.codex171-1232"
        for (odd in listOf(
            "0.9.0", "0.17.0", "0.17.0+999", "0.17.0.999", "0.017.0", "00.17.0", "0.16.99999", "0.17", "17",
            "v0.18.0", " 0.18.0", "0.18.0 ", "9999999999.0.0", "0.9999999999.0", "-1.0.0", "0.-18.0", "１.0.0",
            "١.٢.٣", "0.18.0abc", "", "...",
        )) {
            assertFalse(odd, GitHubReleases.isNewer(odd, current))
        }
        assertTrue(GitHubReleases.isNewer("0.17.1-rc1", current))
        assertTrue(GitHubReleases.isNewer("0.17.1.4", current))
        assertFalse("an unreadable current version offers nothing", GitHubReleases.isNewer("1.0.0", "dev"))
        assertFalse(GitHubReleases.isNewer("0.18.0", "0.18.0"))
        assertFalse(GitHubReleases.isNewer("0.17.9", "0.18.0"))
        assertTrue(GitHubReleases.isNewer("0.18.10", "0.18.9"))
    }

    @Test
    fun isTrusted() {
        assertTrue(GitHubReleases.isTrusted(URI("https://github.com/x")))
        assertTrue(GitHubReleases.isTrusted(URI("https://objects.githubusercontent.com/x")))
        assertFalse(GitHubReleases.isTrusted(URI("http://github.com/x")))
        assertFalse(GitHubReleases.isTrusted(URI("https://evilgithub.com")))
        assertFalse(GitHubReleases.isTrusted(URI("https://github.com.evil.io")))
    }

    @Test
    fun `isTrusted refuses user info, other ports, other schemes and look-alike hosts`() {
        for (uri in listOf(
            "https://api.github.com/repos", "https://github.com/x", "https://objects.githubusercontent.com/x",
            "https://release-assets.githubusercontent.com/x", "https://github.com:443/x",
            // Host names compare without letter case, as DNS does: the same host.
            "HTTPS://GitHub.COM/x", "https://OBJECTS.GitHubUserContent.com/x",
        )) {
            assertTrue(uri, GitHubReleases.isTrusted(URI(uri)))
        }
        for (uri in listOf(
            // The list is exact: other hosts under the two domains are refused, user content first.
            "https://raw.githubusercontent.com/x", "https://evil.githubusercontent.com/x", "https://githubusercontent.com/x",
            "https://gist.githubusercontent.com/x", "https://uploads.github.com/x", "https://evil.github.com/x",
            "https://objects.githubusercontent.com.evil.example/x", "https://github.com.evil.example/x",
            // A trailing dot names the same host in DNS, but not the same string: refused.
            "https://github.com./x", "https://objects.githubusercontent.com./x",
            "https://github.com@evil.io/x", "https://user@github.com/x", "https://github.com:8443/x",
            "ftp://github.com/x", "file:///C:/x.msi", "https://evilgithubusercontent.com/x",
            "https://notgithub.com/x", "https://127.0.0.1/x", "https:/github.com/x", "//github.com/x",
            "https://xn--github-.com/x", "https://github.co/x",
        )) {
            assertFalse(uri, GitHubReleases.isTrusted(URI(uri)))
        }
        assertEquals(
            setOf("api.github.com", "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com"),
            GitHubReleases.TRUSTED_HOSTS,
        )
    }
}
