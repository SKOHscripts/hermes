package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.TrackerProxy
import com.skohscripts.hermes.providers.ERROR_OUTPUT
import com.skohscripts.hermes.providers.PROXY
import io.ktor.client.HttpClient
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.http
import io.ktor.http.Url
import java.nio.file.Files
import java.nio.file.Path
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.util.concurrent.ConcurrentLinkedQueue
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager
import kotlinx.coroutines.cancel
import io.ktor.client.engine.cio.CIO as ClientCIO

/** Why the proxy or the certificates of the environment cannot be followed (providers R30); never holds a value of a variable. */
internal class NetworkException(message: String) : Exception(message)

/** The certificates of the machine, where WALL-E looks too (ci-robot R7). */
internal val SYSTEM_CERTIFICATES: Path = Path.of("/etc/ssl/certs/ca-certificates.crt")

private val LOCAL_HOSTS = setOf("localhost", "127.0.0.1", "::1", "[::1]")

/** A proxy as `[scheme://][user[:password]@]host:port`: the scheme, what comes before the `@` with it, the host and the port. */
private val PROXY_ADDRESS = Regex("^(?:(\\w+)://)?([^@/]*@)?([^/:@\\s]+):(\\d{1,5})/?$")

/** A proxy and the variable that names it. */
internal data class Proxy(val address: Url, val variable: String)

/**
 * The proxy that the variables of [env] give for the tracker at [address], or `null`: none is set, the tracker is
 * on this machine, or its host is one of `no_proxy` (providers R30).
 */
internal fun proxyFor(address: String, env: Map<String, String>): Proxy? {
    val target = Url(address)
    val names = if (target.protocol.name == "https") listOf("https_proxy", "HTTPS_PROXY") else listOf("http_proxy")
    val variable = names.firstOrNull { !env[it].isNullOrBlank() } ?: return null
    val host = target.host.lowercase()
    val exempt = (env["no_proxy"]?.takeIf { it.isNotBlank() } ?: env["NO_PROXY"]).orEmpty().split(',').map { it.trim().lowercase() }
    if (host in LOCAL_HOSTS || "*" in exempt) return null
    if (exempt.map { it.removePrefix("*").removePrefix(".") }.any { it.isNotEmpty() && (host == it || host.endsWith(".$it")) }) return null
    val parts = PROXY_ADDRESS.matchEntire(env.getValue(variable).trim())?.groupValues
    if (parts == null || parts[1] !in setOf("", "http")) throw NetworkException("$variable: the address of a proxy is expected, as http://host:port")
    // shortcut: the engine would send the password to the tracker too, inside the tunnel; switch engine when a proxy that asks for one is needed.
    if (parts[2].isNotEmpty()) throw NetworkException("$variable: a proxy that asks for a user name and a password is not supported")
    return Proxy(Url("http://${parts[3]}:${parts[4]}"), variable)
}

/**
 * How the application reaches its trackers on a company network (providers R30): the proxy of each by
 * [proxyFor], and the certificates of [bundle], the JVM's own without one.
 */
internal class Outbound private constructor(private val env: Map<String, String>, val bundle: Path?, private val trust: X509TrustManager?) : AutoCloseable {
    private val clients = ConcurrentLinkedQueue<HttpClient>()

    /** The client of the tracker at [address], whose connector names the proxy, and gives [err] the words that no message holds (providers R5). */
    fun client(address: String, err: (String) -> Unit = {}): HttpClient {
        val proxy = proxyFor(address, env)
        return HttpClient(ClientCIO) {
            engine {
                proxy?.let { this.proxy = ProxyBuilder.http(it.address) }
                trust?.let { https { trustManager = it } }
            }
            install("failures") {
                proxy?.let { attributes.put(PROXY, TrackerProxy("${it.address.host}:${it.address.port}", it.variable)) }
                attributes.put(ERROR_OUTPUT) { err("tracker: $it") }
            }
        }.also(clients::add)
    }

    /** Closes the clients given, whose connections would outlive a restart (desktop R13). */
    override fun close() = generateSequence(clients::poll).forEach {
        it.close()
        // Shared with the clients that the connectors derive from it, which would keep it open.
        it.engine.cancel()
    }

    /** What the start says of the way to the trackers at [addresses]: a line for each proxy, and one for the certificates a variable names. */
    fun lines(addresses: List<String>): List<String> =
        addresses.mapNotNull { address -> proxyFor(address, env)?.let { "${Url(address).host} is reached through the proxy ${it.address.host}:${it.address.port} (${it.variable})." } } +
            listOfNotNull(bundle?.takeIf { env["SSL_CERT_FILE"] == "$it" }?.let { "The certificates of the trackers are those of $it (SSL_CERT_FILE)." })

    companion object {
        /** No proxy and the certificates of the JVM: a demo, whose trackers are on this machine. One for each, as its end closes its clients. */
        fun direct() = Outbound(emptyMap(), null, null)

        /**
         * `SSL_CERT_FILE` when it names a file, which must hold certificates; else those of the machine when it has
         * the file [system] and the JVM reads it; else the JVM's own.
         */
        fun of(env: Map<String, String>, system: Path = SYSTEM_CERTIFICATES): Outbound {
            val named = env["SSL_CERT_FILE"]?.takeIf { it.isNotEmpty() }?.let(Path::of)?.takeIf(Files::isRegularFile)
            if (named != null) {
                val trust = trustManager(named) ?: throw NetworkException("SSL_CERT_FILE: no certificate can be read from $named")
                return Outbound(env, named, trust)
            }
            val trust = system.takeIf(Files::isRegularFile)?.let(::trustManager)
            return Outbound(env, system.takeIf { trust != null }, trust)
        }
    }
}

/** What trusts the PEM certificates of [bundle], or `null` when it holds none that can be read. */
internal fun trustManager(bundle: Path): X509TrustManager? = runCatching {
    val certificates = Files.newInputStream(bundle).buffered().use { CertificateFactory.getInstance("X.509").generateCertificates(it) }
    if (certificates.isEmpty()) return null
    val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply {
        load(null)
        certificates.forEachIndexed { index, certificate -> setCertificateEntry("certificate-$index", certificate) }
    }
    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(store) }.trustManagers.filterIsInstance<X509TrustManager>().first()
}.getOrNull()
