package dev.androidagent.remote

import dev.androidagent.core.DamagedFiles
import dev.androidagent.core.SyncPage
import dev.androidagent.problems.SyncFailure
import dev.androidagent.problems.SyncProblem
import java.io.IOException
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Version 1 uses server-pinned TLS and a different random bearer key for each pairing. */
object ChatLink {
    const val port = 47652
    const val protocol = "mike-chat-sync/1"
    const val libraryProtocol = "mike-chat-library/1"
    const val editsProtocol = "mike-chat-edits/1"
    /** Also says which messages were taken out of a chat. It holds everything of the two above. */
    const val removalsProtocol = "mike-chat-removals/1"

    const val catalogProtocol = "mike-chat-projects/1"

    /** What the peer at the other end understands, from the protocol the two agreed on. */
    data class Knows(val edits: Boolean, val library: Boolean, val removals: Boolean, val catalog: Boolean = false) {
        companion object {
            fun of(agreed: String?): Knows {
                val catalog = agreed == catalogProtocol
                val removals = catalog || agreed == removalsProtocol
                val library = removals || agreed == libraryProtocol
                return Knows(library || agreed == editsProtocol, library, removals, catalog)
            }
        }
    }
    private const val maxFrame = 32 * 1024 * 1024
    private val random = SecureRandom()
    fun token(): String = encode(ByteArray(32).also(random::nextBytes))
    fun pin(certificate: X509Certificate): String = encode(MessageDigest.getInstance("SHA-256").digest(certificate.publicKey.encoded))
    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    fun validToken(value: String) = value.matches(Regex("[A-Za-z0-9_-]{43}"))
    fun send(output: DataOutputStream, page: SyncPage, edits: Boolean = false, library: Boolean = false, removals: Boolean = false, catalog: Boolean = false) {
        // Old peers use strict JSON. Default fields are omitted by the encoder.
        val wire = page.copy(
            messages = if (edits) page.messages else page.messages.map { it.copy(textRevision = 0) },
            library = when {
                !library -> null
                catalog -> page.library
                else -> page.library?.let { dev.androidagent.core.PhoneLibrary(it.chats) }
            },
            openListed = page.openListed.takeIf { catalog },
            canOpen = catalog && page.canOpen,
            removed = if (removals) page.removed else emptyList(),
        )
        val bytes = Json.encodeToString(wire).toByteArray(Charsets.UTF_8)
        require(bytes.size <= maxFrame) { "Chat page is too large" }
        output.writeInt(bytes.size)
        output.write(bytes)
        output.flush()
    }
    fun receive(input: DataInputStream): SyncPage {
        val size = input.readInt()
        refusals[size]?.let { throw SyncFailure(it) }
        require(size in 1..maxFrame)
        val bytes = ByteArray(size)
        input.readFully(bytes)
        return Json.decodeFromString<SyncPage>(bytes.toString(Charsets.UTF_8)).also { it.validate() }
    }
    /** Sent in place of a page's length. An older peer sees an impossible length and drops the link, as before. */
    private val refusals = mapOf(-1 to SyncProblem.REFUSED, -2 to SyncProblem.VERSION, -3 to SyncProblem.SAVE_THERE)

    /** Tells the peer why it gets no page: [SyncProblem.REFUSED], [SyncProblem.VERSION] or [SyncProblem.SAVE_THERE]. */
    fun refuse(output: DataOutputStream, problem: SyncProblem) {
        output.writeInt(refusals.entries.first { it.value == problem }.key)
        output.flush()
    }

    /** What a failed exchange means for the user. */
    fun problemOf(error: Throwable): SyncProblem {
        val causes = generateSequence(error) { it.cause }.take(8).toList()
        return causes.firstNotNullOfOrNull { (it as? SyncFailure)?.problem } ?: when {
            causes.any { it is CertificateException } -> SyncProblem.IDENTITY
            // Also a page whose JSON or values this version does not know.
            causes.any { it is IllegalArgumentException } -> SyncProblem.VERSION
            // It answered and then closed: an older Mike does this for every refusal, so the reason is unknown.
            error is java.io.EOFException -> SyncProblem.OTHER
            causes.any { it is IOException } -> SyncProblem.OFFLINE
            else -> SyncProblem.OTHER
        }
    }

    fun <T> connect(host: String, pinned: String, endpointPort: Int = port, offerEdits: Boolean = true,
                    action: (DataInputStream, DataOutputStream, Boolean) -> T): T =
        openPinned(host, pinned, endpointPort, readTimeoutMs = 10000, alpn = if (offerEdits) editsProtocol else null).use { tls ->
            val output = DataOutputStream(tls.outputStream)
            output.writeUTF(protocol)
            action(DataInputStream(tls.inputStream), output, tls.applicationProtocol == editsProtocol)
        }

    fun <T> connectLibrary(host: String, pinned: String, endpointPort: Int = port,
                           action: (DataInputStream, DataOutputStream, Knows) -> T): T =
        openPinned(host, pinned, endpointPort, readTimeoutMs = 10000, alpn = libraryProtocol).use { tls ->
            val output = DataOutputStream(tls.outputStream)
            output.writeUTF(protocol)
            action(DataInputStream(tls.inputStream), output, Knows.of(tls.applicationProtocol))
        }

    /** A TLSv1.3 socket to [host] that only accepts the computer whose key matches [pinned]. Closed on failure. */
    fun openPinned(host: String, pinned: String, endpointPort: Int = port, readTimeoutMs: Int = 10000, alpn: String? = null): SSLSocket {
        require(validToken(pinned))
        val trust = object : X509TrustManager {
            override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
            override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = throw java.security.cert.CertificateException()
            override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
                if (chain.isEmpty() || pin(chain.first()) != pinned) throw java.security.cert.CertificateException("Computer identity changed")
                chain.first().checkValidity()
            }
        }
        val context = SSLContext.getInstance("TLSv1.3").apply { init(null, arrayOf<TrustManager>(trust), null) }
        val raw = Socket()
        try {
            raw.connect(InetSocketAddress(host, endpointPort), 4000)
            raw.soTimeout = readTimeoutMs
            val tls = context.socketFactory.createSocket(raw, host, endpointPort, true) as SSLSocket
            try {
                tls.enabledProtocols = arrayOf("TLSv1.3")
                if (alpn != null) tls.sslParameters = tls.sslParameters.apply { applicationProtocols = if (alpn == libraryProtocol) arrayOf(catalogProtocol, removalsProtocol, libraryProtocol, editsProtocol) else arrayOf(alpn) }
                tls.startHandshake()
                return tls
            } catch (failure: Throwable) {
                runCatching { tls.close() }
                throw failure
            }
        } catch (failure: Throwable) {
            runCatching { raw.close() }
            throw failure
        }
    }
}

class SealedLinkFile(private val file: File, private val box: SecretBox) {
    fun read(): ByteArray? = if (file.exists()) box.open(file.readBytes()) else null
    /** Keep a copy, still sealed, of a file that could not be read; see [DamagedFiles]. */
    fun keepDamaged() { if (file.exists()) DamagedFiles.keep(file) }
    @Synchronized fun write(bytes: ByteArray) {
        file.parentFile?.mkdirs()
        val tmp = Files.createTempFile(file.parentFile.toPath(), "link-", ".tmp")
        try {
            Files.write(tmp, box.seal(bytes))
            Files.move(tmp, file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { Files.deleteIfExists(tmp) }
    }
}
