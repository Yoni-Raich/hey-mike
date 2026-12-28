package dev.androidagent.web

import java.net.InetAddress
import org.junit.Assert.*
import org.junit.Test

class WebUrlPolicyTest {
    private val policy = WebUrlPolicy(resolve = { listOf(InetAddress.getByName("93.184.216.34")) })
    @Test fun acceptsPublicWebAndAddsScheme() {
        assertEquals(WebUrlPolicy.Decision.Allowed("https://example.com/path?q=a&b=c"), policy.check("example.com/path?q=a&b=c"))
        assertTrue(policy.check("about:blank") is WebUrlPolicy.Decision.Allowed)
    }
    @Test fun refusesNonWebSchemes() {
        listOf("file:///sdcard/a", "content://contacts/1", "javascript:alert(1)", "intent://x", "data:text/html,x").forEach {
            assertTrue(it, policy.check(it) is WebUrlPolicy.Decision.Blocked)
        }
    }
    @Test fun refusesPrivateLiteralAddresses() {
        listOf("127.0.0.1", "0.0.0.0", "10.0.0.1", "172.16.0.1", "192.168.1.1", "169.254.169.254", "100.100.100.100", "[::1]", "[fc00::1]").forEach {
            assertTrue(it, policy.check("http://$it/x") is WebUrlPolicy.Decision.Blocked)
        }
    }
    @Test fun refusesReservedAndEmbeddedPrivateAddresses() {
        // Each of these reaches this phone or nothing public; none was refused before.
        listOf("0.1.2.3", "192.0.0.8", "198.18.0.1", "240.0.0.1", "255.255.255.255", "[64:ff9b::7f00:1]", "[64:ff9b::c0a8:101]", "[::ffff:127.0.0.1]").forEach {
            assertTrue(it, policy.check("http://$it/x") is WebUrlPolicy.Decision.Blocked)
        }
        // A NAT64 address of a public IPv4 host is public.
        assertTrue(policy.check("https://[64:ff9b::5db8:d822]/") is WebUrlPolicy.Decision.Allowed)
        assertTrue(WebUrlPolicy(resolve = { listOf(InetAddress.getByName("198.18.0.9")) }).check("https://bench.example") is WebUrlPolicy.Decision.Blocked)
    }
    @Test fun refusesLocalNamesCredentialsAndMalformedUrls() {
        listOf("http://localhost", "https://router.local", "https://api.internal", "https://u:p@example.com", "https://", "hello world").forEach {
            assertTrue(it, policy.check(it) is WebUrlPolicy.Decision.Blocked)
        }
    }
    @Test fun checksDnsAndFailsClosedWhenUnresolved() {
        assertTrue(WebUrlPolicy(resolve = { listOf(InetAddress.getByName("127.0.0.1")) }).check("https://public.example") is WebUrlPolicy.Decision.Blocked)
        assertTrue(WebUrlPolicy(resolve = { emptyList() }).check("https://public.example") is WebUrlPolicy.Decision.Blocked)
    }
    @Test fun privateNetworkOverrideIsExplicit() {
        assertTrue(WebUrlPolicy(allowPrivateNetwork = true).check("http://127.0.0.1") is WebUrlPolicy.Decision.Allowed)
        assertTrue(WebUrlPolicy(allowPrivateNetwork = true).check("file:///x") is WebUrlPolicy.Decision.Blocked)
    }

    @Test fun aLanHostIsBlockedUntilTheUserGrantsIt() {
        val p = WebUrlPolicy()
        val blocked = p.check("http://192.168.1.69:8787/play/KPPG") as WebUrlPolicy.Decision.Blocked
        assertEquals("private_network_blocked", blocked.errorType)
        assertEquals("192.168.1.69", blocked.grantHost)
        assertTrue(p.grantLocalNetwork(blocked))
        assertEquals(WebUrlPolicy.Decision.Allowed("http://192.168.1.69:8787/play/KPPG"), p.check("http://192.168.1.69:8787/play/KPPG"))
        // One host only: its neighbour, and the router, stay shut.
        assertTrue(p.check("http://192.168.1.70/") is WebUrlPolicy.Decision.Blocked)
        assertTrue(p.check("http://192.168.1.1/") is WebUrlPolicy.Decision.Blocked)
        p.revokeLocalNetwork()
        assertTrue(p.check("http://192.168.1.69:8787/") is WebUrlPolicy.Decision.Blocked)
    }
    @Test fun lanRangesAreGrantableAndTheRestIsNot() {
        listOf("10.1.2.3", "172.16.0.9", "172.31.255.1", "192.168.0.5", "100.64.0.7", "[fd12:3456::1]").forEach {
            assertNotNull(it, (policy.check("http://$it/") as WebUrlPolicy.Decision.Blocked).grantHost)
        }
        // This phone, cloud metadata, reserved ranges and a public-looking 172.32 are never grantable.
        listOf("127.0.0.1", "[::1]", "0.0.0.0", "169.254.169.254", "[fe80::1]", "240.0.0.1", "224.0.0.1", "[64:ff9b::c0a8:101]").forEach {
            assertNull(it, (policy.check("http://$it/") as WebUrlPolicy.Decision.Blocked).grantHost)
        }
        assertNull((policy.check("http://localhost/") as WebUrlPolicy.Decision.Blocked).grantHost)
        assertNull((policy.check("http://api.internal/") as WebUrlPolicy.Decision.Blocked).grantHost)
    }
    @Test fun aGrantNeverReachesLoopbackEvenByName() {
        val p = WebUrlPolicy(resolve = { listOf(InetAddress.getByName("192.168.1.69")) })
        val blocked = p.check("https://nas.example") as WebUrlPolicy.Decision.Blocked
        assertTrue(p.grantLocalNetwork(blocked))
        assertTrue(p.check("https://nas.example") is WebUrlPolicy.Decision.Allowed)
        // The name now answers with this phone: the grant does not cover that.
        val rebound = object : WebUrlPolicy(resolve = { listOf(InetAddress.getByName("127.0.0.1")) }) {}
        assertTrue(rebound.check("https://nas.example") is WebUrlPolicy.Decision.Blocked)
        assertFalse(rebound.grantLocalNetwork(rebound.check("https://nas.example") as WebUrlPolicy.Decision.Blocked))
        assertTrue(rebound.check("https://nas.example") is WebUrlPolicy.Decision.Blocked)
    }
    @Test fun mdnsNamesAreGrantable() {
        val p = WebUrlPolicy()
        val blocked = p.check("http://nas.local:8080/") as WebUrlPolicy.Decision.Blocked
        assertEquals("nas.local", blocked.grantHost)
        p.grantLocalNetwork(blocked)
        assertTrue(p.check("http://nas.local:8080/", lookUp = false) is WebUrlPolicy.Decision.Allowed)
    }
    @Test fun plainHttpOnlyForGrantedHosts() {
        val blocked = policy.check("http://example.com/") as WebUrlPolicy.Decision.Blocked
        assertEquals("cleartext_blocked", blocked.errorType)
        assertTrue(policy.check("https://example.com/") is WebUrlPolicy.Decision.Allowed)
    }
}
