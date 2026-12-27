package com.skohscripts.hermes.providers

import io.ktor.client.HttpClientConfig

/** Gives [lines] what a connector says to the error output through this client (providers R5). */
internal fun HttpClientConfig<*>.sayingTo(lines: MutableList<String>) = install("error output") { attributes.put(ERROR_OUTPUT) { lines += it } }
