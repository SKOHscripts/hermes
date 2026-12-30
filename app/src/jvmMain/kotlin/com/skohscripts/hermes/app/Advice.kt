package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.product.Product
import com.skohscripts.hermes.core.profile.DeliveryTrackerSettings
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.addressToWrite
import com.skohscripts.hermes.providers.tokenScope

/** Where the user pages say how to give the variables of a network (providers R46). */
private const val NETWORK_PAGE = "${DOCUMENTATION}about/use/#on-a-company-network"

/** What a person is to do, in a sentence that stands alone, with the [place] that does it: for who has the [right], or in the user pages when it asks for none (providers R46); [link] words the link otherwise (backlog R17). */
internal class Advice(val text: String, val place: String? = null, val right: Permission? = null, val link: String? = null)

/** What a page says of the [product] just saved, of which an address may be that of web pages (settings R3). */
internal fun addressAdvice(product: Product): List<Advice> = product.trackers.mapNotNull { one ->
    val name = one.deliveryTracker.name
    one.deliveryTracker.addressToWrite?.let { Advice((if (name.isEmpty()) "" else "$name${colon()}") + message("advice.address", it), one.settingAddress("deliveryTracker.apiUrl"), Permission.ADMIN_SETTINGS) }
}

/** What to do about the [error] that stopped a reading of this tracker (providers R46), `null` for one that nothing here repairs. */
internal fun Reached.whatToDo(error: TrackerError): Advice? =
    whatToDo(profile.deliveryTracker, error) { profile.settingAddress("deliveryTracker.$it") }?.let { Advice(said(it.text), it.place, it.right, it.link) }

/** What to do about the [error] of a tracker of these [settings], whose field of each key is at the address [settingOf]. */
internal fun whatToDo(settings: DeliveryTrackerSettings, error: TrackerError, settingOf: (String) -> String): Advice? {
    fun advice(key: String, vararg of: Any, place: String? = null, right: Permission? = null) = Advice(message(key, *of), place, right)
    fun token(key: String, vararg of: Any) = advice(key, *of, place = "/settings#secrets", right = Permission.OWN_SETTINGS)
    fun variables(key: String, vararg of: Any) = advice(key, *of, place = NETWORK_PAGE)
    fun field(name: String, key: String, vararg of: Any) = advice(key, *of, place = settingOf(name), right = Permission.ADMIN_SETTINGS)
    val webPages = settings.addressToWrite?.let { field("apiUrl", "advice.address", it) }
    return when (error) {
        is TrackerError.NoToken -> token("advice.noToken")
        is TrackerError.TokenWaits -> advice("home.tokenWaits", place = "/settings", right = Permission.OWN_SETTINGS)
        is TrackerError.TokenElsewhere -> token("advice.tokenElsewhere")
        is TrackerError.TokenRefused, is TrackerError.TokenNotSendable -> token("advice.token")
        is TrackerError.Unreachable -> when (error.why) {
            NoAnswer.UNTRUSTED_CERTIFICATE -> variables("advice.untrusted", error.host)
            NoAnswer.WRONG_CERTIFICATE -> field("apiUrl", "advice.certificate", error.host)
            else -> error.proxy?.let { variables("advice.proxy", it.address, it.variable) } ?: when (error.why) {
                NoAnswer.UNKNOWN_NAME -> field("apiUrl", "advice.unknownName", error.host)
                NoAnswer.SILENT -> advice("advice.silent", error.host)
                else -> field("apiUrl", "advice.refused", error.host)
            }
        }
        is TrackerError.LimitReached -> advice("advice.wait")
        is TrackerError.HttpStatus -> if (error.status >= 500) advice("advice.down") else webPages ?: field("apiUrl", "advice.answer")
        is TrackerError.AccessDenied -> webPages ?: settings.tokenScope?.let { token("advice.scope", it) } ?: token("advice.right")
        is TrackerError.ProjectNotFound -> webPages ?: field("project", "advice.project", error.project)
        is TrackerError.Redirection -> webPages ?: field("apiUrl", "advice.moved")
        is TrackerError.WebPage -> webPages ?: advice("advice.webPage")
        is TrackerError.UnexpectedAnswer -> webPages ?: field("apiUrl", "advice.answer")
        else -> null
    }
}
