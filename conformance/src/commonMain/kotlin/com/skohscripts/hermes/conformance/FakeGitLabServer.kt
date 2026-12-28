package com.skohscripts.hermes.conformance

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondBytes
import io.ktor.server.response.respondText
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

/** [FakeGitLab] served over HTTP on 127.0.0.1, for the demo and the native tests of WALL-E (skeleton R18). */
class FakeGitLabServer private constructor(private val server: EmbeddedServer<*, *>, val apiUrl: String) {
    fun stop() = server.stop(0, 0)

    companion object {
        /** Starts serving [fake] on [port] of 127.0.0.1, 0 for a free one; [apiUrl] is `http://127.0.0.1:<port>/api/v4`. */
        suspend fun start(fake: FakeGitLab, port: Int = 0): FakeGitLabServer {
            val (server, actual) = serveFake(port) { method, path, query, header, body -> fake.handle(method, path, query, header("PRIVATE-TOKEN"), body) }
            return FakeGitLabServer(server, "http://127.0.0.1:$actual/api/v4")
        }
    }
}

/** [FakeGitHub] served over HTTP on 127.0.0.1, for the starts of a product of two providers (product R50). */
class FakeGitHubServer private constructor(private val server: EmbeddedServer<*, *>, val apiUrl: String) {
    fun stop() = server.stop(0, 0)

    companion object {
        /** Starts serving [fake] on [port] of 127.0.0.1, 0 for a free one; [apiUrl] is `http://127.0.0.1:<port>`. */
        suspend fun start(fake: FakeGitHub, port: Int = 0): FakeGitHubServer {
            val (server, actual) = serveFake(port) { method, path, _, header, body -> fake.handle(method, path, header("Authorization"), body) }
            return FakeGitHubServer(server, "http://127.0.0.1:$actual")
        }
    }
}

/** [FakeRedmine] served over HTTP on 127.0.0.1, for the demo (skeleton R22). */
class FakeRedmineServer private constructor(private val server: EmbeddedServer<*, *>, val apiUrl: String) {
    fun stop() = server.stop(0, 0)

    companion object {
        /** Starts serving [fake] on [port] of 127.0.0.1, 0 for a free one; [apiUrl] is `http://127.0.0.1:<port>`. */
        suspend fun start(fake: FakeRedmine, port: Int = 0): FakeRedmineServer {
            val (server, actual) = serveFake(port) { method, path, query, header, body -> fake.handle(method, path, query, header("X-Redmine-API-Key"), body) }
            return FakeRedmineServer(server, "http://127.0.0.1:$actual")
        }
    }
}

/** Serves what [answer] says of each request (method, path, query, a header by name, body) on 127.0.0.1; gives the server and its port. */
private suspend fun serveFake(
    port: Int,
    answer: (String, String, Map<String, String>, (String) -> String?, String?) -> FakeResponse,
): Pair<EmbeddedServer<*, *>, Int> {
    val server = embeddedServer(CIO, port = port, host = "127.0.0.1") {
        routing {
            route("{...}") {
                handle {
                    val query = call.request.queryParameters.names().associateWith { call.request.queryParameters[it]!! }
                    val method = call.request.httpMethod.value
                    val body = if (method == "GET") null else call.receiveText().ifEmpty { null }
                    val response = answer(method, call.request.path(), query, { call.request.headers[it] }, body)
                    for ((name, value) in response.headers) call.response.header(name, value)
                    val status = HttpStatusCode.fromValue(response.status)
                    response.bytes?.let { call.respondBytes(it, ContentType.Application.OctetStream, status) } ?: call.respondText(response.body, ContentType.Application.Json, status)
                }
            }
        }
    }.start(wait = false)
    return server to server.engine.resolvedConnectors().first().port
}
