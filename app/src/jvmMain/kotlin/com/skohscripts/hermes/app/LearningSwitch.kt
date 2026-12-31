package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.product.parseProduct
import com.skohscripts.hermes.core.profile.ProfileException
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.Application
import io.ktor.server.request.receiveParameters
import io.ktor.server.response.respond
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.html.ButtonType
import kotlinx.html.FlowContent
import kotlinx.html.FormMethod
import kotlinx.html.button
import kotlinx.html.form
import kotlinx.html.h2
import kotlinx.html.hiddenInput
import kotlinx.html.id
import kotlinx.html.li
import kotlinx.html.p
import kotlinx.html.ul
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** The address that turns learning on and off (machine-learning R1). */
internal const val LEARNING_SWITCH = "/learning/switch"

/** Writes in the profile [file] what [change] makes of its content and of what it says; what the notice says when that fails, `null` when it does not. */
internal fun changeProfile(file: Path, change: (JsonObject, Product) -> JsonObject): Said? {
    val (stored, product) = runCatching { Files.readString(file).let { Json.parseToJsonElement(it) as JsonObject to parseProduct(it).served() } }.getOrNull() ?: return Said(message("settings.unreadable"), true)
    val sent = change(stored, product)
    try {
        if (sent != stored) {
            val text = profileText(sent)
            // As a start reads it: HERMES would not start again on a file that it refuses.
            parseProduct(text).served()
            writeProfile(file, text)
        }
    } catch (e: ProfileException) {
        return Said(message("settings.refused", e.problems.size) + " " + e.problems.joinToString(" "), true)
    } catch (e: IOException) {
        return Said(message("settings.notWritten", "$file", e.message ?: e::class.java.simpleName), true)
    }
    return null
}

/** The profile [json] with learning [on]: the key is left out when it is off, as a WALL-E older than it does not know it. */
private fun withLearning(json: JsonObject, on: Boolean): JsonObject {
    val learning = (json["learning"] as? JsonObject).orEmpty() - "enabled" + if (on) mapOf("enabled" to JsonPrimitive(true)) else emptyMap()
    return JsonObject(if (learning.isEmpty() && "learning" !in json) json else json + ("learning" to JsonObject(learning)))
}

/** `POST /learning/switch` (machine-learning R1): kept in the profile [file], `null` in a demo, and in use at once, in the [record] of the installation, `null` when nothing is recorded. */
internal fun Application.learningSwitch(record: Record?, file: Path?, notice: Notice) = routing {
    post(LEARNING_SWITCH) {
        if (call.fromAnotherSite()) return@post call.respond(HttpStatusCode.Forbidden)
        if (record == null) return@post call.respond(HttpStatusCode.NotFound)
        val sent = call.receiveParameters()
        val on = sent["on"] == "yes"
        val failed = file?.let { withContext(Dispatchers.IO) { changeProfile(it) { json, _ -> withLearning(json, on) } } }
        if (failed == null) withTimeoutOrNull(WAITS_MILLIS) { record.learn(on)?.join() }
        notice.set(failed ?: Said(message(if (on) "learning.switch.turnedOn" else "learning.switch.turnedOff"), false))
        call.seeOther("${if (sent["from"] == TRAINING_PAGE) TRAINING_PAGE else "/learning"}#switch")
    }
}

/** The switch of learning on the page [from] (machine-learning R1): what it changes, in three lines, and its button for who may change the settings. */
internal fun FlowContent.learningSwitch(on: Boolean, administers: Boolean, from: String) {
    h2 {
        id = "switch"
        +message("learning.switch.heading")
    }
    p { +message(if (on) "learning.switch.on" else "learning.switch.off") }
    ul { for (line in listOf("shows", "computes", "stays")) li { +message("learning.switch.$line") } }
    if (administers) form(action = LEARNING_SWITCH, method = FormMethod.post) {
        hiddenInput(name = "from") { value = from }
        hiddenInput(name = "on") { value = if (on) "no" else "yes" }
        p { button(type = ButtonType.submit, classes = if (on) null else MAIN_BUTTON) { +message(if (on) "learning.switch.turnOff" else "learning.switch.turnOn") } }
    }
}
