package com.skohscripts.hermes.conformance

import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.request.receiveText
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import io.ktor.server.routing.route
import io.ktor.server.routing.routing

/** [FakeGitLab] served over HTTP on 127.0.0.1, for the demo and the native tests of WALL-E (skeleton R18). */
class FakeGitLabServer private constructor(private val server: EmbeddedServer<*, *>, val apiUrl: String) {
    fun stop() = server.stop(0, 0)

    companion object {
        /** Starts serving [fake] on [port] of 127.0.0.1, 0 for a free one; [apiUrl] is `http://127.0.0.1:<port>/api/v4`. */
        suspend fun start(fake: FakeGitLab, port: Int = 0): FakeGitLabServer {
            val server = embeddedServer(CIO, port = port, host = "127.0.0.1") {
                routing {
                    route("{...}") {
                        handle { answer(fake, call) }
                    }
                }
            }.start(wait = false)
            val actual = server.engine.resolvedConnectors().first().port
            return FakeGitLabServer(server, "http://127.0.0.1:$actual/api/v4")
        }

        private suspend fun answer(fake: FakeGitLab, call: ApplicationCall) {
            val query = call.request.queryParameters.names().associateWith { call.request.queryParameters[it]!! }
            val method = call.request.httpMethod.value
            val body = if (method == "GET") null else call.receiveText().ifEmpty { null }
            val response = fake.handle(method, call.request.path(), query, call.request.headers["PRIVATE-TOKEN"], body)
            for ((name, value) in response.headers) call.response.header(name, value)
            call.respondText(response.body, ContentType.Application.Json, HttpStatusCode.fromValue(response.status))
        }
    }
}
