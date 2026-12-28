package com.skohscripts.hermes.app

import com.skohscripts.hermes.core.NoAnswer
import com.skohscripts.hermes.core.TrackerError
import com.skohscripts.hermes.core.profile.Profile
import com.skohscripts.hermes.core.roles.Permission
import com.skohscripts.hermes.providers.addressToWrite
import com.skohscripts.hermes.providers.tokenScope

/** Where the user pages say how to give the variables of a network (providers R46). */
private const val NETWORK_PAGE = "${DOCUMENTATION}about/use/#on-a-company-network"

/** What a person is to do, in a sentence that stands alone, with the [place] that does it: for who has the [right], or in the user pages when it asks for none (providers R46); [link] words the link otherwise (backlog R17). */
internal class Advice(val text: String, val place: String? = null, val right: Permission? = null, val link: String? = null)

/** What a page says of the [profile] just saved, whose address may be that of web pages (settings R3). */
internal fun addressAdvice(profile: Profile): List<Advice> =
    listOfNotNull(profile.deliveryTracker.addressToWrite?.let { Advice(message("advice.address", it), "/settings#${fieldOf("deliveryTracker.apiUrl")}", Permission.ADMIN_SETTINGS) })

/** What to do about the [error] that stopped a reading of this tracker (providers R46), `null` for one that nothing here repairs. */
internal fun Reached.whatToDo(error: TrackerError): Advice? {
    val settings = profile.deliveryTracker
    fun advice(key: String, vararg of: Any, place: String? = null, right: Permission? = null) = Advice(said(message(key, *of)), place, right)
    fun token(key: String, vararg of: Any) = advice(key, *of, place = "/settings#secrets", right = Permission.OWN_SETTINGS)
    fun variables(key: String, vararg of: Any) = advice(key, *of, place = NETWORK_PAGE)
    // A profile that lists its trackers has no form: the page says how to change it (settings R2).
    fun field(name: String, key: String, vararg of: Any) =
        advice(key, *of, place = if (settings.name.isEmpty()) "/settings#${fieldOf("deliveryTracker.$name")}" else "/settings", right = Permission.ADMIN_SETTINGS)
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
