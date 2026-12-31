package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.ErrorDescription
import com.skohscripts.hermes.core.TrackerException
import com.skohscripts.hermes.providers.gitlab.GitLabTracker
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.test.runTest
import java.net.ServerSocket
import java.nio.file.Files
import java.nio.file.Path
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlin.concurrent.thread
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NetworkTest {
    private val dir = createTempDirectory("hermes-network")
    private val authority = Path.of(javaClass.getResource("/test-authority.pem")!!.toURI())
    private val certificate = Files.newInputStream(authority).use { CertificateFactory.getInstance("X.509").generateCertificate(it) as X509Certificate }
    private val none = dir.resolve("none.crt")

    /** A proxy that answers the first request itself, and keeps its first line. */
    private class OneRequestProxy(private val answer: String) : AutoCloseable {
        private val server = ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())
        val port: Int get() = server.localPort
        var requestLine: String? = null
        private val serving = thread {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    requestLine = reader.readLine()
                    while (!reader.readLine().isNullOrEmpty()) Unit
                    socket.getOutputStream().apply { write(answer.toByteArray()) }.flush()
                }
            }
        }

        override fun close() {
            server.close()
            serving.join(2_000)
        }
    }

    /**
     * providers R30: the proxy of a tracker by the scheme of its address and the variables, the lower case first;
     * none for a host of no_proxy, its subdomains, every host, or this machine; an address that is none, without
     * port or with a user name is refused by the name of its variable, never its value.
     */
    @Test
    fun choosesTheProxy() {
        val https = "https://gitlab.example.org/api/v4"
        fun chosen(address: String, vararg env: Pair<String, String>) = proxyFor(address, env.toMap())?.let { "${it.address.host}:${it.address.port} ${it.variable}" }
        assertNull(chosen(https))
        assertNull(chosen(https, "https_proxy" to " ", "http_proxy" to "http://proxy.example.org:3128", "ALL_PROXY" to "http://proxy.example.org:3128"))
        assertEquals("proxy.example.org:3129 https_proxy", chosen(https, "https_proxy" to "http://proxy.example.org:3129", "HTTPS_PROXY" to "http://other.example.org:1"))
        assertEquals("proxy.example.org:3129 HTTPS_PROXY", chosen(https, "HTTPS_PROXY" to " proxy.example.org:3129 "))
        assertEquals("proxy.example.org:3128 http_proxy", chosen("http://requests.example.org", "http_proxy" to "http://proxy.example.org:3128/", "https_proxy" to "http://other.example.org:1"))
        // An http address does not follow HTTP_PROXY, as WALL-E's library does not.
        assertNull(chosen("http://requests.example.org", "HTTP_PROXY" to "http://proxy.example.org:3128"))

        val proxy = "https_proxy" to "http://proxy.example.org:3129"
        for (exempt in listOf("gitlab.example.org", "other.org, .Example.org", "*.example.org", "example.org", "*", "intranet, *")) {
            assertNull(chosen(https, proxy, "no_proxy" to exempt), exempt)
        }
        for (other in listOf("", " ", "lab.example.org", "ample.org", "gitlab.example.org.evil.test", ".")) {
            assertNotNull(chosen(https, proxy, "no_proxy" to other), other)
        }
        // NO_PROXY is read when no_proxy says nothing.
        assertNull(chosen(https, proxy, "NO_PROXY" to "example.org"))
        assertNull(chosen(https, proxy, "no_proxy" to "", "NO_PROXY" to "example.org"))
        assertNotNull(chosen(https, proxy, "no_proxy" to "other.org", "NO_PROXY" to "example.org"))
        for (local in listOf("http://localhost:8002", "http://127.0.0.1:8002/api/v4", "http://[::1]:8002")) {
            assertNull(chosen(local, "http_proxy" to "http://proxy.example.org:3128"), local)
        }

        fun refused(value: String) = assertFailsWith<NetworkException> { proxyFor(https, mapOf("HTTPS_PROXY" to value)) }.message
        for (value in listOf("http://proxy.example.org", "proxy.example.org", "https://proxy.example.org:3129", "socks5://proxy.example.org:1080", "http://:3128")) {
            assertEquals("HTTPS_PROXY: the address of a proxy is expected, as http://host:port", refused(value), value)
        }
        assertEquals("HTTPS_PROXY: a proxy that asks for a user name and a password is not supported", refused("http://someone:a-secret@proxy.example.org:3129"))
        // A proxy that is not asked for is not read.
        assertNull(chosen(https, "https_proxy" to "nonsense", "no_proxy" to "*"))
    }

    /**
     * providers R30: the certificates are those of SSL_CERT_FILE when it names a file, which must hold some; else
     * those of the machine when it has them; else the JVM's own, which do not know the test authority.
     */
    @Test
    fun choosesTheCertificates() {
        fun trusts(manager: X509TrustManager?) = manager != null && runCatching { manager.checkServerTrusted(arrayOf(certificate), "RSA") }.isSuccess
        assertTrue(trusts(trustManager(authority)))
        val jvm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as java.security.KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        assertFailsWith<CertificateException> { jvm.checkServerTrusted(arrayOf(certificate), "RSA") }

        // A bundle with a comment before each certificate, as some systems write theirs, and a second certificate.
        val bundle = dir.resolve("bundle.crt")
        val pem = Files.readString(authority)
        Files.writeString(bundle, "# First\n$pem\n# Second\n$pem")
        assertTrue(trusts(trustManager(bundle)))
        val empty = Files.writeString(dir.resolve("empty.crt"), "# nothing\n")
        assertNull(trustManager(empty))

        assertEquals(authority, Outbound.of(mapOf("SSL_CERT_FILE" to "$authority"), none).bundle)
        // The variable wins over the machine; naming no file, it is left for the machine.
        assertEquals(authority, Outbound.of(mapOf("SSL_CERT_FILE" to "$authority"), bundle).bundle)
        assertEquals(bundle, Outbound.of(mapOf("SSL_CERT_FILE" to "$dir/missing.crt"), bundle).bundle)
        assertEquals(bundle, Outbound.of(mapOf("SSL_CERT_FILE" to ""), bundle).bundle)
        // Nothing on the machine, or nothing readable there: the JVM's own.
        assertNull(Outbound.of(emptyMap(), none).bundle)
        assertNull(Outbound.of(emptyMap(), empty).bundle)
        assertEquals("SSL_CERT_FILE: no certificate can be read from $empty", assertFailsWith<NetworkException> { Outbound.of(mapOf("SSL_CERT_FILE" to "$empty"), bundle) }.message)

        assertEquals(
            listOf("gitlab.example.org is reached through the proxy proxy.example.org:3129 (HTTPS_PROXY).", "The certificates of the trackers are those of $authority (SSL_CERT_FILE)."),
            Outbound.of(mapOf("SSL_CERT_FILE" to "$authority", "HTTPS_PROXY" to "proxy.example.org:3129", "no_proxy" to "requests.example.org"), bundle)
                .lines(listOf("https://gitlab.example.org/api/v4", "https://requests.example.org")),
        )
        assertEquals(emptyList(), Outbound.of(emptyMap(), bundle).lines(listOf("https://gitlab.example.org/api/v4")))
        assertEquals(emptyList(), Outbound.direct().lines(listOf("https://gitlab.example.org/api/v4")))
    }

    /**
     * providers R5, R6: a tracker out of reach through a proxy names it and its variable, whatever the proxy did, and
     * what Java says of a certificate that no authority of the machine signed is known; the words of the engine go to
     * the standard error alone.
     */
    @Test
    fun saysWhatLeadsToATrackerOutOfReach() = runTest {
        val tracker = "https://gitlab.example.org/api/v4"
        suspend fun failure(client: HttpClient) = assertFailsWith<TrackerException> { client.use { GitLabTracker(tracker, "example-group/example-project", TEST_TOKEN, it, retries = 0).workItems() } }
        val closed = ServerSocket(0).use { "127.0.0.1:${it.localPort}" }
        OneRequestProxy("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").use { refusing ->
            for ((proxy, why) in listOf(closed to "the connection failed", "127.0.0.1:${refusing.port}" to "the connection failed", "proxy.invalid:3128" to "no machine has this name")) {
                val err = mutableListOf<String>()
                val error = failure(Outbound.of(mapOf("https_proxy" to "http://$proxy"), none).client(tracker, err::add))
                assertEquals("cannot reach gitlab.example.org through the proxy $proxy (https_proxy): $why", error.message)
                assertEquals("tracker: cannot reach gitlab.example.org: ${(error.description as ErrorDescription.Network).detail}", err.single())
            }
        }

        val jvm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(null as java.security.KeyStore?) }.trustManagers.filterIsInstance<X509TrustManager>().first()
        val refused = assertFailsWith<CertificateException> { jvm.checkServerTrusted(arrayOf(certificate), "RSA") }
        val error = failure(HttpClient(MockEngine { throw refused }))
        assertEquals("cannot reach gitlab.example.org: its certificate is not trusted on this machine", error.message, refused.message)
        assertTrue((error.description as ErrorDescription.Network).tlsHint, refused.message)
    }

    /**
     * providers R30: the client of a tracker sends its requests to the proxy, as they are for an http address and
     * through a tunnel for an https one, and goes directly without proxy; a start with a proxy that is none
     * prints the name of its variable and exits 2.
     */
    @Test
    fun reachesATrackerThroughTheProxy() = runTest {
        val ok = "HTTP/1.1 200 OK\r\nContent-Length: 2\r\nConnection: close\r\n\r\nok"
        OneRequestProxy(ok).use { proxy ->
            val client = Outbound.of(mapOf("http_proxy" to "http://127.0.0.1:${proxy.port}"), none).client("http://requests.example.org")
            assertEquals("ok", client.use { it.get("http://requests.example.org/issues.json").bodyAsText() })
            assertEquals("GET http://requests.example.org/issues.json HTTP/1.1", proxy.requestLine)
        }
        OneRequestProxy("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\nConnection: close\r\n\r\n").use { proxy ->
            val client = Outbound.of(mapOf("HTTPS_PROXY" to "127.0.0.1:${proxy.port}"), none).client("https://gitlab.example.org/api/v4")
            assertTrue(runCatching { client.use { it.get("https://gitlab.example.org/api/v4/projects") } }.isFailure)
            assertEquals("CONNECT gitlab.example.org:443 HTTP/1.1", proxy.requestLine)
        }
        // Without proxy for it, the tracker is asked itself.
        OneRequestProxy(ok).use { tracker ->
            val client = Outbound.of(mapOf("https_proxy" to "http://127.0.0.1:1"), none).client("http://127.0.0.1:${tracker.port}")
            assertEquals("ok", client.use { it.get("http://127.0.0.1:${tracker.port}/api/v4/projects").bodyAsText() })
            assertEquals("GET /api/v4/projects HTTP/1.1", tracker.requestLine)
        }

        val err = mutableListOf<String>()
        val env = mapOf("HERMES_DELIVERY_TRACKER_TOKEN" to TEST_TOKEN, "XDG_DATA_HOME" to "$dir/data", "https_proxy" to "http://someone:a-secret@proxy.example.org:3129")
        assertEquals(Launch.Exit(2), launch(listOf("--profile", "../profiles/example.json"), env, MemoryKeyring(), {}, err::add) { null })
        assertEquals(listOf("https_proxy: a proxy that asks for a user name and a password is not supported"), err)
        assertTrue(Files.notExists(Path.of("$dir/data")))
    }
}
